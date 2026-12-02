package bestdealcalculator.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RewaltoComparisonServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-24T12:00:00Z");
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void keepsEvidenceSeparateFromStorefrontAndPrefersTheExactProductLink() throws Exception {
        var data = json.readTree("""
                {"product":{"slug":"dove-a","name":"Dove Shampoo","packSize":"180 ml"},
                 "offers":[
                   {"retailer":"apollo_247","observedAt":"2026-11-24T09:00:00Z","pincode":"110016",
                    "sourceUrl":"https://apigateway.apollo247.in/search-service/v5/fullSearch"},
                   {"retailer":"zepto","observedAt":"2026-11-24T09:00:00Z","pincode":"110016",
                    "productUrl":"https://www.zepto.com/example"},
                   {"retailer":"unknown","observedAt":"2026-11-24T09:00:00Z","pincode":"110016"}
                 ]}
                """);
        var offers = RewaltoComparisonService.comparison(data, "110016", NOW).offers();
        assertEquals("https://www.apollo247.com/", offers.get(0).retailerUrl());
        assertEquals("https://apigateway.apollo247.in/search-service/v5/fullSearch", offers.get(0).sourceUrl());
        assertNull(offers.get(0).productUrl());
        assertEquals("https://www.zepto.com/example", offers.get(1).retailerUrl());
        assertNull(offers.get(1).sourceUrl());
        assertNull(offers.get(2).retailerUrl());
    }

    @Test
    void prioritizesProductsWithPhotosAndMultipleDistinctRetailersWithoutRemovingResults() throws Exception {
        var api = mock(RewaltoApiService.class);
        when(api.publicPrices("/v1/prices/search?q=Shampoo"))
                .thenReturn(json.readTree("""
                        {"products":[
                          {"slug":"no-photo","name":"No photo","retailers":["blinkit","zepto"]},
                          {"slug":"one","name":"One retailer","retailers":["blinkit","BLINKIT"],
                           "imageUrl":"https://cdn.example.test/one.jpg"},
                          {"slug":"preferred-a","name":"Preferred A","retailers":["blinkit","zepto"],
                           "imageUrl":"https://cdn.example.test/a.jpg"},
                          {"slug":"unknown","name":"Retailers unknown"},
                          {"slug":"preferred-b","name":"Preferred B","retailers":["instamart","zepto"],
                           "imageUrl":"https://cdn.example.test/b.jpg"}
                        ]}
                        """));
        var results = new RewaltoComparisonService(api).search("Shampoo", "");
        assertEquals(java.util.List.of("preferred-a", "preferred-b", "no-photo", "one", "unknown"),
                results.stream().map(RewaltoComparisonService.Product::slug).toList());
    }

    @Test
    void fillsMissingPhotoOnlyForTheVerifiedManufacturerVariant() throws Exception {
        var api = mock(RewaltoApiService.class);
        var service = new RewaltoComparisonService(api);
        String row = """
                {"slug":"dove-glycolic-hydration-shampoo-180ml-88f5b15c",
                 "name":"Dove Glycolic Hydration Shampoo","brand":"Dove","packSize":"%s","retailers":["blinkit","zepto"]}
                """;
        when(api.publicPrices("/v1/prices/search?q=180"))
                .thenReturn(json.readTree("{\"products\":[" + row.formatted("180 ml") + "]}"));
        when(api.publicPrices("/v1/prices/search?q=340"))
                .thenReturn(json.readTree("{\"products\":[" + row.formatted("340 ml") + "]}"));
        assertTrue(service.search("180", "").get(0).imageUrl().startsWith("https://www.dove-india.com/"));
        assertNull(service.search("340", "").get(0).imageUrl());
    }

    @Test
    void mapsProviderPhotoAndListingMetadataAndRejectsUnusableImages() throws Exception {
        var api = mock(RewaltoApiService.class);
        when(api.publicPrices("/v1/prices/search?q=Dove"))
                .thenReturn(json.readTree("""
                        {"products":[
                          {"slug":"valid","name":"Dove 180 ml","imageUrl":"https://cdn.example.test/dove.png",
                           "retailers":["blinkit","BLINKIT","zepto","bad retailer"],"fromPricePaise":18900},
                          {"slug":"absent","name":"No photo","retailers":["blinkit","zepto"]},
                          {"slug":"unsafe","name":"Unsupported photo","imageUrl":"javascript:alert(1)","retailers":["blinkit","zepto"]},
                          {"slug":"http","name":"Insecure photo","imageUrl":"http://example.test/dove.png","retailers":["blinkit","zepto"]}
                        ]}
                        """));
        var products = new RewaltoComparisonService(api).search("Dove", "");
        assertEquals("https://cdn.example.test/dove.png", products.get(0).imageUrl());
        assertEquals(java.util.List.of("blinkit", "zepto"), products.get(0).retailers());
        assertEquals(new BigDecimal("189.00"), products.get(0).fromPrice());
        assertTrue(products.subList(1, 4).stream().allMatch(product -> product.imageUrl() == null));
        assertNull(products.get(1).fromPrice());
    }

    @Test
    void searchKeepsSeparateProviderIdentitiesForDifferentPacks() throws Exception {
        var api = mock(RewaltoApiService.class);
        when(api.publicPrices("/v1/prices/search?q=Dove+Shampoo&pincode=110016"))
                .thenReturn(json.readTree("""
                        {"products":[
                          {"slug":"dove-a","name":"Dove Shampoo","packSize":"180 ml","retailers":["blinkit","zepto"]},
                          {"slug":"dove-b","name":"Dove Shampoo","packSize":"340 ml","retailers":["blinkit","zepto"]},
                          {"slug":"dove-a","name":"Dove Shampoo","packSize":"180 ml","retailers":["blinkit","zepto"]},
                          {"slug":"single","name":"Single retailer","retailers":["blinkit","BLINKIT"]},
                          {"slug":"unknown","name":"Retailer unknown"}
                        ]}
                        """));
        var service = new RewaltoComparisonService(api);
        var results = service.search("Dove Shampoo", "110016");
        assertEquals(4, results.size());
        assertNotEquals(results.get(0).slug(), results.get(1).slug());
        assertEquals("180 ml", results.get(0).packSize());
        service.search("Dove Shampoo", "110016");
        verify(api).publicPrices("/v1/prices/search?q=Dove+Shampoo&pincode=110016");
    }

    @Test
    void takesOneRecentOfferPerRetailerAndRejectsConflictingPacks() throws IOException {
        var comparison = compare(
                offer("one", 17200, 95556, "110016", "2026-11-23T22:00:00Z", "in_stock"),
                offer("two", 18900, 105000, "110016", "2026-11-24T09:00:00Z", "in_stock"),
                offer("two", 32400, 95294, "110016", "2026-11-24T09:00:00Z", "in_stock"),
                offer("two", 19800, 110000, "110016", "2026-11-23T09:00:00Z", "in_stock"));
        assertEquals(2, comparison.offers().size());
        assertEquals(2, comparison.verifiedRetailers());
        assertEquals("one", comparison.savings().retailerName());
        assertEquals(java.util.List.of("one"), comparison.savings().cheapestRetailers());
        assertEquals(new BigDecimal("17.00"), comparison.savings().amount());
        assertEquals(new BigDecimal("8.99"), comparison.savings().percent());
    }

    @Test
    void displaysDatedOffersWithoutMixingDatesLocationsOrStockForSavings() throws IOException {
        var comparison = compare(
                offer("one", 17200, 95556, "110016", "2026-11-24T09:00:00Z", "in_stock"),
                offer("two", 18900, 105000, "110016", "2026-11-22T09:00:00Z", "in_stock"),
                offer("three", 18900, 105000, "110017", "2026-11-24T09:00:00Z", "in_stock"),
                offer("four", 18900, 105000, "110016", "2026-11-24T09:00:00Z", "out_of_stock"));
        assertEquals(3, comparison.offers().size());
        assertNull(comparison.savings());
    }

    @Test
    void handlesEmptyInvalidAndUnpricedObservations() throws IOException {
        assertTrue(compare().offers().isEmpty());
        var data = json.readTree("""
                {"product":{"slug":"dove-a","name":"Dove Shampoo","packSize":"180 ml"},
                 "offers":[{}, {"retailer":"shop","observedAt":"2026-11-24T09:00:00Z","pincode":"110016",
                 "productUrl":"javascript:alert(1)","stock":"not_reported"}]}
                """);
        var comparison = RewaltoComparisonService.comparison(data, "110016", NOW);
        assertEquals(1, comparison.offers().size());
        assertNull(comparison.offers().get(0).price());
        assertNull(comparison.offers().get(0).productUrl());
        assertEquals(0, comparison.verifiedRetailers());
        assertNull(comparison.savings());
        assertThrows(IOException.class, () ->
                RewaltoComparisonService.comparison(json.readTree("{}"), "110016", NOW));
    }

    private RewaltoComparisonService.Comparison compare(String... offers) throws IOException {
        var data = json.readTree("""
                {"product":{"slug":"dove-a","name":"Dove Shampoo","packSize":"1 pc (180 ml)"},
                 "offers":[%s]}
                """.formatted(String.join(",", offers)));
        return RewaltoComparisonService.comparison(data, "110016", NOW);
    }

    private String offer(String retailer, int price, int perLitre, String pin, String time, String stock) {
        return """
                {"retailer":"%s","pricePaise":%d,"unitPrice":{"paise":%d,"per":"l"},
                 "pincode":"%s","observedAt":"%s","stock":"%s","matchConfidence":0.92}
                """.formatted(retailer, price, perLitre, pin, time, stock);
    }
}

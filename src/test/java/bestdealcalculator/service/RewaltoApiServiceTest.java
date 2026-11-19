package bestdealcalculator.service;

import bestdealcalculator.model.Product;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class RewaltoApiServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-19T12:00:00Z");
    private final ObjectMapper json = new ObjectMapper();

    private Product product() {
        var product = new Product();
        product.setName("Acme X-9 Wash 250 ml pack of 2");
        product.setBrand("Acme");
        return product;
    }

    private String listing(String retailer, int price) {
        return """
                {"title":"acme x-9 wash 250ml pack of 2","brand":"ACME","packSizeRaw":"250 ml",
                 "retailer":"%s","productId":"verified-id","url":"https://example.com/product",
                 "latest":{"state":"priced","currency":"INR","priceMinor":%d,
                 "observedAt":"2026-11-19T08:00:00Z","pincode":"110092"}}
                """.formatted(retailer, price);
    }

    @Test
    void preservesVariantsAndRejectsAmbiguousNames() {
        String listing = listing("nykaa", 9900);
        assertTrue(RewaltoApiService.matches(product(), json.readTree(listing)));
        for (String wrong : new String[]{
                listing.replace("250ml", "500ml"), listing.replace("x-9", "x-8"),
                listing.replace("pack of 2", "pack of 3"), listing.replace("ACME", "Other"),
                listing.replace("250 ml", "500 ml")}) {
            assertFalse(RewaltoApiService.matches(product(), json.readTree(wrong)));
        }
        var ambiguous = product();
        ambiguous.setName("Acme Wash");
        assertFalse(RewaltoApiService.matches(ambiguous,
                json.readTree(listing.replace("acme x-9 wash 250ml pack of 2", "Acme Wash"))));
    }

    @Test
    void convertsPaiseAndRequiresComparableVerifiedObservationsForSavings() {
        String payload = "{\"data\":[" + listing("nykaa", 9900) + "," + listing("amazon", 11000)
                + "],\"meta\":{\"credits\":{\"charged\":1}}}";
        var result = RewaltoApiService.parse(product(), json.readTree(payload), NOW);
        assertEquals(new BigDecimal("99.00"), result.offers().get(0).price());
        assertEquals(new BigDecimal("11.00"), result.savings());
        assertEquals(new BigDecimal("10.00"), result.percentage());
        assertEquals(1, result.creditsUsed());
        assertNull(RewaltoApiService.parse(product(),
                json.readTree(payload.replace("amazon", "nykaa")), NOW).savings());
        assertNull(RewaltoApiService.parse(product(),
                json.readTree(payload.replace("\"productId\":\"verified-id\"", "\"productId\":null")), NOW).savings());
        assertTrue(RewaltoApiService.parse(product(),
                json.readTree(payload.replace("2026-11-19", "2026-09-19")), NOW).offers().isEmpty());
        assertTrue(RewaltoApiService.parse(product(),
                json.readTree(payload.replace("INR", "USD")), NOW).offers().isEmpty());
        String differentLocation = payload.replaceFirst("110092", "560001");
        assertNull(RewaltoApiService.parse(product(), json.readTree(differentLocation), NOW).savings());
        String differentDay = payload.replaceFirst("2026-11-19T08:00:00Z", "2026-11-18T08:00:00Z");
        assertNull(RewaltoApiService.parse(product(), json.readTree(differentDay), NOW).savings());

        assertTrue(RewaltoApiService.parse(product(),
                json.readTree("{\"data\":[],\"meta\":{\"credits\":{\"charged\":0}}}"), NOW).offers().isEmpty());
    }
    @Test
    void expensiveDuplicateAtCheapestRetailerDoesNotInflateSavings() {
        String payload = "{\"data\":[" + listing("nykaa", 9900) + "," + listing("amazon", 11000)
                + "," + listing(" NYKAA ", 20000) + "]}";
        var result = RewaltoApiService.parse(product(), json.readTree(payload), NOW);
        assertEquals("nykaa", result.cheapestRetailer());
        assertEquals(new BigDecimal("11.00"), result.savings());
        assertEquals(new BigDecimal("10.00"), result.percentage());
    }
}

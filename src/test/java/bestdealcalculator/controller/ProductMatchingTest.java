package bestdealcalculator.controller;

import bestdealcalculator.model.Offer;
import bestdealcalculator.model.Product;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProductMatchingTest {
    @Test
    void matchingWithoutBarcodeRequiresBrandExactTitleAndExplicitVariant() {
        var identity = ProductMatching.identity(product("Dove", "Dove Daily Shine Shampoo 180 ml"));
        assertNotNull(identity);
        assertEquals(identity, ProductMatching.identity(product("dove", "dove daily shine shampoo 180ml")));
        assertNotEquals(identity, ProductMatching.identity(product("Dove", "Dove Daily Shine Shampoo 340 ml")));
        assertNotEquals(identity, ProductMatching.identity(product("Dove", "Dove Daily Shine Shampoo 180 ml 2 pack")));
        assertNotEquals(identity, ProductMatching.identity(product("Dove", "Dove Intense Repair Shampoo 180 ml")));
        assertNull(ProductMatching.identity(product("Dove", "Dove Daily Shine Shampoo")));
    }

    @Test
    void normalizesBrandBarcodeAndUnitSpacingWithoutDroppingVariantDetails() {
        var key = ProductMatching.identity(product("ACME", "Wash Model X-9 2 pack 250 mL GTIN: 4006381333931"));
        assertNotNull(key);
        assertEquals(key, ProductMatching.identity(product(" acme ", "wash model x-9 2 pack 250ml EAN: 04006381333931")));
        for (String variant : List.of("model x-8 2 pack 250ml", "model x-9 2 pack 500ml", "model x-9 3 pack 250ml")) {
            assertNotEquals(key, ProductMatching.identity(product("Acme", "Wash " + variant + " GTIN: 4006381333931")));
        }
        assertNotEquals(key, ProductMatching.identity(product("Another Brand", "Wash Model X-9 2 pack 250 mL GTIN: 4006381333931")));
        assertNull(ProductMatching.identity(product("Acme", "Wash GTIN: 4006381333932")));
        assertNull(ProductMatching.identity(product(null, "Wash GTIN: 4006381333931")));
        assertNull(ProductMatching.identity(product("Dove", "Hair Fall Rescue Shampoo")));
    }

    @Test
    void computesSavingsOnlyAcrossDistinctRetailersWithVerifiedCandidates() {
        Offer low = offer("Amazon", "75");
        Offer high = offer("Nykaa", "100");
        var verified = ProductMatching.compare(List.of(high), List.of(high, low, offer(" amazon ", "80")));
        assertTrue(verified.verified());
        assertEquals(List.of(low, high), verified.offers());
        assertEquals(new BigDecimal("25"), verified.difference());
        assertEquals(new BigDecimal("25.00"), verified.percentage());

        for (var candidates : List.of(List.<Offer>of(), List.of(low, offer("Amazon", "80")))) {
            var single = ProductMatching.compare(List.of(high), candidates);
            assertFalse(single.verified());
            assertEquals(List.of(high), single.offers());
            assertNull(single.percentage());
        }
    }

    private static Product product(String brand, String name) {
        var product = new Product();
        product.setBrand(brand);
        product.setName(name);
        return product;
    }

    private static Offer offer(String store, String price) {
        var offer = new Offer();
        offer.setStoreName(store);
        offer.setPrice(new BigDecimal(price));
        return offer;
    }
}

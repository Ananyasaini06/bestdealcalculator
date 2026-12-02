package bestdealcalculator.controller;

import bestdealcalculator.model.Offer;
import bestdealcalculator.model.Product;
import bestdealcalculator.repository.OfferRepository;
import bestdealcalculator.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SearchControllerTest {
    @Test
    void catalogueRequiresBothPhotoAndRetailerUrlAndRespectsRetailerFilter() {
        var products = mock(ProductRepository.class);
        var offers = mock(OfferRepository.class);
        var controller = new SearchController(products, offers);
        var eligible = product(1L, "https://images.example.test/photo.jpg");
        var noPhoto = product(2L, null);
        var noLink = product(3L, "https://images.example.test/photo.jpg");
        var unsafeLink = product(4L, "https://images.example.test/photo.jpg");
        when(products.findByNameContainingIgnoreCase("")).thenReturn(List.of(eligible, noPhoto, noLink, unsafeLink));
        when(offers.findByProduct_IdInOrderByPriceAsc(anyCollection())).thenReturn(List.of(
                offer(eligible, "Linked store", "https://shop.example.test/item"),
                offer(eligible, "Incomplete store", null),
                offer(noPhoto, "Linked store", "https://shop.example.test/item"),
                offer(noLink, "Incomplete store", null),
                offer(unsafeLink, "Incomplete store", "javascript:alert(1)")));

        var model = new ExtendedModelMap();
        controller.search("", "", "", "", null, null, "low", model);
        assertEquals(List.of(eligible), model.get("products"));
        assertEquals(java.util.Set.of("Linked store"), model.get("stores"));

        var filtered = new ExtendedModelMap();
        controller.search("", "", "", "Incomplete store", null, null, "low", filtered);
        assertEquals(List.of(), filtered.get("products"));
    }

    private static Product product(long id, String photo) {
        var product = new Product();
        product.setId(id);
        product.setName("Product " + id);
        product.setImageUrl(photo);
        return product;
    }

    private static Offer offer(Product product, String store, String link) {
        var offer = new Offer();
        offer.setProduct(product);
        offer.setStoreName(store);
        offer.setPrice(BigDecimal.TEN);
        offer.setProductUrl(link);
        return offer;
    }
}

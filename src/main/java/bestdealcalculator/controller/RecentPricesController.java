package bestdealcalculator.controller;

import bestdealcalculator.repository.ProductRepository;
import bestdealcalculator.service.RewaltoApiService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;

@RestController
public class RecentPricesController {
    private final ProductRepository products;
    private final RewaltoApiService rewalto;

    public RecentPricesController(ProductRepository products, RewaltoApiService rewalto) {
        this.products = products;
        this.rewalto = rewalto;
    }

    @PostMapping("/product/{id}/recent-prices")
    public ResponseEntity<?> recentPrices(@PathVariable Long id,
            @RequestHeader(value = "X-Requested-With", defaultValue = "") String requestedWith) {
        if (!"BestDealCalculator".equals(requestedWith)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Use the Check Recent Prices button."));
        }
        var product = products.findById(id);
        if (product.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            return ResponseEntity.ok().header("Cache-Control", "no-store")
                    .body(rewalto.recentPrices(product.get()));
        } catch (IllegalStateException unavailable) {
            return ResponseEntity.status(503).body(Map.of("message", unavailable.getMessage()));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return ResponseEntity.status(503).body(Map.of("message", "Recent-price lookup was interrupted."));
        } catch (IOException failed) {
            return ResponseEntity.status(502).body(Map.of("message",
                    "Rewalto could not provide recent prices. Please try again later."));
        }
    }
}

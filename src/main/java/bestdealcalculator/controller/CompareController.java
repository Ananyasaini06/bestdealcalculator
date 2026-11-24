package bestdealcalculator.controller;

import bestdealcalculator.service.RewaltoComparisonService;
import bestdealcalculator.service.RewaltoApiService.PublicPriceLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

@Controller
public class CompareController {
    private final RewaltoComparisonService comparisons;

    public CompareController(RewaltoComparisonService comparisons) {
        this.comparisons = comparisons;
    }

    @GetMapping("/compare")
    public String compare(@RequestParam(defaultValue = "") String query,
                          @RequestParam(defaultValue = "") String pincode,
                          @RequestParam(defaultValue = "") String product,
                          Model model, HttpServletResponse response) {
        query = query.strip();
        pincode = pincode.strip();
        model.addAttribute("query", query);
        model.addAttribute("pincode", pincode);
        if (query.length() > 200 || (!pincode.isEmpty() && !RewaltoComparisonService.validPin(pincode))
                || (!product.isEmpty() && !RewaltoComparisonService.validSlug(product))) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            model.addAttribute("error", "Enter a product name of up to 200 characters and a valid six-digit PIN code.");
            return "compare";
        }
        try {
            if (!product.isEmpty()) {
                model.addAttribute("comparison", comparisons.compare(product, pincode));
            } else if (!query.isEmpty()) {
                model.addAttribute("products", comparisons.search(query, pincode));
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            model.addAttribute("error", "The price request was interrupted. Please try again.");
        } catch (PublicPriceLimitException limited) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("error", "Rewalto’s free lookup limit was reached. Please try again later.");
        } catch (IOException failed) {
            response.setStatus(HttpStatus.BAD_GATEWAY.value());
            model.addAttribute("error", "Rewalto could not return price data. Please try again later.");
        }
        return "compare";
    }
}

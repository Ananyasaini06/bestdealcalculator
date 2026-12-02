
package bestdealcalculator.controller;

import bestdealcalculator.model.Offer;
import bestdealcalculator.model.Product;
import bestdealcalculator.repository.OfferRepository;
import bestdealcalculator.repository.ProductRepository;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Controller
public class SearchController {

    private static final Pattern CONDOM_LISTING = Pattern.compile("\\bcondoms?\\b", Pattern.CASE_INSENSITIVE);

    private final ProductRepository productRepository;
    private final OfferRepository offerRepository;

    public SearchController(ProductRepository productRepository,
                            OfferRepository offerRepository) {
        this.productRepository = productRepository;
        this.offerRepository = offerRepository;
    }

    @GetMapping("/search")
    public String search(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "") String brand,
            @RequestParam(defaultValue = "") String category,
            @RequestParam(defaultValue = "") String store,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(defaultValue = "low") String sort,
            Model model) {

        if ((minPrice != null && minPrice.signum() < 0)
                || (maxPrice != null && maxPrice.signum() < 0)
                || (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Invalid price range");
        }

        List<Product> allProducts =
                productRepository.findByNameContainingIgnoreCase(query.trim()).stream()
                        .filter(product -> !isCondomListing(product))
                        .filter(product -> !product.getDisplayImageUrls().isEmpty()).toList();
        var candidates = ProductMatching.candidates(allProducts, productRepository);
        Set<Long> offerIds = allProducts.stream().map(Product::getId).collect(Collectors.toSet());
        candidates.values().forEach(offerIds::addAll);
        Map<Long, List<Offer>> offersByProduct = loadOffers(offerIds);

        Set<String> brands = new TreeSet<>();
        Set<String> categories = new TreeSet<>();
        Set<String> stores = new TreeSet<>();

        Map<Long, List<Offer>> productOffers = new HashMap<>();
        Map<Long, ProductMatching.Comparison> comparisons = new HashMap<>();
        Set<ProductMatching.Identity> displayedMatches = new HashSet<>();
        List<Product> filteredProducts = new ArrayList<>();

        for (Product product : allProducts) {
            List<Offer> allOffers = offersByProduct.getOrDefault(product.getId(), List.of()).stream()
                    .filter(SearchController::hasRetailerLink).toList();
            if (allOffers.isEmpty()) {
                continue;
            }


            if (product.getBrand() != null &&
                    !product.getBrand().isBlank()) {
                brands.add(product.getBrand());
            }

            if (product.getCategory() != null &&
                    !product.getCategory().isBlank()) {
                categories.add(product.getCategory());
            }

            for (Offer offer : allOffers) {
                stores.add(offer.getStoreName());
            }

            if (!brand.isBlank() &&
                    !brand.equalsIgnoreCase(product.getBrand())) {
                continue;
            }

            if (!category.isBlank() &&
                    !category.equalsIgnoreCase(product.getCategory())) {
                continue;
            }

            var identity = ProductMatching.identity(product);
            List<Long> matchedIds = identity == null ? List.of() : candidates.getOrDefault(identity, List.of());
            List<Offer> ownOffers = filterOffers(allOffers, store, minPrice, maxPrice);
            if (ownOffers.isEmpty()) {
                continue;
            }
            List<Offer> matchedOffers = filterOffers(matchedIds.stream()
                    .flatMap(id -> offersByProduct.getOrDefault(id, List.of()).stream())
                    .filter(SearchController::hasRetailerLink).toList(),
                    store, minPrice, maxPrice);
            var comparison = ProductMatching.compare(ownOffers, matchedOffers);
            if (comparison.offers().isEmpty() || (comparison.verified() && !displayedMatches.add(identity))) {
                continue;
            }

            productOffers.put(product.getId(), comparison.offers());
            comparisons.put(product.getId(), comparison);
            filteredProducts.add(product);
        }

        Comparator<Product> comparator =
                Comparator.comparing(p ->
                        productOffers.get(p.getId()).get(0).getPrice());

        if ("high".equalsIgnoreCase(sort)) {
            comparator = comparator.reversed();
        }

        filteredProducts.sort(comparator);
        includeSelectedFilter(brands, brand);
        includeSelectedFilter(categories, category);
        includeSelectedFilter(stores, store);

        model.addAttribute("products", filteredProducts);
        model.addAttribute("productOffers", productOffers);
        model.addAttribute("comparisons", comparisons);

        model.addAttribute("brands", brands);
        model.addAttribute("categories", categories);
        model.addAttribute("stores", stores);

        model.addAttribute("query", query);
        model.addAttribute("brand", brand);
        model.addAttribute("category", category);
        model.addAttribute("store", store);
        model.addAttribute("minPrice", minPrice);
        model.addAttribute("maxPrice", maxPrice);
        model.addAttribute("sort", sort);

        Map<String, String> appliedFilters = new LinkedHashMap<>();
        appliedFilters.put("brand", brand);
        appliedFilters.put("category", category);
        appliedFilters.put("store", store);
        appliedFilters.put("minPrice", minPrice == null ? "" : minPrice.toPlainString());
        appliedFilters.put("maxPrice", maxPrice == null ? "" : maxPrice.toPlainString());
        appliedFilters.put("sort", sort);
        appliedFilters.values().removeIf(String::isBlank);
        model.addAttribute("appliedFilters", appliedFilters);

        return "search";
    }

    private static void includeSelectedFilter(Set<String> options, String selected) {
        if (!selected.isBlank() && options.stream().noneMatch(selected::equalsIgnoreCase)) {
            options.add(selected);
        }
    }

    private static boolean isCondomListing(Product product) {
        return CONDOM_LISTING.matcher(Objects.toString(product.getName(), "")).find()
                || CONDOM_LISTING.matcher(Objects.toString(product.getCategory(), "")).find();
    }

    @GetMapping("/product/{id}")
    public String productDetails(@PathVariable Long id, Model model) {

        Optional<Product> result = productRepository.findById(id).filter(product -> !isCondomListing(product));

        if (result.isEmpty()) {
            return "redirect:/";
        }

        Product product = result.get();

        var identity = ProductMatching.identity(product);
        List<Long> matchedIds = identity == null ? List.of() :
                ProductMatching.candidates(List.of(product), productRepository).getOrDefault(identity, List.of());
        Map<Long, List<Offer>> matchedOffers = loadOffers(matchedIds);
        List<Offer> ownOffers = matchedOffers.get(product.getId());
        if (ownOffers == null) {
            ownOffers = offerRepository.findByProduct_IdOrderByPriceAsc(id);
        }
        var comparison = ProductMatching.compare(ownOffers,
                matchedOffers.values().stream().flatMap(List::stream).toList());
        model.addAttribute("product", product);
        model.addAttribute("offers", comparison.offers());
        model.addAttribute("comparison", comparison);

        return "product";
    }
    private Map<Long, List<Offer>> loadOffers(Collection<Long> ids) {
        return ids.isEmpty() ? Map.of() : offerRepository.findByProduct_IdInOrderByPriceAsc(ids).stream()
                .collect(Collectors.groupingBy(offer -> offer.getProduct().getId()));
    }

    private static boolean hasRetailerLink(Offer offer) {
        String value = offer.getProductUrl();
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            URI url = URI.create(value.strip());
            return url.getHost() != null && url.getRawUserInfo() == null
                    && ("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static List<Offer> filterOffers(List<Offer> offers, String store, BigDecimal min, BigDecimal max) {
        return offers.stream()
                .filter(offer -> store.isBlank() || store.equalsIgnoreCase(offer.getStoreName()))
                .filter(offer -> min == null || offer.getPrice().compareTo(min) >= 0)
                .filter(offer -> max == null || offer.getPrice().compareTo(max) <= 0)
                .toList();
    }
}

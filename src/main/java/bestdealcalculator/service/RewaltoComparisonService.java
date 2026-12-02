package bestdealcalculator.service;

import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class RewaltoComparisonService {
    // Exact 180 ml variant from the Dove India product page:
    // https://www.dove-india.com/collections/hair-campaign/products/dove-glycolic-hydration-shampoo-180ml
    private static final String DOVE_GLYCOLIC_PHOTO =
            "https://www.dove-india.com/cdn/shop/files/26591_H-8901030670428.jpg?v=1714979803";
    private static final BigDecimal VERIFIED_CONFIDENCE = new BigDecimal("0.92");
    private static final Pattern SINGLE_PACK = Pattern.compile(
            "(?:1\\s*(?:pc|piece)\\s*\\(\\s*)?([0-9]+(?:\\.[0-9]+)?)\\s*(kg|g|ml|l)(?:\\s*\\))?");
    private static final Duration MAX_AGE = Duration.ofDays(30);
    private static final Duration COMPARISON_WINDOW = Duration.ofHours(24);
    // Storefronts for retailers whose evidence URL may point at a data endpoint.
    private static final Map<String, String> RETAILER_STOREFRONTS = Map.ofEntries(
            Map.entry("ajio", "https://www.ajio.com/"),
            Map.entry("amazon_in", "https://www.amazon.in/"),
            Map.entry("apollo_247", "https://www.apollo247.com/"),
            Map.entry("apollo_pharmacy", "https://www.apollopharmacy.in/"),
            Map.entry("bigbasket", "https://www.bigbasket.com/"),
            Map.entry("blinkit", "https://blinkit.com/"),
            Map.entry("dmart", "https://www.dmart.in/"),
            Map.entry("flipkart", "https://www.flipkart.com/"),
            Map.entry("flipkart_minutes", "https://www.flipkart.com/"),
            Map.entry("instamart", "https://www.swiggy.com/instamart"),
            Map.entry("jiomart", "https://www.jiomart.com/"),
            Map.entry("meesho", "https://www.meesho.com/"),
            Map.entry("myntra", "https://www.myntra.com/"),
            Map.entry("nykaa", "https://www.nykaa.com/"),
            Map.entry("pharmeasy", "https://pharmeasy.in/"),
            Map.entry("purplle", "https://www.purplle.com/"),
            Map.entry("tata_1mg", "https://www.1mg.com/"),
            Map.entry("tata_cliq", "https://www.tatacliq.com/"),
            Map.entry("zepto", "https://www.zepto.com/"));
    private final RewaltoApiService api;
    private final Map<String, CacheEntry> cache = new LinkedHashMap<>();

    public RewaltoComparisonService(RewaltoApiService api) {
        this.api = api;
    }

    public record Product(String slug, String name, String brand, String packSize,
                          String imageUrl, List<String> retailers, BigDecimal fromPrice) {}
    public record Offer(String retailer, String retailerName, BigDecimal price, Instant observedAt,
                        String pincode, String availability, String productUrl, String sourceUrl,
                        boolean verified) {
        public String retailerUrl() {
            return productUrl != null ? productUrl : RETAILER_STOREFRONTS.get(retailer);
        }
    }
    public record Savings(String retailerName, BigDecimal amount, BigDecimal percent,
                          String pincode, int retailers, List<String> cheapestRetailers) {}
    public record Comparison(Product product, List<Offer> offers, Savings savings,
                             int verifiedRetailers, boolean pinCovered, List<String> nearbyPins) {}
    private record CacheEntry(JsonNode response, Instant expires) {}

    public List<Product> search(String query, String pincode) throws IOException, InterruptedException {
        JsonNode products = cached("/v1/prices/search?q=" + encode(query) + pinParameter(pincode, "&"))
                .path("products");
        if (!products.isArray()) {
            throw new IOException("Unexpected Rewalto search response");
        }
        Map<String, Product> matches = new LinkedHashMap<>();
        for (JsonNode row : products) {
            Product product = product(row);
            if (product != null) {
                matches.putIfAbsent(product.slug(), product);
            }
        }
        return matches.values().stream()
                .sorted(Comparator.comparing((Product item) ->
                        item.imageUrl() != null && item.retailers().size() >= 2).reversed())
                .toList();
    }

    public Comparison compare(String slug, String pincode) throws IOException, InterruptedException {
        if (!validSlug(slug)) {
            throw new IllegalArgumentException("Invalid Rewalto product slug");
        }
        JsonNode data = cached("/v1/prices/products/" + slug + pinParameter(pincode, "?"));
        String redirect = text(data, "redirectTo");
        if (validSlug(redirect) && !redirect.equals(slug)) {
            data = cached("/v1/prices/products/" + redirect + pinParameter(pincode, "?"));
        }
        return comparison(data, pincode, Instant.now());
    }

    static Comparison comparison(JsonNode data, String requestedPin, Instant now) throws IOException {
        Product product = product(data.path("product"));
        if (product == null || !data.path("offers").isArray()) {
            throw new IOException("Unexpected Rewalto product response");
        }
        List<Offer> offers = new ArrayList<>();
        for (JsonNode row : data.path("offers")) {
            Offer offer = offer(row, requestedPin, product.packSize(), now);
            if (offer != null) {
                offers.add(offer);
            }
        }
        offers.sort(Comparator.comparing(Offer::observedAt).reversed()
                .thenComparing(Offer::price, Comparator.nullsLast(Comparator.naturalOrder())));
        var newest = new LinkedHashMap<List<String>, Offer>();
        for (Offer offer : offers) {
            newest.merge(List.of(offer.retailer(), offer.pincode()), offer,
                    (previous, current) -> current.verified() && !previous.verified() ? current : previous);
        }
        List<Offer> displayed = newest.values().stream()
                .sorted(Comparator.comparing(Offer::observedAt).reversed()).toList();
        int verified = (int) displayed.stream().filter(Offer::verified).filter(o -> o.price() != null)
                .map(Offer::retailer).distinct().count();
        List<String> nearby = new ArrayList<>();
        for (JsonNode pin : data.path("nearestCoveredPins")) {
            if (validPin(pin.asText(""))) {
                nearby.add(pin.asText());
            }
        }
        return new Comparison(product, displayed, requestedPin.isEmpty() ? null : savings(displayed), verified,
                !data.path("pinCovered").isBoolean() || data.path("pinCovered").asBoolean(),
                List.copyOf(nearby));
    }

    private static Offer offer(JsonNode row, String requestedPin, String pack, Instant now) {
        String retailer = text(row, "retailer").toLowerCase(Locale.ROOT);
        String pincode = text(row, "pincode");
        if (retailer.isBlank() || (!requestedPin.isEmpty() && !requestedPin.equals(pincode))) {
            return null;
        }
        Instant observed;
        try {
            observed = Instant.parse(text(row, "observedAt"));
        } catch (DateTimeParseException invalid) {
            return null;
        }
        if (observed.isBefore(now.minus(MAX_AGE)) || observed.isAfter(now.plusSeconds(300))) {
            return null;
        }
        JsonNode priceNode = row.path("pricePaise");
        BigDecimal price = priceNode.isIntegralNumber() && priceNode.canConvertToLong()
                && priceNode.asLong() > 0 ? BigDecimal.valueOf(priceNode.asLong(), 2) : null;
        String availability = switch (text(row, "stock")) {
            case "in_stock" -> "In stock";
            case "out_of_stock" -> "Out of stock";
            default -> "Not reported";
        };
        String name = text(row, "retailerName");
        JsonNode confidence = row.path("matchConfidence");
        Boolean matchingPack = matchesPack(pack, priceNode, row.path("unitPrice"));
        if (Boolean.FALSE.equals(matchingPack)) {
            return null;
        }
        boolean verified = confidence.isNumber() && confidence.decimalValue().compareTo(VERIFIED_CONFIDENCE) >= 0
                && confidence.decimalValue().compareTo(BigDecimal.ONE) <= 0
                && Boolean.TRUE.equals(matchingPack);
        return new Offer(retailer, name.isBlank() ? retailer : name, price, observed, pincode, availability,
                link(row, "productUrl"), link(row, "sourceUrl"), verified);
    }

    private static Boolean matchesPack(String pack, JsonNode price, JsonNode unitPrice) {
        // Rewalto can attach several pack sizes to one canonical slug. Check the
        // listing's own reported unit price against the selected single pack.
        var quantity = SINGLE_PACK.matcher(pack.toLowerCase(Locale.ROOT));
        JsonNode unitPaise = unitPrice.path("paise");
        if (!quantity.matches() || !price.isIntegralNumber() || !price.canConvertToLong()
                || price.asLong() <= 0 || !unitPaise.isIntegralNumber() || !unitPaise.canConvertToLong()
                || unitPaise.asLong() <= 0) {
            return null;
        }
        String unit = quantity.group(2);
        boolean volume = "ml".equals(unit) || "l".equals(unit);
        if (!(volume ? "l" : "kg").equals(text(unitPrice, "per"))) {
            return false;
        }
        BigDecimal amount = new BigDecimal(quantity.group(1));
        if (amount.signum() <= 0) {
            return false;
        }
        if ("g".equals(unit) || "ml".equals(unit)) {
            amount = amount.movePointLeft(3);
        }
        BigDecimal expected = BigDecimal.valueOf(price.asLong()).divide(amount, 0, RoundingMode.HALF_UP);
        return expected.subtract(BigDecimal.valueOf(unitPaise.asLong())).abs().compareTo(BigDecimal.ONE) <= 0;
    }

    private static Savings savings(List<Offer> offers) {
        // Anchor the comparison to the newest eligible observation at each location.
        Map<String, List<Offer>> locations = new LinkedHashMap<>();
        for (Offer offer : offers) {
            if (offer.verified() && offer.price() != null && "In stock".equals(offer.availability())
                    && validPin(offer.pincode())) {
                locations.computeIfAbsent(offer.pincode(), ignored -> new ArrayList<>()).add(offer);
            }
        }
        for (var location : locations.entrySet()) {
            List<Offer> readings = location.getValue();
            Instant earliest = readings.get(0).observedAt().minus(COMPARISON_WINDOW);
            List<Offer> comparable = readings.stream().filter(o -> !o.observedAt().isBefore(earliest))
                    .sorted(Comparator.comparing(Offer::price)).toList();
            if (comparable.size() >= 2) {
                Offer lowest = comparable.get(0);
                BigDecimal highest = comparable.get(comparable.size() - 1).price();
                BigDecimal difference = highest.subtract(lowest.price());
                String winner = comparable.get(1).price().compareTo(lowest.price()) == 0
                        ? "Tie at the lowest price" : lowest.retailerName();
                return new Savings(winner, difference,
                        difference.movePointRight(2).divide(highest, 2, RoundingMode.HALF_UP),
                        location.getKey(), comparable.size(), comparable.stream()
                                .filter(offer -> offer.price().compareTo(lowest.price()) == 0)
                                .map(Offer::retailer).toList());
            }
        }
        return null;
    }

    private JsonNode cached(String path) throws IOException, InterruptedException {
        synchronized (cache) {
            CacheEntry hit = cache.get(path);
            if (hit != null && Instant.now().isBefore(hit.expires())) {
                return hit.response();
            }
        }
        JsonNode response = api.publicPrices(path);
        synchronized (cache) {
            if (cache.size() >= 256) {
                cache.remove(cache.keySet().iterator().next());
            }
            cache.put(path, new CacheEntry(response, Instant.now().plus(Duration.ofMinutes(15))));
        }
        return response;
    }

    private static Product product(JsonNode row) {
        String slug = text(row, "slug");
        String name = text(row, "name");
        if (!validSlug(slug) || name.isBlank()) {
            return null;
        }
        List<String> retailers = new ArrayList<>();
        for (JsonNode retailer : row.path("retailers")) {
            String key = retailer.asText("").strip().toLowerCase(Locale.ROOT);
            if (key.matches("[a-z0-9_]{2,40}") && !retailers.contains(key)) {
                retailers.add(key);
            }
        }
        JsonNode amount = row.path("fromPricePaise");
        BigDecimal fromPrice = amount.isIntegralNumber() && amount.canConvertToLong() && amount.asLong() > 0
                ? BigDecimal.valueOf(amount.asLong(), 2) : null;
        String imageUrl = link(row, "imageUrl");
        if (imageUrl != null && !"https".equalsIgnoreCase(URI.create(imageUrl).getScheme())) {
            imageUrl = null;
        }
        String brand = text(row, "brand");
        if (brand.matches("\\[\"[^\"]+\"\\]")) {
            brand = brand.substring(2, brand.length() - 2);
        }
        String packSize = text(row, "packSize");
        if (imageUrl == null && "dove-glycolic-hydration-shampoo-180ml-88f5b15c".equals(slug)
                && "Dove".equalsIgnoreCase(brand)
                && "180ml".equalsIgnoreCase(packSize.replace(" ", ""))) {
            imageUrl = DOVE_GLYCOLIC_PHOTO;
        }
        return new Product(slug, name, brand, packSize,
                imageUrl, List.copyOf(retailers), fromPrice);
    }

    public static boolean validSlug(String slug) {
        return slug.matches("[a-z0-9-]{1,250}");
    }

    public static boolean validPin(String pin) {
        return pin.matches("[1-9][0-9]{5}");
    }

    private static String pinParameter(String pincode, String separator) {
        return pincode.isEmpty() ? "" : separator + "pincode=" + encode(pincode);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String text(JsonNode node, String key) {
        return node.path(key).asText("").strip();
    }

    private static String link(JsonNode node, String key) {
        String value = text(node, key);
        try {
            URI uri = URI.create(value);
            return uri.getHost() != null && uri.getRawUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    ? value : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}

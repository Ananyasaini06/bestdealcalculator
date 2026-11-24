package bestdealcalculator.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import bestdealcalculator.model.Product;

@Service
public class RewaltoApiService {
    private static final URI BASE = URI.create("https://api.rewalto.com");
    private final String apiKey;
    private final HttpClient client;
    private final ObjectMapper json = new ObjectMapper();

    public RewaltoApiService(@Value("${REWALTO_API_KEY:}") String apiKey) {
        this.apiKey = apiKey.strip();
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public JsonNode verifyAuthentication() throws IOException, InterruptedException {
        return read("/v1/whoami");
    }

    public JsonNode creditBalance() throws IOException, InterruptedException {
        return read("/v1/credits/balance");
    }

    public JsonNode supportedRetailers() throws IOException, InterruptedException {
        return read("/v1/data/retailers");
    }

    public record RecentOffer(String retailer, BigDecimal price, String observedAt,
                              String pincode, String url, String productId) {}
    public record RecentResult(List<RecentOffer> offers, String retrievedAt, Integer creditsUsed,
                               BigDecimal savings, BigDecimal percentage, String cheapestRetailer) {}
    private record Cached(RecentResult result, Instant expires) {}
    private final Map<Long, Cached> cache = new LinkedHashMap<>();
    private Instant nextAttempt = Instant.EPOCH;
    private LocalDate budgetDay = LocalDate.now(ZoneOffset.UTC);
    private int attempts;

    public synchronized RecentResult recentPrices(Product product) throws IOException, InterruptedException {
        Instant now = Instant.now();
        cache.entrySet().removeIf(entry -> entry.getValue().expires().isBefore(now));
        Cached cached = cache.get(product.getId());
        if (cached != null) {
            return cached.result();
        }
        if (product.getName() == null || product.getName().isBlank() || product.getName().length() > 200) {
            throw new IllegalStateException("This product title cannot be searched by Rewalto.");
        }
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!today.equals(budgetDay)) {
            budgetDay = today;
            attempts = 0;
        }
        if (attempts >= 20 || now.isBefore(nextAttempt)) {
            throw new IllegalStateException("Recent-price request limit reached. Please try again later.");
        }
        nextAttempt = now.plusSeconds(30);
        JsonNode balance = creditBalance();
        if (balance.path("free").path("remaining").asInt(0)
                - balance.path("free").path("held").asInt(0) < 1) {
            throw new IllegalStateException("Free Rewalto credits are unavailable.");
        }
        attempts++;
        JsonNode response = read("/v1/data/listings/search?include=latest&limit=10&q="
                + URLEncoder.encode(product.getName(), StandardCharsets.UTF_8));
        if (!response.path("data").isArray()) {
            throw new IOException("Rewalto returned an unexpected response.");
        }
        RecentResult result = parse(product, response, Instant.now());
        if (cache.size() >= 256) {
            cache.remove(cache.keySet().iterator().next());
        }
        cache.put(product.getId(), new Cached(result, now.plus(Duration.ofHours(24))));
        return result;
    }

    static RecentResult parse(Product product, JsonNode response, Instant retrievedAt) {
        List<RecentOffer> offers = new ArrayList<>();
        for (JsonNode listing : response.path("data")) {
            JsonNode latest = listing.path("latest");
            if (!matches(product, listing) || !"priced".equals(latest.path("state").asText())
                    || !"INR".equals(latest.path("currency").asText())
                    || !latest.path("priceMinor").isIntegralNumber()
                    || latest.path("priceMinor").asLong() <= 0) {
                continue;
            }
            String observed = latest.path("observedAt").asText("");
            try {
                Instant time = Instant.parse(observed);
                if (time.isAfter(retrievedAt.plusSeconds(300)) || time.isBefore(retrievedAt.minus(Duration.ofDays(30)))) {
                    continue;
                }
            } catch (java.time.format.DateTimeParseException invalid) {
                continue;
            }
            String retailer = normalize(listing.path("retailer").asText(""));
            if (retailer.isBlank()) {
                continue;
            }
            offers.add(new RecentOffer(retailer,
                    BigDecimal.valueOf(latest.path("priceMinor").asLong(), 2), observed,
                    latest.path("pincode").asText(""), safeUrl(listing.path("url").asText("")),
                    listing.path("productId").asText("")));
        }
        offers.sort(Comparator.comparing(RecentOffer::price));
        BigDecimal savings = null;
        BigDecimal percentage = null;
        String cheapest = null;
        // Compare only one canonical identity in the same explicit location and observation day.
        if (offers.size() >= 2 && offers.stream().map(RecentOffer::retailer).distinct().count() >= 2) {
            RecentOffer first = offers.get(0);
            boolean comparable = !first.productId().isBlank() && !first.pincode().isBlank()
                    && offers.stream().allMatch(offer -> first.productId().equals(offer.productId())
                    && first.pincode().equals(offer.pincode())
                    && Instant.parse(first.observedAt()).atOffset(ZoneOffset.UTC).toLocalDate()
                        .equals(Instant.parse(offer.observedAt()).atOffset(ZoneOffset.UTC).toLocalDate()));
            if (comparable) {
                Map<String, BigDecimal> lowestByRetailer = new HashMap<>();
                for (RecentOffer offer : offers) {
                    lowestByRetailer.merge(offer.retailer(), offer.price(), BigDecimal::min);
                }
                BigDecimal highest = Collections.max(lowestByRetailer.values());
                savings = highest.subtract(first.price());
                percentage = savings.movePointRight(2).divide(highest, 2, RoundingMode.HALF_UP);
                cheapest = first.retailer();
            }
        }
        return new RecentResult(List.copyOf(offers), retrievedAt.toString(),
                response.path("meta").path("credits").path("charged").isIntegralNumber()
                        ? response.path("meta").path("credits").path("charged").asInt() : null,
                savings, percentage, cheapest);
    }

    static boolean matches(Product product, JsonNode listing) {
        String brand = normalize(product.getBrand());
        String title = normalize(product.getName());
        String other = normalize(listing.path("title").asText(""));
        String pack = normalize(listing.path("packSizeRaw").asText(""));
        // Exact normalized titles preserve model, shade, size and pack count.
        // Explicit variant information is required; an unspecified size is ambiguous.
        boolean variant = title.matches(".*\\b[0-9]+(?:[.,][0-9]+)?(?:ml|l|mg|g|kg|gb|tb|cm|mm|oz|inch|pcs|pack)\\b.*")
                || title.matches(".*\\b[a-z]+[-]?[0-9]+[a-z0-9-]*\\b.*");
        return !brand.isBlank() && brand.equals(normalize(listing.path("brand").asText("")))
                && variant && title.equals(other) && (pack.isBlank() || java.util.regex.Pattern.compile("(?<![a-z0-9])"
                        + java.util.regex.Pattern.quote(pack) + "(?![a-z0-9])").matcher(title).find());
    }

    private static String normalize(String value) {
        return value == null ? "" : java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT).replaceAll("(?U)\\s+", " ").strip()
                .replaceAll("(?<=\\d) (?=(?:ml|l|mg|g|kg|gb|tb|cm|mm|oz|inch|pcs|pack)\\b)", "");
    }

    private static String safeUrl(String value) {
        try {
            URI uri = URI.create(value);
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    ? value : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static class PublicPriceLimitException extends IOException {
        public PublicPriceLimitException() {
            super("Rewalto public price limit reached");
        }
    }

    JsonNode publicPrices(String path) throws IOException, InterruptedException {
        var response = request(path, false);
        if (response.statusCode() == 429) {
            throw new PublicPriceLimitException();
        }
        if (response.statusCode() != 200 && response.statusCode() != 301) {
            throw upstreamError(response);
        }
        JsonNode data = json.readTree(response.body()).path("data");
        if (!data.isObject()) {
            throw new IOException("Unexpected Rewalto price response");
        }
        return data;
    }

    private JsonNode read(String path) throws IOException, InterruptedException {
        if (apiKey.isEmpty()) {
            throw new IllegalStateException("REWALTO_API_KEY is not configured.");
        }
        var response = request(path, true);
        if (response.statusCode() != 200) {
            throw upstreamError(response);
        }
        return json.readTree(response.body());
    }

    private HttpResponse<String> request(String path, boolean authenticated)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(BASE.resolve(path))
                .timeout(Duration.ofSeconds(20)).header("Accept", "application/json");
        if (authenticated) {
            request.header("Authorization", "Bearer " + apiKey);
        }
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private IOException upstreamError(HttpResponse<String> response) {
        return new IOException("Rewalto HTTP " + response.statusCode()
                + "; request ID " + response.headers().firstValue("x-request-id").orElse("unavailable"));
    }
}

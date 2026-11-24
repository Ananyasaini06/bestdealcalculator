package bestdealcalculator.controller;

import bestdealcalculator.model.Offer;
import bestdealcalculator.model.Product;
import bestdealcalculator.repository.ProductRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class ProductMatching {
    private static final Pattern GTIN = Pattern.compile(
            "\\b(?:gtin|upc|ean)(?:-(?:8|12|13|14))?(?:\\s*[:#]\\s*|\\s+)(\\d{14}|\\d{13}|\\d{12}|\\d{8})\\b");
    private static final Pattern UNITS = Pattern.compile(
            "(?<=\\d)\\s+(?=(?:ml|l|mg|g|kg|mm|cm|gb|tb|oz|lb|inch|inches|count|pcs|pack)\\b)");

    private static final Pattern EXPLICIT_VARIANT = Pattern.compile(
            "\\b(?:[0-9]+(?:[.,][0-9]+)?\\s*(?:ml|l|mg|g|kg|mm|cm|gb|tb|oz|lb|inch|inches|count|pcs|pack)|model\\s+[a-z0-9-]*[0-9][a-z0-9-]*)\\b");

    record Identity(String gtin, String brand, String title) {}
    public record Comparison(List<Offer> offers, boolean verified, BigDecimal difference, BigDecimal percentage) {}

    static Identity identity(Product product) {
        String brand = normalize(product.getBrand());
        String name = normalize(product.getName());
        var matcher = GTIN.matcher(name);
        if (brand.isEmpty()) {
            return null;
        }
        if (!matcher.find()) {
            return EXPLICIT_VARIANT.matcher(name).find()
                    ? new Identity(null, brand, UNITS.matcher(name).replaceAll("")) : null;
        }
        String barcode = matcher.group(1);
        String title = normalize(matcher.replaceFirst(" "));
        if (title.isEmpty() || GTIN.matcher(title).find() || !validChecksum(barcode)) {
            return null;
        }
        return new Identity("0".repeat(14 - barcode.length()) + barcode, brand,
                UNITS.matcher(title).replaceAll(""));
    }

    static Map<Identity, List<Long>> candidates(List<Product> products, ProductRepository repository) {
        Set<Identity> wanted = products.stream().map(ProductMatching::identity)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (wanted.isEmpty()) {
            return Map.of();
        }
        Map<Identity, List<Long>> candidates = new HashMap<>();
        for (Product product : repository.findAll()) {
            Identity key = identity(product);
            if (wanted.contains(key)) {
                candidates.computeIfAbsent(key, ignored -> new ArrayList<>()).add(product.getId());
            }
        }
        return candidates;
    }

    static Comparison compare(List<Offer> own, List<Offer> candidates) {
        Map<String, Offer> cheapestByStore = new LinkedHashMap<>();
        List<Offer> sorted = candidates.stream()
                .sorted(Comparator.comparing(Offer::getPrice)).toList();
        for (Offer offer : sorted) {
            String store = normalize(offer.getStoreName());
            if (!store.isEmpty() && offer.getPrice().signum() > 0) {
                cheapestByStore.putIfAbsent(store, offer);
            }
        }
        if (cheapestByStore.size() < 2) {
            // Keep a single listing when the displayed offers cannot support a comparison.
            Offer listing = own.isEmpty() ? null : own.get(0);
            return new Comparison(listing == null ? List.of() : List.of(listing), false, null, null);
        }
        List<Offer> offers = List.copyOf(cheapestByStore.values());
        BigDecimal highest = offers.get(offers.size() - 1).getPrice();
        BigDecimal difference = highest.subtract(offers.get(0).getPrice());
        BigDecimal percentage = difference.movePointRight(2).divide(highest, 2, RoundingMode.HALF_UP);
        return new Comparison(offers, true, difference, percentage);
    }

    private static boolean validChecksum(String barcode) {
        if (barcode.chars().allMatch(c -> c == '0')) {
            return false;
        }
        int sum = 0;
        for (int i = barcode.length() - 1; i >= 0; i--) {
            sum += (barcode.charAt(i) - '0') * ((barcode.length() - i) % 2 == 0 ? 3 : 1);
        }
        return sum % 10 == 0;
    }

    private static String normalize(String value) {
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT).replaceAll("(?U)\\s+", " ").strip();
    }
}

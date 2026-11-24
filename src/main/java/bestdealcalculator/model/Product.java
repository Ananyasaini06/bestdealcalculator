
package bestdealcalculator.model;

import jakarta.persistence.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;

@Entity
@Table(name = "products")
public class Product {

    private static final ObjectMapper IMAGE_JSON = new ObjectMapper();

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    private String brand;

    private String category;

    @Column(name = "image_url")
    private String imageUrl;

    public Product() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public List<String> getDisplayImageUrls() {
        if (imageUrl == null || imageUrl.isBlank()) {
            return List.of();
        }

        String value = imageUrl.strip();
        var urls = new LinkedHashSet<String>();
        // The historical imports use JSON arrays and pipe-separated galleries.
        if (value.startsWith("[")) {
            try {
                var images = IMAGE_JSON.readTree(value);
                for (var image : images) {
                    if (image.isString()) {
                        addDisplayUrl(urls, image.stringValue());
                    }
                }
            } catch (JacksonException ignored) {
                return List.of();
            }
        } else {
            for (String candidate : value.split("\\|")) {
                addDisplayUrl(urls, candidate);
            }
        }
        return List.copyOf(urls);
    }

    private static void addDisplayUrl(LinkedHashSet<String> urls, String candidate) {
        String url = displayUrl(candidate);
        if (url != null) {
            urls.add(url);
        }
    }

    private static String displayUrl(String candidate) {
        try {
            URI uri = URI.create(candidate.strip());
            String host = uri.getHost();
            String scheme = uri.getScheme();
            if (host == null || uri.getRawUserInfo() != null
                    || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
                return null;
            }

            String asciiUrl = uri.toASCIIString();
            int authorityEnd = scheme.length() + 3 + uri.getRawAuthority().length();
            // The old image hosts do not serve these paths over HTTPS.
            if (("img5a.flixcart.com".equalsIgnoreCase(host) || "img6a.flixcart.com".equalsIgnoreCase(host))
                    && uri.getRawPath().startsWith("/image/")) {
                return "https://rukminim2.flixcart.com" + asciiUrl.substring(authorityEnd);
            }

            if (!"https".equalsIgnoreCase(scheme)) {
                return null;
            }

            // Historical Amazon links may include an expired CDN path prefix.
            if ("m.media-amazon.com".equalsIgnoreCase(host)
                    || "images-na.ssl-images-amazon.com".equalsIgnoreCase(host)) {
                return asciiUrl.substring(0, authorityEnd) + asciiUrl.substring(authorityEnd)
                        .replaceFirst("^/images/W/[^/?#]+/images/I/", "/images/I/");
            }
            return asciiUrl;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}

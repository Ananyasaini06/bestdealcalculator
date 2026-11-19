
package bestdealcalculator.model;

import jakarta.persistence.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;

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

    public String getDisplayImageUrl() {
        if (imageUrl == null || imageUrl.isBlank()) {
            return null;
        }

        String value = imageUrl.strip();
        // The original Flipkart import stores image lists as JSON.
        if (value.startsWith("[")) {
            try {
                var images = IMAGE_JSON.readTree(value);
                for (var image : images) {
                    String url = image.isString() ? displayUrl(image.stringValue()) : null;
                    if (url != null) {
                        return url;
                    }
                }
            } catch (JacksonException ignored) {
                // Malformed image metadata falls back to the placeholder.
            }
            return null;
        }

        // Some store records contain a pipe-separated gallery.
        for (String candidate : value.split("\\|")) {
            String url = displayUrl(candidate);
            if (url != null) {
                return url;
            }
        }
        return null;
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

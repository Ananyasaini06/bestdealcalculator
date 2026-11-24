# Best Deal Calculator

A Spring Boot storefront for exploring historical prices from six Indian retailers and checking recent Rewalto observations for individual products. Search by product name, filter by retailer, brand, category or price, and sort results by price. The storefront is live at <https://bestdealcalculator.onrender.com>.

## Live Demo

[Open Best Deal Calculator](https://bestdealcalculator.onrender.com)

## Run locally

Install JDK 17 and configure these environment variables for the process that launches Spring Boot.

| Variable | Purpose |
| --- | --- |
| DB_URL | PostgreSQL JDBC URL for the existing Supabase database, with TLS enabled |
| DB_USERNAME | Database user with read access to the catalog |
| DB_PASSWORD | Database password |
| REWALTO_API_KEY | Optional server-side key with data:read and usage:read scopes for recent prices |
| PORT | HTTP port (default 8080) |

Use IntelliJ run-configuration environment variables or export the variables in your shell. The app expects existing products and offers tables and validates their schema on startup. Database exports and local credentials are excluded from the repository.

On Windows, run:

```powershell
.\mvnw.cmd spring-boot:run
```

On Linux or macOS, run:

```sh
sh mvnw spring-boot:run
```

Open the storefront at http://localhost:8080.

## How price comparison works

Historical listings come from Supabase. Equivalent listings require a matching brand and normalized variant title, with either a checksum-valid labeled barcode or explicit pack size/model information. Historical prices are shown separately without a savings claim.

**Compare Prices** searches Rewalto’s free public price catalog independently of Supabase. Choose a distinct product and pack. Prices, stock, location and observation times come from Rewalto; retailer and evidence links are shown when supplied. Savings require an explicit PIN and verified in-stock prices for at least two retailers read within 24 hours of the newest eligible price. The provider’s product identity and confidence are checked alongside the listing unit price to exclude conflicting pack sizes. Unverifiable packs do not contribute to savings.

**Check Recent Prices** requests up to ten Rewalto listings on demand. Results require a matching brand and variant title, a recorded INR price, and a recent observation timestamp. The page displays the observation time, location and retailer link when supplied. Recent savings require multiple retailers, a shared canonical product, the same location and the same UTC observation day. Savings are measured against the highest compared price.

The app checks available free credits before an uncached request. It caches results for 24 hours and limits uncached searches to 20 attempts per UTC day with a 30-second interval. Limits and cached results are held in memory per instance and reset on restart.

## Build and test

Run `./mvnw.cmd clean verify` on Windows or `sh mvnw clean verify` on Linux and macOS. The test suite uses H2 and can run without external credentials. Maven creates the executable JAR in `target/`.

## Render deployment

The included Dockerfile builds and tests the application. The Render Blueprint defines one Docker web service, accepts the environment variables above, and uses the home page for its HTTP health check. Supply secrets through Render environment settings. The runtime uses Java 17 with a non-root user. Render supplies PORT at runtime. Set DB_URL to the existing Supabase JDBC connection string with TLS enabled. Docker image startup still needs a smoke test on a Docker-capable host.

## Demonstration acceptance

All six Maven tests passed on 19 November 2026. The packaged JAR started against read-only Supabase. Chromium checks passed for searching, all six retailer filters, price bounds, sorting, historical prices, product details, images and placeholders, and layouts from 360 to 1280 pixels.

The catalog contained 4,497 products and 4,497 offers. Zero historical products qualified for verified multi-retailer comparisons. One real recent-price check for Alisha Solid Women's Cycling Shorts returned HTTP 200, zero verified offers, and a zero-credit receipt. A repeat click used the cache. The catalog-wide number of recent matches is unknown because recent searches run on demand.

For the demonstration, use the catalog to show browsing, filtering and historical prices. Use the automated tests to demonstrate positive verified savings. The regression test also covers duplicate listings from one retailer. Savings compare the lowest eligible price from each distinct retailer, so a more expensive duplicate cannot inflate the difference.

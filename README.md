# Best Deal Calculator

**UCS553 Enterprise Web Application** · Thapar Institute of Engineering and Technology, Patiala

## Live demo

[Open Best Deal Calculator](https://bestdealcalculator.onrender.com) · [Compare prices by PIN](https://bestdealcalculator.onrender.com/compare) · [GitHub repository](https://github.com/Ananyasaini06/bestdealcalculator)

## Overview and objectives

Best Deal Calculator helps shoppers answer a specific question: **which retailer had the lowest observed price for this pack in my delivery area?** The [deployed application](https://bestdealcalculator.onrender.com) lets a shopper select a product, enter a six-digit Indian delivery PIN, and inspect the retailer, stock status, price and time behind a comparison. A separate catalogue supports browsing historical prices. The objectives are to make product identity and location explicit, calculate reproducible savings, and show when the evidence is insufficient to name a cheapest retailer.

| Page | What you can do |
| --- | --- |
| Home `/` | Start a product search, optionally enter a delivery PIN, or open the historical catalogue. |
| Compare Prices `/compare` | Search Rewalto products by name. Filter by pack or retailer and sort by lowest observed price or number of retailers. Select a canonical product to inspect offers, filter stock and retailer, and sort by observation time, price or retailer name. |
| Historical Catalogue `/search` | Search names, open the collapsible filter drawer, select brand, category, retailer and price bounds, and sort prices in either direction. Cards adapt from a four-column desktop grid to smaller screens. |
| Catalogue detail `/product/{id}` | Inspect historical offers and retailer links, open a matched-product search, or select **Check Recent Prices** to request recent observations for that listing. |

## Data sources and schema

The historical Supabase dataset contains **4,497 products and 4,497 offers** from Amazon, BigBasket, Flipkart, Myntra, Nykaa and Zepto. These are stored row counts. Catalogue search requires a usable product image and retailer link and excludes condom listings, so the visible result count can be smaller. Rewalto supplies a separate set of observations with its own retailer coverage, PINs and timestamps. The application reads these observations on demand and caches them in memory.

| PostgreSQL table | Mapped fields | Relationship |
| --- | --- | --- |
| `products` | `id` (primary key), `name`, `brand`, `category`, `image_url` | One historical product can have multiple offers. The image field can hold a URL or gallery. |
| `offers` | `id` (primary key), `product_id` (required foreign key), `store_name`, `price` (decimal), `product_url`, `last_updated` (offset timestamp) | Each offer belongs to one product through `offers.product_id → products.id`. |

## Architecture and technology

```mermaid
flowchart LR
    Browser["Browser · HTML, CSS, JavaScript"] --> MVC["Spring MVC controllers"]
    MVC --> Views["Thymeleaf templates"]
    Views --> Browser
    MVC --> JPA["Spring Data JPA repositories"]
    JPA --> DB[("Supabase PostgreSQL")]
    MVC --> Compare["RewaltoComparisonService"]
    Compare --> Client["RewaltoApiService"]
    MVC --> Client
    Client --> API["Rewalto REST API"]
```

| Layer | Implementation |
| --- | --- |
| Runtime and web | Java 17, Spring Boot 4.0.9, Spring MVC and Thymeleaf |
| Interface | HTML, CSS and JavaScript for responsive cards, filters, sorting, gallery fallbacks and request feedback |
| Persistence and observations | Spring Data JPA, Supabase PostgreSQL and the Rewalto REST API |
| Build and delivery | Maven Wrapper, GitHub, multistage Docker build and a Render Docker web service |

## Price retrieval and matching

**PIN comparison.** The server calls the public Rewalto routes `GET /v1/prices/search` and `GET /v1/prices/products/{slug}`, passing the selected PIN when supplied. These reads use no bearer credential. Responses are cached by request path for 15 minutes. The results page shows recorded INR prices, stock status, observation time in UTC and location. It can suggest nearby covered PINs when the requested PIN lacks coverage.

A common product slug alone is insufficient because retailers can attach different packs to it. The comparison service checks the selected single pack in g, kg, ml or l against the retailer's unit price, allowing one paise of rounding difference. It discards conflicting packs and marks an offer verified only with pack evidence and match confidence from 0.92 through 1. Missing pack evidence can leave a visible unverified row. Savings require priced, verified, in-stock offers from at least two distinct retailers at the requested PIN, within 24 hours of the newest eligible observation. The service limits observation age to 30 days and identifies ties for lowest price.

**Historical catalogue.** Historical comparisons require a labeled, checksum-valid GTIN, UPC or EAN, a matching normalized brand and a matching variant title. The application compares the lowest eligible offer per retailer. Ambiguous products remain single-store listings.

**Check Recent Prices.** The product-detail button calls the application's `POST /product/{id}/recent-prices` endpoint. The backend uses `REWALTO_API_KEY` as a bearer credential, checks `/v1/credits/balance`, and requests up to ten results from `/v1/data/listings/search` with `include=latest`. This path matches the historical listing's brand and normalized variant title, checks explicit size or model evidence and rejects conflicting pack information. Its savings rule requires the same canonical product ID, location and UTC observation day across retailers. Successful lookups, including empty results, are cached for 24 hours. Its 20-attempt daily limit and 30-second interval apply per running instance.

**Images and timestamps.** Historical cards can recover usable URLs from stored galleries and normalize legacy retailer image paths. The comparison page accepts HTTPS product images and has a manufacturer-photo fallback for the specifically identified Dove Glycolic Hydration Shampoo 180 ml variant. A placeholder handles unavailable images. Rewalto prices are converted from paise to rupees. An observation timestamp describes when the retailer was checked; the time the application retrieves the record can be later. Store links may lead to a retailer storefront when a product-page URL is unavailable.

## Savings and dated example

For eligible retailer prices, let **H** be the highest and **L** the lowest. **Savings in INR = H − L**. **Percentage savings = 100 × (H − L) / H**, rounded to two decimal places.

The project report records the following verified comparison for **Dove Hair Fall Rescue Shampoo, 180 ml**, at **PIN 110016** on **24 November 2026**.

| Retailer | Observed price | Observation time (UTC) | Stock |
| --- | ---: | --- | --- |
| Apollo | ₹172.00 | 03:12:10 | In stock |
| Zepto | ₹189.00 | 09:33:58 | In stock |

Apollo was **₹17.00 lower**, or **8.99%** of ₹189.00. The Ajio listing lacked sufficient pack evidence and was excluded. This example describes the recorded observations on that date. **Genuine deployment screenshots** are available in Chapter 4 of the [submitted project report](Best_Deal_Calculator_UCS553_Report.docx), including the PIN search grid (Figure 4.2) and retailer comparison (Figure 4.3).

## Project structure

```text
src/main/java/bestdealcalculator/
  BestdealcalculatorApplication.java
  controller/   HomeController, CompareController, SearchController,
                RecentPricesController, ProductMatching
  model/        Product, Offer
  repository/   ProductRepository, OfferRepository
  service/      RewaltoApiService, RewaltoComparisonService
src/main/resources/
  application.properties
  templates/    index.html, compare.html, search.html, product.html,
                error.html, fragments/comparison.html
  static/       css/, js/, images/
src/test/java/bestdealcalculator/
  BestdealcalculatorApplicationTests.java
  controller/   ProductMatchingTest, SearchControllerTest
  service/      RewaltoApiServiceTest, RewaltoComparisonServiceTest
.mvn/           Maven wrapper configuration and Docker build settings
pom.xml         Maven dependencies, Java release and build plugins
mvnw, mvnw.cmd  Maven launchers
Dockerfile, .dockerignore, render.yaml
```

## Local setup

Install **JDK 17** and configure read access to an existing Supabase PostgreSQL database with the mapped tables. Hibernate validates the schema at startup. For a local build or test run, the Maven Wrapper and network access for initial dependency downloads are sufficient.

| Environment variable | Purpose |
| --- | --- |
| `DB_URL` | Supabase PostgreSQL JDBC URL with TLS enabled |
| `DB_USERNAME` | Database user with catalogue read access |
| `DB_PASSWORD` | Database password |
| `REWALTO_API_KEY` | Server-side key for authenticated catalogue-detail lookups with `data:read` and `usage:read` scopes |
| `PORT` | HTTP port, defaults to 8080 locally |

In **IntelliJ IDEA**, open `pom.xml` as a Maven project, select JDK 17 as the project SDK and reload Maven. Under **Run → Edit Configurations**, select or create an Application configuration for `bestdealcalculator.BestdealcalculatorApplication`. Set its environment variables there and run it. For terminal commands, set the variables in the launching shell. Keep secret values in local run settings or the deployment environment.

| Task | Windows PowerShell | Linux / macOS |
| --- | --- | --- |
| Run tests | `.\mvnw.cmd test` | `sh mvnw test` |
| Clean build, test and package | `.\mvnw.cmd clean verify` | `sh mvnw clean verify` |
| Start locally | `.\mvnw.cmd spring-boot:run` | `sh mvnw spring-boot:run` |

Open <http://localhost:8080>, or run the packaged application with `java -jar target/bestdealcalculator-0.0.1-SNAPSHOT.jar`.

## Verification and deployment

On **6 December 2026**, Maven `clean verify` against source revision `bb30c7a` built the executable JAR and passed **16 tests with zero failures, errors or skips**. The suite covers application startup with H2, historical search and matching, and Rewalto observation and comparison rules. These are reproducible local tests; the dated deployment evidence is in the project report.

The Docker build stage uses Maven and Eclipse Temurin 17 to run `clean verify`. The runtime stage copies the packaged JAR into a Java 17 JRE image and runs it as a non-root user. The Render Blueprint configures one free Docker web service, a health check at `/` and manually triggered deployments. Render supplies `PORT`; configure the database and Rewalto secrets through the service's environment settings.

## Limitations and future scope

Coverage varies by retailer, product, PIN and observation date. A missing price or unknown stock status limits what can be compared. Prices at checkout may differ from the recorded observations. In-memory caches and request counters reset when the service restarts.

Potential extensions include image-based product search, opt-in price alerts, additional retailer integrations and price-history graphs using dated observations.

## Contributor

| Name | Roll number | Course | Institute |
| --- | --- | --- | --- |
| Ananya Saini | 1024030146 | UCS553 Enterprise Web Application | Thapar Institute of Engineering and Technology, Patiala |

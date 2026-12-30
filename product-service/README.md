# Product Service

The catalog owns products, publication state, SKUs and prices in commercehub_product_db. Stock and reservations belong to the planned Inventory Service.

## Run locally

From the repository root, run `docker compose run --rm product-db-init`. This starts PostgreSQL and provisions the Product database and login, including on an existing development volume. Set PRODUCT_DB_PASSWORD before the first provision to override the local password. Changing an existing role password requires an explicit database rotation.

Set OIDC_ISSUER_URI to your issuer and PRODUCT_OIDC_AUDIENCE to the audience granted to this API (default product-service). From product-service, use JDK 21 and `bash mvnw spring-boot:run` or `mvnw.cmd spring-boot:run`. The default port is 8082. Configure PRODUCT_DB_URL, PRODUCT_DB_USER and PRODUCT_DB_PASSWORD for other environments. Hibernate uses update for local development. Run `bash mvnw verify` with Docker available to execute the isolated PostgreSQL integration tests.

## Seller workflow

Seller routes require a JWT with the catalog.write scope. The owner key is the token issuer and subject. A request for another seller's item returns 404.

1. POST /api/v1/seller/products. Capture the id or Location from the 201 response.

   ```json
   {"sku":"GUIDE-001","details":{"name":"Field Guide","description":"Pocket edition","price":19.95,"currency":"USD"}}
   ```

2. GET /api/v1/seller/products/{id} to review a draft. PUT the details object to the same URI to replace its editable fields. The SKU is globally unique and immutable. A duplicate SKU returns 409. Prices must be positive and respect the ISO currency's minor units.
3. PUT /api/v1/seller/products/{id}/publication to publish. Repeating the call returns the published product.
4. GET /api/v1/products/{id} is public. Drafts and unknown IDs return 404. Later owner edits to a published product are immediately visible.

Controllers own HTTP mapping and validation, ProductService owns transactional catalog operations, and repositories own persistence. Product responses omit the seller's identity claims. The catalog makes no outbound service calls.

## Categories and public browsing

POST /api/v1/categories with a catalog.categories.write token and a payload such as `{"slug":"books","name":"Books"}`. Slugs are unique lowercase words separated by hyphens. GET /api/v1/categories returns a public page sorted by slug. Sellers can assign an existing category by including `"category":"books"` in product details. Omitting the category on a replacement clears the assignment. An unknown category on a write returns 404.

GET /api/v1/products?name=guide&category=books&page=0&size=20 returns a page of published products ordered by ascending product ID. Name is a literal, case-insensitive substring. Category is an exact slug. Both filters are optional and combine before pagination. Both collections use zero-based pages and a page size from 1 to 100. Responses contain items, page, size, totalItems and totalPages.

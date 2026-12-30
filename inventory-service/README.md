# Inventory Service

Inventory owns single-warehouse stock, the movement ledger and expiring order reservations. The public count is `available = onHand - reserved`. Data lives in `commercehub_inventory_db` under its own PostgreSQL login. Application code follows the User and Product Service packages: controller, service, entity, repository, DTOs, mapper, enums, config, security and exception. The client package contains the one outbound integration.

## Run and verify

1. From the repository root run `docker compose run --rm inventory-db-init`. This also works with an existing development volume. Set INVENTORY_DB_PASSWORD before first provisioning to override the local development password.
2. Start Product Service and publish a SKU. Set OIDC_ISSUER_URI and configure tokens for the inventory-service audience (override with INVENTORY_OIDC_AUDIENCE). PRODUCT_SERVICE_URL defaults to http://localhost:8082. INVENTORY_DB_URL, INVENTORY_DB_USER, INVENTORY_DB_PASSWORD and INVENTORY_PORT override local defaults.
3. In inventory-service run `bash mvnw spring-boot:run` or `mvnw.cmd spring-boot:run` on Windows with Java 21. The default port is 8083. Hibernate manages the local development schema.
4. For tests use `bash mvnw verify` or `mvnw.cmd verify` with Docker running. Testcontainers supplies PostgreSQL 17 and a loopback HTTP fixture implements the published-product read contract. Spring Security test identities exercise access and ownership of adjustment keys.

## Staff and customer APIs

| Method and route | Permission | Behavior |
| --- | --- | --- |
| PUT /api/v1/inventory/stock/{sku} | inventory.adjust | Send `{"productId":42}`. On first setup, fetch the published Product by ID and verify its immutable SKU. Create a zero balance. Replay returns existing stock. |
| POST /api/v1/inventory/stock/{sku}/adjustments | inventory.adjust | Send `{"delta":10,"reason":"Warehouse delivery"}` and a UUID Idempotency-Key header. Positive values add stock. Negative corrections may only remove available units. |
| GET /api/v1/inventory/stock/{sku}/movements?page=0&size=20 | inventory.adjust | Newest-first records with actor, operation, quantity and resulting on-hand and reserved balances. Maximum page size is 100. |
| GET /api/v1/inventory/availability/{sku} | Public | SKU and available quantity only. This read is advisory until checkout reserves stock. |

Successful writes return 200. Repeating the same adjustment key, actor and payload returns the original movement, including its original balances. A reused key with different data returns 409. Setup returns 404 for an unpublished or missing Product, 409 for a SKU mismatch and 503 for an unavailable catalog. Availability and subsequent stock changes use Inventory's database directly.

## Order integration

Grant `inventory.reserve` only to trusted service identities such as Order. The reservation key is a UUID supplied by Order in the Idempotency-Key header and doubles as the reservation ID.

```http
POST /internal/v1/reservations
Idempotency-Key: 5cf8aec6-b9bf-4409-bbaf-a2f74de945cd
Content-Type: application/json
Authorization: Bearer <order-service-token>

{"orderReference":"ORDER-1001","items":[{"sku":"GUIDE-001","quantity":2}]}
```

| Operation | Result |
| --- | --- |
| POST /internal/v1/reservations | Returns ACTIVE with the expiry, ID and items. Up to 100 distinct SKUs with positive quantities. All lines succeed together. |
| GET /internal/v1/reservations/{id} | Reads the latest persisted reservation state. |
| PUT /internal/v1/reservations/{id}/commit | Commits an active hold. Both on-hand and reserved decrease by its quantities. |
| PUT /internal/v1/reservations/{id}/release | Releases an active hold. Reserved decreases and on-hand stays the same. |

Unknown stock or reservation IDs return 404. Insufficient stock, mismatched replays and incompatible terminal transitions return 409. A matching reserve retry returns the same reservation and its current state, even when the item order changes. A completed commit or release can be replayed. One order reference has one reservation. A failed atomic reserve rolls back the header, ledger entries and all line changes, so a subsequent request may retry after restocking.

## Concurrency and expiry

PostgreSQL unique constraints arbitrate concurrent idempotency keys and order references. Each reservation command locks its header first and then locks affected stock rows in ascending SKU order. Balance changes, ledger entries and the terminal state commit in a single local transaction. The database also enforces 0 ≤ reserved ≤ on-hand.

Holds last 15 minutes by default (INVENTORY_RESERVATION_TTL). The worker checks every 30 seconds by default (INVENTORY_EXPIRY_DELAY), processing up to 100 due reservations per pass. It uses SKIP LOCKED and one transaction per reservation, allowing multiple instances to run safely. Commit and release also check the deadline after locking the header. A late command persists EXPIRED and restores availability before returning 409, even if the scheduled worker has not reached the hold yet.

## Cross-service JUnit verification

From `product-service`, package the executable jar with `bash mvnw -DskipTests package`. Then from `inventory-service` run `bash mvnw -Pcross-service verify`. On Windows use `mvnw.cmd` in place of `bash mvnw`. Both commands require JDK 21. Docker is required for verification.

The cross-service Maven profile runs the existing Surefire tests, packages Inventory and runs `InventoryHttpIT` with JUnit Jupiter and Maven Failsafe. It starts both applications, separate databases in disposable PostgreSQL 17, and a loopback issuer for signed test tokens. It verifies all eight Inventory routes, full receipt equality on retry, commit, release, scheduled expiry and the final ledger. Read the JUnit XML in `target/failsafe-reports` and application logs in `target/cross-service-logs`.

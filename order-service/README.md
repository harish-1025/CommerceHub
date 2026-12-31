# Order Service and checkout

Order owns a PostgreSQL order header and immutable product lines. Checkout turns a shopper's confirmed cart into an order with one expiring stock hold. The subtotal uses catalog prices and excludes tax, shipping and discounts. A successful hold leaves the order awaiting payment. The shopper's cart stays available for editing.

## Storefront API

Use an access token issued to `commercehub-web-order-service` with `orders.self`, audience `order-service`. The service derives the shopper from the token's issuer and subject.

| Method | Result |
| --- | --- |
| `POST /api/v1/orders/checkout` | Supply a UUID `Idempotency-Key` and the currency, product IDs, quantities and unit prices the shopper confirmed. A new confirmed hold returns 201, a matching replay returns 200. New checkouts accept INR and USD. A cart in another currency returns 422 before an order or stock hold is created. |
| `GET /api/v1/orders/{id}` | Read the order, line snapshots and hold expiry. A missing order or one owned by another shopper returns 404. |
| `GET /api/v1/orders?page=0&size=20` | Read this shopper's order summaries, newest first, up to 100 per page. |

A 202 carries the persisted order ID and a relative Location for polling. A stock rejection or expired checkout returns 409 with the order and its state. A changed cart, changed price, or reused key with different confirmation data returns a 409 problem response. Refresh the affected Cart item, show the new values and ask the shopper to confirm again. A 503 while reading Cart or Product occurs before persistence. Reuse the same checkout key after transport errors or a 202. Generate a new key for a genuinely new purchase.

## Follow one checkout

1. The gateway validates the Order token audience. Spring Security in Order validates the token and scope. Order uses a separate machine identity to read the signed-in account's cart from an internal Cart endpoint.
2. Order checks each confirmed line against the cart and the published Product record. It persists the current SKU, name, quantity, unit price and calculated subtotal in one local transaction. A unique key on issuer, subject and checkout key makes concurrent submissions converge on one order.
3. Order claims a short database lease, looks up the Inventory reservation by order UUID, then reserves all lines if the hold is absent. The order UUID is both the Inventory idempotency key and order reference. All network calls run outside database transactions.
4. An ACTIVE hold moves the order to AWAITING_PAYMENT with Inventory's expiry. Insufficient stock moves it to STOCK_REJECTED. A lost reply leaves PENDING_RESERVATION. A background worker looks up the same reservation before sending any retry. Only the current lease holder may save the result. If the process stops, another instance can claim the work after 30 seconds.
5. Order reports EXPIRED when the hold deadline passes. Inventory releases stock through its existing expiry worker. For pending orders older than ten minutes, recovery still looks for an existing reservation and stops initiating new holds after a confirmed absence.

## Run locally

Use Java 21 and Docker. In Auth, set distinct values for `AUTH_ORDER_WEB_CLIENT_SECRET` (shopper client), `ORDER_CART_CLIENT_SECRET` (Cart reader) and the existing `AUTH_ORDER_CLIENT_SECRET` (Inventory reservations). In Order, supply the same two machine secrets. Follow the [Auth sign-in guide](../auth-service/README.md) to obtain the shopper's Order token. Use Cart's own token to view the cart before confirming.

From the repository root in PowerShell, with Product, Cart, Inventory and Auth running:

```powershell
docker compose run --rm order-db-init
$env:OIDC_ISSUER_URI = 'http://localhost:9000'
.\order-service\mvnw.cmd -f order-service/pom.xml spring-boot:run
```

The service listens on port 8085. Direct service URLs default to localhost on ports 8082, 8083 and 8084. Enable Eureka with the same `DISCOVERY_ENABLED=true` and authenticated `EUREKA_SERVICE_URL` as the other services to reach Order through the gateway on port 8080. The database initializer uses `commercehub_order_db` and the dedicated `commercehub_order` login. Connection overrides and bounded dependency timeouts are in application.yml.

Use the actual ID, quantity, currency and unit price from the shopper's cart:

```powershell
$orders = 'http://localhost:8080/api/v1/orders'
$key = [guid]::NewGuid().ToString()
$headers = @{ Authorization = "Bearer $orderAccessToken"; 'Idempotency-Key' = $key }
$confirmation = '{"currency":"USD","items":[{"productId":1,"quantity":2,"unitPrice":21.00}]}'
$order = Invoke-RestMethod "$orders/checkout" -Method Post -Headers $headers -ContentType 'application/json' -Body $confirmation
Invoke-RestMethod "$orders/$($order.id)" -Headers $headers
```

## Verification

Run `.\order-service\mvnw.cmd -f order-service/pom.xml verify` with Java 21 and Docker. JUnit exercises concurrent submissions against PostgreSQL, price changes, rejected stock, hold expiry and recovery after a lost reservation reply. The [gateway contract](../api-gateway/README.md#verify) also runs the real services, authorizes two machine clients, verifies ownership and races two buyers for the remaining stock.

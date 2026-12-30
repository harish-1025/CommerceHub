# CommerceHub Cart Service

Each signed-in shopper has a cart identified by the issuer and subject of their access token. The Cart database stores product and price snapshots. A read returns those saved prices, even if the catalog has since changed.

| Through the gateway | Request | Success |
| --- | --- | --- |
| `GET /api/v1/cart` | Cart bearer token | 200 with items, subtotal and currency. An empty cart has subtotal 0 and currency null. |
| `PUT /api/v1/cart/items/{productId}` | `{"quantity":2}` | 200 with the updated cart. Repeating quantity 2 leaves two units on the line. |
| `DELETE /api/v1/cart/items/{productId}` | Cart bearer token | 204, including an absent item |
| `DELETE /api/v1/cart` | Cart bearer token | 204, including an empty cart |

## Follow a quantity change

1. The gateway checks the access token for the Cart audience. Cart validates the token and requires `cart.self`. The controller obtains the owner from the token. The caller supplies just the product ID and quantity.
2. Cart uses Spring RestClient to read the published product from Product Service, then asks Inventory for availability under the returned SKU. With discovery enabled, Spring Cloud LoadBalancer resolves both service names through Eureka. Standalone mode uses the configured base URLs.
3. After both reads succeed, Cart opens a short PostgreSQL transaction. The repository creates or locks the owner's row. It checks other lines for currency conflicts, upserts the item and returns the committed operation's view. Concurrent requests for one shopper serialize on this row. Different shoppers use different rows.
4. Cart computes line totals and the subtotal with BigDecimal. The subtotal excludes tax, discounts and shipping. A successful PUT refreshes that line's snapshot. All lines must share a currency. A shopper can replace the currency of their only line, or clear the cart to start over.
5. A missing published product gives 404. Insufficient or uninitialized stock and mixed currencies give 409. A failed dependency call or unusable upstream response gives 503. These failures leave saved lines intact. GET and DELETE only access Cart's database. Availability is advisory. Checkout must reprice and reserve stock before accepting an order.

## Try it locally

Use Java 21 and Docker. From the repository root run the database initializer, then start Cart in PowerShell.

```powershell
docker compose up -d postgres cart-db-init
$env:OIDC_ISSUER_URI = 'http://localhost:9000'
.\cart-service\mvnw.cmd -f cart-service\pom.xml spring-boot:run
```

Start Auth with a distinct `AUTH_CART_CLIENT_SECRET`. Follow the authorization-code and PKCE steps in the [Auth guide](../auth-service/README.md) using client ID `commercehub-web-cart-service` and scope `cart.self`. Use the access token. Missing or wrong-audience tokens receive 401. A valid Cart token lacking the scope receives 403.

Start Product and Inventory and publish and stock a product. For the gateway flow, start all backends with `DISCOVERY_ENABLED=true` and the authenticated `EUREKA_SERVICE_URL`. Start the gateway and Redis using the [gateway guide](../api-gateway/README.md). Set `$productId` to the published ID and `$accessToken` to the Cart access token.

```powershell
$cart = 'http://localhost:8080/api/v1/cart'
$headers = @{ Authorization = "Bearer $accessToken" }
Invoke-RestMethod $cart -Headers $headers
Invoke-RestMethod "$cart/items/$productId" -Method Put -Headers $headers -ContentType 'application/json' -Body '{"quantity":2}'
Invoke-RestMethod "$cart/items/$productId" -Method Delete -Headers $headers
Invoke-RestMethod $cart -Method Delete -Headers $headers
```

For standalone testing, send the same requests directly to port 8084. The defaults use Product on localhost:8082 and Inventory on localhost:8083. Override these with `PRODUCT_SERVICE_URL` and `INVENTORY_SERVICE_URL` in standalone mode. Configure timeouts with `CART_CONNECT_TIMEOUT` and `CART_READ_TIMEOUT` (defaults 1s and 2s). The service uses `CART_PORT`, `CART_DB_URL`, `CART_DB_USER`, `CART_DB_PASSWORD` and `CART_OIDC_AUDIENCE` for deployment overrides. The idempotent schema is in `src/main/resources/schema.sql`.

## Verify

Run `.\cart-service\mvnw.cmd -f cart-service\pom.xml verify` from the root. CartContractTests exercises the HTTP contract through Spring MVC, two HTTP dependencies via a Java stub, and a real PostgreSQL Testcontainer. The [gateway contract](../api-gateway/README.md#verify) also runs the packaged Cart service with the real issuer, catalog, stock service, discovery, Redis and PostgreSQL.

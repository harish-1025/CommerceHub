# CommerceHub API Gateway

The storefront calls one address, `http://localhost:8080`. Spring Cloud Gateway WebFlux matches the method and path against `StorefrontRoute`, resolves the destination through Eureka and forwards the request. The route table also determines which JWT audience the gateway requires. Domain services authorize scopes and ownership.

| Destination | Storefront operations | Access |
| --- | --- | --- |
| Auth | POST /api/v1/auth/accounts | Public JSON registration |
| Product | GET /api/v1/products, product detail, GET /api/v1/categories | Public |
| Product | Create category, create/read/update/publish seller product | Product access token |
| Inventory | GET /api/v1/inventory/availability/{sku} | Public |
| Inventory | Stock setup, adjustment, movement history | Inventory access token |
| Payment | Start or read payment for an owned order | Payment access token with payments.self |
| Razorpay | POST /webhooks/v1/razorpay | Payment Service verifies the provider signature |
| Order | Checkout, order history and order detail | Order access token with orders.self |
| Cart | Read cart, set item quantity, remove item, clear cart | Cart access token with cart.self |
| User | Create profile, self profile, addresses, seller profile, staff user operations | User access token |

Sign in and refresh directly at the canonical Auth issuer. Storefront bearer requests carry the original access token to their destination. Public routes drop Authorization, and storefront routes strip cookies. Host preservation keeps resource creation Location headers usable by the client. The gateway exposes its own health summary at GET /actuator/health. Unknown method/path pairs, registry endpoints, service-ID prefixes and internal reservation routes return 404.

## Start locally

1. Start the [discovery server](../discovery-server/README.md) and Auth, User, Product, Inventory, Cart, Order and Payment. Set DISCOVERY_ENABLED=true on each backend and use the same authenticated EUREKA_SERVICE_URL in their terminals.
2. Run `docker compose --profile gateway up -d gateway-redis` from the repository root. Redis is bound to loopback for local development.
3. In the gateway terminal set EUREKA_SERVICE_URL to the registry URL including its credentials and trailing /eureka/. Set OIDC_ISSUER_URI to the exact Auth issuer used by the APIs. Run the gateway with Java 21.

```powershell
$env:OIDC_ISSUER_URI = 'http://localhost:9000'
$registryPassword = [System.Net.NetworkCredential]::new('', (Read-Host 'Registry password' -AsSecureString)).Password
$env:EUREKA_SERVICE_URL = 'http://registry:' + [Uri]::EscapeDataString($registryPassword) + '@127.0.0.1:8761/eureka/'
.\api-gateway\mvnw.cmd -f api-gateway\pom.xml spring-boot:run
```

Browse GET /api/v1/products through port 8080. Obtain a user-service access token using the [Auth sign-in guide](../auth-service/README.md). Send it to POST /api/v1/users and then GET /api/v1/users/me on the gateway. Missing, invalid and wrong-audience tokens on protected routes receive 401. A valid customer token on the staff list receives 403 from User Service. A configured route without a discoverable backend receives 503 after registry caches converge.

## Gateway settings

| Variable | Default | Purpose |
| --- | --- | --- |
| GATEWAY_PORT | 8080 | Storefront HTTP port |
| GATEWAY_ALLOWED_ORIGINS | http://localhost:3000 | Comma-separated browser origins for the storefront APIs |
| OIDC_ISSUER_URI | http://localhost:9000 | Trusted issuer for signature, time and issuer validation |
| OIDC_AUDIENCE / PRODUCT_OIDC_AUDIENCE / INVENTORY_OIDC_AUDIENCE / CART_OIDC_AUDIENCE / ORDER_OIDC_AUDIENCE / PAYMENT_OIDC_AUDIENCE | user-service / product-service / inventory-service / cart-service / order-service / payment-service | Required audience per protected destination |
| GATEWAY_REDIS_HOST / GATEWAY_REDIS_PORT | 127.0.0.1 / 6379 | Redis for shared rate-limit buckets |
| GATEWAY_REQUESTS_PER_SECOND / GATEWAY_BURST_CAPACITY | 20 / 40 | Refill per second and bucket capacity per route and client |

Rate limiting uses the authenticated subject on protected routes and the connecting peer IP on public routes. A full bucket exhaustion returns 429. Behind a reverse proxy, public clients sharing its address also share a bucket. The standard Spring Redis limiter allows traffic on a Redis error. Use a private network, TLS and secret-managed registry/Redis connections outside local development. Connect and response timeouts are configured in application.yml; mutating requests are forwarded once.

## Verify

JUnit checks the method/path policy in the gateway module. The gateway-contract Maven profile in Auth starts real Auth, Eureka, Redis, PostgreSQL and the packaged applications. It checks registration, public catalog browsing, profile creation and reading, wrong audiences, staff authorization, CORS preflight, throttling, internal paths cart ownership and totals, and cart behavior after Product shuts down.

From the repository root with Java 21 and Docker:

```powershell
.\api-gateway\mvnw.cmd -f api-gateway\pom.xml verify
foreach ($module in @('discovery-server', 'User-Service', 'product-service', 'inventory-service', 'cart-service', 'order-service', 'payment-service')) {
    & ".\$module\mvnw.cmd" -f "$module/pom.xml" -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw "Could not package $module" }
}
.\auth-service\mvnw.cmd -f auth-service\pom.xml -Pgateway-contract verify
```

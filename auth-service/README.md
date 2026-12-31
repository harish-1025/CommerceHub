# CommerceHub Auth Service

Auth listens on port 9000. It owns login credentials, account permissions, OAuth grants and signing keys. User Service owns the customer profile and addresses. The two services identify a person by the same issuer URI and account UUID. Email is the sign-in name and can never select someone else's profile.

## Follow a customer's first sign-in

1. Send JSON with `email` and `password` to `POST /api/v1/auth/accounts`. A new customer receives 201 and an account UUID. A duplicate email receives 409. Registration accepts a password of at least 12 characters and up to 72 UTF-8 bytes. It never accepts a role.
2. The storefront backend generates a fresh PKCE verifier, S256 challenge and state. It sends the browser to `GET /oauth2/authorize` with the user-service client ID, exact callback URI, `response_type=code`, `scope=openid users.self`, state and challenge. Spring displays its login form. Enter the registered email as the username.
3. After sign-in the browser returns to the storefront callback. The backend verifies state, then sends the code, callback URI and verifier to `POST /oauth2/token` with HTTP Basic client authentication. Keep the client secret and refresh token on the backend. This repository provides the issuer. The callback belongs to the client application.
4. Pass the **access token** as a bearer token to `POST /api/v1/users` with the profile JSON, then `GET /api/v1/users/me`. User Service discovers Auth's public signing keys and validates the signature, issuer, expiry and audience. The first POST returns 201, a retry returns 200, and the customer's request to list all users returns 403.
5. The backend can use the refresh-token grant at the same token endpoint. Replace the stored refresh token after every successful refresh. On sign-out, revoke that token at `POST /oauth2/revoke` with client authentication and end the browser session using Spring's CSRF-protected logout form at `/logout`. Issued JWT access tokens remain usable until their five-minute expiry.

## Clients and permissions

Each web registration has a distinct client secret held by the trusted storefront backend. Each access token has one audience. Request explicit scopes for the operation. Including an unauthorized permission causes the token exchange to fail with `invalid_scope`. Current permissions are checked again at refresh.

| Client ID | Access-token audience | Available API permissions |
| --- | --- | --- |
| commercehub-web-user-service | user-service | All accounts can request users.self. Sellers can request seller.profile. Staff can request users.admin. |
| commercehub-web-product-service | product-service | Sellers can request catalog.write. Staff can request catalog.categories.write. |
| commercehub-web-inventory-service | inventory-service | Staff can request inventory.adjust. |
| commercehub-web-cart-service | cart-service | All accounts can request cart.self when the Cart client is enabled. |
| commercehub-web-order-service | order-service | All accounts can request orders.self. Set AUTH_ORDER_WEB_CLIENT_SECRET to enable it. |
| commercehub-order-cart | cart-service | Order reads a shopper's cart with cart.checkout.read. Set ORDER_CART_CLIENT_SECRET in Auth and Order. |
| commercehub-web-payment-service | payment-service | All accounts can request payments.self. Set AUTH_PAYMENT_WEB_CLIENT_SECRET to enable it. |
| commercehub-payment-order | order-service | Payment reads order quotes and reports settlement with orders.settle. Set PAYMENT_ORDER_CLIENT_SECRET in both services that participate in OAuth client registration and use (Auth and Payment). |
| commercehub-order | inventory-service | The Order backend uses client_credentials with inventory.reserve. |

The web clients also support the standard openid scope. An ID token describes sign-in to the client. Send the access token to the API. New registrations are always CUSTOMER. For this milestone a trusted database operator can promote a verified account by its immutable registration UUID, e.g. `UPDATE accounts SET role = 'SELLER' WHERE id = '<account-uuid>';` in the Auth database. Verify the account owner's identity independently before assigning a privileged role. Staff and seller are distinct roles.

## Run locally with Java 21 and Docker

From the repository root in PowerShell, set `AUTH_DB_PASSWORD` before the first database initialization (Compose uses auth_local for local development if omitted). Choose distinct client secrets of 16 to 72 characters. Set AUTH_CART_CLIENT_SECRET to enable the Cart web client. Generate a local signing key once. Use the same file and password after restarts.

```powershell
$env:AUTH_DB_PASSWORD = 'auth_local'
docker compose up -d postgres auth-db-init
Set-Location auth-service
keytool -genkeypair -alias commercehub -keyalg RSA -keysize 3072 -validity 365 -storetype PKCS12 -keystore local-signing.p12 -dname "CN=CommerceHub Local"
$env:AUTH_KEY_STORE = ([System.Uri](Resolve-Path .\local-signing.p12).Path).AbsoluteUri
$env:AUTH_KEY_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Keystore password' -AsSecureString)).Password
$env:AUTH_USER_CLIENT_SECRET = [System.Net.NetworkCredential]::new('', (Read-Host 'User client secret' -AsSecureString)).Password
$env:AUTH_PRODUCT_CLIENT_SECRET = [System.Net.NetworkCredential]::new('', (Read-Host 'Product client secret' -AsSecureString)).Password
$env:AUTH_INVENTORY_CLIENT_SECRET = [System.Net.NetworkCredential]::new('', (Read-Host 'Inventory client secret' -AsSecureString)).Password
$env:AUTH_CART_CLIENT_SECRET = [System.Net.NetworkCredential]::new('', (Read-Host 'Cart client secret' -AsSecureString)).Password
$env:AUTH_ORDER_WEB_CLIENT_SECRET = [System.Net.NetworkCredential]::new('', (Read-Host 'Order storefront secret' -AsSecureString)).Password
$env:ORDER_CART_CLIENT_SECRET = [System.Net.NetworkCredential]::new('', (Read-Host 'Order cart-reader secret' -AsSecureString)).Password
$env:AUTH_ORDER_CLIENT_SECRET = [System.Net.NetworkCredential]::new('', (Read-Host 'Distinct Order backend secret' -AsSecureString)).Password
$env:OIDC_ISSUER_URI = 'http://localhost:9000'
.\mvnw.cmd spring-boot:run
```

In Postman's OAuth 2.0 helper, select **Authorization Code (With PKCE)**, S256, client credentials in the Basic header, and the authorization/token URLs above under the issuer. Set `AUTH_REDIRECT_URI` to the exact callback displayed in your client before starting Auth (default `http://127.0.0.1:3000/callback`). Register a customer with JSON first. Use client ID `commercehub-web-user-service`, the configured User client secret, and scope `openid users.self`. Start User Service in a second terminal with the same `OIDC_ISSUER_URI` and `OIDC_AUDIENCE=user-service`.

## Read the implementation

| Package | Responsibility |
| --- | --- |
| controller and dto | HTTP input, validation and response shape |
| service | Customer registration and password hashing |
| entity and repository | Account identity, role and PostgreSQL queries |
| security | Email login, client audiences and permission checks at issuance |
| config | Spring Security endpoints, clients, signing key and persisted grants |
| exception | Registration errors translated to HTTP problem responses |

The service uses Spring JDBC and an idempotent PostgreSQL schema. Grant state and refresh tokens are sensitive. Restrict access to the database, backups, keystore and client secrets. Before an internet-facing rollout, add login/registration throttling, email ownership verification and recovery, audited role administration, and signing-key rotation with overlapping published public keys. Use HTTPS for the deployed issuer and redirect URI. Browser sessions currently live on one Auth instance.

## Verify

With Java 21 and Docker available, run these commands from the repo root. The first builds the real downstream app. The second runs JUnit with PostgreSQL Testcontainers and starts User Service for the cross-service HTTP test.

```powershell
.\User-Service\mvnw.cmd -f User-Service\pom.xml -DskipTests package
.\auth-service\mvnw.cmd -f auth-service\pom.xml -Puser-contract verify
```

The Auth Service GitHub Actions job runs the same checks on Linux. For the executable walkthrough, read `UserIdentityIT` for customer behavior and `OAuthTestClient` for the browser redirects and code exchange.

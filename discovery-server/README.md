# CommerceHub service discovery

Eureka runs on port 8761. Auth, User, Product and Inventory register their reachable address and renew their lease. A consumer looks up a service name and then sends its HTTP request directly to an available instance. The registry dashboard and Eureka API require registry credentials. The registry itself uses no database and starts independently of Auth.

## Run on one machine

Use Java 21. From the repository root, run this in PowerShell. Choose a strong registry password and use the same value in each client terminal.

```powershell
$env:DISCOVERY_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Registry password' -AsSecureString)).Password
.\discovery-server\mvnw.cmd -f discovery-server\pom.xml spring-boot:run
```

Open the dashboard at `http://127.0.0.1:8761/` and sign in with username `registry`. For the registry health summary, open `http://127.0.0.1:8761/actuator/health`.

In each application terminal, set the two discovery variables below and start the service with its usual database and OAuth settings. The example URL uses the default registry username. URL-encode the password when building the service URL.

```powershell
$registryPassword = [System.Net.NetworkCredential]::new('', (Read-Host 'Registry password' -AsSecureString)).Password
$env:DISCOVERY_ENABLED = 'true'
$env:EUREKA_SERVICE_URL = 'http://registry:' + [Uri]::EscapeDataString($registryPassword) + '@127.0.0.1:8761/eureka/'
```

| Service ID | Local application port |
| --- | --- |
| auth-service | 9000 |
| user-service | 8081 |
| product-service | 8082 |
| inventory-service | 8083 |

Services can start in either order. Allow time for registration and registry caches to update. The dashboard displays application names in uppercase. Each process advertises its own instance ID, application address and health URL. An authenticated lookup at `GET /eureka/apps/PRODUCT-SERVICE` with `Accept: application/json` returns the Product instances. For an entry with status `UP`, call `GET /api/v1/products` on the returned instance address. Client shutdown normally cancels its registration. After an abrupt stop, Eureka uses lease expiry and self-preservation rules, so a cached address can outlive a process.

## Configuration

- Standalone service runs use the existing start commands. Enable registration and registry fetch with `DISCOVERY_ENABLED=true`. `EUREKA_SERVICE_URL` is the complete authenticated registry URL, including the trailing `/eureka/`. Keep it in the environment or a secret store.
- The registry binds to loopback by default. Configure `DISCOVERY_BIND_ADDRESS`, `DISCOVERY_PORT`, `DISCOVERY_HOSTNAME`, `DISCOVERY_USERNAME` and `DISCOVERY_PASSWORD` for the target network. Outside local development use a private network and HTTPS for registry traffic. This configuration runs one standalone registry.
- Each client can set `EUREKA_INSTANCE_HOSTNAME` to a hostname reachable by its consumers and `SPRING_APPLICATION_INSTANCE_ID` for a deployment-assigned instance ID. The default ID uses the service name and a per-instance UUID.
- Each service publishes the summary at `GET /actuator/health`. Business endpoints keep their own JWT rules. Auth's external issuer remains the configured `OIDC_ISSUER_URI`. Inventory continues to use its configured Product URL for catalog calls.

## Verify

From the repository root, the following PowerShell commands package the four applications and run the registry and platform JUnit suites. The platform test requires Docker for PostgreSQL 17. It generates its own test-only Auth keystore and starts the packaged services on loopback.

```powershell
foreach ($module in @('auth-service', 'User-Service', 'product-service', 'inventory-service')) {
    & ".\$module\mvnw.cmd" -f "$module/pom.xml" -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw "Could not package $module" }
}
.\discovery-server\mvnw.cmd -f discovery-server\pom.xml -Pdiscovery-contract verify
```

`DiscoveryServerTest` covers health, dashboard authentication and registry access. `ServiceDiscoveryIT` discovers the four running applications through Eureka, uses their advertised addresses and health URLs, and checks that a gracefully stopped Product instance disappears. The Service Discovery workflow publishes the JUnit XML reports.

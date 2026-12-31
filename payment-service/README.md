# Payment Service with Razorpay test mode

After CommerceHub checkout creates an AWAITING_PAYMENT order, the shopper can pay on a Razorpay-hosted Standard Payment Link. Payment Service owns its PostgreSQL database. Order owns the purchase total and fulfillment decision. Inventory owns the stock hold. The initial integration supports INR and USD totals that convert exactly to two decimal places. Razorpay account settings determine which currencies the merchant can collect.

```mermaid
sequenceDiagram
    actor Shopper
    participant Payment
    participant Order
    participant Razorpay
    participant Inventory
    Shopper->>Payment: Start payment for order ID (via API Gateway)
    Payment->>Order: Read owned order and amount
    Payment->>Razorpay: Find or create hosted link for order UUID
    Payment-->>Shopper: checkoutUrl
    Shopper->>Razorpay: Pay on hosted test checkout
    Razorpay->>Payment: Signed payment_link event
    Payment->>Razorpay: Fetch link and verify captured amount
    Payment->>Order: Report capture
    Order->>Inventory: Commit hold and reconcile receipt
    alt Stock committed
        Order-->>Payment: CONFIRMED
    else Stock released or expired
        Order-->>Payment: REFUND_PENDING
        Payment->>Razorpay: Full refund with stable idempotency key
        Payment->>Order: Report processed refund
    end
```

## Try a test payment

1. Switch the Razorpay Dashboard to **Test Mode**. Generate a test key pair, then configure `RAZORPAY_TEST_KEY_ID` and `RAZORPAY_TEST_KEY_SECRET` in the Payment process. The application requires a key ID starting with `rzp_test_`. Use a dedicated test account with Payment Links enabled. Normal refund idempotency is available for India and Malaysia. [Payment Links API](https://razorpay.com/docs/api/payments/payment-links) · [Refund API](https://razorpay.com/docs/api/refunds/create-normal)
2. In the test dashboard create a webhook for the public HTTPS gateway URL ending in `/webhooks/v1/razorpay`. Subscribe to `payment_link.paid`, `payment_link.cancelled` and `payment_link.expired`. Set a separate webhook secret and configure the same value in Payment as `RAZORPAY_WEBHOOK_SECRET`. For local development, Razorpay needs a reachable URL for webhook delivery. Scheduled reconciliation also discovers gateway changes by polling. [Webhook setup and validation](https://razorpay.com/docs/webhooks/validate-test)
3. Configure two distinct OAuth secrets. Set `AUTH_PAYMENT_WEB_CLIENT_SECRET` in Auth and your trusted storefront client. Set `PAYMENT_ORDER_CLIENT_SECRET` in Auth and Payment. Follow the existing [Auth setup](../auth-service/README.md) and start the remaining CommerceHub services with the same issuer. For gateway routing, enable discovery on each backend and configure its authenticated Eureka URL.
4. From the repository root, run `docker compose run --rm payment-db-init`. Start Payment with Java 21, the credentials above and `OIDC_ISSUER_URI`. In PowerShell run `.\payment-service\mvnw.cmd -f payment-service/pom.xml spring-boot:run`. Payment listens on 8086. Standalone mode uses Order on localhost:8085.
5. [Check out a stocked cart](../order-service/README.md) and copy its order ID. Sign in through the Auth authorization-code flow with client `commercehub-web-payment-service` and scope `payments.self`. Use that access token for the following calls through the gateway.

```powershell
$payment = "http://localhost:8080/api/v1/payments/orders/$orderId"
$headers = @{ Authorization = "Bearer $paymentAccessToken" }
$attempt = Invoke-RestMethod $payment -Method Post -Headers $headers
$attempt
```

6. Open `checkoutUrl` in a browser when the state is OPEN and use Razorpay's test payment options. A 202 means creation is pending. Poll `Invoke-RestMethod $payment -Headers $headers` until the URL is available or the attempt closes. After testing payment, poll that same endpoint for CONFIRMED and use the Order token to read the confirmed order. The API returns `amountMinor` (for example 4250 for INR 42.50).

## Retries and settlement

POST uses the order UUID as the business key. Repeated requests for the same order return the same attempt. The start request has no amount field. Payment validates the stored quote and converts to minor units exactly. A pre-payment order conflict gives 409, and an unsupported currency or unrepresentable total gives 422. GET is an owner-scoped read of persisted state.

The adapter searches by the unique `reference_id` before creation so a lost POST response can be recovered. Razorpay requires at least 15 minutes for a new link expiry. Payment stops returning the URL when the CommerceHub hold expires and requests cancellation of an open link. A failed individual checkout attempt may still be retried on that link. A verified terminal unpaid link causes Order to release the hold.

The webhook verifies HMAC-SHA256 over the original request bytes using the webhook secret. A database event ID deduplicates notifications. Notifications wake a worker that fetches the authoritative link and checks the reference, currency, expected amount, and single full capture. Background polling covers interrupted delivery. Short renewable-work delays and expiring database leases support restart recovery. Remote commands use provider or Inventory idempotency, and a lease token fences local writes.

Order checks the final Inventory receipt before confirming fulfillment. A lost stock-commit response can be replayed. A capture against released stock enters REFUND_REQUIRED. Payment requests a full normal refund with `X-Refund-Idempotency` set to the order UUID and polls its provider refund ID. REFUNDED indicates Razorpay reported a processed refund and Order acknowledged it. REFUND_FAILED requires operator investigation of the recorded refund ID.

## Verification

Run `.\payment-service\mvnw.cmd -f payment-service/pom.xml verify` with Docker and Java 21. The JUnit suite uses PostgreSQL Testcontainers to exercise ownership, retries, reconciliation without a webhook, and a worker restart during a late capture. Provider adapter tests also cover link cancellation at hold expiry, capture amount mismatches, and pending, processed and failed refunds.

The [gateway contract](../api-gateway/README.md#verify) runs the packaged services with a Java HTTP fixture for Razorpay. Two shoppers compete for the last four units. A cancellation releases the winning order's stock. A late capture then triggers a full refund. The fixture loses the first link and refund responses so the test can verify recovery with the same reference and refund key. A second checkout purchases the four units and reaches CONFIRMED. The dashboard walkthrough above covers checkout and webhook delivery on the merchant's Razorpay test account.

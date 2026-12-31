# Notification Service

CommerceHub sends one order-confirmation email after Inventory commits stock and one refund email after Order acknowledges a processed refund. This Java 21 Spring Boot worker owns `commercehub_notification_db`. Its only HTTP endpoint is `GET /actuator/health` on port 8087.

## Follow an order

1. Order records the accepted payment outcome and an outbox row in one PostgreSQL statement. A repeated settlement and an intermediate refund produce no new message.
2. The relay locks a pending row, publishes its JSON envelope to `order-events` with the order UUID as the Kafka key, then records the broker acknowledgement. A broker outage leaves the row pending. A crash after acknowledgement can publish the same event ID again.
3. Consumer group `commercehub-notification-v1` saves a delivery in PostgreSQL before committing the Kafka offset. Unique constraints on event ID and order/type suppress duplicates, including concurrent replays. The version 1 envelope contains `eventId`, `type` (OrderConfirmed or OrderRefunded), `orderId`, `issuer`, `accountId` and `occurredAt`. Email addresses and payment details stay out of Kafka.
4. A worker claims the delivery and uses OAuth client credentials to read the account email from Auth. Auth checks the token issuer, audience, machine identity and scope. The gateway has no route to this lookup.
5. The worker opens SMTP, records the handoff in PostgreSQL, submits the message and saves the acknowledgement. `SENT` means the SMTP server accepted the message. The `X-CommerceHub-Event-Id` header ties the email to its delivery record.

## Run locally

From the repository root with Docker and Java 21, start the local broker and mailbox and create the topics and service database. These commands can be repeated.

```powershell
docker compose up -d --wait postgres kafka mailpit
docker compose run --rm kafka-init
docker compose run --rm notification-db-init
```

Set `NOTIFICATION_AUTH_CLIENT_SECRET` in **both Auth and Notification** to the same dedicated 16–72 character secret, distinct from other client secrets. Set `OIDC_ISSUER_URI` in Notification to the exact Auth issuer, normally `http://localhost:9000`. Restart Auth to register the machine client. Start Order and the checkout services using the [payment walkthrough](../payment-service/README.md), then launch Notification in a separate terminal.

```powershell
.\notification-service\mvnw.cmd -f notification-service/pom.xml spring-boot:run
```

Complete a funded test checkout and open the [local Mailpit inbox](http://localhost:8025). You can also stop Notification before completing checkout and restart it afterwards. Kafka retains the event and the consumer resumes from its committed offset. Existing purchases finalized before deploying the outbox have no historical event.

Both services use `KAFKA_BOOTSTRAP_SERVERS` (default `localhost:9092` from the host). Containers on the Compose network use `kafka:29092`. The local broker is single-node and bound to loopback. For a shared environment configure replicated topics, authenticated encrypted listeners and topic ACLs for the two service identities. Keep both topics at the same partition count. Provision production SMTP credentials, sender domain and TLS using `SMTP_HOST`, `SMTP_PORT`, `SMTP_AUTH`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_STARTTLS` and `NOTIFICATION_FROM`. Mailpit captures local mail only.

## Inspect and recover a delivery

```sql
SELECT event_id, order_id, event_type, status, attempts, reason, accepted_at
FROM notifications ORDER BY occurred_at DESC LIMIT 20;
```

| Observation | Recovery |
| --- | --- |
| Unpublished order outbox row | Restore Kafka or the topic ACL. The relay retries. If an acknowledged record has expired from Kafka, an operator can clear `published_at` for that event to replay its original ID. |
| Invalid, unsupported or wrong-issuer event | Inspect `order-events.DLT`. Correct the producer or consumer contract before replaying. Database outages keep the Kafka record unacknowledged and retry it. |
| `PENDING` after preparation failed | Recipient lookup and pre-send SMTP failures back off exponentially. After eight unsuccessful preparations the row becomes `FAILED`. Correct the underlying issue and reset that row to `PENDING`, with attempts zero, lease null and next attempt now. |
| `UNCERTAIN` | SMTP may already have accepted the email. Check the relay logs or mailbox for the event ID and ensure the old worker has stopped. Record `SENT` on confirmed acceptance. Requeue only after confirming there was no acceptance. |
| `SENT` | The notification history and duplicate keys are retained. Monitor bounces separately at the mail relay. |

Monitor oldest unpublished event, Kafka consumer lag, dead-letter volume and the counts of failed or uncertain deliveries. Broker retention should cover the maximum planned downtime.

## Verify

```powershell
.\notification-service\mvnw.cmd -f notification-service/pom.xml verify
.\order-service\mvnw.cmd -f order-service/pom.xml verify
```

The [gateway CI workflow](../.github/workflows/api-gateway.yml) packages the services and runs a JUnit storefront test with Kafka, PostgreSQL, Redis and Mailpit. It stops Notification, completes a refund and a successful checkout, restarts the worker and verifies the destination, subject and order ID of both emails. It republishes the same outbox records and checks the mailbox still contains two messages. A malformed record must reach the dead-letter topic.

The [notification workflow](../.github/workflows/notification-service.yml) also tests lease recovery, bounded retries and uncertain SMTP handoffs. The Auth tests cover access to the internal recipient lookup. The Order tests verify atomic rollback and event creation only on accepted transitions.

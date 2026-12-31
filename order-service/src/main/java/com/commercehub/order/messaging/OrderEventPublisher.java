package com.commercehub.order.messaging;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderEventPublisher {
    private record PendingEvent(UUID id, String key, String payload) {}

    private final JdbcClient db;
    private final KafkaTemplate<String, String> kafka;
    private final String topic;

    public OrderEventPublisher(JdbcClient db, KafkaTemplate<String, String> kafka,
                               @Value("${commercehub.kafka.order-topic:order-events}") String topic) {
        this.db = db;
        this.kafka = kafka;
        this.topic = topic;
    }

    @Transactional
    public boolean publishNext() {
        var pending = db.sql("""
                SELECT e.event_id, e.order_id::text AS key, json_build_object(
                    'version', 1, 'eventId', e.event_id, 'type', e.event_type,
                    'orderId', e.order_id, 'issuer', o.issuer, 'accountId', o.subject,
                    'occurredAt', e.occurred_at)::text AS payload
                FROM order_outbox e JOIN orders o ON o.id=e.order_id
                WHERE e.published_at IS NULL ORDER BY e.occurred_at, e.event_id
                LIMIT 1 FOR UPDATE OF e SKIP LOCKED
                """).query((row, i) -> new PendingEvent(row.getObject("event_id", UUID.class),
                        row.getString("key"), row.getString("payload"))).optional();
        if (pending.isEmpty()) return false;
        var event = pending.get();
        try {
            kafka.send(topic, event.key(), event.payload()).get(7, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Outbox publisher interrupted", interrupted);
        } catch (ExecutionException | TimeoutException unavailable) {
            throw new IllegalStateException("Kafka did not acknowledge order event " + event.id(), unavailable);
        }
        db.sql("UPDATE order_outbox SET published_at=now() WHERE event_id=?").param(event.id()).update();
        return true;
    }
}

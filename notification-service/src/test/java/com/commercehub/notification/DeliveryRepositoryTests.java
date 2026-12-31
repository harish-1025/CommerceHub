package com.commercehub.notification;

import java.time.Instant;
import java.util.UUID;
import com.commercehub.notification.entity.OrderEvent;
import com.commercehub.notification.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class DeliveryRepositoryTests {
    @Container static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
    private final JdbcClient db;
    private final NotificationRepository notifications;
    private final OrderEvent event = new OrderEvent(1, UUID.randomUUID(), OrderEvent.Kind.OrderConfirmed,
            UUID.randomUUID(), "issuer", UUID.randomUUID(), Instant.now());

    DeliveryRepositoryTests() {
        var source = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
        db = JdbcClient.create(source);
        notifications = new NotificationRepository(db);
        notifications.enqueue(event);
    }

    @Test
    void redeliveryAndAnExpiredLeaseCannotSendTwoMessages() {
        notifications.enqueue(event);
        var first = notifications.claim().orElseThrow();
        assertThat(notifications.claim()).isEmpty();
        expire();
        var replacement = notifications.claim().orElseThrow();
        assertThat(notifications.beginSend(first)).isFalse();
        assertThat(notifications.beginSend(replacement)).isTrue();
        notifications.accepted(replacement);
        notifications.enqueue(event);
        assertThat(notifications.claim()).isEmpty();
        assertThat(status()).isEqualTo("SENT");
    }

    @Test
    void anInterruptedSmtpHandoffRequiresReconciliation() {
        var item = notifications.claim().orElseThrow();
        assertThat(notifications.beginSend(item)).isTrue();
        expire();
        notifications.recoverInterruptedSends();
        assertThat(status()).isEqualTo("UNCERTAIN");
        assertThat(notifications.claim()).isEmpty();
    }

    @Test
    void preparationFailureRetriesBeforeQuarantiningAnUndeliverableMessage() {
        for (int i = 0; i < 8; i++) {
            var item = notifications.claim().orElseThrow();
            notifications.retryPreparation(item);
            assertThat(notifications.claim()).isEmpty();
            expire();
        }
        assertThat(status()).isEqualTo("FAILED");
        assertThat(notifications.claim()).isEmpty();
    }

    private void expire() {
        db.sql("UPDATE notifications SET next_attempt_at=now() WHERE event_id=?").param(event.eventId()).update();
    }

    private String status() {
        return db.sql("SELECT status FROM notifications WHERE event_id=?").param(event.eventId()).query(String.class).single();
    }
}

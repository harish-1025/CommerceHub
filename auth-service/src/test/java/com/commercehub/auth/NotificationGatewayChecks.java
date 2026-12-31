package com.commercehub.auth;

import java.net.ConnectException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static com.commercehub.auth.OAuthTestClient.body;
import static org.assertj.core.api.Assertions.assertThat;

final class NotificationGatewayChecks {
    record Expected(String email, String confirmedOrder, String refundedOrder) {}

    private static final String TOPIC = "order-events";
    private final String brokers;
    private final String mailbox;
    private final PostgreSQLContainer db;
    private final OAuthTestClient http = new OAuthTestClient();

    NotificationGatewayChecks(String brokers, GenericContainer<?> mailpit, PostgreSQLContainer db) {
        this.brokers = brokers;
        this.mailbox = "http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025) + "/api/v1";
        this.db = db;
    }

    void startThenStop(Map<String, String> env) throws Exception {
        try (var admin = Admin.create(Map.of("bootstrap.servers", brokers))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 1, (short) 1), new NewTopic(TOPIC + ".DLT", 1, (short) 1)))
                    .all().get(30, TimeUnit.SECONDS);
        }
        int port = AuthServerFixture.availablePort();
        env.put("SERVER_PORT", Integer.toString(port));
        try (var service = GatewayProcess.start("notification-service", env)) {
            await("notification-service startup", () -> {
                service.checkRunning();
                try {
                    var health = http.json("GET", "http://127.0.0.1:" + port + "/actuator/health", null, null);
                    return health.statusCode() == 200 && "UP".equals(body(health, 200).required("status").asString());
                } catch (ConnectException starting) {
                    return false;
                }
            });
        }
    }

    void verifyQueuedWhileOffline() throws Exception {
        assertThat(sql("orders", "SELECT event_type FROM order_outbox WHERE published_at IS NULL ORDER BY event_type").lines().toList())
                .containsExactly("OrderConfirmed", "OrderRefunded");
        assertThat(sql("notifications", "SELECT count(*) FROM notifications")).isEqualTo("0");
    }

    void restartAndVerify(Map<String, String> env, Expected expected) throws Exception {
        await("two published order outcomes", () -> published() == 2);
        assertThat(body(http.json("GET", mailbox + "/messages", null, null), 200).required("total").asInt()).isZero();
        try (var service = GatewayProcess.start("notification-service", env)) {
            await("SMTP acceptance for both orders", () -> {
                service.checkRunning();
                return sql("notifications", "SELECT count(*) FROM notifications WHERE status='SENT'").equals("2");
            });
            // Recreate the publish-ack/DB-commit crash window using the original events and IDs.
            sql("orders", "UPDATE order_outbox SET published_at=NULL");
            await("outbox replay", () -> published() == 2);
            verifyDeadLetterAfterReplay();
            assertThat(sql("notifications", "SELECT count(*) FROM notifications")).isEqualTo("2");

            var inbox = body(http.json("GET", mailbox + "/messages", null, null), 200);
            assertThat(inbox.required("total").asInt()).isEqualTo(2);
            var subjects = new java.util.HashSet<String>();
            for (var item : inbox.required("messages")) {
                assertThat(item.at("/To/0/Address").asString()).isEqualTo(expected.email());
                String subject = item.required("Subject").asString();
                subjects.add(subject);
                var mail = body(http.json("GET", mailbox + "/message/" + item.required("ID").asString(), null, null), 200);
                String order = subject.endsWith("confirmed") ? expected.confirmedOrder() : expected.refundedOrder();
                assertThat(mail.required("Text").asString()).contains(order);
            }
            assertThat(subjects).isEqualTo(Set.of("CommerceHub order confirmed", "CommerceHub order refunded"));
        }
    }

    private void verifyDeadLetterAfterReplay() throws Exception {
        var settings = new Properties();
        settings.put("bootstrap.servers", brokers);
        settings.put("enable.auto.commit", "false");
        var partition = new TopicPartition(TOPIC + ".DLT", 0);
        try (var producer = new KafkaProducer<String, String>(Map.of("bootstrap.servers", brokers),
                     new StringSerializer(), new StringSerializer());
             var consumer = new KafkaConsumer<String, String>(settings, new StringDeserializer(), new StringDeserializer())) {
            consumer.assign(List.of(partition));
            consumer.seekToBeginning(List.of(partition));
            producer.send(new ProducerRecord<>(TOPIC, "invalid", "malformed fixture")).get(10, TimeUnit.SECONDS);
            await("malformed event in the dead-letter topic", () ->
                    consumer.poll(Duration.ofSeconds(1)).records(partition).stream()
                            .anyMatch(record -> "malformed fixture".equals(record.value())));
        }
    }

    private int published() throws Exception {
        return Integer.parseInt(sql("orders", "SELECT count(*) FROM order_outbox WHERE published_at IS NOT NULL"));
    }

    private String sql(String database, String statement) throws Exception {
        var result = db.execInContainer("psql", "-U", db.getUsername(), "-d", database, "-At",
                "-v", "ON_ERROR_STOP=1", "-c", statement);
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
        return result.getStdout().strip();
    }

    private void await(String description, Callable<Boolean> ready) throws Exception {
        var deadline = Instant.now().plusSeconds(90);
        while (!ready.call()) {
            assertThat(Instant.now()).as(description).isBefore(deadline);
            Thread.sleep(500);
        }
    }
}

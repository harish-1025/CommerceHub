package com.commercehub.notification.messaging;

import com.commercehub.notification.entity.OrderEvent;
import com.commercehub.notification.repository.NotificationRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class OrderEventListener {
    static class InvalidEvent extends RuntimeException {
        InvalidEvent() { super("Unsupported or malformed order event"); }
    }

    private final ObjectMapper json;
    private final NotificationRepository notifications;
    private final String issuer;

    public OrderEventListener(ObjectMapper json, NotificationRepository notifications,
                              @Value("${notification.issuer}") String issuer) {
        this.json = json;
        this.notifications = notifications;
        this.issuer = issuer;
    }

    @KafkaListener(topics = "${commercehub.kafka.order-topic:order-events}")
    public void receive(ConsumerRecord<String, String> record) {
        if (record.value() == null) throw new InvalidEvent();
        OrderEvent event;
        try {
            event = json.readValue(record.value(), OrderEvent.class);
        } catch (JacksonException invalid) {
            throw new InvalidEvent();
        }
        if (event == null || !event.matches(issuer, record.key())) throw new InvalidEvent();
        notifications.enqueue(event);
    }
}

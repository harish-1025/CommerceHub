package com.commercehub.order.messaging;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "order.outbox-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {
    private final OrderEventPublisher publisher;

    public OutboxRelay(OrderEventPublisher publisher) { this.publisher = publisher; }

    @Scheduled(fixedDelayString = "${order.outbox-delay:2s}")
    public void publish() {
        for (int i = 0; i < 25; i++) {
            if (!publisher.publishNext()) return;
        }
    }
}

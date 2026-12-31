package com.commercehub.notification.service;

import com.commercehub.notification.client.RecipientClient;
import com.commercehub.notification.entity.Delivery;
import com.commercehub.notification.mail.OrderEmailSender;
import com.commercehub.notification.repository.NotificationRepository;
import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class DeliveryWorker {
    private static final Logger log = LoggerFactory.getLogger(DeliveryWorker.class);
    private final NotificationRepository notifications;
    private final RecipientClient recipients;
    private final OrderEmailSender sender;

    public DeliveryWorker(NotificationRepository notifications, RecipientClient recipients, OrderEmailSender sender) {
        this.notifications = notifications;
        this.recipients = recipients;
        this.sender = sender;
    }

    @Scheduled(fixedDelayString = "${notification.delivery-delay:2s}")
    public void deliver() {
        notifications.recoverInterruptedSends();
        for (int i = 0; i < 25; i++) {
            var delivery = notifications.claim();
            if (delivery.isEmpty()) return;
            send(delivery.get());
        }
    }

    private void send(Delivery delivery) {
        OrderEmailSender.PreparedEmail email;
        try {
            email = sender.prepare(delivery, recipients.email(delivery.accountId()));
        } catch (RuntimeException | MessagingException unavailable) {
            notifications.retryPreparation(delivery);
            log.warn("Could not prepare notification {} ({})", delivery.eventId(), unavailable.getClass().getSimpleName());
            return;
        }

        try (email) {
            if (!notifications.beginSend(delivery)) return;
            try {
                email.submit();
            } catch (MessagingException ambiguous) {
                notifications.uncertain(delivery);
                log.warn("SMTP acceptance unknown for notification {}", delivery.eventId());
                return;
            }
            notifications.accepted(delivery);
        }
    }
}

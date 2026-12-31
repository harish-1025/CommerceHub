package com.commercehub.notification.mail;

import java.nio.charset.StandardCharsets;
import com.commercehub.notification.entity.Delivery;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

@Component
public class OrderEmailSender {
    private final JavaMailSenderImpl mail;
    private final String from;

    public OrderEmailSender(JavaMailSenderImpl mail, @Value("${notification.from}") String from) {
        this.mail = mail;
        this.from = from;
    }

    public PreparedEmail prepare(Delivery d, String recipient) throws MessagingException {
        var message = mail.createMimeMessage();
        message.setFrom(new InternetAddress(from, true));
        message.setRecipient(Message.RecipientType.TO, new InternetAddress(recipient, true));
        String outcome = switch (d.kind()) {
            case OrderConfirmed -> "confirmed";
            case OrderRefunded -> "refunded";
        };
        message.setSubject("CommerceHub order " + outcome);
        message.setText("Your CommerceHub order " + d.orderId() + " has been " + outcome + ".", StandardCharsets.UTF_8.name());
        message.setHeader("X-CommerceHub-Event-Id", d.eventId().toString());
        message.saveChanges();
        var transport = mail.getSession().getTransport("smtp");
        var prepared = new PreparedEmail(transport, message);
        try {
            transport.connect(mail.getHost(), mail.getPort(), mail.getUsername(), mail.getPassword());
            return prepared;
        } catch (MessagingException error) {
            prepared.close();
            throw error;
        }
    }

    public record PreparedEmail(Transport transport, MimeMessage message) implements AutoCloseable {
        public void submit() throws MessagingException {
            transport.sendMessage(message, message.getAllRecipients());
        }

        @Override
        public void close() {
            try {
                transport.close();
            } catch (MessagingException ignored) {
                // Closing an SMTP session does not change the earlier DATA acknowledgement.
            }
        }
    }
}

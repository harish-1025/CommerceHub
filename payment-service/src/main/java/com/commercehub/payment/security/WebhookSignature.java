package com.commercehub.payment.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.commercehub.payment.config.RazorpaySettings;
import org.springframework.stereotype.Component;

@Component
public class WebhookSignature {
    private final SecretKeySpec key;
    public WebhookSignature(RazorpaySettings settings) {
        key = new SecretKeySpec(settings.webhookSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public boolean valid(byte[] payload, String signature) {
        if (signature == null || signature.length() != 64) return false;
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return MessageDigest.isEqual(mac.doFinal(payload), HexFormat.of().parseHex(signature));
        } catch (IllegalArgumentException malformed) {
            return false;
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("Webhook verification unavailable", unavailable);
        }
    }
}

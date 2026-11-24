package tz.com.microfinace.payment.services;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tz.com.microfinace.keySecrets.services.IntegrationSecrets;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/** Signs messages to the rail and checks the rail's signatures (HMAC-SHA256 with the secret kept in Vault as "payment-rail"). */
@Component
@RequiredArgsConstructor
public class RailSigner {
    static final String PROVIDER = "payment-rail";
    private final IntegrationSecrets secrets;

    public String sign(UUID tenantId, String body) {
        return hmac(secrets.read(tenantId, PROVIDER, "sign a payment message").get("sharedSecret"), body);
    }

    public boolean verify(UUID tenantId, String body, String signature) {
        if (signature == null) return false;
        String expected = hmac(secrets.read(tenantId, PROVIDER, "verify a scheme message").get("sharedSecret"), body);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.trim().getBytes(StandardCharsets.UTF_8));
    }

    static String hmac(String secret, String body) {
        if (secret == null || secret.isBlank()) throw new IllegalStateException("The payment-rail secret is not set");
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(m.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

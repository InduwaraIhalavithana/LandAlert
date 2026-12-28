package lk.warnings.alert;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;

/**
 * The key that proves to the push services that an alert is from us (VAPID, RFC 8292). It is worked out from the random text PUSH_KEY, so
 * that one is made like every other secret. With another text every device has to turn alerts on again.
 */
@Component
class PushKey {
    private final ECPrivateKey secret;
    private final String open;

    PushKey(@Value("${app.push-key}") String text) {
        if (text.strip().length() < 20) throw new IllegalStateException("PUSH_KEY needs at least 20 random characters.");
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(("LandAlert push key:" + text.strip()).getBytes(StandardCharsets.UTF_8));
            BigInteger number = new BigInteger(1, hash).mod(P256.ORDER.subtract(BigInteger.ONE)).add(BigInteger.ONE);
            secret = (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(number, P256.CURVE));
            ECPoint point = P256.times(number);
            open = P256.text(P256.bytes(point));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    ECPrivateKey secret() {
        return secret;
    }

    /** For the browser, which gives it to its push service. Not a secret. */
    String open() {
        return open;
    }
}

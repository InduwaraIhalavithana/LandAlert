package lk.warnings.alert;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends one message to one browser: encrypted so that only that browser can read it (RFC 8291 and 8188) and signed by us (RFC 8292).
 * All of it is in Java itself. The examples in these standards are the tests.
 */
@Component
class WebPush {
    /** {@code status} is 0 when no answer came: the message may or may not have arrived. */
    record Answer(int status, Duration retryAfter) {}

    private static final int RECORD = 4096, TAG_BITS = 128;
    private static final Duration PATIENCE = Duration.ofSeconds(10), SIGNED_FOR = Duration.ofHours(12);
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Never follows a redirect: it could lead to an address that is not on our list. */
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(5)).build();
    private final PushKey key;
    private final String contact;

    WebPush(PushKey key, @Value("${app.push-contact}") String contact) {
        this.key = key;
        this.contact = contact;
    }

    /** {@code topic}: a newer message of the same topic replaces one that the push service still holds for a phone that is off. */
    Answer send(String endpoint, String browserKey, String secret, String text, Duration life, String topic) throws InterruptedException {
        URI uri = URI.create(endpoint);
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(PATIENCE)
            .header("Authorization", "vapid t=" + token(uri.getScheme() + "://" + uri.getRawAuthority(), Instant.now().plus(SIGNED_FOR)) + ", k=" + key.open())
            .header("Content-Type", "application/octet-stream").header("Content-Encoding", "aes128gcm")
            .header("TTL", String.valueOf(Math.max(0, life.toSeconds()))).header("Urgency", "high").header("Topic", topic)
            .POST(HttpRequest.BodyPublishers.ofByteArray(encrypted(text.getBytes(StandardCharsets.UTF_8), P256.key(P256.bytes(browserKey)), P256.bytes(secret))))
            .build();
        CompletableFuture<HttpResponse<Void>> answer = http.sendAsync(request, HttpResponse.BodyHandlers.discarding());
        try {
            // Also for an answer that begins and never ends, which the time limit of the request itself does not cover.
            HttpResponse<Void> got = answer.get(PATIENCE.toSeconds() + 1, TimeUnit.SECONDS);
            return new Answer(got.statusCode(), got.headers().firstValue("Retry-After").filter(v -> v.matches("\\d{1,6}"))
                .map(v -> Duration.ofSeconds(Long.parseLong(v))).orElse(Duration.ZERO));
        } catch (ExecutionException | TimeoutException e) {
            answer.cancel(true);
            return new Answer(0, Duration.ZERO);
        }
    }

    /** Says to this push service only, and for some hours only, that the message is ours. */
    String token(String audience, Instant until) {
        String head = P256.text("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        String body = P256.text(("{\"aud\":\"" + audience + "\",\"exp\":" + until.getEpochSecond() + ",\"sub\":\"" + contact + "\"}").getBytes(StandardCharsets.UTF_8));
        try {
            Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
            signature.initSign(key.secret());
            signature.update((head + "." + body).getBytes(StandardCharsets.US_ASCII));
            return head + "." + body + "." + P256.text(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] encrypted(byte[] text, ECPublicKey browser, byte[] secret) {
        try {
            var maker = KeyPairGenerator.getInstance("EC");
            maker.initialize(P256.CURVE, RANDOM);
            byte[] salt = new byte[16];
            RANDOM.nextBytes(salt);
            return encrypted(text, browser, secret, maker.generateKeyPair(), salt);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code once}: a pair of keys for this one message. The names are those of RFC 8291. */
    static byte[] encrypted(byte[] text, ECPublicKey browser, byte[] secret, KeyPair once, byte[] salt) throws GeneralSecurityException {
        byte[] theirs = P256.bytes(browser.getW()), ours = P256.bytes(((ECPublicKey) once.getPublic()).getW());
        if (text.length > RECORD - ours.length - 21 - 1 - TAG_BITS / 8) throw new IllegalArgumentException("Too long for one message");
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(once.getPrivate());
        agreement.doPhase(browser, true);
        byte[] first = expand(hmac(secret, agreement.generateSecret()), joined("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), theirs, ours), 32);
        byte[] both = hmac(salt, first);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(expand(both, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), 16), "AES"),
            new GCMParameterSpec(TAG_BITS, expand(both, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), 12)));
        byte[] closed = cipher.doFinal(joined(text, new byte[] {2}));   // 2: this is the last part
        return ByteBuffer.allocate(21 + ours.length + closed.length).put(salt).putInt(RECORD).put((byte) ours.length).put(ours).put(closed).array();
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    /** HKDF, for at most 32 bytes. */
    private static byte[] expand(byte[] key, byte[] info, int length) throws GeneralSecurityException {
        return Arrays.copyOf(hmac(key, joined(info, new byte[] {1})), length);
    }

    private static byte[] joined(byte[]... parts) {
        ByteBuffer all = ByteBuffer.allocate(Arrays.stream(parts).mapToInt(p -> p.length).sum());
        for (byte[] part : parts) all.put(part);
        return all.array();
    }
}

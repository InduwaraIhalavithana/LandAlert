package lk.warnings;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/**
 * A push service on this computer, and the browser behind it: it opens the messages with the browser's own key, like a real one does. That
 * is written here a second time on purpose, from the standard and not from our own code.
 */
public final class FakePush {
    /** The browser in the example of RFC 8291: its public key is {@link Visitor#BROWSER_KEY}. */
    private static final String OWN_KEY = "q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94";
    public static final String SECRET = "BTBZMqHH6r4Tts7J_aSIgg";
    /** Hangs up without an answer. */
    public static final int NO_ANSWER = 0;

    public record Got(String path, Map<String, List<String>> headers, String text) {
        public String header(String name) {
            return headers.entrySet().stream().filter(h -> h.getKey().equalsIgnoreCase(name)).map(h -> h.getValue().get(0)).findFirst().orElse(null);
        }
    }

    private final HttpServer server;
    private final List<Got> all = new CopyOnWriteArrayList<>();
    private final Map<String, Queue<Integer>> answers = new ConcurrentHashMap<>();
    private volatile long delay;

    public FakePush() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "fake-push");
            t.setDaemon(true);
            return t;
        }));
        server.createContext("/", this::take);
        server.start();
    }

    public String address() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** The next answers for this device; after them it is 201 again. */
    public void answer(String endpoint, Integer... status) {
        answers.put(endpoint.substring(address().length()), new ArrayDeque<>(List.of(status)));
    }

    public void delay(long millis) {
        delay = millis;
    }

    /** What this device got, oldest first. Also what was answered with an error. */
    public List<Got> at(String endpoint) {
        return all.stream().filter(g -> address().concat(g.path()).equals(endpoint)).toList();
    }

    private void take(HttpExchange exchange) throws IOException {
        try (exchange) {
            byte[] body = exchange.getRequestBody().readAllBytes();
            String path = exchange.getRequestURI().getPath();
            Queue<Integer> next = answers.get(path);
            Integer status = next == null ? null : next.poll();
            all.add(new Got(path, Map.copyOf(exchange.getRequestHeaders()), opened(body)));
            if (delay > 0) Thread.sleep(delay);
            if (status != null && status == NO_ANSWER) return;
            if (status != null && status == 429) exchange.getResponseHeaders().add("Retry-After", "120");
            if (status != null && status == 307) exchange.getResponseHeaders().add("Location", address() + "/redirected");
            exchange.sendResponseHeaders(status == null ? 201 : status, -1);
        } catch (GeneralSecurityException e) {
            all.add(new Got(exchange.getRequestURI().getPath(), Map.of(), "CANNOT BE OPENED: " + e));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String opened(byte[] body) throws GeneralSecurityException {
        ByteBuffer in = ByteBuffer.wrap(body);
        byte[] salt = new byte[16], sender = new byte[65];
        in.get(salt);
        if (in.getInt() != 4096 || in.get() != 65) throw new GeneralSecurityException("Wrong start");
        in.get(sender);
        byte[] closed = new byte[in.remaining()];
        in.get(closed);
        var keys = KeyFactory.getInstance("EC");
        ECPublicKey own = (ECPublicKey) keys.generatePublic(new ECPublicKeySpec(point(bytes(Visitor.BROWSER_KEY)), curve()));
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(keys.generatePrivate(new ECPrivateKeySpec(new BigInteger(1, bytes(OWN_KEY)), own.getParams())));
        agreement.doPhase(keys.generatePublic(new ECPublicKeySpec(point(sender), own.getParams())), true);
        ByteBuffer info = ByteBuffer.allocate(14 + 65 + 65 + 1).put("WebPush: info\0".getBytes(StandardCharsets.US_ASCII)).put(bytes(Visitor.BROWSER_KEY)).put(sender).put((byte) 1);
        byte[] key = hmac(salt, hmac(hmac(bytes(SECRET), agreement.generateSecret()), info.array()));
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Arrays.copyOf(hmac(key, "Content-Encoding: aes128gcm\0\1".getBytes(StandardCharsets.US_ASCII)), 16), "AES"),
            new GCMParameterSpec(128, Arrays.copyOf(hmac(key, "Content-Encoding: nonce\0\1".getBytes(StandardCharsets.US_ASCII)), 12)));
        byte[] text = cipher.doFinal(closed);
        if (text[text.length - 1] != 2) throw new GeneralSecurityException("Wrong end");
        return new String(text, 0, text.length - 1, StandardCharsets.UTF_8);
    }

    private static java.security.spec.ECParameterSpec curve() throws GeneralSecurityException {
        var parameters = java.security.AlgorithmParameters.getInstance("EC");
        try {
            parameters.init(new java.security.spec.ECGenParameterSpec("secp256r1"));
            return parameters.getParameterSpec(java.security.spec.ECParameterSpec.class);
        } catch (java.security.spec.InvalidParameterSpecException e) {
            throw new GeneralSecurityException(e);
        }
    }

    private static ECPoint point(byte[] key) {
        return new ECPoint(new BigInteger(1, key, 1, 32), new BigInteger(1, key, 33, 32));
    }

    private static byte[] bytes(String text) {
        return Base64.getUrlDecoder().decode(text);
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }
}

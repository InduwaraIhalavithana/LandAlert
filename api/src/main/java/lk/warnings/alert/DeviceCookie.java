package lk.warnings.alert;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Tells which device a browser is, so that signing out can stop its alerts, also after the session it was turned on in has run out.
 * It opens nothing by itself: every question also asks who is signed in. The database holds only its hash.
 */
@Component
class DeviceCookie {
    private static final String NAME = "DEVICE";
    /** The longest a browser keeps a cookie. It starts again whenever the page asks about this device. */
    private static final Duration AGE = Duration.ofDays(400);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final boolean secure;

    DeviceCookie(@Value("${server.servlet.session.cookie.secure}") boolean secure) {
        this.secure = secure;
    }

    static Optional<String> of(HttpServletRequest request) {
        Cookie[] all = request.getCookies();
        return all == null ? Optional.empty()
            : Arrays.stream(all).filter(c -> NAME.equals(c.getName()) && c.getValue().matches("[A-Za-z0-9_-]{43}")).map(Cookie::getValue).findFirst();
    }

    static String made() {
        byte[] some = new byte[32];
        RANDOM.nextBytes(some);
        return P256.text(some);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    void give(String token, HttpServletResponse response) {
        send(token, AGE, response);
    }

    void takeBack(HttpServletResponse response) {
        send("", Duration.ZERO, response);
    }

    private void send(String token, Duration age, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(NAME, token).path("/api/v1").maxAge(age).httpOnly(true).secure(secure).sameSite("Lax").build().toString());
    }
}

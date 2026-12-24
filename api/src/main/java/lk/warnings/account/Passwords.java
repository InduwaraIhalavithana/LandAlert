package lk.warnings.account;

import lk.warnings.web.Refused;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/** What a new password must be. Length matters most, so there are no rules about capitals or symbols. */
final class Passwords {
    static final int MIN_CHARACTERS = 10;
    /** bcrypt reads no more than this. A Sinhala or Tamil letter takes 3 bytes. */
    static final int MAX_BYTES = 72;
    private static final Set<String> COMMON = Set.of("1234567890", "0123456789", "0987654321", "12345678910", "123456789a", "qwertyuiop",
        "qwerty12345", "qwerty123456", "password12", "password123", "password1234", "password12345", "passw0rd123", "iloveyou123", "abcdefghij",
        "abcd123456", "abc1234567", "welcome123", "welcome1234", "admin12345", "administrator", "letmein123", "srilanka123", "colombo123",
        "landalert123", "1q2w3e4r5t", "1qaz2wsx3edc");

    private Passwords() {}

    static void check(String password, String email) {
        String lower = password.toLowerCase(Locale.ROOT);
        if (password.codePointCount(0, password.length()) < MIN_CHARACTERS || password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES
            || password.codePoints().distinct().count() < 4 || COMMON.contains(lower) || lower.equals(email)) {
            throw new Refused(HttpStatus.BAD_REQUEST, Refused.Reason.WEAK_PASSWORD,
                "Choose a password of at least 10 characters that is not easy to guess. Very long ones do not fit.");
        }
    }
}

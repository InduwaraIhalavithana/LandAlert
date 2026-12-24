package lk.warnings.limit;

import lk.warnings.OracleTest;
import lk.warnings.web.Refused;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class LimitsTest extends OracleTest {
    @Autowired Limits limits;

    /** 900 seconds as a part of a day has no exact decimal, and rounding that up gave 901. */
    @Test void the_wait_is_never_longer_than_the_window() {
        for (int i = 0; i < 20; i++) {
            String who = "someone " + System.nanoTime();
            var refused = assertThrows(Refused.class, () -> limits.take("test", who, 0, Duration.ofMinutes(15)));
            int wait = Integer.parseInt(refused.getHeaders().getFirst("Retry-After"));
            assertTrue(wait >= 895 && wait <= 900, "Retry-After " + wait);
        }
    }
}

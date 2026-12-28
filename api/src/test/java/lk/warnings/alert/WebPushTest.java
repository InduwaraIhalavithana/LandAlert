package lk.warnings.alert;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.Signature;
import java.security.spec.ECPrivateKeySpec;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class WebPushTest {
    private static final String BROWSER = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";

    /** RFC 8291, appendix A: the same input must give the same bytes. */
    @Test void encrypts_the_example_in_the_standard() throws Exception {
        KeyPair once = new KeyPair(P256.key(P256.bytes("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8")),
            KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1, P256.bytes("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw")), P256.CURVE)));
        byte[] body = WebPush.encrypted("When I grow up, I want to be a watermelon".getBytes(StandardCharsets.UTF_8), P256.key(P256.bytes(BROWSER)),
            P256.bytes("BTBZMqHH6r4Tts7J_aSIgg"), once, P256.bytes("DGv6ra1nlYgDCS1FRnbzlw"));
        assertEquals("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_"
            + "yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN", P256.text(body));
        assertThrows(IllegalArgumentException.class, () -> WebPush.encrypted(new byte[4096], P256.key(P256.bytes(BROWSER)), new byte[16], once, new byte[16]));
    }

    @Test void the_signature_is_for_one_push_service_and_can_be_checked_with_our_open_key() throws Exception {
        PushKey key = new PushKey("made up for this test only");
        String[] parts = new WebPush(key, "mailto:someone@landalert.example").token("https://push.example", Instant.ofEpochSecond(1_800_000_000)).split("\\.");
        assertEquals("{\"typ\":\"JWT\",\"alg\":\"ES256\"}", new String(P256.bytes(parts[0]), StandardCharsets.UTF_8));
        assertEquals("{\"aud\":\"https://push.example\",\"exp\":1800000000,\"sub\":\"mailto:someone@landalert.example\"}", new String(P256.bytes(parts[1]), StandardCharsets.UTF_8));
        Signature check = Signature.getInstance("SHA256withECDSAinP1363Format");
        check.initVerify(P256.key(P256.bytes(key.open())));
        check.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertTrue(check.verify(P256.bytes(parts[2])));
    }

    @Test void waits_longer_after_each_try_and_as_long_as_it_is_asked_to() {
        assertEquals(java.util.List.of(10L, 30L, 90L, 270L, 600L, 600L),
            java.util.stream.IntStream.of(1, 2, 3, 4, 5, 20).mapToObj(i -> AlertSender.pause(i, Duration.ZERO).toSeconds()).toList());
        assertEquals(120, AlertSender.pause(1, Duration.ofSeconds(120)).toSeconds());
        assertEquals(3600, AlertSender.pause(1, Duration.ofDays(9)).toSeconds());
    }
}

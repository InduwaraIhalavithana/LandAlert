package lk.warnings.alert;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;

import static org.junit.jupiter.api.Assertions.*;

class P256Test {
    /** The two pairs of keys in RFC 8291, appendix A. */
    @Test void finds_the_public_key_of_the_examples_in_the_standard() {
        assertEquals("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8", open("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw"));
        assertEquals("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4", open("q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94"));
    }

    private static String open(String secret) {
        return P256.text(P256.bytes(P256.times(new BigInteger(1, P256.bytes(secret)))));
    }

    @Test void agrees_with_java_on_many_keys() throws Exception {
        var maker = KeyPairGenerator.getInstance("EC");
        maker.initialize(new ECGenParameterSpec("secp256r1"));
        for (int i = 0; i < 50; i++) {
            var pair = maker.generateKeyPair();
            var open = (ECPublicKey) pair.getPublic();
            assertEquals(open.getW(), P256.times(((ECPrivateKey) pair.getPrivate()).getS()));
            assertEquals(open.getW(), P256.key(P256.bytes(open.getW())).getW());
        }
    }

    @Test void refuses_a_key_that_is_not_on_the_curve() {
        byte[] key = P256.bytes("BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8");
        P256.key(key);
        key[64] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> P256.key(key));
        assertThrows(IllegalArgumentException.class, () -> P256.key(new byte[65]));
        assertThrows(IllegalArgumentException.class, () -> P256.key(new byte[] {4}));
    }

    @Test void the_same_text_gives_the_same_key_and_a_short_one_stops_the_start() {
        String text = "made up for this test only";
        assertEquals(new PushKey(text).open(), new PushKey(text + "\r").open());
        assertNotEquals(new PushKey(text).open(), new PushKey(text + "2").open());
        assertEquals(87, new PushKey(text).open().length());
        assertEquals(P256.text(P256.bytes(P256.times(new PushKey(text).secret().getS()))), new PushKey(text).open());
        assertThrows(IllegalStateException.class, () -> new PushKey("short"));
    }
}

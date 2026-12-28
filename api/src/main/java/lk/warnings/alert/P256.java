package lk.warnings.alert;

import java.math.BigInteger;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Base64;

/** The curve of web push, and the few things about it that Java does not offer. Keys travel as 65 bytes: 4, x, y. */
final class P256 {
    static final ECParameterSpec CURVE = curve();
    static final BigInteger ORDER = CURVE.getOrder();
    private static final BigInteger FIELD = ((ECFieldFp) CURVE.getCurve().getField()).getP();
    private static final int HALF = 32;

    private P256() {}

    private static ECParameterSpec curve() {
        try {
            var parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp256r1"));
            return parameters.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The public key of this private one. Used once at the start with our own key: its time could give a key away. */
    static ECPoint times(BigInteger number) {
        ECPoint sum = ECPoint.POINT_INFINITY, step = CURVE.getGenerator();
        for (int i = 0; i < number.bitLength(); i++) {
            if (number.testBit(i)) sum = add(sum, step);
            step = add(step, step);
        }
        return sum;
    }

    private static ECPoint add(ECPoint a, ECPoint b) {
        if (a.equals(ECPoint.POINT_INFINITY)) return b;
        BigInteger ax = a.getAffineX(), ay = a.getAffineY(), bx = b.getAffineX(), by = b.getAffineY();
        BigInteger slope = a.equals(b)
            ? ax.pow(2).multiply(BigInteger.valueOf(3)).add(CURVE.getCurve().getA()).multiply(ay.shiftLeft(1).modInverse(FIELD))
            : by.subtract(ay).multiply(bx.subtract(ax).modInverse(FIELD));
        BigInteger x = slope.pow(2).subtract(ax).subtract(bx).mod(FIELD);
        return new ECPoint(x, slope.multiply(ax.subtract(x)).subtract(ay).mod(FIELD));
    }

    static byte[] bytes(ECPoint point) {
        byte[] all = new byte[1 + 2 * HALF];
        all[0] = 4;
        put(point.getAffineX(), all, 1);
        put(point.getAffineY(), all, 1 + HALF);
        return all;
    }

    private static void put(BigInteger number, byte[] all, int at) {
        byte[] some = number.toByteArray();   // can be shorter, or one longer with a zero in front
        int length = Math.min(some.length, HALF);
        System.arraycopy(some, some.length - length, all, at + HALF - length, length);
    }

    /** A key from outside. Refuses one that is not on the curve: calculating with such a one can give a private key away. */
    static ECPublicKey key(byte[] all) {
        if (all.length != 1 + 2 * HALF || all[0] != 4) throw new IllegalArgumentException("Not a key");
        BigInteger x = new BigInteger(1, all, 1, HALF), y = new BigInteger(1, all, 1 + HALF, HALF);
        BigInteger right = x.pow(3).add(CURVE.getCurve().getA().multiply(x)).add(CURVE.getCurve().getB()).mod(FIELD);
        if (x.compareTo(FIELD) >= 0 || y.compareTo(FIELD) >= 0 || !y.pow(2).mod(FIELD).equals(right)) throw new IllegalArgumentException("Not on the curve");
        try {
            return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), CURVE));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static String text(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static byte[] bytes(String text) {
        return Base64.getUrlDecoder().decode(text);
    }
}

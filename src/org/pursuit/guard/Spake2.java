package org.pursuit.guard;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * SPAKE2 over edwards25519, byte-compatible with BoringSSL's spake25519.c, which adb uses for Wireless debugging
 * pairing ("Pair device with pairing code"). Plain BigInteger arithmetic: slow by crypto standards (a few ms per
 * scalar multiplication) but simple to verify, and it only runs once during setup.
 *
 * M and N are BoringSSL's fixed points, generated from the seeds "edwards25519 point generation seed (M)/(N)"
 * (re-derived and checked against BoringSSL's published values).
 */
final class Spake2 {

    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger D = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    private static final BigInteger SQRT_M1 = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P);
    /** Order of the prime subgroup. */
    static final BigInteger L = BigInteger.ONE.shiftLeft(252).add(new BigInteger("27742317777372353535851937790883648493"));

    private static final BigInteger[] IDENTITY = {BigInteger.ZERO, BigInteger.ONE};
    private static final BigInteger[] BASE;
    private static final BigInteger[] M = {
            new BigInteger("31406539342727633121250288103050113562375374900226415211311216773867585644232"),
            new BigInteger("21177308356423958466833845032658859666296341766942662650232962324899758529114")};
    private static final BigInteger[] N = {
            new BigInteger("49918732221787544735331783592030787422991506689877079631459872391322455579424"),
            new BigInteger("54629554431565467720832445949441049581317094546788069926228343916274969994000")};

    static {
        BigInteger by = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P);
        BASE = new BigInteger[]{xRecover(by, false), by};
    }

    private final boolean alice;
    private final byte[] myName, theirName;
    private BigInteger privateKey, passwordScalar;
    private byte[] passwordHash, myMsg;

    /** adb's pairing client is Alice with names "adb pair client\0" / "adb pair server\0". */
    Spake2(boolean alice, byte[] myName, byte[] theirName) {
        this.alice = alice;
        this.myName = myName.clone();
        this.theirName = theirName.clone();
    }

    byte[] generateMessage(byte[] password, SecureRandom random) throws GeneralSecurityException {
        byte[] r = new byte[64];
        random.nextBytes(r);
        privateKey = le(r).mod(L);

        byte[] h = MessageDigest.getInstance("SHA-512").digest(password);
        passwordHash = h;
        BigInteger ps = le(h).mod(L);
        // BoringSSL's "password scalar hack": add multiples of L until the scalar is a multiple of 8.
        if (ps.testBit(0)) ps = ps.add(L);
        if (ps.testBit(1)) ps = ps.add(L.shiftLeft(1));
        if (ps.testBit(2)) ps = ps.add(L.shiftLeft(2));
        passwordScalar = ps;

        BigInteger[] mask = mul(alice ? M : N, passwordScalar);
        myMsg = encode(add(mul(BASE, privateKey), mask));
        return myMsg.clone();
    }

    /** @return the 64-byte shared key */
    byte[] processMessage(byte[] theirMsg) throws GeneralSecurityException {
        if (theirMsg == null || theirMsg.length != 32) throw new GeneralSecurityException("bad SPAKE2 message length");
        BigInteger[] q = decode(theirMsg);
        if (q == null) throw new GeneralSecurityException("bad SPAKE2 point");
        BigInteger[] peerMask = mul(alice ? N : M, passwordScalar);
        BigInteger[] unmasked = add(q, negate(peerMask));
        byte[] dh = encode(mul(unmasked, privateKey));

        MessageDigest sha = MessageDigest.getInstance("SHA-512");
        if (alice) {
            update(sha, myName); update(sha, theirName); update(sha, myMsg); update(sha, theirMsg);
        } else {
            update(sha, theirName); update(sha, myName); update(sha, theirMsg); update(sha, myMsg);
        }
        update(sha, dh);
        update(sha, passwordHash);
        return sha.digest();
    }

    // ---------- edwards25519 (a = -1), affine, complete addition law ----------

    static BigInteger[] add(BigInteger[] p1, BigInteger[] p2) {
        BigInteger x1 = p1[0], y1 = p1[1], x2 = p2[0], y2 = p2[1];
        BigInteger t = D.multiply(x1).multiply(x2).multiply(y1).multiply(y2).mod(P);
        BigInteger x3 = x1.multiply(y2).add(y1.multiply(x2)).multiply(BigInteger.ONE.add(t).modInverse(P)).mod(P);
        BigInteger y3 = y1.multiply(y2).add(x1.multiply(x2)).multiply(BigInteger.ONE.subtract(t).mod(P).modInverse(P)).mod(P);
        return new BigInteger[]{x3, y3};
    }

    static BigInteger[] negate(BigInteger[] p) {
        return new BigInteger[]{P.subtract(p[0]).mod(P), p[1]};
    }

    static BigInteger[] mul(BigInteger[] p, BigInteger k) {
        BigInteger[] r = IDENTITY;
        for (int i = k.bitLength() - 1; i >= 0; i--) {
            r = add(r, r);
            if (k.testBit(i)) r = add(r, p);
        }
        return r;
    }

    static byte[] encode(BigInteger[] p) {
        BigInteger v = p[1];
        if (p[0].testBit(0)) v = v.setBit(255);
        return leBytes(v, 32);
    }

    /** null if the bytes are not a curve point. */
    static BigInteger[] decode(byte[] s) {
        BigInteger y = le(s).clearBit(255);
        if (y.compareTo(P) >= 0) return null;
        BigInteger x = xRecover(y, (s[31] & 0x80) != 0);
        if (x == null) return null;
        return new BigInteger[]{x, y};
    }

    private static BigInteger xRecover(BigInteger y, boolean odd) {
        BigInteger yy = y.multiply(y).mod(P);
        BigInteger u = yy.subtract(BigInteger.ONE).mod(P);
        BigInteger v = D.multiply(yy).add(BigInteger.ONE).mod(P);
        BigInteger xx = u.multiply(v.modInverse(P)).mod(P);
        BigInteger x = xx.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P);
        if (!x.multiply(x).subtract(xx).mod(P).equals(BigInteger.ZERO)) x = x.multiply(SQRT_M1).mod(P);
        if (!x.multiply(x).subtract(xx).mod(P).equals(BigInteger.ZERO)) return null;
        if (x.testBit(0) != odd) x = P.subtract(x).mod(P);
        return x;
    }

    // ---------- helpers ----------

    private static void update(MessageDigest sha, byte[] data) {
        long len = data.length;
        byte[] prefix = new byte[8];
        for (int i = 0; i < 8; i++) prefix[i] = (byte) (len >>> (8 * i));    // little-endian length prefix
        sha.update(prefix);
        sha.update(data);
    }

    static BigInteger le(byte[] b) {
        byte[] be = new byte[b.length + 1];
        for (int i = 0; i < b.length; i++) be[be.length - 1 - i] = b[i];
        return new BigInteger(be);
    }

    static byte[] leBytes(BigInteger v, int len) {
        byte[] out = new byte[len];
        byte[] be = v.toByteArray();
        for (int i = 0; i < len && i < be.length; i++) out[i] = be[be.length - 1 - i];
        return out;
    }
}

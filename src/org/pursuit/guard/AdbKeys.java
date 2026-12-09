package org.pursuit.guard;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

/**
 * The key an adb client presents: an RSA-2048 key pair, its public half in adb's own format (sent during pairing),
 * and a self-signed X.509 certificate for the TLS connections. Created fresh for each setup and kept only in memory.
 */
final class AdbKeys {

    final KeyPair keyPair;
    final X509Certificate certificate;

    private AdbKeys(KeyPair kp, X509Certificate cert) {
        keyPair = kp;
        certificate = cert;
    }

    static AdbKeys generate() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        return new AdbKeys(kp, selfSigned(kp));
    }

    /** "base64(android_pubkey) name" - the format of adbkey.pub, as stored by the phone for paired devices. */
    String adbPublicKey(String name) {
        return encodeAdbPublicKey((RSAPublicKey) keyPair.getPublic()) + " " + name;
    }

    static String encodeAdbPublicKey(RSAPublicKey pub) {
        final int words = 64;                                   // 2048-bit modulus in 32-bit words
        BigInteger n = pub.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = n.mod(r32).modInverse(r32).negate().mod(r32);
        BigInteger rr = BigInteger.ONE.shiftLeft(words * 32 * 2).mod(n);
        ByteBuffer bb = ByteBuffer.allocate(4 + 4 + words * 4 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(words);
        bb.putInt(n0inv.intValue());
        for (int i = 0; i < words; i++) bb.putInt(n.shiftRight(32 * i).intValue());
        for (int i = 0; i < words; i++) bb.putInt(rr.shiftRight(32 * i).intValue());
        bb.putInt(pub.getPublicExponent().intValue());
        return Base64.getEncoder().encodeToString(bb.array());
    }

    // ---------- minimal DER: a self-signed v3 certificate, SHA256withRSA, CN=pursuitguard ----------

    private static final byte[] OID_SHA256_RSA = {0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B};
    private static final byte[] OID_CN = {0x06, 0x03, 0x55, 0x04, 0x03};

    private static X509Certificate selfSigned(KeyPair kp) throws Exception {
        byte[] algId = seq(OID_SHA256_RSA, new byte[]{0x05, 0x00});
        byte[] name = seq(set(seq(OID_CN, tlv(0x0C, "pursuitguard".getBytes("UTF-8")))));
        byte[] validity = seq(tlv(0x17, "250101000000Z".getBytes("US-ASCII")), tlv(0x17, "491231235959Z".getBytes("US-ASCII")));
        byte[] tbs = seq(
                tlv(0xA0, tlv(0x02, new byte[]{0x02})),         // [0] version v3
                tlv(0x02, BigInteger.valueOf(System.currentTimeMillis()).toByteArray()),
                algId, name, validity, name,
                kp.getPublic().getEncoded());                   // SubjectPublicKeyInfo
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(kp.getPrivate());
        s.update(tbs);
        byte[] sig = s.sign();
        byte[] bits = new byte[sig.length + 1];
        System.arraycopy(sig, 0, bits, 1, sig.length);
        byte[] der = seq(tbs, algId, tlv(0x03, bits));
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
    }

    private static byte[] seq(byte[]... parts) { return tlv(0x30, cat(parts)); }

    private static byte[] set(byte[]... parts) { return tlv(0x31, cat(parts)); }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    private static byte[] tlv(int tag, byte[] value) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(tag);
        int len = value.length;
        if (len < 0x80) {
            o.write(len);
        } else if (len < 0x100) {
            o.write(0x81); o.write(len);
        } else if (len < 0x10000) {
            o.write(0x82); o.write(len >> 8); o.write(len);
        } else {
            o.write(0x83); o.write(len >> 16); o.write(len >> 8); o.write(len);
        }
        o.write(value, 0, value.length);
        return o.toByteArray();
    }
}

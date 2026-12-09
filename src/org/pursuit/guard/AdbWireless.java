package org.pursuit.guard;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.ssl.SSLSockets;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * A tiny adb client that talks to THIS phone's own Wireless debugging (Android 11+), so the app can grant itself
 * WRITE_SECURE_SETTINGS with no PC and no extra app. Two steps, both only with the user's own pairing code:
 *  1. pair:    TLS + SPAKE2 with the 6-digit code, then exchange public keys (adb pairing protocol v1)
 *  2. connect: adb protocol, STLS upgrade with our key, then one "shell:" command
 * Services are found over mDNS and must belong to this phone (another phone on the same Wi-Fi is ignored).
 */
final class AdbWireless {
    private AdbWireless() {}

    static final String PAIRING_SERVICE = "_adb-tls-pairing._tcp";
    static final String CONNECT_SERVICE = "_adb-tls-connect._tcp";

    // ---------- service discovery ----------

    /** Address of an adb service advertised by this phone, or null within the timeout. */
    static InetSocketAddress discover(Context c, String type, long timeoutMs) throws InterruptedException {
        final NsdManager nsd = c.getSystemService(NsdManager.class);
        final CountDownLatch found = new CountDownLatch(1);
        final InetSocketAddress[] out = new InetSocketAddress[1];
        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String t, int e) { found.countDown(); }
            @Override public void onStopDiscoveryFailed(String t, int e) {}
            @Override public void onDiscoveryStarted(String t) {}
            @Override public void onDiscoveryStopped(String t) {}
            @Override public void onServiceLost(NsdServiceInfo i) {}
            @Override public void onServiceFound(NsdServiceInfo info) {
                try {
                    nsd.resolveService(info, new NsdManager.ResolveListener() {
                        @Override public void onResolveFailed(NsdServiceInfo s, int e) {}
                        @Override public void onServiceResolved(NsdServiceInfo s) {
                            InetAddress host = s.getHost();
                            if (out[0] == null && host != null && isThisPhone(host)) {
                                out[0] = new InetSocketAddress(host, s.getPort());
                                found.countDown();
                            }
                        }
                    });
                } catch (Exception ignored) {}
            }
        };
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener);
        try {
            found.await(timeoutMs, TimeUnit.MILLISECONDS);
        } finally {
            try { nsd.stopServiceDiscovery(listener); } catch (Exception ignored) {}
        }
        return out[0];
    }

    private static boolean isThisPhone(InetAddress host) {
        try {
            if (host.isLoopbackAddress()) return true;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a.equals(host)) return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    // ---------- 1. pairing ----------

    private static final byte[] CLIENT_NAME = "adb pair client\0".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SERVER_NAME = "adb pair server\0".getBytes(StandardCharsets.US_ASCII);
    private static final int MSG_SPAKE2 = 0, MSG_PEER_INFO = 1, PEER_INFO_SIZE = 8192;

    static void pair(InetSocketAddress addr, String code, AdbKeys keys, String deviceName) throws Exception {
        Socket raw = new Socket();
        raw.connect(addr, 8000);
        raw.setSoTimeout(20000);
        SSLSocket s = tls(raw, addr, keys);
        try {
            byte[] ekm = SSLSockets.exportKeyingMaterial(s, "adb-label\u0000", null, 64);
            byte[] password = concat(code.getBytes(StandardCharsets.US_ASCII), ekm);

            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            DataInputStream in = new DataInputStream(s.getInputStream());

            Spake2 spake = new Spake2(true, CLIENT_NAME, SERVER_NAME);
            writePacket(out, MSG_SPAKE2, spake.generateMessage(password, new SecureRandom()));
            byte[] key = spake.processMessage(readPacket(in, MSG_SPAKE2));
            byte[] aes = hkdfSha256(key, "adb pairing_auth aes-128-gcm key".getBytes(StandardCharsets.US_ASCII), 16);

            byte[] info = new byte[PEER_INFO_SIZE];                 // type 0 = RSA public key, then NUL-terminated text
            byte[] pub = keys.adbPublicKey(deviceName).getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(pub, 0, info, 1, Math.min(pub.length, PEER_INFO_SIZE - 2));
            writePacket(out, MSG_PEER_INFO, gcm(Cipher.ENCRYPT_MODE, aes, 0, info));

            byte[] reply;
            try {
                reply = readPacket(in, MSG_PEER_INFO);
            } catch (EOFException e) {
                throw new WrongCodeException();                      // the phone hangs up when the code was wrong
            }
            gcm(Cipher.DECRYPT_MODE, aes, 0, reply);                // throws if the keys didn't match
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    static final class WrongCodeException extends IOException {
        WrongCodeException() { super("wrong pairing code"); }
    }

    private static void writePacket(DataOutputStream out, int type, byte[] payload) throws IOException {
        out.writeByte(1);                 // header version
        out.writeByte(type);
        out.writeInt(payload.length);     // big-endian
        out.write(payload);
        out.flush();
    }

    private static byte[] readPacket(DataInputStream in, int expectedType) throws IOException {
        int version = in.readUnsignedByte();
        int type = in.readUnsignedByte();
        int len = in.readInt();
        if (version != 1 || type != expectedType || len < 0 || len > 2 * PEER_INFO_SIZE + 64) {
            throw new IOException("unexpected pairing packet (v" + version + " t" + type + " len " + len + ")");
        }
        byte[] b = new byte[len];
        in.readFully(b);
        return b;
    }

    private static byte[] gcm(int mode, byte[] key, long sequence, byte[] data) throws Exception {
        byte[] nonce = new byte[12];
        for (int i = 0; i < 8; i++) nonce[i] = (byte) (sequence >>> (8 * i));
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        return c.doFinal(data);
    }

    /** RFC 5869 HKDF-SHA256 with an empty salt. */
    static byte[] hkdfSha256(byte[] ikm, byte[] info, int length) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(new byte[32], "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        ByteArrayOutputStream okm = new ByteArrayOutputStream();
        byte[] t = new byte[0];
        for (int i = 1; okm.size() < length; i++) {
            mac.update(t);
            mac.update(info);
            mac.update((byte) i);
            t = mac.doFinal();
            okm.write(t, 0, t.length);
        }
        byte[] out = new byte[length];
        System.arraycopy(okm.toByteArray(), 0, out, 0, length);
        return out;
    }

    // ---------- 2. connect + one shell command ----------

    private static final int A_CNXN = 0x4e584e43, A_OPEN = 0x4e45504f, A_OKAY = 0x59414b4f, A_CLSE = 0x45534c43,
            A_WRTE = 0x45545257, A_AUTH = 0x48545541, A_STLS = 0x534c5453;
    private static final int A_VERSION = 0x01000001, A_STLS_VERSION = 0x01000000, MAX_PAYLOAD = 1024 * 1024;

    static String shell(InetSocketAddress addr, AdbKeys keys, String command) throws Exception {
        Socket raw = new Socket();
        raw.connect(addr, 8000);
        raw.setSoTimeout(20000);
        Socket sock = raw;
        try {
            InputStream in = raw.getInputStream();
            OutputStream out = raw.getOutputStream();
            send(out, A_CNXN, A_VERSION, MAX_PAYLOAD, "host::\0".getBytes(StandardCharsets.US_ASCII));
            Msg m = read(in);
            if (m.cmd == A_STLS) {
                send(out, A_STLS, A_STLS_VERSION, 0, new byte[0]);
                SSLSocket s = tls(raw, addr, keys);
                sock = s;
                in = s.getInputStream();
                out = s.getOutputStream();
                m = read(in);
            }
            if (m.cmd == A_AUTH) throw new IOException("phone did not accept the key (not paired)");
            if (m.cmd != A_CNXN) throw new IOException("unexpected adb reply " + Integer.toHexString(m.cmd));

            final int local = 1;
            send(out, A_OPEN, local, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));
            StringBuilder output = new StringBuilder();
            while (true) {
                m = read(in);
                if (m.cmd == A_WRTE) {
                    output.append(new String(m.data, StandardCharsets.UTF_8));
                    send(out, A_OKAY, local, m.arg0, new byte[0]);
                } else if (m.cmd == A_CLSE) {
                    send(out, A_CLSE, local, m.arg0, new byte[0]);
                    break;
                }
                // A_OKAY: stream opened / write acknowledged
            }
            return output.toString().trim();
        } finally {
            try { sock.close(); } catch (Exception ignored) {}
        }
    }

    private static final class Msg {
        int cmd, arg0, arg1;
        byte[] data;
    }

    private static void send(OutputStream out, int cmd, int arg0, int arg1, byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(arg0).putInt(arg1).putInt(data.length).putInt(0).putInt(cmd ^ 0xffffffff).put(data);
        out.write(b.array());
        out.flush();
    }

    private static Msg read(InputStream in) throws IOException {
        byte[] h = readFully(in, 24);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = b.getInt();
        m.arg0 = b.getInt();
        m.arg1 = b.getInt();
        int len = b.getInt();
        if (len < 0 || len > MAX_PAYLOAD) throw new IOException("bad adb message length " + len);
        m.data = readFully(in, len);
        return m;
    }

    private static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new EOFException();
            off += r;
        }
        return b;
    }

    // ---------- TLS with our key (the phone's own adbd; it identifies us by our key, not a CA) ----------

    private static SSLSocket tls(Socket raw, InetSocketAddress addr, final AdbKeys keys) throws Exception {
        KeyManager km = new X509KeyManager() {
            @Override public String chooseClientAlias(String[] keyType, Principal[] issuers, Socket s) { return "adb"; }
            @Override public X509Certificate[] getCertificateChain(String alias) { return new X509Certificate[]{keys.certificate}; }
            @Override public PrivateKey getPrivateKey(String alias) { return keys.keyPair.getPrivate(); }
            @Override public String[] getClientAliases(String keyType, Principal[] issuers) { return new String[]{"adb"}; }
            @Override public String[] getServerAliases(String keyType, Principal[] issuers) { return null; }
            @Override public String chooseServerAlias(String keyType, Principal[] issuers, Socket s) { return null; }
        };
        TrustManager tm = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(new KeyManager[]{km}, new TrustManager[]{tm}, new SecureRandom());
        SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(raw, addr.getHostString(), addr.getPort(), true);
        s.setUseClientMode(true);
        s.setEnabledProtocols(new String[]{"TLSv1.3"});
        s.startHandshake();
        return s;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] o = new byte[a.length + b.length];
        System.arraycopy(a, 0, o, 0, a.length);
        System.arraycopy(b, 0, o, a.length, b.length);
        return o;
    }
}

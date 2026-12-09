package org.pursuit.guard;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Minimal HTTPS client for the Telegram Bot API that survives an ISP blocking api.telegram.org's usual address.
 * Some Bangladeshi networks drop 149.154.166.110 (api.telegram.org) while Telegram's other front, 149.154.167.99,
 * still serves the Bot API. We connect to whichever address answers, but always send SNI/Host "api.telegram.org"
 * and verify Telegram's real certificate for that name, so the connection is exactly as secure as the normal one.
 */
final class TgHttp {
    private TgHttp() {}

    static final String HOST = "api.telegram.org";
    private static final String[] FALLBACK_IPS = {"149.154.167.99"};
    private static volatile String goodIp;      // last address that worked: tried first next time

    static final class Resp {
        final int code;
        final String body;
        Resp(int code, String body) { this.code = code; this.body = body; }
    }

    static Resp get(String path, int timeoutMs) throws IOException {
        return request("GET", path, null, null, timeoutMs);
    }

    static Resp post(String path, String contentType, byte[] body, int timeoutMs) throws IOException {
        return request("POST", path, contentType, body, timeoutMs);
    }

    static Resp request(String method, String path, String contentType, byte[] body, int timeoutMs) throws IOException {
        List<String> ips = new ArrayList<>();
        String g = goodIp;
        if (g != null) ips.add(g);
        try {
            for (InetAddress a : InetAddress.getAllByName(HOST)) {
                if (a instanceof Inet4Address && !ips.contains(a.getHostAddress())) ips.add(a.getHostAddress());
            }
        } catch (Exception ignored) {}
        for (String f : FALLBACK_IPS) if (!ips.contains(f)) ips.add(f);

        IOException last = null;
        for (String ip : ips) {
            try {
                Resp r = once(ip, method, path, contentType, body, timeoutMs);
                goodIp = ip;
                return r;
            } catch (IOException e) {
                last = e;
                if (ip.equals(goodIp)) goodIp = null;
            }
        }
        throw last != null ? last : new IOException("no address for " + HOST);
    }

    private static Resp once(String ip, String method, String path, String contentType, byte[] body, int timeoutMs)
            throws IOException {
        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(ip, 443), Math.min(timeoutMs, 7000));
        raw.setSoTimeout(timeoutMs);
        // SNI = api.telegram.org; the default factory also validates the certificate chain during the handshake.
        SSLSocket s = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, HOST, 443, true);
        try {
            s.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(HOST, s.getSession())) {
                throw new SSLPeerUnverifiedException("certificate is not for " + HOST);
            }
            OutputStream os = new BufferedOutputStream(s.getOutputStream());
            StringBuilder h = new StringBuilder();
            h.append(method).append(' ').append(path).append(" HTTP/1.0\r\n")
             .append("Host: ").append(HOST).append("\r\n")
             .append("User-Agent: PursuitGuard\r\n")
             .append("Connection: close\r\n");
            if (body != null) {
                h.append("Content-Type: ").append(contentType).append("\r\n")
                 .append("Content-Length: ").append(body.length).append("\r\n");
            }
            h.append("\r\n");
            os.write(h.toString().getBytes(StandardCharsets.US_ASCII));
            if (body != null) os.write(body);
            os.flush();

            byte[] all = readAll(new BufferedInputStream(s.getInputStream()));
            String head = new String(all, StandardCharsets.ISO_8859_1);
            int hdrEnd = head.indexOf("\r\n\r\n");
            if (!head.startsWith("HTTP/") || hdrEnd < 0) throw new IOException("bad HTTP response");
            int sp = head.indexOf(' ');
            int code = Integer.parseInt(head.substring(sp + 1, sp + 4));
            byte[] payload = new byte[all.length - hdrEnd - 4];
            System.arraycopy(all, hdrEnd + 4, payload, 0, payload.length);
            if (head.substring(0, hdrEnd).toLowerCase(Locale.US).contains("transfer-encoding: chunked")) payload = dechunk(payload);
            return new Resp(code, new String(payload, StandardCharsets.UTF_8));
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static byte[] dechunk(byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i = 0;
        while (i < b.length) {
            int lineEnd = i;
            while (lineEnd + 1 < b.length && !(b[lineEnd] == '\r' && b[lineEnd + 1] == '\n')) lineEnd++;
            String sizeHex = new String(b, i, lineEnd - i, StandardCharsets.US_ASCII).trim();
            int semi = sizeHex.indexOf(';');
            if (semi >= 0) sizeHex = sizeHex.substring(0, semi);
            int size;
            try { size = Integer.parseInt(sizeHex, 16); } catch (NumberFormatException e) { break; }
            if (size == 0) break;
            int start = lineEnd + 2;
            if (start + size > b.length) size = b.length - start;
            out.write(b, start, size);
            i = start + size + 2;
        }
        return out.toByteArray();
    }
}

package com.abdullah.hub;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.Locale;

/** The app's internet "fit wall": only these hosts are reachable, and only over HTTPS. */
public final class Net {
    static final String[] HOSTS = {
        "api.anthropic.com",            // Claude (AI)
        "api.openai.com",               // ChatGPT (AI)
        "script.google.com",            // your Google Apps Script (cloud sync, 5 AM Gmail report)
        "script.googleusercontent.com"  // Apps Script redirect target
    };

    public static final class Resp {
        public final int status;
        public final String hex;
        Resp(int status, String hex) { this.status = status; this.hex = hex; }
    }

    public static boolean allowedUrl(String u) {
        try {
            URL url = new URL(u);
            if (!"https".equals(url.getProtocol())) return false;
            String h = url.getHost().toLowerCase(Locale.ROOT);
            for (String a : HOSTS) if (a.equals(h)) return true;
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** Printers are allowed only on the local Wi-Fi network (private address) and only port 9100. */
    public static boolean allowedPrinter(String ip, int port) {
        try {
            if (port != 9100) return false;
            InetAddress a = InetAddress.getByName(ip);
            return a.isSiteLocalAddress() || a.isLoopbackAddress();
        } catch (Exception e) {
            return false;
        }
    }

    public static Resp request(String method, String url, String headers, byte[] body) throws IOException {
        String m = method, u = url;
        byte[] b = body;
        for (int hop = 0; hop < 4; hop++) {
            if (!allowedUrl(u)) throw new IOException("Blocked: this internet address is not allowed");
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
            c.setRequestMethod(m);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            if (headers != null) {
                for (String line : headers.split("\n")) {
                    int i = line.indexOf(':');
                    if (i > 0) c.setRequestProperty(line.substring(0, i).trim(), line.substring(i + 1).trim());
                }
            }
            if (b != null && b.length > 0) {
                c.setDoOutput(true);
                OutputStream os = c.getOutputStream();
                os.write(b);
                os.close();
            }
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("Redirect without a location");
                u = new URL(new URL(u), loc).toString();   // every hop is checked by allowedUrl()
                if (code == 303 || (code == 302 && "POST".equals(m))) { m = "GET"; b = null; }
                continue;
            }
            InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            byte[] out = readAll(is);
            c.disconnect();
            return new Resp(code, toHex(out));
        }
        throw new IOException("Too many redirects");
    }

    public static void printWifi(String ip, int port, byte[] data) throws IOException {
        if (!allowedPrinter(ip, port)) throw new IOException("Blocked: printer must be on this Wi-Fi network, port 9100");
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(InetAddress.getByName(ip), port), 5000);
            s.setSoTimeout(5000);
            OutputStream os = s.getOutputStream();
            os.write(data);
            os.flush();
        } finally {
            s.close();
        }
    }

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    public static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(HEX[(x >> 4) & 15]).append(HEX[x & 15]);
        return sb.toString();
    }

    public static byte[] fromHex(String h) {
        if (h == null) return new byte[0];
        int n = h.length() / 2;
        byte[] r = new byte[n];
        for (int i = 0; i < n; i++) r[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        return r;
    }

    static byte[] readAll(InputStream is) throws IOException {
        if (is == null) return new byte[0];
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) o.write(buf, 0, n);
        is.close();
        return o.toByteArray();
    }
}

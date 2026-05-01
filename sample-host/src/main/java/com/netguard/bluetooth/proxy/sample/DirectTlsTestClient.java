package com.netguard.bluetooth.proxy.sample;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

final class DirectTlsTestClient {
    static final Target BING_CN = new Target(
            "Bing CN",
            202, 89, 233, 101,
            "www.bing.com",
            "www.bing.com",
            "/");
    static final Target QQ = new Target(
            "QQ",
            61, 241, 54, 232,
            "www.qq.com",
            "www.qq.com",
            "/");
    static final Target CLOUDFLARE_RAW_IP = new Target(
            "Cloudflare raw IP",
            1, 1, 1, 1,
            "1.1.1.1",
            "1.1.1.1",
            "/");

    private DirectTlsTestClient() {
    }

    static String request(Target target) throws IOException {
        Socket raw = new Socket();
        raw.setSoTimeout(20000);
        raw.connect(new InetSocketAddress(target.address(), 443), 15000);

        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket socket = (SSLSocket) factory.createSocket(raw, target.tlsHost, 443, true);
        socket.setSoTimeout(20000);
        try {
            socket.startHandshake();
            OutputStream out = socket.getOutputStream();
            out.write(("GET " + target.path + " HTTP/1.1\r\n" +
                    "Host: " + target.httpHost + "\r\n" +
                    "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            return target.label + " result:\n" + readHeader(socket.getInputStream());
        } finally {
            socket.close();
        }
    }

    private static String readHeader(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int read;
        while ((read = in.read(buffer)) >= 0) {
            bytes.write(buffer, 0, read);
            String text = new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1);
            int end = text.indexOf("\r\n\r\n");
            if (end >= 0)
                return text.substring(0, end);
            if (bytes.size() > 8192)
                return text;
        }
        return bytes.size() == 0 ? "No response" :
                new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static InetAddress ipv4(int a, int b, int c, int d) throws IOException {
        return InetAddress.getByAddress(new byte[]{
                (byte) a,
                (byte) b,
                (byte) c,
                (byte) d
        });
    }

    static final class Target {
        final String label;
        final int a;
        final int b;
        final int c;
        final int d;
        final String tlsHost;
        final String httpHost;
        final String path;

        Target(String label, int a, int b, int c, int d,
               String tlsHost, String httpHost, String path) {
            this.label = label;
            this.a = a;
            this.b = b;
            this.c = c;
            this.d = d;
            this.tlsHost = tlsHost;
            this.httpHost = httpHost;
            this.path = path;
        }

        InetAddress address() throws IOException {
            return ipv4(a, b, c, d);
        }

        String endpoint() {
            return a + "." + b + "." + c + "." + d + ":443 host=" + tlsHost;
        }
    }
}

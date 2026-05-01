package com.netguard.bluetooth.proxy.watch.debug;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

final class SocksTestClient {
    private SocksTestClient() {
    }

    static String requestExampleCom(int socksPort) throws IOException {
        if (socksPort <= 0)
            throw new IOException("SOCKS port is not ready");

        Socket socket = new Socket("127.0.0.1", socksPort);
        socket.setSoTimeout(20000);
        try {
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            out.write(new byte[]{0x05, 0x01, 0x00});
            out.flush();
            byte[] greeting = readExact(in, 2);
            if (greeting[0] != 0x05 || greeting[1] != 0x00)
                throw new IOException("SOCKS greeting rejected");

            byte[] host = "example.com".getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream connect = new ByteArrayOutputStream();
            connect.write(new byte[]{0x05, 0x01, 0x00, 0x03, (byte) host.length});
            connect.write(host);
            connect.write(new byte[]{0x00, 0x50});
            out.write(connect.toByteArray());
            out.flush();

            byte[] reply = readExact(in, 10);
            if (reply[1] != 0x00)
                throw new IOException("SOCKS connect failed, reply=" + (reply[1] & 0xFF));

            String request = "GET / HTTP/1.1\r\nHost: example.com\r\nConnection: close\r\n\r\n";
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            byte[] buffer = new byte[4096];
            int read = in.read(buffer);
            if (read < 0)
                throw new IOException("No HTTP response");
            String response = new String(buffer, 0, read, StandardCharsets.ISO_8859_1);
            int end = response.indexOf("\r\n\r\n");
            return end >= 0 ? response.substring(0, end) : response;
        } finally {
            socket.close();
        }
    }

    private static byte[] readExact(InputStream in, int length) throws IOException {
        byte[] bytes = new byte[length];
        int total = 0;
        while (total < length) {
            int read = in.read(bytes, total, length - total);
            if (read < 0)
                throw new IOException("Unexpected EOF");
            total += read;
        }
        return bytes;
    }
}

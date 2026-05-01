package com.netguard.bluetooth.proxy.watch.debug;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

final class VpnTcpTestClient {
    private static final String TEST_HOST = "1.1.1.1";
    private static final int TEST_PORT = 80;

    private VpnTcpTestClient() {
    }

    static String requestCloudflare() throws IOException {
        Socket socket = new Socket();
        socket.setSoTimeout(20000);
        try {
            socket.connect(new InetSocketAddress(TEST_HOST, TEST_PORT), 15000);
            OutputStream out = socket.getOutputStream();
            String request = "GET / HTTP/1.1\r\nHost: 1.1.1.1\r\nConnection: close\r\n\r\n";
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            InputStream in = socket.getInputStream();
            byte[] buffer = new byte[4096];
            int read = in.read(buffer);
            if (read < 0)
                return "Connected to " + TEST_HOST + ":" + TEST_PORT + ", no HTTP body";
            String response = new String(buffer, 0, read, StandardCharsets.ISO_8859_1);
            int end = response.indexOf("\r\n\r\n");
            return end >= 0 ? response.substring(0, end) : response;
        } finally {
            socket.close();
        }
    }
}

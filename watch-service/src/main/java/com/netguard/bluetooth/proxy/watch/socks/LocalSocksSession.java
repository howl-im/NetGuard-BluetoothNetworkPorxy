package com.netguard.bluetooth.proxy.watch.socks;

import android.util.Log;

import com.netguard.bluetooth.proxy.core.AddressType;
import com.netguard.bluetooth.proxy.core.CloseReason;
import com.netguard.bluetooth.proxy.core.FrameConstants;
import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.core.FrameType;
import com.netguard.bluetooth.proxy.core.ProxyFrame;
import com.netguard.bluetooth.proxy.core.StreamPayloads;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

final class LocalSocksSession implements Runnable {
    private static final String TAG = "LocalSocksSession";
    private static final int SOCKS_VERSION = 0x05;
    private static final int METHOD_NO_AUTH = 0x00;
    private static final int COMMAND_CONNECT = 0x01;
    private static final int ATYP_IPV4 = 0x01;
    private static final int ATYP_DOMAIN = 0x03;
    private static final int ATYP_IPV6 = 0x04;

    private final long sessionId;
    private final Socket socket;
    private final FrameTransport transport;
    private final LocalSocks5Bridge owner;
    private final AtomicLong sequence = new AtomicLong(1);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final CountDownLatch connectLatch = new CountDownLatch(1);
    private volatile boolean connectOk;

    LocalSocksSession(long sessionId, Socket socket, FrameTransport transport, LocalSocks5Bridge owner) {
        this.sessionId = sessionId;
        this.socket = socket;
        this.transport = transport;
        this.owner = owner;
    }

    @Override
    public void run() {
        try {
            socket.setSoTimeout(10000);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            handleGreeting(in, out);
            ConnectTarget target = handleConnectRequest(in);
            Log.i(TAG, "CONNECT session=" + sessionId + " target=" + target.host + ":" + target.port);
            send(FrameType.CONNECT, StreamPayloads.connect(target.addressType, target.host, target.port));

            if (!connectLatch.await(15000, TimeUnit.MILLISECONDS) || !connectOk) {
                Log.w(TAG, "CONNECT_FAIL session=" + sessionId + " target=" + target.host + ":" + target.port);
                writeConnectReply(out, 0x01);
                close(CloseReason.CONNECT_FAILED, "connect failed", false);
                return;
            }

            socket.setSoTimeout(0);
            Log.i(TAG, "CONNECT_OK session=" + sessionId + " target=" + target.host + ":" + target.port);
            writeConnectReply(out, 0x00);
            readClientLoop(in);
        } catch (SocketTimeoutException ex) {
            close(CloseReason.TIMEOUT, ex.getMessage(), true);
        } catch (Throwable ex) {
            close(CloseReason.INTERNAL_ERROR, ex.getMessage(), true);
        }
    }

    void onConnectOk() {
        connectOk = true;
        connectLatch.countDown();
    }

    void onConnectFail() {
        connectOk = false;
        connectLatch.countDown();
    }

    void onData(byte[] payload) {
        if (closed.get())
            return;
        try {
            OutputStream out = socket.getOutputStream();
            out.write(payload);
            out.flush();
        } catch (IOException ex) {
            close(CloseReason.LOCAL_EOF, ex.getMessage(), true);
        }
    }

    void onRemoteClose() {
        closeLocal();
    }

    void closeLocal() {
        if (!closed.compareAndSet(false, true))
            return;
        owner.remove(sessionId);
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private void readClientLoop(InputStream in) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        while (!closed.get()) {
            int read = in.read(buffer);
            if (read < 0) {
                close(CloseReason.LOCAL_EOF, "local eof", true);
                return;
            }
            send(FrameType.DATA, Arrays.copyOf(buffer, read));
        }
    }

    private void handleGreeting(InputStream in, OutputStream out) throws IOException {
        int version = readByte(in);
        if (version != SOCKS_VERSION)
            throw new IOException("Unsupported SOCKS version " + version);
        int methodCount = readByte(in);
        boolean hasNoAuth = false;
        for (int i = 0; i < methodCount; i++) {
            if (readByte(in) == METHOD_NO_AUTH)
                hasNoAuth = true;
        }
        if (!hasNoAuth)
            throw new IOException("SOCKS no-auth method not offered");
        out.write(new byte[]{SOCKS_VERSION, METHOD_NO_AUTH});
        out.flush();
    }

    private ConnectTarget handleConnectRequest(InputStream in) throws IOException {
        int version = readByte(in);
        int command = readByte(in);
        readByte(in); // reserved
        int atyp = readByte(in);
        if (version != SOCKS_VERSION)
            throw new IOException("Invalid SOCKS request version " + version);
        if (command != COMMAND_CONNECT)
            throw new IOException("Unsupported SOCKS command " + command);

        AddressType addressType;
        String host;
        if (atyp == ATYP_IPV4) {
            byte[] address = readBytes(in, 4);
            host = InetAddress.getByAddress(address).getHostAddress();
            addressType = AddressType.IPV4;
        } else if (atyp == ATYP_DOMAIN) {
            int length = readByte(in);
            host = new String(readBytes(in, length), java.nio.charset.StandardCharsets.UTF_8);
            addressType = AddressType.DOMAIN;
        } else if (atyp == ATYP_IPV6) {
            byte[] address = readBytes(in, 16);
            host = InetAddress.getByAddress(address).getHostAddress();
            addressType = AddressType.IPV6;
        } else {
            throw new IOException("Unsupported address type " + atyp);
        }

        int port = (readByte(in) << 8) | readByte(in);
        return new ConnectTarget(addressType, host, port);
    }

    private void writeConnectReply(OutputStream out, int reply) throws IOException {
        out.write(new byte[]{
                SOCKS_VERSION,
                (byte) reply,
                0x00,
                ATYP_IPV4,
                0x00, 0x00, 0x00, 0x00,
                0x00, 0x00
        });
        out.flush();
    }

    private void send(FrameType type, byte[] payload) throws IOException {
        transport.send(new ProxyFrame(
                FrameConstants.VERSION,
                type,
                0,
                sessionId,
                sequence.getAndIncrement(),
                payload));
    }

    private void close(CloseReason reason, String message, boolean notifyRemote) {
        if (!closed.compareAndSet(false, true))
            return;
        if (notifyRemote) {
            try {
                send(FrameType.CLOSE, StreamPayloads.close(reason, message));
            } catch (IOException ignored) {
            }
        }
        owner.remove(sessionId);
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private static int readByte(InputStream in) throws IOException {
        int value = in.read();
        if (value < 0)
            throw new EOFException("Unexpected EOF");
        return value & 0xFF;
    }

    private static byte[] readBytes(InputStream in, int length) throws IOException {
        byte[] bytes = new byte[length];
        int total = 0;
        while (total < length) {
            int read = in.read(bytes, total, length - total);
            if (read < 0)
                throw new EOFException("Unexpected EOF");
            total += read;
        }
        return bytes;
    }

    private static final class ConnectTarget {
        final AddressType addressType;
        final String host;
        final int port;

        ConnectTarget(AddressType addressType, String host, int port) {
            this.addressType = addressType;
            this.host = host;
            this.port = port;
        }
    }
}

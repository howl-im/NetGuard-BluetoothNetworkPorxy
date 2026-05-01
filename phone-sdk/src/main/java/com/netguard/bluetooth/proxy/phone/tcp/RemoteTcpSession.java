package com.netguard.bluetooth.proxy.phone.tcp;

import android.util.Log;

import com.netguard.bluetooth.proxy.core.CloseReason;
import com.netguard.bluetooth.proxy.core.FrameConstants;
import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.core.FrameType;
import com.netguard.bluetooth.proxy.core.ProxyError;
import com.netguard.bluetooth.proxy.core.ProxyFrame;
import com.netguard.bluetooth.proxy.core.StreamPayloads;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class RemoteTcpSession {
    private static final String TAG = "RemoteTcpSession";

    interface CloseCallback {
        void onClosed(long sessionId);
    }

    private final long sessionId;
    private final String host;
    private final int port;
    private final FrameTransport transport;
    private final ExecutorService executor;
    private final CloseCallback closeCallback;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicLong sequence = new AtomicLong(1);
    private Socket socket;

    RemoteTcpSession(long sessionId, String host, int port, FrameTransport transport,
                     ExecutorService executor, CloseCallback closeCallback) {
        this.sessionId = sessionId;
        this.host = host;
        this.port = port;
        this.transport = transport;
        this.executor = executor;
        this.closeCallback = closeCallback;
    }

    void start() {
        executor.execute(() -> {
            try {
                Log.i(TAG, "CONNECT session=" + sessionId + " target=" + host + ":" + port);
                socket = new Socket();
                socket.connect(new InetSocketAddress(host, port), 15000);
                Log.i(TAG, "CONNECT_OK session=" + sessionId + " target=" + host + ":" + port);
                send(FrameType.CONNECT_OK, StreamPayloads.connectOk(0));
            } catch (IOException ex) {
                ProxyError error = mapConnectError(ex);
                String message = failureMessage(ex);
                Log.w(TAG, "CONNECT_FAIL session=" + sessionId +
                        " target=" + host + ":" + port +
                        " error=" + error +
                        " message=" + message, ex);
                sendQuietly(FrameType.CONNECT_FAIL,
                        StreamPayloads.connectFail(error, message));
                closeLocal();
                return;
            }

            try {
                readLoop();
            } catch (IOException ex) {
                if (!closed.get()) {
                    String message = failureMessage(ex);
                    Log.w(TAG, "READ_FAIL session=" + sessionId +
                            " target=" + host + ":" + port +
                            " message=" + message, ex);
                    close(CloseReason.INTERNAL_ERROR, message);
                }
            }
        });
    }

    void write(byte[] data) throws IOException {
        Socket current = socket;
        if (current == null || closed.get())
            throw new IOException("Session closed");
        OutputStream out = current.getOutputStream();
        out.write(data);
        out.flush();
    }

    void close(CloseReason reason, String message) {
        if (!closed.compareAndSet(false, true))
            return;
        sendQuietly(FrameType.CLOSE, StreamPayloads.close(reason, message));
        closeLocal();
    }

    void closeLocal() {
        closed.set(true);
        Log.i(TAG, "CLOSE_LOCAL session=" + sessionId + " target=" + host + ":" + port);
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
        closeCallback.onClosed(sessionId);
    }

    private void readLoop() throws IOException {
        byte[] buffer = new byte[16 * 1024];
        InputStream in = socket.getInputStream();
        while (!closed.get()) {
            int read = in.read(buffer);
            if (read < 0) {
                close(CloseReason.REMOTE_EOF, "remote eof");
                return;
            }
            byte[] payload = new byte[read];
            System.arraycopy(buffer, 0, payload, 0, read);
            send(FrameType.DATA, payload);
        }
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

    private void sendQuietly(FrameType type, byte[] payload) {
        try {
            send(type, payload);
        } catch (IOException ignored) {
        }
    }

    private static ProxyError mapConnectError(IOException ex) {
        if (ex instanceof SocketTimeoutException)
            return ProxyError.CONNECT_TIMEOUT;
        if (ex instanceof UnknownHostException)
            return ProxyError.DNS_FAILED;
        if (ex instanceof NoRouteToHostException)
            return ProxyError.NETWORK_UNREACHABLE;
        if (ex instanceof ConnectException)
            return ProxyError.CONNECT_REFUSED;
        return ProxyError.INTERNAL_ERROR;
    }

    private static String failureMessage(IOException ex) {
        String message = ex.getMessage();
        return ex.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }
}

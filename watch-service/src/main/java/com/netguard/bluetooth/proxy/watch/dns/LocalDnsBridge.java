package com.netguard.bluetooth.proxy.watch.dns;

import android.util.Log;

import com.netguard.bluetooth.proxy.core.FrameConstants;
import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.core.FrameType;
import com.netguard.bluetooth.proxy.core.ProxyFrame;
import com.netguard.bluetooth.proxy.core.SessionIdGenerator;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class LocalDnsBridge {
    private static final String TAG = "LocalDnsBridge";
    private static final int MAX_DNS_PACKET = 4096;
    private static final long QUERY_TIMEOUT_MS = 15000L;

    private final int requestedPort;
    private final FrameTransport transport;
    private final SessionIdGenerator sessionIds = new SessionIdGenerator();
    private final AtomicLong sequence = new AtomicLong(1);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Map<Long, PendingQuery> queries = new ConcurrentHashMap<>();
    private DatagramSocket socket;
    private Thread receiveThread;

    public LocalDnsBridge(int requestedPort, FrameTransport transport) {
        this.requestedPort = requestedPort;
        this.transport = transport;
    }

    public void start() throws SocketException {
        if (!running.compareAndSet(false, true))
            return;
        socket = new DatagramSocket(requestedPort);
        socket.setSoTimeout(1000);
        receiveThread = new Thread(this::receiveLoop, "local-dns-bridge");
        receiveThread.start();
        Log.i(TAG, "Started local DNS on port " + port());
    }

    public int port() {
        return socket == null ? 0 : socket.getLocalPort();
    }

    public void stop() {
        int activeQueries = queries.size();
        Log.i(TAG, "Stopping local DNS on port " + port() +
                " activeQueries=" + activeQueries);
        running.set(false);
        if (socket != null) {
            socket.close();
            socket = null;
        }
        queries.clear();
        Log.i(TAG, "Stopped local DNS clearedQueries=" + activeQueries);
    }

    public void handleFrame(ProxyFrame frame) {
        if (frame.type() != FrameType.DNS_RESPONSE)
            return;
        PendingQuery query = queries.remove(frame.sessionId());
        if (query == null) {
            Log.w(TAG, "Dropping DNS response for unknown query=" + frame.sessionId());
            return;
        }
        DatagramSocket current = socket;
        if (current == null || !running.get())
            return;

        byte[] payload = frame.payload();
        try {
            current.send(new DatagramPacket(payload, payload.length, query.client));
            Log.i(TAG, "DNS response query=" + frame.sessionId() +
                    " bytes=" + payload.length +
                    " activeQueries=" + queries.size());
        } catch (IOException ex) {
            Log.w(TAG, "DNS response send failed query=" + frame.sessionId(), ex);
        }
    }

    private void receiveLoop() {
        byte[] buffer = new byte[MAX_DNS_PACKET];
        while (running.get()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                cleanupExpiredQueries();

                long sessionId = sessionIds.nextId();
                byte[] payload = new byte[packet.getLength()];
                System.arraycopy(packet.getData(), packet.getOffset(), payload, 0, packet.getLength());
                queries.put(sessionId, new PendingQuery(packet.getSocketAddress(), System.currentTimeMillis()));
                sendDnsQuery(sessionId, payload);
                Log.i(TAG, "DNS query=" + sessionId +
                        " bytes=" + payload.length +
                        " activeQueries=" + queries.size());
            } catch (SocketTimeoutException ignored) {
                cleanupExpiredQueries();
            } catch (IOException ex) {
                if (running.get())
                    Log.w(TAG, "DNS receive failed", ex);
            }
        }
    }

    private void sendDnsQuery(long sessionId, byte[] payload) throws IOException {
        transport.send(new ProxyFrame(
                FrameConstants.VERSION,
                FrameType.DNS_QUERY,
                0,
                sessionId,
                sequence.getAndIncrement(),
                payload));
    }

    private void cleanupExpiredQueries() {
        long now = System.currentTimeMillis();
        for (Map.Entry<Long, PendingQuery> entry : queries.entrySet()) {
            if (entry.getValue().createdMs + QUERY_TIMEOUT_MS < now) {
                PendingQuery current = queries.get(entry.getKey());
                if (current == entry.getValue()) {
                    queries.remove(entry.getKey());
                    Log.w(TAG, "DNS query timeout query=" + entry.getKey() +
                            " activeQueries=" + queries.size());
                }
            }
        }
    }

    private static final class PendingQuery {
        final SocketAddress client;
        final long createdMs;

        PendingQuery(SocketAddress client, long createdMs) {
            this.client = client;
            this.createdMs = createdMs;
        }
    }
}

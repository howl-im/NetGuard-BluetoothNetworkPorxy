package com.netguard.bluetooth.proxy.phone.dns;

import android.util.Log;

import com.netguard.bluetooth.proxy.core.FrameConstants;
import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.core.FrameType;
import com.netguard.bluetooth.proxy.core.ProxyFrame;
import com.netguard.bluetooth.proxy.phone.client.PhoneProxyConfig;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class RemoteDnsResolver {
    private static final String TAG = "RemoteDnsResolver";
    private static final int MAX_DNS_PACKET = 4096;

    private final FrameTransport transport;
    private final PhoneProxyConfig config;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicLong sequence = new AtomicLong(1);

    public RemoteDnsResolver(FrameTransport transport, PhoneProxyConfig config) {
        this.transport = transport;
        this.config = config;
    }

    public void handleFrame(ProxyFrame frame) {
        if (frame.type() != FrameType.DNS_QUERY || closed.get())
            return;
        byte[] query = frame.payload();
        executor.execute(() -> resolve(frame.sessionId(), query));
    }

    public void close() {
        if (!closed.compareAndSet(false, true))
            return;
        executor.shutdownNow();
        Log.i(TAG, "Closed remote DNS resolver");
    }

    private void resolve(long sessionId, byte[] query) {
        Log.i(TAG, "DNS_QUERY session=" + sessionId +
                " bytes=" + query.length +
                " server=" + config.dnsServer() + ":" + config.dnsPort());
        byte[] response;
        try {
            response = queryDns(query);
            Log.i(TAG, "DNS_RESPONSE session=" + sessionId +
                    " bytes=" + response.length);
        } catch (SocketTimeoutException ex) {
            Log.w(TAG, "DNS timeout session=" + sessionId, ex);
            response = servFail(query);
        } catch (IOException ex) {
            Log.w(TAG, "DNS failed session=" + sessionId, ex);
            response = servFail(query);
        }
        sendResponse(sessionId, response);
    }

    private byte[] queryDns(byte[] query) throws IOException {
        DatagramSocket socket = new DatagramSocket();
        socket.setSoTimeout(config.dnsTimeoutMillis());
        try {
            InetSocketAddress server = new InetSocketAddress(config.dnsServer(), config.dnsPort());
            socket.send(new DatagramPacket(query, query.length, server));
            byte[] buffer = new byte[MAX_DNS_PACKET];
            DatagramPacket response = new DatagramPacket(buffer, buffer.length);
            socket.receive(response);
            byte[] payload = new byte[response.getLength()];
            System.arraycopy(response.getData(), response.getOffset(), payload, 0, response.getLength());
            return payload;
        } finally {
            socket.close();
        }
    }

    private void sendResponse(long sessionId, byte[] payload) {
        if (closed.get())
            return;
        try {
            transport.send(new ProxyFrame(
                    FrameConstants.VERSION,
                    FrameType.DNS_RESPONSE,
                    0,
                    sessionId,
                    sequence.getAndIncrement(),
                    payload));
        } catch (IOException ex) {
            Log.w(TAG, "DNS response frame send failed session=" + sessionId, ex);
        }
    }

    private static byte[] servFail(byte[] query) {
        if (query.length < 12)
            return new byte[0];
        byte[] response = new byte[query.length];
        System.arraycopy(query, 0, response, 0, query.length);
        response[2] = (byte) ((response[2] & 0x7F) | 0x80);
        response[3] = (byte) ((response[3] & 0xF0) | 0x02);
        response[6] = 0;
        response[7] = 0;
        response[8] = 0;
        response[9] = 0;
        response[10] = 0;
        response[11] = 0;
        return response;
    }
}

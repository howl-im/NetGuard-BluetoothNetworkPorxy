package com.netguard.bluetooth.proxy.phone.client;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.util.Log;

import com.netguard.bluetooth.proxy.core.FrameCodec;
import com.netguard.bluetooth.proxy.core.FrameConstants;
import com.netguard.bluetooth.proxy.core.FrameHandler;
import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.core.FrameType;
import com.netguard.bluetooth.proxy.core.ProxyFrame;
import com.netguard.bluetooth.proxy.core.StreamPayloads;
import com.netguard.bluetooth.proxy.phone.bluetooth.RfcommFrameTransport;
import com.netguard.bluetooth.proxy.phone.dns.RemoteDnsResolver;
import com.netguard.bluetooth.proxy.phone.tcp.RemoteTcpSessionManager;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class PhoneProxyClient {
    private static final String TAG = "PhoneProxyClient";

    private final PhoneProxyConfig config;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile PhoneProxyState state = PhoneProxyState.STOPPED;
    private volatile FrameTransport transport;
    private volatile RemoteTcpSessionManager sessionManager;
    private volatile RemoteDnsResolver dnsResolver;
    private volatile PhoneProxyListener listener;
    private volatile BluetoothDevice currentDevice;

    public PhoneProxyClient() {
        this(PhoneProxyConfig.defaults());
    }

    public PhoneProxyClient(PhoneProxyConfig config) {
        this.config = config;
    }

    public void start(BluetoothDevice device, PhoneProxyListener listener) {
        this.listener = listener;
        this.currentDevice = device;
        if (!running.compareAndSet(false, true))
            return;
        Log.i(TAG, "Starting phone proxy client");
        executor.execute(() -> connectLoop(device));
    }

    public void stop() {
        Log.i(TAG, "Stopping phone proxy client");
        running.set(false);
        setState(PhoneProxyState.STOPPING);
        closeTransport();
        setState(PhoneProxyState.STOPPED);
    }

    public boolean isRunning() {
        return running.get();
    }

    public PhoneProxyState state() {
        return state;
    }

    private void connectLoop(BluetoothDevice device) {
        while (running.get()) {
            try {
                setState(PhoneProxyState.CONNECTING);
                Log.i(TAG, "Connecting RFCOMM socket");
                BluetoothSocket socket = device.createRfcommSocketToServiceRecord(config.serviceUuid());
                socket.connect();
                Log.i(TAG, "RFCOMM socket connected");

                RfcommFrameTransport nextTransport =
                        new RfcommFrameTransport(socket, new FrameCodec(FrameConstants.DEFAULT_MAX_FRAME_SIZE));
                sessionManager = new RemoteTcpSessionManager(nextTransport, config.maxSessions());
                dnsResolver = new RemoteDnsResolver(nextTransport, config);
                transport = nextTransport;
                nextTransport.start(new ClientFrameHandler());
                nextTransport.send(ProxyFrame.connection(
                        FrameType.HELLO,
                        StreamPayloads.hello(
                                FrameConstants.VERSION,
                                FrameConstants.VERSION,
                                FrameConstants.DEFAULT_MAX_FRAME_SIZE,
                                FrameConstants.FEATURE_STREAM_MODE |
                                        FrameConstants.FEATURE_PING |
                                        FrameConstants.FEATURE_DNS,
                                2)));
                return;
            } catch (Throwable ex) {
                Log.w(TAG, "RFCOMM connect failed", ex);
                notifyError(ex);
                closeTransport();
                sleepBeforeRetry();
            }
        }
    }

    private void sleepBeforeRetry() {
        setState(PhoneProxyState.RETRY_WAIT);
        try {
            Thread.sleep(config.retryDelayMillis());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void closeTransport() {
        if (sessionManager != null) {
            Log.i(TAG, "Closing remote TCP session manager");
            sessionManager.closeAll();
            sessionManager = null;
        }
        if (dnsResolver != null) {
            Log.i(TAG, "Closing remote DNS resolver");
            dnsResolver.close();
            dnsResolver = null;
        }
        if (transport != null) {
            try {
                Log.i(TAG, "Closing RFCOMM transport");
                transport.close();
            } catch (IOException ignored) {
            }
            transport = null;
        }
    }

    private void setState(PhoneProxyState next) {
        state = next;
        PhoneProxyListener current = listener;
        if (current != null)
            current.onStateChanged(next);
    }

    private void notifyError(Throwable error) {
        PhoneProxyListener current = listener;
        if (current != null)
            current.onError(error);
    }

    private final class ClientFrameHandler implements FrameHandler {
        @Override
        public void onFrame(ProxyFrame frame) {
            if (frame.type() == FrameType.HELLO_ACK) {
                setState(PhoneProxyState.CONNECTED);
                return;
            }
            if (frame.type() == FrameType.PONG)
                return;
            if (frame.type() == FrameType.DNS_QUERY) {
                RemoteDnsResolver resolver = dnsResolver;
                if (resolver != null)
                    resolver.handleFrame(frame);
                return;
            }
            RemoteTcpSessionManager manager = sessionManager;
            if (manager != null)
                manager.handleFrame(frame);
        }

        @Override
        public void onClosed(Throwable cause) {
            Log.i(TAG, "RFCOMM transport closed cause=" +
                    (cause == null ? "normal" : cause.getMessage()));
            if (cause != null)
                notifyError(cause);
            closeTransport();
            BluetoothDevice device = currentDevice;
            if (running.get() && device != null) {
                executor.execute(() -> {
                    sleepBeforeRetry();
                    connectLoop(device);
                });
            }
        }
    }
}

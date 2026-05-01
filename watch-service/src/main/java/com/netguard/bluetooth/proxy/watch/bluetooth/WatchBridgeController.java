package com.netguard.bluetooth.proxy.watch.bluetooth;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import com.netguard.bluetooth.proxy.core.FrameCodec;
import com.netguard.bluetooth.proxy.core.FrameConstants;
import com.netguard.bluetooth.proxy.core.FrameHandler;
import com.netguard.bluetooth.proxy.core.FrameTransport;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class WatchBridgeController {
    public interface Listener {
        void onConnected(FrameTransport transport);

        void onDisconnected(Throwable cause);
    }

    public static final UUID DEFAULT_SERVICE_UUID =
            UUID.fromString("6a1f6d9c-8b8d-4b15-a017-7f3d6f6c2a01");

    private final Listener listener;
    private final FrameHandler frameHandler;
    private final Context context;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread acceptThread;
    private BluetoothServerSocket serverSocket;
    private RfcommFrameTransport transport;

    public WatchBridgeController(Context context, Listener listener, FrameHandler frameHandler) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.frameHandler = frameHandler;
    }

    public void start() {
        if (!running.compareAndSet(false, true))
            return;
        acceptThread = new Thread(this::acceptLoop, "watch-rfcomm-accept");
        acceptThread.start();
    }

    public void stop() {
        running.set(false);
        closeServerSocket();
        if (transport != null) {
            try {
                transport.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void acceptLoop() {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            running.set(false);
            listener.onDisconnected(new IllegalStateException("Bluetooth unavailable"));
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) !=
                        PackageManager.PERMISSION_GRANTED) {
            running.set(false);
            listener.onDisconnected(new SecurityException("Bluetooth permission denied"));
            return;
        }

        while (running.get()) {
            try {
                serverSocket = adapter.listenUsingRfcommWithServiceRecord(
                        "NetGuard Bluetooth Proxy",
                        DEFAULT_SERVICE_UUID);
                BluetoothSocket socket = serverSocket.accept();
                closeServerSocket();
                transport = new RfcommFrameTransport(
                        socket,
                        new FrameCodec(FrameConstants.DEFAULT_MAX_FRAME_SIZE),
                        this::onTransportClosed);
                listener.onConnected(transport);
                transport.start(frameHandler);
                return;
            } catch (Throwable ex) {
                if (running.get())
                    listener.onDisconnected(ex);
            }
        }
    }

    private void closeServerSocket() {
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
    }

    private void onTransportClosed(Throwable cause) {
        transport = null;
        listener.onDisconnected(cause);
        if (running.get()) {
            acceptThread = new Thread(this::acceptLoop, "watch-rfcomm-accept");
            acceptThread.start();
        }
    }
}

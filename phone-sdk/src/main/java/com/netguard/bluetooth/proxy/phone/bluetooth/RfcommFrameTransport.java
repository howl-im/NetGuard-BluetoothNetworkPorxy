package com.netguard.bluetooth.proxy.phone.bluetooth;

import android.bluetooth.BluetoothSocket;

import com.netguard.bluetooth.proxy.core.FrameCodec;
import com.netguard.bluetooth.proxy.core.FrameHandler;
import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.core.ProxyFrame;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RfcommFrameTransport implements FrameTransport {
    private final BluetoothSocket socket;
    private final FrameCodec codec;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final AtomicBoolean open = new AtomicBoolean(true);
    private volatile FrameHandler handler;
    private Thread readerThread;

    public RfcommFrameTransport(BluetoothSocket socket, FrameCodec codec) {
        this.socket = socket;
        this.codec = codec;
    }

    @Override
    public void start(FrameHandler handler) {
        this.handler = handler;
        readerThread = new Thread(this::readLoop, "phone-rfcomm-reader");
        readerThread.start();
    }

    @Override
    public void send(ProxyFrame frame) throws IOException {
        if (!isOpen())
            throw new IOException("Transport closed");
        writer.execute(() -> {
            try {
                OutputStream out = socket.getOutputStream();
                codec.encode(frame, out);
                out.flush();
            } catch (IOException ex) {
                closeWithError(ex);
            }
        });
    }

    @Override
    public boolean isOpen() {
        return open.get();
    }

    @Override
    public void close() throws IOException {
        closeWithError(null);
    }

    private void readLoop() {
        try {
            InputStream in = socket.getInputStream();
            while (isOpen()) {
                ProxyFrame frame = codec.decode(in);
                FrameHandler current = handler;
                if (current != null)
                    current.onFrame(frame);
            }
        } catch (IOException ex) {
            closeWithError(ex);
        }
    }

    private void closeWithError(Throwable cause) {
        if (!open.compareAndSet(true, false))
            return;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
        writer.shutdownNow();
        FrameHandler current = handler;
        if (current != null)
            current.onClosed(cause);
    }
}

package com.netguard.bluetooth.proxy.watch.bluetooth;

import com.netguard.bluetooth.proxy.core.FrameHandler;
import com.netguard.bluetooth.proxy.core.FrameConstants;
import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.core.FrameType;
import com.netguard.bluetooth.proxy.core.ProxyFrame;
import com.netguard.bluetooth.proxy.core.StreamPayloads;
import com.netguard.bluetooth.proxy.watch.socks.LocalSocks5Bridge;

import java.io.IOException;

public final class WatchFrameHandler implements FrameHandler {
    private volatile FrameTransport transport;
    private volatile LocalSocks5Bridge socksBridge;

    public void attach(FrameTransport transport, LocalSocks5Bridge socksBridge) {
        this.transport = transport;
        this.socksBridge = socksBridge;
    }

    public void detach() {
        transport = null;
        socksBridge = null;
    }

    @Override
    public void onFrame(ProxyFrame frame) {
        if (frame.type() == FrameType.HELLO) {
            sendHelloAck();
            return;
        }
        if (frame.type() == FrameType.PING) {
            sendConnectionFrame(FrameType.PONG, frame.payload());
            return;
        }
        LocalSocks5Bridge bridge = socksBridge;
        if (bridge != null)
            bridge.handleFrame(frame);
    }

    @Override
    public void onClosed(Throwable cause) {
        detach();
    }

    private void sendHelloAck() {
        sendConnectionFrame(
                FrameType.HELLO_ACK,
                StreamPayloads.helloAck(
                        FrameConstants.VERSION,
                        FrameConstants.DEFAULT_MAX_FRAME_SIZE,
                        FrameConstants.FEATURE_STREAM_MODE |
                                FrameConstants.FEATURE_PING));
    }

    private void sendConnectionFrame(FrameType type, byte[] payload) {
        FrameTransport current = transport;
        if (current == null)
            return;
        try {
            current.send(ProxyFrame.connection(type, payload));
        } catch (IOException ignored) {
        }
    }
}

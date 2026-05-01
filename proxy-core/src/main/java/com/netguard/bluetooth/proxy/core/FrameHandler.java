package com.netguard.bluetooth.proxy.core;

public interface FrameHandler {
    void onFrame(ProxyFrame frame);

    void onClosed(Throwable cause);
}

package com.netguard.bluetooth.proxy.core;

import java.io.Closeable;
import java.io.IOException;

public interface FrameTransport extends Closeable {
    void start(FrameHandler handler);

    void send(ProxyFrame frame) throws IOException;

    boolean isOpen();
}

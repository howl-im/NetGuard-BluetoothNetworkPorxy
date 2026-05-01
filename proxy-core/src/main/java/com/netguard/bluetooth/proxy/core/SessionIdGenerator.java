package com.netguard.bluetooth.proxy.core;

import java.util.concurrent.atomic.AtomicLong;

public final class SessionIdGenerator {
    private final AtomicLong next = new AtomicLong(1);

    public long nextId() {
        long id = next.getAndIncrement();
        if (id == FrameConstants.CONNECTION_SESSION_ID)
            id = next.getAndIncrement();
        return id;
    }
}

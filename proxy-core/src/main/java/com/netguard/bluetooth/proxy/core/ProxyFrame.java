package com.netguard.bluetooth.proxy.core;

import java.util.Arrays;

public final class ProxyFrame {
    private final int version;
    private final FrameType type;
    private final int flags;
    private final long sessionId;
    private final long sequence;
    private final byte[] payload;

    public ProxyFrame(int version, FrameType type, int flags, long sessionId, long sequence, byte[] payload) {
        if (type == null)
            throw new IllegalArgumentException("type == null");
        this.version = version;
        this.type = type;
        this.flags = flags;
        this.sessionId = sessionId;
        this.sequence = sequence;
        this.payload = (payload == null ? new byte[0] : Arrays.copyOf(payload, payload.length));
    }

    public static ProxyFrame connection(FrameType type, byte[] payload) {
        return new ProxyFrame(
                FrameConstants.VERSION,
                type,
                0,
                FrameConstants.CONNECTION_SESSION_ID,
                0,
                payload);
    }

    public int version() {
        return version;
    }

    public FrameType type() {
        return type;
    }

    public int flags() {
        return flags;
    }

    public long sessionId() {
        return sessionId;
    }

    public long sequence() {
        return sequence;
    }

    public byte[] payload() {
        return Arrays.copyOf(payload, payload.length);
    }

    byte[] payloadUnsafe() {
        return payload;
    }
}

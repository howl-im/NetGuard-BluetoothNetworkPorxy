package com.netguard.bluetooth.proxy.core;

public final class FrameConstants {
    public static final int MAGIC = 0x4E47;
    public static final int VERSION = 1;
    public static final int FIXED_HEADER_LENGTH = 24;
    public static final int DEFAULT_MAX_FRAME_SIZE = 64 * 1024;
    public static final long CONNECTION_SESSION_ID = 0L;

    public static final int FEATURE_STREAM_MODE = 1;
    public static final int FEATURE_WINDOW_UPDATE = 1 << 1;
    public static final int FEATURE_PING = 1 << 2;
    public static final int FEATURE_DNS = 1 << 3;

    private FrameConstants() {
    }
}

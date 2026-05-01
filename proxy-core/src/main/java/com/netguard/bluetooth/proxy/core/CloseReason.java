package com.netguard.bluetooth.proxy.core;

public enum CloseReason {
    NORMAL(1),
    LOCAL_EOF(2),
    REMOTE_EOF(3),
    TRANSPORT_CLOSED(4),
    TIMEOUT(5),
    CONNECT_FAILED(6),
    PROTOCOL_ERROR(7),
    INTERNAL_ERROR(8);

    private final int code;

    CloseReason(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }
}

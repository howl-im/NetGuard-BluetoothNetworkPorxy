package com.netguard.bluetooth.proxy.core;

public enum ProxyError {
    DNS_FAILED(1),
    CONNECT_TIMEOUT(2),
    CONNECT_REFUSED(3),
    NETWORK_UNREACHABLE(4),
    PROTOCOL_ERROR(5),
    INTERNAL_ERROR(6);

    private final int code;

    ProxyError(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }
}

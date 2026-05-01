package com.netguard.bluetooth.proxy.core;

public enum FrameType {
    HELLO(0x01),
    HELLO_ACK(0x02),
    CONNECT(0x03),
    CONNECT_OK(0x04),
    CONNECT_FAIL(0x05),
    DATA(0x06),
    CLOSE(0x07),
    PING(0x08),
    PONG(0x09),
    WINDOW_UPDATE(0x0A),
    DNS_QUERY(0x0B),
    DNS_RESPONSE(0x0C),
    IP_PACKET(0x20),
    PACKET_CLOSE(0x21),
    LINK_STATUS(0x22);

    private final int code;

    FrameType(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static FrameType fromCode(int code) throws FrameParseException {
        for (FrameType type : values()) {
            if (type.code == code)
                return type;
        }
        throw new FrameParseException("Unknown frame type " + code);
    }
}

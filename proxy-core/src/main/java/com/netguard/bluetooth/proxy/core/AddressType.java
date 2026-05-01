package com.netguard.bluetooth.proxy.core;

public enum AddressType {
    IPV4(1),
    IPV6(2),
    DOMAIN(3);

    private final int code;

    AddressType(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static AddressType fromCode(int code) throws FrameParseException {
        for (AddressType type : values()) {
            if (type.code == code)
                return type;
        }
        throw new FrameParseException("Unknown address type " + code);
    }
}

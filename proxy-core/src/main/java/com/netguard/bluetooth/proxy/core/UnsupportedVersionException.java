package com.netguard.bluetooth.proxy.core;

public class UnsupportedVersionException extends FrameParseException {
    public UnsupportedVersionException(String message) {
        super(message);
    }
}

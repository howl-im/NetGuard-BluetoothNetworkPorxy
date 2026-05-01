package com.netguard.bluetooth.proxy.core;

import java.io.IOException;

public class FrameParseException extends IOException {
    public FrameParseException(String message) {
        super(message);
    }

    public FrameParseException(String message, Throwable cause) {
        super(message, cause);
    }
}

package com.netguard.bluetooth.proxy.watch.nativebridge;

public final class NetGuardNative {
    static {
        System.loadLibrary("netguard-proxy");
    }

    private NetGuardNative() {
    }

    public static native int nativeVersion();
}

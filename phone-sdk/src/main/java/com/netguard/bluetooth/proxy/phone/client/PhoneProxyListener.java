package com.netguard.bluetooth.proxy.phone.client;

public interface PhoneProxyListener {
    void onStateChanged(PhoneProxyState state);

    void onError(Throwable error);
}

package com.netguard.bluetooth.proxy.core;

public final class ConnectRequest {
    private final AddressType addressType;
    private final String host;
    private final int port;

    public ConnectRequest(AddressType addressType, String host, int port) {
        if (addressType == null)
            throw new IllegalArgumentException("addressType == null");
        if (host == null || host.length() == 0)
            throw new IllegalArgumentException("host is empty");
        if (port <= 0 || port > 65535)
            throw new IllegalArgumentException("invalid port " + port);
        this.addressType = addressType;
        this.host = host;
        this.port = port;
    }

    public AddressType addressType() {
        return addressType;
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }
}

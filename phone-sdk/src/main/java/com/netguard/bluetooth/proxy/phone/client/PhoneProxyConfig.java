package com.netguard.bluetooth.proxy.phone.client;

import java.util.UUID;

public final class PhoneProxyConfig {
    public static final UUID DEFAULT_SERVICE_UUID =
            UUID.fromString("6a1f6d9c-8b8d-4b15-a017-7f3d6f6c2a01");

    private final UUID serviceUuid;
    private final long retryDelayMillis;
    private final int maxSessions;

    public PhoneProxyConfig(UUID serviceUuid, long retryDelayMillis, int maxSessions) {
        this.serviceUuid = serviceUuid;
        this.retryDelayMillis = retryDelayMillis;
        this.maxSessions = maxSessions;
    }

    public static PhoneProxyConfig defaults() {
        return new PhoneProxyConfig(DEFAULT_SERVICE_UUID, 5000L, 64);
    }

    public UUID serviceUuid() {
        return serviceUuid;
    }

    public long retryDelayMillis() {
        return retryDelayMillis;
    }

    public int maxSessions() {
        return maxSessions;
    }
}

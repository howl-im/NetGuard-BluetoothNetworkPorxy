package com.netguard.bluetooth.proxy.watch.vpn;

import android.content.Context;
import android.content.SharedPreferences;

public final class VpnRoutingConfig {
    public static final String PREFS_NAME = "watch_vpn_routing";
    public static final String KEY_MODE = "mode";
    public static final String KEY_ALLOWED_PACKAGE = "allowed_package";
    public static final String KEY_AUTO_FALLBACK = "auto_fallback";
    public static final String KEY_DEBUG_DIRECT_NETWORK = "debug_direct_network";

    public static final String MODE_TEST_APP = "test_app";
    public static final String MODE_PACKAGE = "package";
    public static final String MODE_ALL = "all";

    public static final String DEBUG_DIRECT_NETWORK_SYSTEM = "system";
    public static final String DEBUG_DIRECT_NETWORK_DOWN = "down";
    public static final String DEBUG_DIRECT_NETWORK_UP = "up";

    public static final String TEST_TRAFFIC_PACKAGE = "com.netguard.bluetooth.proxy.watchtest";

    private VpnRoutingConfig() {
    }

    public static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String normalizeMode(String mode) {
        if (MODE_PACKAGE.equals(mode) || MODE_ALL.equals(mode))
            return mode;
        return MODE_TEST_APP;
    }

    public static String modeLabel(String mode) {
        String normalized = normalizeMode(mode);
        if (MODE_ALL.equals(normalized))
            return "All apps";
        if (MODE_PACKAGE.equals(normalized))
            return "Package";
        return "Traffic Test app";
    }

    public static String normalizeDebugDirectNetwork(String state) {
        if (DEBUG_DIRECT_NETWORK_DOWN.equals(state) || DEBUG_DIRECT_NETWORK_UP.equals(state))
            return state;
        return DEBUG_DIRECT_NETWORK_SYSTEM;
    }
}

package com.netguard.bluetooth.proxy.watch.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.watch.bluetooth.WatchBridgeController;
import com.netguard.bluetooth.proxy.watch.bluetooth.WatchFrameHandler;
import com.netguard.bluetooth.proxy.watch.dns.LocalDnsBridge;
import com.netguard.bluetooth.proxy.watch.socks.LocalSocks5Bridge;
import com.netguard.bluetooth.proxy.watch.vpn.VpnRoutingConfig;
import com.netguard.bluetooth.proxy.watch.vpn.WatchVpnService;

import java.io.IOException;

public final class WatchProxyService extends Service implements WatchBridgeController.Listener {
    public static final String ACTION_START = "com.netguard.bluetooth.proxy.watch.action.START";
    public static final String ACTION_STOP = "com.netguard.bluetooth.proxy.watch.action.STOP";
    public static final String ACTION_START_VPN = "com.netguard.bluetooth.proxy.watch.action.START_VPN";
    public static final String ACTION_STOP_VPN = "com.netguard.bluetooth.proxy.watch.action.STOP_VPN";
    public static final String ACTION_REFRESH_CONFIG = "com.netguard.bluetooth.proxy.watch.action.REFRESH_CONFIG";
    public static final String ACTION_STATUS = "com.netguard.bluetooth.proxy.watch.action.STATUS";
    public static final String EXTRA_STATE = "state";
    public static final String EXTRA_SOCKS_PORT = "socks_port";
    public static final String EXTRA_DNS_PORT = "dns_port";
    public static final String EXTRA_ERROR = "error";
    public static final String EXTRA_CONNECT_COUNT = "connect_count";
    public static final String EXTRA_DISCONNECT_COUNT = "disconnect_count";
    public static final String EXTRA_VPN_START_COUNT = "vpn_start_count";
    public static final String EXTRA_VPN_STOP_COUNT = "vpn_stop_count";
    public static final String EXTRA_UPTIME_MS = "uptime_ms";
    public static final String EXTRA_ROUTE_MODE = "route_mode";
    public static final String EXTRA_ALLOWED_PACKAGE = "allowed_package";
    public static final String EXTRA_AUTO_FALLBACK_ENABLED = "auto_fallback_enabled";
    public static final String EXTRA_DIRECT_NETWORK_AVAILABLE = "direct_network_available";
    public static final String EXTRA_AUTO_FALLBACK_ACTIVE = "auto_fallback_active";
    public static final String EXTRA_DEBUG_DIRECT_NETWORK = "debug_direct_network";

    private static final int NOTIFICATION_ID = 1001;
    private static final String CHANNEL_ID = "watch_proxy";
    private static final String TAG = "WatchProxyService";
    private static final long FALLBACK_START_DELAY_MS = 300L;
    private static final long FALLBACK_STOP_DELAY_MS = 300L;

    private WatchBridgeController bridgeController;
    private LocalSocks5Bridge socksBridge;
    private LocalDnsBridge dnsBridge;
    private WatchFrameHandler frameHandler;
    private ConnectivityManager connectivityManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ConnectivityManager.NetworkCallback networkCallback;
    private long serviceStartMs;
    private int connectCount;
    private int disconnectCount;
    private int vpnStartCount;
    private int vpnStopCount;
    private boolean vpnRequested;
    private boolean listenerStarted;
    private boolean autoFallbackEnabled;
    private boolean directNetworkAvailable = true;
    private boolean autoFallbackVpnActive;
    private String debugDirectNetwork = VpnRoutingConfig.DEBUG_DIRECT_NETWORK_SYSTEM;

    private final Runnable fallbackStartRunnable = () -> {
        if (autoFallbackEnabled && !directNetworkAvailable)
            activateAutoFallback("direct network unavailable");
    };

    private final Runnable fallbackStopRunnable = () -> {
        if (autoFallbackEnabled && directNetworkAvailable)
            deactivateAutoFallback("direct network restored");
    };

    @Override
    public void onCreate() {
        super.onCreate();
        serviceStartMs = System.currentTimeMillis();
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        frameHandler = new WatchFrameHandler();
        bridgeController = new WatchBridgeController(this, this, frameHandler);
        Log.i(TAG, "Created watch proxy service");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = (intent == null ? ACTION_START : intent.getAction());
        Log.i(TAG, "onStartCommand action=" + action);
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_REFRESH_CONFIG.equals(action)) {
            updateAutoFallbackConfig();
            if (!listenerStarted && !autoFallbackEnabled)
                stopSelf();
            return START_STICKY;
        }
        if (ACTION_START_VPN.equals(action)) {
            startWatchVpnIfPrepared(loadRouteConfig(), false);
            return START_STICKY;
        }
        if (ACTION_STOP_VPN.equals(action)) {
            stopWatchVpn(false);
            return START_STICKY;
        }

        startForeground(NOTIFICATION_ID, buildNotification("Waiting for phone"));
        listenerStarted = true;
        updateAutoFallbackConfig();
        broadcastStatus("LISTENING", 0, null);
        bridgeController.start();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "Destroying watch proxy service");
        unregisterNetworkCallback();
        handler.removeCallbacks(fallbackStartRunnable);
        handler.removeCallbacks(fallbackStopRunnable);
        bridgeController.stop();
        stopWatchVpn(true);
        stopSocksBridge();
        stopDnsBridge();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onConnected(FrameTransport transport) {
        try {
            connectCount++;
            Log.i(TAG, "RFCOMM connected connectCount=" + connectCount);
            stopSocksBridge();
            stopDnsBridge();
            socksBridge = new LocalSocks5Bridge(0, transport);
            socksBridge.start();
            dnsBridge = new LocalDnsBridge(0, transport);
            dnsBridge.start();
            frameHandler.attach(transport, socksBridge, dnsBridge);
            int port = socksBridge.port();
            int dnsPort = dnsBridge.port();
            Log.i(TAG, "Local SOCKS ready port=" + port + " DNS port=" + dnsPort);
            startForeground(NOTIFICATION_ID, buildNotification(
                    "Connected, SOCKS " + port + ", DNS " + dnsPort));
            broadcastStatus("CONNECTED", port, null);
            if (autoFallbackEnabled)
                evaluateAutoFallbackNow("phone connected");
            else
                startWatchVpnIfPrepared(loadRouteConfig(), false);
        } catch (IOException ignored) {
            broadcastStatus("ERROR", 0, ignored.getMessage());
            stopSelf();
        }
    }

    @Override
    public void onDisconnected(Throwable cause) {
        disconnectCount++;
        Log.i(TAG, "RFCOMM disconnected disconnectCount=" + disconnectCount +
                " cause=" + (cause == null ? "normal" : cause.getMessage()));
        frameHandler.detach();
        stopWatchVpn(true);
        stopSocksBridge();
        stopDnsBridge();
        if (cause == null)
            broadcastStatus("LISTENING", 0, null);
        else
            broadcastStatus("LISTENING", 0, cause.getMessage());
    }

    private void stopSocksBridge() {
        if (socksBridge != null) {
            Log.i(TAG, "Stopping SOCKS bridge port=" + socksBridge.port());
            socksBridge.stop();
            socksBridge = null;
        }
    }

    private void stopDnsBridge() {
        if (dnsBridge != null) {
            Log.i(TAG, "Stopping DNS bridge port=" + dnsBridge.port());
            dnsBridge.stop();
            dnsBridge = null;
        }
    }

    private void startWatchVpnIfPrepared(RouteConfig routeConfig, boolean autoFallback) {
        int port = socksBridge == null ? 0 : socksBridge.port();
        int dnsPort = dnsBridge == null ? 0 : dnsBridge.port();
        if (port <= 0) {
            Log.w(TAG, "Cannot start VPN, SOCKS port is not ready");
            broadcastStatus("VPN_ERROR", 0, "SOCKS port is not ready");
            return;
        }
        if (dnsPort <= 0) {
            Log.w(TAG, "Cannot start VPN, DNS port is not ready");
            broadcastStatus("VPN_ERROR", 0, "DNS port is not ready");
            return;
        }
        if (VpnService.prepare(this) != null) {
            Log.w(TAG, "Cannot start VPN, permission is not granted");
            broadcastStatus("VPN_PERMISSION_REQUIRED", port, "Grant VPN permission on the watch");
            return;
        }

        Log.i(TAG, "Starting VPN on SOCKS port=" + port +
                " DNS port=" + dnsPort +
                " mode=" + routeConfig.mode +
                " package=" + routeConfig.allowedPackage +
                " autoFallback=" + autoFallback);
        Intent intent = new Intent(this, WatchVpnService.class);
        intent.setAction(WatchVpnService.ACTION_START);
        intent.putExtra(WatchVpnService.EXTRA_SOCKS_PORT, port);
        intent.putExtra(WatchVpnService.EXTRA_DNS_PORT, dnsPort);
        intent.putExtra(WatchVpnService.EXTRA_ROUTE_MODE, routeConfig.mode);
        intent.putExtra(WatchVpnService.EXTRA_ALLOWED_PACKAGE, routeConfig.allowedPackage);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            startForegroundService(intent);
        else
            startService(intent);
        vpnRequested = true;
        autoFallbackVpnActive = autoFallback;
        vpnStartCount++;
        broadcastStatus("VPN_STARTING", port, null);
    }

    private void stopWatchVpn(boolean suppressStopStatus) {
        boolean wasRequested = vpnRequested;
        if (wasRequested) {
            vpnRequested = false;
            autoFallbackVpnActive = false;
            vpnStopCount++;
        }
        Log.i(TAG, "Stopping VPN requested=" + wasRequested +
                " suppressStatus=" + suppressStopStatus +
                " vpnStopCount=" + vpnStopCount);
        Intent intent = new Intent(this, WatchVpnService.class);
        intent.setAction(WatchVpnService.ACTION_STOP);
        intent.putExtra(WatchVpnService.EXTRA_SUPPRESS_STOP_STATUS, suppressStopStatus);
        startService(intent);
    }

    private void updateAutoFallbackConfig() {
        boolean enabled = VpnRoutingConfig.preferences(this)
                .getBoolean(VpnRoutingConfig.KEY_AUTO_FALLBACK, false);
        debugDirectNetwork = VpnRoutingConfig.normalizeDebugDirectNetwork(
                VpnRoutingConfig.preferences(this).getString(
                        VpnRoutingConfig.KEY_DEBUG_DIRECT_NETWORK,
                        VpnRoutingConfig.DEBUG_DIRECT_NETWORK_SYSTEM));
        boolean callbackMatches = (networkCallback != null) == enabled;
        if (autoFallbackEnabled == enabled && callbackMatches) {
            updateDirectNetworkState(hasDirectNetwork(), "config unchanged");
            return;
        }

        autoFallbackEnabled = enabled;
        Log.i(TAG, "Auto fallback enabled=" + autoFallbackEnabled);
        if (autoFallbackEnabled) {
            directNetworkAvailable = hasDirectNetwork();
            registerNetworkCallback();
            evaluateAutoFallbackNow("auto fallback enabled");
        } else {
            unregisterNetworkCallback();
            handler.removeCallbacks(fallbackStartRunnable);
            handler.removeCallbacks(fallbackStopRunnable);
            if (autoFallbackVpnActive)
                stopWatchVpn(false);
            broadcastStatus("AUTO_FALLBACK_OFF", socksBridge == null ? 0 : socksBridge.port(), null);
        }
    }

    private void registerNetworkCallback() {
        if (connectivityManager == null || networkCallback != null)
            return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                updateDirectNetworkState(hasDirectNetwork(), "network available");
            }

            @Override
            public void onLost(Network network) {
                updateDirectNetworkState(hasDirectNetwork(), "network lost");
            }

            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                updateDirectNetworkState(hasDirectNetwork(), "network capabilities changed");
            }
        };
        try {
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            connectivityManager.registerNetworkCallback(request, networkCallback);
        } catch (Throwable ex) {
            Log.w(TAG, "Network callback registration failed", ex);
            networkCallback = null;
        }
    }

    private void unregisterNetworkCallback() {
        if (connectivityManager == null || networkCallback == null)
            return;
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback);
        } catch (Throwable ex) {
            Log.w(TAG, "Network callback unregister failed", ex);
        }
        networkCallback = null;
    }

    private void updateDirectNetworkState(boolean available, String reason) {
        if (directNetworkAvailable == available) {
            broadcastStatus(autoFallbackVpnActive ? "FALLBACK_ACTIVE" : "FALLBACK_STANDBY",
                    socksBridge == null ? 0 : socksBridge.port(), null);
            return;
        }

        directNetworkAvailable = available;
        Log.i(TAG, "Direct network available=" + directNetworkAvailable + " reason=" + reason);
        evaluateAutoFallbackNow(reason);
    }

    private void evaluateAutoFallbackNow(String reason) {
        if (!autoFallbackEnabled)
            return;

        handler.removeCallbacks(fallbackStartRunnable);
        handler.removeCallbacks(fallbackStopRunnable);
        if (directNetworkAvailable) {
            handler.postDelayed(fallbackStopRunnable, FALLBACK_STOP_DELAY_MS);
            broadcastStatus(autoFallbackVpnActive ? "FALLBACK_RESTORE_PENDING" : "FALLBACK_STANDBY",
                    socksBridge == null ? 0 : socksBridge.port(), null);
        } else {
            handler.postDelayed(fallbackStartRunnable, FALLBACK_START_DELAY_MS);
            broadcastStatus(autoFallbackVpnActive ? "FALLBACK_ACTIVE" : "FALLBACK_START_PENDING",
                    socksBridge == null ? 0 : socksBridge.port(), reason);
        }
    }

    private void activateAutoFallback(String reason) {
        if (directNetworkAvailable || !autoFallbackEnabled)
            return;
        if (socksBridge == null || dnsBridge == null) {
            broadcastStatus("FALLBACK_WAITING_PHONE", 0,
                    "Direct network unavailable; waiting for phone link");
            return;
        }
        if (autoFallbackVpnActive && vpnRequested)
            return;
        Log.i(TAG, "Activating auto fallback reason=" + reason);
        startWatchVpnIfPrepared(new RouteConfig(VpnRoutingConfig.MODE_ALL, ""), true);
    }

    private void deactivateAutoFallback(String reason) {
        if (!autoFallbackVpnActive)
            return;
        Log.i(TAG, "Deactivating auto fallback reason=" + reason);
        stopWatchVpn(false);
        broadcastStatus("FALLBACK_STANDBY", socksBridge == null ? 0 : socksBridge.port(), null);
    }

    private boolean hasDirectNetwork() {
        if (VpnRoutingConfig.DEBUG_DIRECT_NETWORK_DOWN.equals(debugDirectNetwork))
            return false;
        if (VpnRoutingConfig.DEBUG_DIRECT_NETWORK_UP.equals(debugDirectNetwork))
            return true;
        if (connectivityManager == null)
            return false;
        Network[] networks = connectivityManager.getAllNetworks();
        for (Network network : networks) {
            NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(network);
            if (isUsableDirectNetwork(caps))
                return true;
        }
        return false;
    }

    private static boolean isUsableDirectNetwork(NetworkCapabilities caps) {
        if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            return false;
        boolean directTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
        if (!directTransport)
            return false;
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private Notification buildNotification(String text) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Watch Proxy",
                    NotificationManager.IMPORTANCE_LOW);
            manager.createNotificationChannel(channel);
        }

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setContentTitle("Watch Proxy")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .build();
    }

    private void broadcastStatus(String state, int socksPort, String error) {
        Intent intent = new Intent(ACTION_STATUS);
        intent.setPackage(getPackageName());
        intent.putExtra(EXTRA_STATE, state);
        intent.putExtra(EXTRA_SOCKS_PORT, socksPort);
        intent.putExtra(EXTRA_DNS_PORT, dnsBridge == null ? 0 : dnsBridge.port());
        intent.putExtra(EXTRA_CONNECT_COUNT, connectCount);
        intent.putExtra(EXTRA_DISCONNECT_COUNT, disconnectCount);
        intent.putExtra(EXTRA_VPN_START_COUNT, vpnStartCount);
        intent.putExtra(EXTRA_VPN_STOP_COUNT, vpnStopCount);
        intent.putExtra(EXTRA_UPTIME_MS, System.currentTimeMillis() - serviceStartMs);
        RouteConfig routeConfig = autoFallbackVpnActive ?
                new RouteConfig(VpnRoutingConfig.MODE_ALL, "") :
                loadRouteConfig();
        intent.putExtra(EXTRA_ROUTE_MODE, routeConfig.mode);
        intent.putExtra(EXTRA_ALLOWED_PACKAGE, routeConfig.allowedPackage);
        intent.putExtra(EXTRA_AUTO_FALLBACK_ENABLED, autoFallbackEnabled);
        intent.putExtra(EXTRA_DIRECT_NETWORK_AVAILABLE, directNetworkAvailable);
        intent.putExtra(EXTRA_AUTO_FALLBACK_ACTIVE, autoFallbackVpnActive);
        intent.putExtra(EXTRA_DEBUG_DIRECT_NETWORK, debugDirectNetwork);
        if (error != null)
            intent.putExtra(EXTRA_ERROR, error);
        sendBroadcast(intent);
    }

    private RouteConfig loadRouteConfig() {
        SharedPreferences prefs = VpnRoutingConfig.preferences(this);
        String mode = VpnRoutingConfig.normalizeMode(
                prefs.getString(VpnRoutingConfig.KEY_MODE, VpnRoutingConfig.MODE_TEST_APP));
        String allowedPackage = prefs.getString(
                VpnRoutingConfig.KEY_ALLOWED_PACKAGE,
                VpnRoutingConfig.TEST_TRAFFIC_PACKAGE);
        if (allowedPackage == null || allowedPackage.trim().length() == 0)
            allowedPackage = VpnRoutingConfig.TEST_TRAFFIC_PACKAGE;
        return new RouteConfig(mode, allowedPackage.trim());
    }

    private static final class RouteConfig {
        final String mode;
        final String allowedPackage;

        RouteConfig(String mode, String allowedPackage) {
            this.mode = mode;
            this.allowedPackage = allowedPackage;
        }
    }
}

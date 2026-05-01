package com.netguard.bluetooth.proxy.watch.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.VpnService;
import android.os.Build;
import android.os.IBinder;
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

    private static final int NOTIFICATION_ID = 1001;
    private static final String CHANNEL_ID = "watch_proxy";
    private static final String TAG = "WatchProxyService";

    private WatchBridgeController bridgeController;
    private LocalSocks5Bridge socksBridge;
    private LocalDnsBridge dnsBridge;
    private WatchFrameHandler frameHandler;
    private long serviceStartMs;
    private int connectCount;
    private int disconnectCount;
    private int vpnStartCount;
    private int vpnStopCount;
    private boolean vpnRequested;

    @Override
    public void onCreate() {
        super.onCreate();
        serviceStartMs = System.currentTimeMillis();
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
        if (ACTION_START_VPN.equals(action)) {
            startWatchVpnIfPrepared();
            return START_STICKY;
        }
        if (ACTION_STOP_VPN.equals(action)) {
            stopWatchVpn(false);
            return START_STICKY;
        }

        startForeground(NOTIFICATION_ID, buildNotification("Waiting for phone"));
        broadcastStatus("LISTENING", 0, null);
        bridgeController.start();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "Destroying watch proxy service");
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
            startWatchVpnIfPrepared();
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

    private void startWatchVpnIfPrepared() {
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

        RouteConfig routeConfig = loadRouteConfig();
        Log.i(TAG, "Starting VPN on SOCKS port=" + port +
                " DNS port=" + dnsPort +
                " mode=" + routeConfig.mode +
                " package=" + routeConfig.allowedPackage);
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
        vpnStartCount++;
        broadcastStatus("VPN_STARTING", port, null);
    }

    private void stopWatchVpn(boolean suppressStopStatus) {
        boolean wasRequested = vpnRequested;
        if (wasRequested) {
            vpnRequested = false;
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
        RouteConfig routeConfig = loadRouteConfig();
        intent.putExtra(EXTRA_ROUTE_MODE, routeConfig.mode);
        intent.putExtra(EXTRA_ALLOWED_PACKAGE, routeConfig.allowedPackage);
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

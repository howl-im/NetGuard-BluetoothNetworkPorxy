package com.netguard.bluetooth.proxy.watch.vpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.VpnService;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import com.netguard.bluetooth.proxy.watch.service.WatchProxyService;

import java.io.IOException;
import java.net.InetSocketAddress;

import eu.faircode.netguard.Allowed;
import eu.faircode.netguard.Packet;
import eu.faircode.netguard.ResourceRecord;
import eu.faircode.netguard.Usage;

public final class WatchVpnService extends VpnService {
    public static final String ACTION_START = "com.netguard.bluetooth.proxy.watch.vpn.START";
    public static final String ACTION_STOP = "com.netguard.bluetooth.proxy.watch.vpn.STOP";
    public static final String EXTRA_SOCKS_PORT = "socks_port";
    public static final String EXTRA_DNS_PORT = "dns_port";
    public static final String EXTRA_SUPPRESS_STOP_STATUS = "suppress_stop_status";
    public static final String EXTRA_ROUTE_MODE = "route_mode";
    public static final String EXTRA_ALLOWED_PACKAGE = "allowed_package";

    private static final String TAG = "WatchVpnService";
    private static final int NOTIFICATION_ID = 2001;
    private static final String CHANNEL_ID = "watch_vpn";
    private static final int IPPROTO_TCP = 6;
    private static final int IPPROTO_UDP = 17;
    private static final int INVALID_UID = -1;

    static {
        System.loadLibrary("netguard-proxy");
    }

    private long nativeContext;
    private ParcelFileDescriptor vpn;
    private Thread tunnelThread;
    private int socksPort;
    private int dnsPort;
    private String routeMode = VpnRoutingConfig.MODE_TEST_APP;
    private String allowedPackage = VpnRoutingConfig.TEST_TRAFFIC_PACKAGE;
    private boolean suppressStopStatus;

    private native long jni_init(int sdk);

    private native void jni_start(long context, int loglevel);

    private native void jni_run(long context, int tun, boolean fwd53, int rcode);

    private native void jni_stop(long context);

    private native void jni_clear(long context);

    private native int jni_get_mtu();

    private native int[] jni_get_stats(long context);

    private native void jni_socks5(String addr, int port, String username, String password);

    private native void jni_done(long context);

    @Override
    public void onCreate() {
        super.onCreate();
        nativeContext = jni_init(Build.VERSION.SDK_INT);
        Log.i(TAG, "Created native context=" + nativeContext);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            suppressStopStatus = intent.getBooleanExtra(EXTRA_SUPPRESS_STOP_STATUS, false);
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(NOTIFICATION_ID, buildNotification("Starting"));
        int requestedPort = intent == null ? 0 : intent.getIntExtra(EXTRA_SOCKS_PORT, 0);
        int requestedDnsPort = intent == null ? 0 : intent.getIntExtra(EXTRA_DNS_PORT, 0);
        String requestedRouteMode = intent == null ? VpnRoutingConfig.MODE_TEST_APP :
                VpnRoutingConfig.normalizeMode(intent.getStringExtra(EXTRA_ROUTE_MODE));
        String requestedAllowedPackage = intent == null ? VpnRoutingConfig.TEST_TRAFFIC_PACKAGE :
                intent.getStringExtra(EXTRA_ALLOWED_PACKAGE);
        if (requestedPort <= 0) {
            broadcastStatus("VPN_ERROR", 0, "SOCKS port is not ready");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (requestedDnsPort <= 0) {
            broadcastStatus("VPN_ERROR", requestedPort, "DNS port is not ready");
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            startVpn(requestedPort, requestedDnsPort, requestedRouteMode, requestedAllowedPackage);
            return START_STICKY;
        } catch (Throwable ex) {
            Log.e(TAG, "VPN start failed", ex);
            broadcastStatus("VPN_ERROR", requestedPort, ex.getMessage());
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    @Override
    public void onDestroy() {
        stopVpn();
        if (nativeContext != 0) {
            jni_done(nativeContext);
            nativeContext = 0;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return super.onBind(intent);
    }

    private void startVpn(int requestedPort, int requestedDnsPort,
                          String requestedRouteMode, String requestedAllowedPackage)
            throws PackageManager.NameNotFoundException {
        requestedRouteMode = VpnRoutingConfig.normalizeMode(requestedRouteMode);
        requestedAllowedPackage = normalizePackageName(requestedAllowedPackage);
        if (vpn != null && socksPort == requestedPort && dnsPort == requestedDnsPort &&
                routeMode.equals(requestedRouteMode) &&
                allowedPackage.equals(requestedAllowedPackage)) {
            broadcastStatus("VPN_RUNNING", socksPort, null);
            return;
        }

        stopVpn();
        socksPort = requestedPort;
        dnsPort = requestedDnsPort;
        routeMode = requestedRouteMode;
        allowedPackage = requestedAllowedPackage;
        Builder builder = new Builder()
                .setSession("Watch Proxy")
                .addAddress("10.111.0.1", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("9.9.9.9")
                .setMtu(jni_get_mtu());
        applyRoutingMode(builder, routeMode, allowedPackage);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            builder.setMetered(false);

        vpn = builder.establish();
        if (vpn == null)
            throw new IllegalStateException("VPN permission is not granted");

        jni_socks5("127.0.0.1", socksPort, "", "");
        jni_start(nativeContext, Log.WARN);
        tunnelThread = new Thread(() -> {
            Log.i(TAG, "Running native tunnel on SOCKS " + socksPort +
                    " DNS " + dnsPort);
            jni_run(nativeContext, vpn.getFd(), true, 3);
            Log.i(TAG, "Native tunnel exited");
        }, "watch-vpn-native");
        tunnelThread.start();

        startForeground(NOTIFICATION_ID, buildNotification(
                "Running, SOCKS " + socksPort + ", " + VpnRoutingConfig.modeLabel(routeMode)));
        broadcastStatus("VPN_RUNNING", socksPort, null);
    }

    private void applyRoutingMode(Builder builder, String mode, String packageName)
            throws PackageManager.NameNotFoundException {
        if (VpnRoutingConfig.MODE_ALL.equals(mode)) {
            Log.i(TAG, "VPN routing all applications");
            return;
        }

        if (VpnRoutingConfig.MODE_PACKAGE.equals(mode)) {
            if (packageName.length() == 0)
                throw new IllegalArgumentException("Allowed package is empty");
            addAllowedApplication(builder, packageName);
            return;
        }

        addAllowedApplication(builder, VpnRoutingConfig.TEST_TRAFFIC_PACKAGE);
    }

    private void addAllowedApplication(Builder builder, String packageName)
            throws PackageManager.NameNotFoundException {
        builder.addAllowedApplication(packageName);
        Log.i(TAG, "VPN restricted to " + packageName);
    }

    private static String normalizePackageName(String packageName) {
        return packageName == null ? "" : packageName.trim();
    }

    private void stopVpn() {
        if (nativeContext != 0 && tunnelThread != null) {
            jni_stop(nativeContext);
            while (tunnelThread != null && tunnelThread.isAlive()) {
                try {
                    tunnelThread.join();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            tunnelThread = null;
            jni_clear(nativeContext);
        }

        if (vpn != null) {
            try {
                vpn.close();
            } catch (IOException ignored) {
            }
            vpn = null;
        }
        jni_socks5("", 0, "", "");
        if (socksPort > 0 && !suppressStopStatus)
            broadcastStatus("VPN_STOPPED", socksPort, null);
        suppressStopStatus = false;
        socksPort = 0;
        dnsPort = 0;
    }

    private Notification buildNotification(String text) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Watch VPN",
                    NotificationManager.IMPORTANCE_LOW);
            manager.createNotificationChannel(channel);
        }

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setContentTitle("Watch VPN")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .build();
    }

    private void broadcastStatus(String state, int port, String error) {
        Intent intent = new Intent(WatchProxyService.ACTION_STATUS);
        intent.setPackage(getPackageName());
        intent.putExtra(WatchProxyService.EXTRA_STATE, state);
        intent.putExtra(WatchProxyService.EXTRA_SOCKS_PORT, port);
        intent.putExtra(WatchProxyService.EXTRA_DNS_PORT, dnsPort);
        intent.putExtra(WatchProxyService.EXTRA_ROUTE_MODE, routeMode);
        intent.putExtra(WatchProxyService.EXTRA_ALLOWED_PACKAGE, allowedPackage);
        if (error != null)
            intent.putExtra(WatchProxyService.EXTRA_ERROR, error);
        sendBroadcast(intent);
    }

    // Called from NetGuard native code.
    private void nativeExit(String reason) {
        Log.w(TAG, "Native exit: " + reason);
        if (reason != null)
            broadcastStatus("VPN_ERROR", socksPort, reason);
    }

    // Called from NetGuard native code.
    private void nativeError(int error, String message) {
        Log.w(TAG, "Native error " + error + ": " + message);
        broadcastStatus("VPN_ERROR", socksPort, message);
    }

    // Called from NetGuard native code.
    private void logPacket(Packet packet) {
        Log.d(TAG, "Packet " + packet);
    }

    // Called from NetGuard native code.
    private void dnsResolved(ResourceRecord rr) {
        Log.d(TAG, "DNS " + rr);
    }

    // Called from NetGuard native code.
    private boolean isDomainBlocked(String name) {
        return false;
    }

    // Called from NetGuard native code.
    private int getUidQ(int version, int protocol, String saddr, int sport, String daddr, int dport) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || protocol != IPPROTO_TCP)
            return INVALID_UID;

        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null)
            return INVALID_UID;

        try {
            InetSocketAddress local = new InetSocketAddress(saddr, sport);
            InetSocketAddress remote = new InetSocketAddress(daddr, dport);
            return cm.getConnectionOwnerUid(protocol, local, remote);
        } catch (Throwable ex) {
            Log.w(TAG, "UID lookup failed", ex);
            return INVALID_UID;
        }
    }

    // Called from NetGuard native code.
    private Allowed isAddressAllowed(Packet packet) {
        if (packet.protocol != IPPROTO_TCP) {
            if (packet.protocol == IPPROTO_UDP && packet.dport == 53 && dnsPort > 0) {
                packet.allowed = true;
                Log.i(TAG, "Redirecting DNS packet " + packet + " to local DNS " + dnsPort);
                return new Allowed("127.0.0.1", dnsPort);
            }
            Log.i(TAG, "Blocking non-TCP packet " + packet);
            return null;
        }
        packet.allowed = true;
        return new Allowed();
    }

    // Called from NetGuard native code.
    private void accountUsage(Usage usage) {
        Log.d(TAG, "Usage " + usage);
    }
}

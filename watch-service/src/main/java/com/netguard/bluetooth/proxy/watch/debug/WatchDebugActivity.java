package com.netguard.bluetooth.proxy.watch.debug;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.netguard.bluetooth.proxy.watch.service.WatchProxyService;
import com.netguard.bluetooth.proxy.watch.vpn.VpnRoutingConfig;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WatchDebugActivity extends Activity {
    private static final int REQUEST_PERMISSIONS = 1;
    private static final int REQUEST_VPN = 2;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView status;
    private TextView metrics;
    private TextView routeStatus;
    private TextView fallbackStatus;
    private TextView result;
    private EditText packageInput;
    private Button autoFallbackButton;
    private String currentState = "STOPPED";
    private int socksPort;
    private int dnsPort;
    private int connectCount;
    private int disconnectCount;
    private int vpnStartCount;
    private int vpnStopCount;
    private long uptimeMs;
    private boolean autoFallbackEnabled;
    private boolean directNetworkAvailable = true;
    private boolean autoFallbackActive;
    private String debugDirectNetwork = VpnRoutingConfig.DEBUG_DIRECT_NETWORK_SYSTEM;

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String state = intent.getStringExtra(WatchProxyService.EXTRA_STATE);
            currentState = state == null ? "UNKNOWN" : state;
            if (intent.hasExtra(WatchProxyService.EXTRA_SOCKS_PORT))
                socksPort = intent.getIntExtra(WatchProxyService.EXTRA_SOCKS_PORT, socksPort);
            if (intent.hasExtra(WatchProxyService.EXTRA_DNS_PORT))
                dnsPort = intent.getIntExtra(WatchProxyService.EXTRA_DNS_PORT, dnsPort);
            String error = intent.getStringExtra(WatchProxyService.EXTRA_ERROR);
            String text = "State: " + currentState + "\nSOCKS: " + socksPort + "\nDNS: " + dnsPort;
            if (error != null)
                text += "\nLast: " + error;
            status.setText(text);
            updateFallbackState(intent);
            updateMetrics(intent);
            updateRouteStatus(intent);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildContentView());
        if (!hasRequiredPermissions()) {
            status.setText("State: grant Bluetooth permission\nSOCKS: 0\nDNS: 0");
            requestRuntimePermissions();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(WatchProxyService.ACTION_STATUS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            registerReceiver(statusReceiver, filter, RECEIVER_NOT_EXPORTED);
        else
            registerReceiver(statusReceiver, filter);
    }

    @Override
    protected void onStop() {
        unregisterReceiver(statusReceiver);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private View buildContentView() {
        ScrollView scrollView = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(12);
        root.setPadding(padding, padding, padding, padding);
        scrollView.addView(root);

        status = new TextView(this);
        status.setText("State: STOPPED\nSOCKS: 0\nDNS: 0");
        root.addView(status);

        metrics = new TextView(this);
        metrics.setText("Connections: 0\nDisconnects: 0\nVPN starts/stops: 0/0");
        root.addView(metrics);

        routeStatus = new TextView(this);
        routeStatus.setText(routeSummary(loadRouteMode(), loadAllowedPackage()));
        root.addView(routeStatus);

        fallbackStatus = new TextView(this);
        autoFallbackEnabled = loadAutoFallbackEnabled();
        fallbackStatus.setText(fallbackSummary());
        root.addView(fallbackStatus);

        packageInput = new EditText(this);
        packageInput.setSingleLine(true);
        packageInput.setText(loadAllowedPackage());
        packageInput.setHint("Package name");
        root.addView(packageInput);

        Button routeTestApp = new Button(this);
        routeTestApp.setText("Proxy Traffic Test App");
        routeTestApp.setOnClickListener(v -> saveRoutingMode(
                VpnRoutingConfig.MODE_TEST_APP,
                VpnRoutingConfig.TEST_TRAFFIC_PACKAGE));
        root.addView(routeTestApp);

        Button routePackage = new Button(this);
        routePackage.setText("Proxy Package");
        routePackage.setOnClickListener(v -> {
            String packageName = packageInput.getText().toString().trim();
            if (packageName.length() == 0) {
                result.setText("Route failed:\nPackage name is empty");
                return;
            }
            saveRoutingMode(VpnRoutingConfig.MODE_PACKAGE, packageName);
        });
        root.addView(routePackage);

        Button routeAll = new Button(this);
        routeAll.setText("Proxy All Apps");
        routeAll.setOnClickListener(v -> saveRoutingMode(
                VpnRoutingConfig.MODE_ALL,
                packageInput.getText().toString().trim()));
        root.addView(routeAll);

        autoFallbackButton = new Button(this);
        updateAutoFallbackButton();
        autoFallbackButton.setOnClickListener(v -> saveAutoFallback(!autoFallbackEnabled));
        root.addView(autoFallbackButton);

        Button forceDown = new Button(this);
        forceDown.setText("Force Direct Network Down");
        forceDown.setOnClickListener(v -> saveDebugDirectNetwork(
                VpnRoutingConfig.DEBUG_DIRECT_NETWORK_DOWN));
        root.addView(forceDown);

        Button forceUp = new Button(this);
        forceUp.setText("Force Direct Network Up");
        forceUp.setOnClickListener(v -> saveDebugDirectNetwork(
                VpnRoutingConfig.DEBUG_DIRECT_NETWORK_UP));
        root.addView(forceUp);

        Button clearForce = new Button(this);
        clearForce.setText("Clear Force Network State");
        clearForce.setOnClickListener(v -> saveDebugDirectNetwork(
                VpnRoutingConfig.DEBUG_DIRECT_NETWORK_SYSTEM));
        root.addView(clearForce);

        Button start = new Button(this);
        start.setText("Start Listener");
        start.setOnClickListener(v -> {
            if (!hasRequiredPermissions()) {
                status.setText("State: Bluetooth permission required\nSOCKS: 0\nDNS: 0");
                requestRuntimePermissions();
                return;
            }
            Intent intent = new Intent(this, WatchProxyService.class);
            intent.setAction(WatchProxyService.ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                startForegroundService(intent);
            else
                startService(intent);
        });
        root.addView(start);

        Button stop = new Button(this);
        stop.setText("Stop");
        stop.setOnClickListener(v -> {
            Intent intent = new Intent(this, WatchProxyService.class);
            intent.setAction(WatchProxyService.ACTION_STOP);
            startService(intent);
        });
        root.addView(stop);

        Button test = new Button(this);
        test.setText("Test SOCKS");
        test.setOnClickListener(v -> runSocksTest());
        root.addView(test);

        Button prepareVpn = new Button(this);
        prepareVpn.setText("Prepare VPN");
        prepareVpn.setOnClickListener(v -> prepareVpn());
        root.addView(prepareVpn);

        Button startVpn = new Button(this);
        startVpn.setText("Start VPN");
        startVpn.setOnClickListener(v -> requestWatchProxyAction(WatchProxyService.ACTION_START_VPN));
        root.addView(startVpn);

        Button stopVpn = new Button(this);
        stopVpn.setText("Stop VPN");
        stopVpn.setOnClickListener(v -> requestWatchProxyAction(WatchProxyService.ACTION_STOP_VPN));
        root.addView(stopVpn);

        Button testVpn = new Button(this);
        testVpn.setText("Test VPN TCP");
        testVpn.setOnClickListener(v -> runVpnTcpTest());
        root.addView(testVpn);

        result = new TextView(this);
        result.setText("Test result: idle");
        root.addView(result);
        return scrollView;
    }

    private void runSocksTest() {
        result.setText("Test result: running");
        executor.execute(() -> {
            try {
                String response = SocksTestClient.requestExampleCom(socksPort);
                runOnUiThread(() -> result.setText("Test result:\n" + response));
            } catch (Throwable ex) {
                runOnUiThread(() -> result.setText("Test failed:\n" + ex.getMessage()));
            }
        });
    }

    private void prepareVpn() {
        Intent intent = VpnService.prepare(this);
        if (intent == null) {
            result.setText("VPN permission already granted");
            if (socksPort > 0)
                requestWatchProxyAction(WatchProxyService.ACTION_START_VPN);
        } else {
            startActivityForResult(intent, REQUEST_VPN);
        }
    }

    private void requestWatchProxyAction(String action) {
        Intent intent = new Intent(this, WatchProxyService.class);
        intent.setAction(action);
        startService(intent);
    }

    private void startWatchProxyListener() {
        Intent intent = new Intent(this, WatchProxyService.class);
        intent.setAction(WatchProxyService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            startForegroundService(intent);
        else
            startService(intent);
    }

    private void updateMetrics(Intent intent) {
        if (intent.hasExtra(WatchProxyService.EXTRA_CONNECT_COUNT))
            connectCount = intent.getIntExtra(WatchProxyService.EXTRA_CONNECT_COUNT, connectCount);
        if (intent.hasExtra(WatchProxyService.EXTRA_DISCONNECT_COUNT))
            disconnectCount = intent.getIntExtra(WatchProxyService.EXTRA_DISCONNECT_COUNT, disconnectCount);
        if (intent.hasExtra(WatchProxyService.EXTRA_VPN_START_COUNT))
            vpnStartCount = intent.getIntExtra(WatchProxyService.EXTRA_VPN_START_COUNT, vpnStartCount);
        if (intent.hasExtra(WatchProxyService.EXTRA_VPN_STOP_COUNT))
            vpnStopCount = intent.getIntExtra(WatchProxyService.EXTRA_VPN_STOP_COUNT, vpnStopCount);
        if (intent.hasExtra(WatchProxyService.EXTRA_UPTIME_MS))
            uptimeMs = intent.getLongExtra(WatchProxyService.EXTRA_UPTIME_MS, uptimeMs);

        long seconds = uptimeMs / 1000L;
        metrics.setText("Connections: " + connectCount +
                "\nDisconnects: " + disconnectCount +
                "\nVPN starts/stops: " + vpnStartCount + "/" + vpnStopCount +
                "\nService uptime: " + seconds + "s");
    }

    private void updateRouteStatus(Intent intent) {
        String mode = intent.getStringExtra(WatchProxyService.EXTRA_ROUTE_MODE);
        String allowedPackage = intent.getStringExtra(WatchProxyService.EXTRA_ALLOWED_PACKAGE);
        if (mode == null)
            mode = loadRouteMode();
        if (allowedPackage == null)
            allowedPackage = loadAllowedPackage();
        routeStatus.setText(routeSummary(mode, allowedPackage));
    }

    private void updateFallbackState(Intent intent) {
        if (intent.hasExtra(WatchProxyService.EXTRA_AUTO_FALLBACK_ENABLED))
            autoFallbackEnabled = intent.getBooleanExtra(
                    WatchProxyService.EXTRA_AUTO_FALLBACK_ENABLED, autoFallbackEnabled);
        if (intent.hasExtra(WatchProxyService.EXTRA_DIRECT_NETWORK_AVAILABLE))
            directNetworkAvailable = intent.getBooleanExtra(
                    WatchProxyService.EXTRA_DIRECT_NETWORK_AVAILABLE, directNetworkAvailable);
        if (intent.hasExtra(WatchProxyService.EXTRA_AUTO_FALLBACK_ACTIVE))
            autoFallbackActive = intent.getBooleanExtra(
                    WatchProxyService.EXTRA_AUTO_FALLBACK_ACTIVE, autoFallbackActive);
        if (intent.hasExtra(WatchProxyService.EXTRA_DEBUG_DIRECT_NETWORK))
            debugDirectNetwork = VpnRoutingConfig.normalizeDebugDirectNetwork(
                    intent.getStringExtra(WatchProxyService.EXTRA_DEBUG_DIRECT_NETWORK));
        fallbackStatus.setText(fallbackSummary());
        updateAutoFallbackButton();
    }

    private void runVpnTcpTest() {
        if (!"VPN_RUNNING".equals(currentState)) {
            result.setText("Test failed:\nVPN is not running");
            return;
        }
        result.setText("VPN TCP test: running");
        executor.execute(() -> {
            try {
                String response = VpnTcpTestClient.requestCloudflare();
                runOnUiThread(() -> result.setText("VPN TCP test:\n" + response));
            } catch (Throwable ex) {
                runOnUiThread(() -> result.setText("VPN TCP failed:\n" + ex.getMessage()));
            }
        });
    }

    private void requestRuntimePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.POST_NOTIFICATIONS
            }, REQUEST_PERMISSIONS);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requestPermissions(new String[]{
                    Manifest.permission.BLUETOOTH_CONNECT
            }, REQUEST_PERMISSIONS);
        }
    }

    private boolean hasRequiredPermissions() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private void saveRoutingMode(String mode, String packageName) {
        mode = VpnRoutingConfig.normalizeMode(mode);
        if (packageName == null || packageName.trim().length() == 0)
            packageName = VpnRoutingConfig.TEST_TRAFFIC_PACKAGE;
        packageName = packageName.trim();

        SharedPreferences.Editor editor = VpnRoutingConfig.preferences(this).edit();
        editor.putString(VpnRoutingConfig.KEY_MODE, mode);
        editor.putString(VpnRoutingConfig.KEY_ALLOWED_PACKAGE, packageName);
        editor.apply();

        packageInput.setText(packageName);
        routeStatus.setText(routeSummary(mode, packageName));
        result.setText("Route saved:\n" + routeSummary(mode, packageName) +
                "\nTap Start VPN to apply while VPN is running.");
    }

    private void saveAutoFallback(boolean enabled) {
        autoFallbackEnabled = enabled;
        VpnRoutingConfig.preferences(this).edit()
                .putBoolean(VpnRoutingConfig.KEY_AUTO_FALLBACK, enabled)
                .apply();
        fallbackStatus.setText(fallbackSummary());
        updateAutoFallbackButton();

        if (enabled) {
            result.setText("Auto fallback enabled.\nGrant VPN permission once, then keep phone connected.");
            Intent vpnIntent = VpnService.prepare(this);
            if (vpnIntent != null)
                startActivityForResult(vpnIntent, REQUEST_VPN);
            startWatchProxyListener();
        } else {
            result.setText("Auto fallback disabled.");
            requestWatchProxyAction(WatchProxyService.ACTION_REFRESH_CONFIG);
        }
    }

    private void saveDebugDirectNetwork(String state) {
        debugDirectNetwork = VpnRoutingConfig.normalizeDebugDirectNetwork(state);
        VpnRoutingConfig.preferences(this).edit()
                .putString(VpnRoutingConfig.KEY_DEBUG_DIRECT_NETWORK, debugDirectNetwork)
                .apply();
        fallbackStatus.setText(fallbackSummary());
        result.setText("Debug direct network: " + debugDirectNetworkLabel(debugDirectNetwork));
        if (autoFallbackEnabled)
            startWatchProxyListener();
        else
            requestWatchProxyAction(WatchProxyService.ACTION_REFRESH_CONFIG);
    }

    private String loadRouteMode() {
        return VpnRoutingConfig.normalizeMode(VpnRoutingConfig.preferences(this).getString(
                VpnRoutingConfig.KEY_MODE,
                VpnRoutingConfig.MODE_TEST_APP));
    }

    private String loadAllowedPackage() {
        String packageName = VpnRoutingConfig.preferences(this).getString(
                VpnRoutingConfig.KEY_ALLOWED_PACKAGE,
                VpnRoutingConfig.TEST_TRAFFIC_PACKAGE);
        if (packageName == null || packageName.trim().length() == 0)
            return VpnRoutingConfig.TEST_TRAFFIC_PACKAGE;
        return packageName.trim();
    }

    private boolean loadAutoFallbackEnabled() {
        return VpnRoutingConfig.preferences(this)
                .getBoolean(VpnRoutingConfig.KEY_AUTO_FALLBACK, false);
    }

    private String loadDebugDirectNetwork() {
        return VpnRoutingConfig.normalizeDebugDirectNetwork(
                VpnRoutingConfig.preferences(this).getString(
                        VpnRoutingConfig.KEY_DEBUG_DIRECT_NETWORK,
                        VpnRoutingConfig.DEBUG_DIRECT_NETWORK_SYSTEM));
    }

    private void updateAutoFallbackButton() {
        if (autoFallbackButton == null)
            return;
        autoFallbackButton.setText(autoFallbackEnabled ?
                "Disable Auto Fallback" :
                "Enable Auto Fallback");
    }

    private String fallbackSummary() {
        debugDirectNetwork = loadDebugDirectNetwork();
        return "Auto fallback: " + (autoFallbackEnabled ? "On" : "Off") +
                "\nDirect WiFi/4G: " + (directNetworkAvailable ? "Available" : "Unavailable") +
                "\nFallback VPN: " + (autoFallbackActive ? "Active" : "Standby") +
                "\nDebug network: " + debugDirectNetworkLabel(debugDirectNetwork);
    }

    private static String debugDirectNetworkLabel(String state) {
        state = VpnRoutingConfig.normalizeDebugDirectNetwork(state);
        if (VpnRoutingConfig.DEBUG_DIRECT_NETWORK_DOWN.equals(state))
            return "Forced down";
        if (VpnRoutingConfig.DEBUG_DIRECT_NETWORK_UP.equals(state))
            return "Forced up";
        return "System";
    }

    private static String routeSummary(String mode, String packageName) {
        mode = VpnRoutingConfig.normalizeMode(mode);
        if (VpnRoutingConfig.MODE_ALL.equals(mode))
            return "VPN route: All apps";
        if (VpnRoutingConfig.MODE_PACKAGE.equals(mode))
            return "VPN route: Package\nPackage: " + packageName;
        return "VPN route: Traffic Test app\nPackage: " + VpnRoutingConfig.TEST_TRAFFIC_PACKAGE;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_PERMISSIONS) {
            if (hasRequiredPermissions())
                status.setText("State: STOPPED\nSOCKS: 0\nDNS: 0");
            else
                status.setText("State: Bluetooth permission denied\nSOCKS: 0\nDNS: 0");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_VPN) {
            if (resultCode == RESULT_OK) {
                result.setText("VPN permission granted");
                if (loadAutoFallbackEnabled())
                    requestWatchProxyAction(WatchProxyService.ACTION_REFRESH_CONFIG);
                else if (socksPort > 0)
                    requestWatchProxyAction(WatchProxyService.ACTION_START_VPN);
            } else {
                result.setText("VPN permission denied");
            }
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}

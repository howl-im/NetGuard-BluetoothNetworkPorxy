package com.netguard.bluetooth.proxy.sample;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.netguard.bluetooth.proxy.phone.client.PhoneProxyClient;
import com.netguard.bluetooth.proxy.phone.client.PhoneProxyListener;
import com.netguard.bluetooth.proxy.phone.client.PhoneProxyState;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements PhoneProxyListener {
    private final PhoneProxyClient client = new PhoneProxyClient();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<BluetoothDevice> devices = new ArrayList<>();
    private TextView status;
    private BluetoothDevice selectedDevice;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildContentView());
        if (hasBluetoothPermission())
            loadBondedDevices();
        else {
            status.setText("Grant Bluetooth permission, then select paired watch");
            requestBluetoothPermission();
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        client.stop();
        super.onDestroy();
    }

    @Override
    public void onStateChanged(PhoneProxyState state) {
        runOnUiThread(() -> status.setText("State: " + state));
    }

    @Override
    public void onError(Throwable error) {
        runOnUiThread(() -> status.setText("Error: " + error.getMessage()));
    }

    private View buildContentView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(16);
        root.setPadding(padding, padding, padding, padding);

        status = new TextView(this);
        status.setText("State: STOPPED");
        root.addView(status);

        ListView list = new ListView(this);
        list.setOnItemClickListener(this::onDeviceSelected);
        list.setTag("deviceList");
        root.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f));

        Button refresh = new Button(this);
        refresh.setText("Refresh Paired Devices");
        refresh.setOnClickListener(v -> {
            if (hasBluetoothPermission())
                loadBondedDevices();
            else
                requestBluetoothPermission();
        });
        root.addView(refresh);

        Button start = new Button(this);
        start.setText("Start");
        start.setOnClickListener(v -> {
            if (!hasBluetoothPermission()) {
                requestBluetoothPermission();
                return;
            }
            if (selectedDevice != null)
                client.start(selectedDevice, this);
            else
                status.setText("Select a paired watch first");
        });
        root.addView(start);

        Button stop = new Button(this);
        stop.setText("Stop");
        stop.setOnClickListener(v -> client.stop());
        root.addView(stop);

        Button phoneBing = new Button(this);
        phoneBing.setText("Test Phone TLS Bing CN");
        phoneBing.setOnClickListener(v -> runDirectTlsTest(DirectTlsTestClient.BING_CN));
        root.addView(phoneBing);

        Button phoneQq = new Button(this);
        phoneQq.setText("Test Phone TLS QQ");
        phoneQq.setOnClickListener(v -> runDirectTlsTest(DirectTlsTestClient.QQ));
        root.addView(phoneQq);

        Button phoneCloudflare = new Button(this);
        phoneCloudflare.setText("Test Phone TLS Raw IP");
        phoneCloudflare.setOnClickListener(v -> runDirectTlsTest(DirectTlsTestClient.CLOUDFLARE_RAW_IP));
        root.addView(phoneCloudflare);

        return root;
    }

    private void runDirectTlsTest(DirectTlsTestClient.Target target) {
        status.setText("Phone TLS running: " + target.endpoint());
        executor.execute(() -> {
            try {
                String response = DirectTlsTestClient.request(target);
                runOnUiThread(() -> status.setText("Phone TLS:\n" + response));
            } catch (Throwable ex) {
                runOnUiThread(() -> status.setText(
                        "Phone TLS failed:\n" + target.endpoint() + "\n" + ex.getMessage()));
            }
        });
    }

    private void loadBondedDevices() {
        if (!hasBluetoothPermission())
            return;

        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        List<String> names = new ArrayList<>();
        devices.clear();

        if (adapter != null) {
            try {
                Set<BluetoothDevice> bonded = adapter.getBondedDevices();
                for (BluetoothDevice device : bonded) {
                    devices.add(device);
                    String name = device.getName();
                    names.add((name == null ? "Unnamed device" : name) + "\n" + device.getAddress());
                }
            } catch (SecurityException ex) {
                status.setText("Bluetooth permission is required");
            }
        }

        ListView list = findViewByTag(getWindow().getDecorView(), "deviceList");
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names));
        if (names.isEmpty())
            status.setText("No paired devices found");
    }

    private void onDeviceSelected(AdapterView<?> parent, View view, int position, long id) {
        if (!hasBluetoothPermission()) {
            status.setText("Bluetooth permission is required");
            requestBluetoothPermission();
            return;
        }
        selectedDevice = devices.get(position);
        try {
            String name = selectedDevice.getName();
            status.setText("Selected: " + (name == null ? "Unnamed device" : name));
        } catch (SecurityException ex) {
            status.setText("Bluetooth permission is required");
        }
    }

    private void requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requestPermissions(new String[]{
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN
            }, 1);
        }
    }

    private boolean hasBluetoothPermission() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1) {
            if (hasBluetoothPermission())
                loadBondedDevices();
            else
                status.setText("Bluetooth permission denied");
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends View> T findViewByTag(View root, Object tag) {
        if (tag.equals(root.getTag()))
            return (T) root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                T found = findViewByTag(group.getChildAt(i), tag);
                if (found != null)
                    return found;
            }
        }
        return null;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}

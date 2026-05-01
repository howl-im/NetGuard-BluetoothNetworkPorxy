package com.netguard.bluetooth.proxy.watchtest;

import android.app.Activity;
import android.os.Bundle;
import android.text.method.ScrollingMovementMethod;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

public final class MainActivity extends Activity {
    private static final int LOOP_COUNT = 50;
    private static final String HTTP_HOST = "1.1.1.1";
    private static final TlsTarget TLS_CLOUDFLARE_SNI = new TlsTarget(
            "TLS Cloudflare SNI",
            1, 1, 1, 1,
            "cloudflare-dns.com",
            "cloudflare-dns.com",
            "/");
    private static final TlsTarget TLS_BING_CN = new TlsTarget(
            "TLS Bing CN",
            202, 89, 233, 101,
            "www.bing.com",
            "www.bing.com",
            "/");
    private static final TlsTarget TLS_QQ = new TlsTarget(
            "TLS QQ",
            61, 241, 54, 232,
            "www.qq.com",
            "www.qq.com",
            "/");
    private static final TlsTarget TLS_CLOUDFLARE_RAW_IP = new TlsTarget(
            "TLS raw IP",
            1, 1, 1, 1,
            "1.1.1.1",
            "1.1.1.1",
            "/");

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildContentView());
    }

    @Override
    protected void onDestroy() {
        cancelled.set(true);
        executor.shutdownNow();
        super.onDestroy();
    }

    private View buildContentView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(14);
        root.setPadding(padding, padding, padding, padding);

        status = new TextView(this);
        status.setTextSize(13);
        status.setMaxLines(8);
        status.setVerticalScrollBarEnabled(true);
        status.setMovementMethod(new ScrollingMovementMethod());
        setStatus("Idle");
        root.addView(status, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        ScrollView scrollView = new ScrollView(this);
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(controls, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        root.addView(scrollView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1));

        Button http = new Button(this);
        http.setText("Test TCP HTTP");
        http.setOnClickListener(v -> runHttpOnce());
        addControl(controls, http);

        Button tls = new Button(this);
        tls.setText("Test TCP TLS Bing CN");
        tls.setOnClickListener(v -> runTlsOnce(TLS_BING_CN));
        addControl(controls, tls);

        Button tlsQq = new Button(this);
        tlsQq.setText("Test TCP TLS QQ");
        tlsQq.setOnClickListener(v -> runTlsOnce(TLS_QQ));
        addControl(controls, tlsQq);

        Button tlsDomain = new Button(this);
        tlsDomain.setText("Test Domain TLS Bing");
        tlsDomain.setOnClickListener(v -> runDomainTlsOnce("www.bing.com", "/"));
        addControl(controls, tlsDomain);

        Button tlsCloudflare = new Button(this);
        tlsCloudflare.setText("Test TCP TLS CF SNI Control");
        tlsCloudflare.setOnClickListener(v -> runTlsOnce(TLS_CLOUDFLARE_SNI));
        addControl(controls, tlsCloudflare);

        Button tlsRawIp = new Button(this);
        tlsRawIp.setText("Test TCP TLS Raw IP Control");
        tlsRawIp.setOnClickListener(v -> runTlsOnce(TLS_CLOUDFLARE_RAW_IP));
        addControl(controls, tlsRawIp);

        Button httpLoop = new Button(this);
        httpLoop.setText("Run 50 HTTP Requests");
        httpLoop.setOnClickListener(v -> runRequestLoop(
                "HTTP loop",
                LOOP_COUNT,
                new RequestCase[]{
                        new RequestCase("HTTP 1.1.1.1:80", MainActivity::requestHttp)
                }));
        addControl(controls, httpLoop);

        Button tlsLoop = new Button(this);
        tlsLoop.setText("Run 50 TLS Requests");
        tlsLoop.setOnClickListener(v -> runRequestLoop(
                "TLS loop",
                LOOP_COUNT,
                new RequestCase[]{
                        new RequestCase(TLS_BING_CN.label, () -> requestTls(TLS_BING_CN)),
                        new RequestCase(TLS_QQ.label, () -> requestTls(TLS_QQ))
                }));
        addControl(controls, tlsLoop);

        Button mixedLoop = new Button(this);
        mixedLoop.setText("Run 50 Mixed Requests");
        mixedLoop.setOnClickListener(v -> runRequestLoop(
                "Mixed loop",
                LOOP_COUNT,
                new RequestCase[]{
                        new RequestCase("HTTP 1.1.1.1:80", MainActivity::requestHttp),
                        new RequestCase(TLS_BING_CN.label, () -> requestTls(TLS_BING_CN)),
                        new RequestCase(TLS_QQ.label, () -> requestTls(TLS_QQ))
                }));
        addControl(controls, mixedLoop);

        Button domainLoop = new Button(this);
        domainLoop.setText("Run 20 Domain TLS Requests");
        domainLoop.setOnClickListener(v -> runRequestLoop(
                "Domain TLS loop",
                20,
                new RequestCase[]{
                        new RequestCase("Domain TLS www.bing.com", () -> requestTlsDomain("www.bing.com", "/"))
                }));
        addControl(controls, domainLoop);

        Button stop = new Button(this);
        stop.setText("Cancel");
        stop.setOnClickListener(v -> {
            cancelled.set(true);
            setStatus("Cancelled");
        });
        addControl(controls, stop);

        return root;
    }

    private static void addControl(LinearLayout controls, Button button) {
        controls.addView(button, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void setStatus(String text) {
        status.setText(text);
        status.scrollTo(0, 0);
    }

    private void runHttpOnce() {
        cancelled.set(false);
        setStatus("Running HTTP request");
        executor.execute(() -> {
            try {
                String response = requestHttp();
                runOnUiThread(() -> setStatus(response));
            } catch (Throwable ex) {
                runOnUiThread(() -> setStatus("Failed:\n" + ex.getMessage()));
            }
        });
    }

    private void runTlsOnce(TlsTarget target) {
        cancelled.set(false);
        setStatus("Running " + target.label + " request");
        executor.execute(() -> {
            try {
                String response = requestTls(target);
                runOnUiThread(() -> setStatus(response));
            } catch (Throwable ex) {
                runOnUiThread(() -> setStatus("Failed:\n" + target.endpoint() + "\n" + ex.getMessage()));
            }
        });
    }

    private void runDomainTlsOnce(String host, String path) {
        cancelled.set(false);
        setStatus("Running domain TLS request");
        executor.execute(() -> {
            try {
                String response = requestTlsDomain(host, path);
                runOnUiThread(() -> setStatus(response));
            } catch (Throwable ex) {
                runOnUiThread(() -> setStatus("Failed:\n" + host + "\n" + ex.getMessage()));
            }
        });
    }

    private void runRequestLoop(String title, int count, RequestCase[] requests) {
        cancelled.set(false);
        setStatus(title + ": running");
        executor.execute(() -> {
            int success = 0;
            int failure = 0;
            long totalRequestMs = 0;
            long started = System.currentTimeMillis();
            String lastError = "none";
            String lastRequest = "none";
            for (int i = 1; i <= count && !cancelled.get(); i++) {
                RequestCase request = requests[(i - 1) % requests.length];
                long requestStarted = System.currentTimeMillis();
                try {
                    request.operation.run();
                    success++;
                    lastError = "none";
                } catch (Throwable ignored) {
                    failure++;
                    lastError = errorMessage(ignored);
                } finally {
                    long elapsed = System.currentTimeMillis() - requestStarted;
                    totalRequestMs += elapsed;
                    lastRequest = request.label + " in " + elapsed + " ms";
                }
                int currentSuccess = success;
                int currentFailure = failure;
                int current = i;
                long currentAverage = totalRequestMs / current;
                String currentLastRequest = lastRequest;
                String currentLastError = lastError;
                runOnUiThread(() -> setStatus(
                        title + " " + current + "/" + count +
                                "\nSuccess: " + currentSuccess +
                                "\nFailure: " + currentFailure +
                                "\nAvg: " + currentAverage + " ms" +
                                "\nLast: " + currentLastRequest +
                                "\nLast error: " + currentLastError));
            }
            long elapsed = System.currentTimeMillis() - started;
            int finalSuccess = success;
            int finalFailure = failure;
            int completed = finalSuccess + finalFailure;
            long finalAverage = completed == 0 ? 0 : totalRequestMs / completed;
            String finalLastError = lastError;
            boolean wasCancelled = cancelled.get();
            runOnUiThread(() -> setStatus(
                    (wasCancelled ? title + " cancelled" : title + " done") +
                            "\nElapsed: " + elapsed + " ms" +
                            "\nSuccess: " + finalSuccess +
                            "\nFailure: " + finalFailure +
                            "\nAvg: " + finalAverage + " ms" +
                            "\nLast error: " + finalLastError));
        });
    }

    private static String requestHttp() throws IOException {
        Socket socket = new Socket();
        socket.setSoTimeout(20000);
        try {
            socket.connect(new InetSocketAddress(ipv4(1, 1, 1, 1), 80), 15000);
            OutputStream out = socket.getOutputStream();
            out.write(("GET / HTTP/1.1\r\n" +
                    "Host: " + HTTP_HOST + "\r\n" +
                    "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            return "HTTP result:\n" + readHeader(socket.getInputStream());
        } finally {
            socket.close();
        }
    }

    private static String requestTls(TlsTarget target) throws IOException {
        Socket raw = new Socket();
        raw.setSoTimeout(20000);
        raw.connect(new InetSocketAddress(target.address(), 443), 15000);
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket socket = (SSLSocket) factory.createSocket(raw, target.tlsHost, 443, true);
        socket.setSoTimeout(20000);
        try {
            socket.startHandshake();
            OutputStream out = socket.getOutputStream();
            out.write(("GET " + target.path + " HTTP/1.1\r\n" +
                    "Host: " + target.httpHost + "\r\n" +
                    "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            return target.label + " result:\n" + readHeader(socket.getInputStream());
        } finally {
            socket.close();
        }
    }

    private static String requestTlsDomain(String host, String path) throws IOException {
        Socket raw = new Socket();
        raw.setSoTimeout(20000);
        raw.connect(new InetSocketAddress(host, 443), 15000);
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket socket = (SSLSocket) factory.createSocket(raw, host, 443, true);
        socket.setSoTimeout(20000);
        try {
            socket.startHandshake();
            OutputStream out = socket.getOutputStream();
            out.write(("GET " + path + " HTTP/1.1\r\n" +
                    "Host: " + host + "\r\n" +
                    "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            return "Domain TLS result:\n" + readHeader(socket.getInputStream());
        } finally {
            socket.close();
        }
    }

    private static String readHeader(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int read;
        while ((read = in.read(buffer)) >= 0) {
            bytes.write(buffer, 0, read);
            String text = new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1);
            int end = text.indexOf("\r\n\r\n");
            if (end >= 0)
                return text.substring(0, end);
            if (bytes.size() > 8192)
                return text;
        }
        return bytes.size() == 0 ? "No response" :
                new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static InetAddress ipv4(int a, int b, int c, int d) throws IOException {
        return InetAddress.getByAddress(new byte[]{
                (byte) a,
                (byte) b,
                (byte) c,
                (byte) d
        });
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static String errorMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.length() == 0)
            return error.getClass().getSimpleName();
        return error.getClass().getSimpleName() + ": " + message;
    }

    private interface RequestOperation {
        String run() throws IOException;
    }

    private static final class RequestCase {
        final String label;
        final RequestOperation operation;

        RequestCase(String label, RequestOperation operation) {
            this.label = label;
            this.operation = operation;
        }
    }

    private static final class TlsTarget {
        final String label;
        final int a;
        final int b;
        final int c;
        final int d;
        final String tlsHost;
        final String httpHost;
        final String path;

        TlsTarget(String label, int a, int b, int c, int d,
                  String tlsHost, String httpHost, String path) {
            this.label = label;
            this.a = a;
            this.b = b;
            this.c = c;
            this.d = d;
            this.tlsHost = tlsHost;
            this.httpHost = httpHost;
            this.path = path;
        }

        InetAddress address() throws IOException {
            return ipv4(a, b, c, d);
        }

        String endpoint() {
            return a + "." + b + "." + c + "." + d + ":443 host=" + tlsHost;
        }
    }
}

package com.netguard.bluetooth.proxy.watch.socks;

import android.util.Log;

import com.netguard.bluetooth.proxy.core.CloseReason;
import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.core.FrameType;
import com.netguard.bluetooth.proxy.core.ProxyFrame;
import com.netguard.bluetooth.proxy.core.SessionIdGenerator;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LocalSocks5Bridge {
    private static final String TAG = "LocalSocks5Bridge";

    private final int requestedPort;
    private final FrameTransport transport;
    private final SessionIdGenerator sessionIds = new SessionIdGenerator();
    private final Map<Long, LocalSocksSession> sessionMap = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService sessions = Executors.newCachedThreadPool();
    private ServerSocket serverSocket;
    private Thread acceptThread;

    public LocalSocks5Bridge(int requestedPort, FrameTransport transport) {
        this.requestedPort = requestedPort;
        this.transport = transport;
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true))
            return;
        serverSocket = new ServerSocket(requestedPort);
        acceptThread = new Thread(this::acceptLoop, "local-socks5-accept");
        acceptThread.start();
        Log.i(TAG, "Started local SOCKS on port " + port());
    }

    public int port() {
        return serverSocket == null ? 0 : serverSocket.getLocalPort();
    }

    public void stop() {
        int activeSessions = sessionMap.size();
        Log.i(TAG, "Stopping local SOCKS on port " + port() +
                " activeSessions=" + activeSessions);
        running.set(false);
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
        for (LocalSocksSession session : sessionMap.values())
            session.closeLocal();
        sessionMap.clear();
        sessions.shutdownNow();
        Log.i(TAG, "Stopped local SOCKS closedSessions=" + activeSessions);
    }

    public void handleFrame(ProxyFrame frame) {
        LocalSocksSession session = sessionMap.get(frame.sessionId());
        if (session == null) {
            Log.w(TAG, "Dropping frame for unknown session=" + frame.sessionId() +
                    " type=" + frame.type());
            return;
        }
        if (frame.type() == FrameType.CONNECT_OK)
            session.onConnectOk();
        else if (frame.type() == FrameType.CONNECT_FAIL)
            session.onConnectFail();
        else if (frame.type() == FrameType.DATA)
            session.onData(frame.payload());
        else if (frame.type() == FrameType.CLOSE) {
            sessionMap.remove(frame.sessionId());
            session.onRemoteClose();
        }
    }

    void remove(long sessionId) {
        sessionMap.remove(sessionId);
        Log.d(TAG, "Removed session=" + sessionId + " activeSessions=" + sessionMap.size());
    }

    private void acceptLoop() {
        while (running.get()) {
            try {
                Socket socket = serverSocket.accept();
                long sessionId = sessionIds.nextId();
                LocalSocksSession session = new LocalSocksSession(sessionId, socket, transport, this);
                sessionMap.put(sessionId, session);
                Log.i(TAG, "Accepted local SOCKS session=" + sessionId +
                        " activeSessions=" + sessionMap.size());
                sessions.execute(session);
            } catch (IOException ex) {
                if (running.get()) {
                    Log.w(TAG, "Accept failed, stopping SOCKS", ex);
                    stop();
                }
            }
        }
    }
}

package com.netguard.bluetooth.proxy.phone.tcp;

import android.util.Log;

import com.netguard.bluetooth.proxy.core.CloseReason;
import com.netguard.bluetooth.proxy.core.ConnectRequest;
import com.netguard.bluetooth.proxy.core.FrameConstants;
import com.netguard.bluetooth.proxy.core.FrameParseException;
import com.netguard.bluetooth.proxy.core.FrameTransport;
import com.netguard.bluetooth.proxy.core.FrameType;
import com.netguard.bluetooth.proxy.core.ProxyFrame;
import com.netguard.bluetooth.proxy.core.StreamPayloads;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class RemoteTcpSessionManager {
    private static final String TAG = "RemoteTcpSessionManager";

    private final FrameTransport transport;
    private final int maxSessions;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<Long, RemoteTcpSession> sessions = new ConcurrentHashMap<>();

    public RemoteTcpSessionManager(FrameTransport transport, int maxSessions) {
        this.transport = transport;
        this.maxSessions = maxSessions;
    }

    public void handleFrame(ProxyFrame frame) {
        try {
            if (frame.type() == FrameType.CONNECT)
                handleConnect(frame);
            else if (frame.type() == FrameType.DATA)
                handleData(frame);
            else if (frame.type() == FrameType.CLOSE)
                handleClose(frame);
        } catch (IOException ex) {
            closeSession(frame.sessionId(), CloseReason.PROTOCOL_ERROR, ex.getMessage());
        }
    }

    public void closeAll() {
        int activeSessions = sessions.size();
        Log.i(TAG, "Closing all TCP sessions activeSessions=" + activeSessions);
        for (RemoteTcpSession session : sessions.values())
            session.closeLocal();
        sessions.clear();
        executor.shutdownNow();
        Log.i(TAG, "Closed all TCP sessions closedSessions=" + activeSessions);
    }

    private void handleConnect(ProxyFrame frame) throws FrameParseException, IOException {
        if (sessions.size() >= maxSessions) {
            transport.send(new ProxyFrame(
                    FrameConstants.VERSION,
                    FrameType.CONNECT_FAIL,
                    0,
                    frame.sessionId(),
                    1,
                    StreamPayloads.connectFail(com.netguard.bluetooth.proxy.core.ProxyError.INTERNAL_ERROR, "too many sessions")));
            return;
        }

        ConnectRequest request = StreamPayloads.parseConnect(frame.payload());
        Log.i(TAG, "Creating TCP session=" + frame.sessionId() +
                " target=" + request.host() + ":" + request.port() +
                " activeSessions=" + sessions.size());
        RemoteTcpSession session = new RemoteTcpSession(
                frame.sessionId(),
                request.host(),
                request.port(),
                transport,
                executor,
                this::onSessionClosed);
        sessions.put(frame.sessionId(), session);
        session.start();
    }

    private void handleData(ProxyFrame frame) throws IOException {
        RemoteTcpSession session = sessions.get(frame.sessionId());
        if (session == null)
            throw new IOException("Unknown session " + frame.sessionId());
        session.write(frame.payload());
    }

    private void handleClose(ProxyFrame frame) {
        RemoteTcpSession session = sessions.remove(frame.sessionId());
        if (session != null) {
            Log.i(TAG, "Remote close TCP session=" + frame.sessionId() +
                    " activeSessions=" + sessions.size());
            session.closeLocal();
        } else {
            Log.w(TAG, "Remote close for unknown TCP session=" + frame.sessionId());
        }
    }

    private void closeSession(long sessionId, CloseReason reason, String message) {
        RemoteTcpSession session = sessions.remove(sessionId);
        if (session != null) {
            Log.w(TAG, "Closing TCP session=" + sessionId +
                    " reason=" + reason +
                    " message=" + message +
                    " activeSessions=" + sessions.size());
            session.close(reason, message);
        }
    }

    private void onSessionClosed(long sessionId) {
        sessions.remove(sessionId);
        Log.d(TAG, "Removed TCP session=" + sessionId +
                " activeSessions=" + sessions.size());
    }
}

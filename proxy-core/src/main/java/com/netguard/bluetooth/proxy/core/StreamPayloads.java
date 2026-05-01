package com.netguard.bluetooth.proxy.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

public final class StreamPayloads {
    private StreamPayloads() {
    }

    public static byte[] connect(AddressType addressType, String host, int port) {
        byte[] hostBytes = host.getBytes(StandardCharsets.UTF_8);
        if (hostBytes.length > 65535)
            throw new IllegalArgumentException("host too long");

        ByteBuffer buffer = ByteBuffer.allocate(1 + 2 + 2 + hostBytes.length);
        buffer.order(ByteOrder.BIG_ENDIAN);
        buffer.put((byte) addressType.code());
        buffer.putShort((short) port);
        buffer.putShort((short) hostBytes.length);
        buffer.put(hostBytes);
        return buffer.array();
    }

    public static ConnectRequest parseConnect(byte[] payload) throws FrameParseException {
        if (payload == null || payload.length < 5)
            throw new FrameParseException("CONNECT payload too short");

        ByteBuffer buffer = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN);
        AddressType addressType = AddressType.fromCode(buffer.get() & 0xFF);
        int port = buffer.getShort() & 0xFFFF;
        int hostLength = buffer.getShort() & 0xFFFF;
        if (hostLength != buffer.remaining())
            throw new FrameParseException("Invalid CONNECT host length");

        byte[] hostBytes = new byte[hostLength];
        buffer.get(hostBytes);
        return new ConnectRequest(addressType, new String(hostBytes, StandardCharsets.UTF_8), port);
    }

    public static byte[] connectOk(int receiveWindow) {
        ByteBuffer buffer = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(receiveWindow);
        return buffer.array();
    }

    public static byte[] connectFail(ProxyError error, String message) {
        byte[] messageBytes = safeMessage(message);
        ByteBuffer buffer = ByteBuffer.allocate(2 + 2 + messageBytes.length).order(ByteOrder.BIG_ENDIAN);
        buffer.putShort((short) error.code());
        buffer.putShort((short) messageBytes.length);
        buffer.put(messageBytes);
        return buffer.array();
    }

    public static byte[] close(CloseReason reason, String message) {
        byte[] messageBytes = safeMessage(message);
        ByteBuffer buffer = ByteBuffer.allocate(2 + 2 + messageBytes.length).order(ByteOrder.BIG_ENDIAN);
        buffer.putShort((short) reason.code());
        buffer.putShort((short) messageBytes.length);
        buffer.put(messageBytes);
        return buffer.array();
    }

    public static byte[] hello(int minVersion, int maxVersion, int maxFrameSize, int features, int deviceRole) {
        ByteBuffer buffer = ByteBuffer.allocate(1 + 1 + 4 + 4 + 1).order(ByteOrder.BIG_ENDIAN);
        buffer.put((byte) minVersion);
        buffer.put((byte) maxVersion);
        buffer.putInt(maxFrameSize);
        buffer.putInt(features);
        buffer.put((byte) deviceRole);
        return buffer.array();
    }

    public static byte[] helloAck(int selectedVersion, int maxFrameSize, int features) {
        ByteBuffer buffer = ByteBuffer.allocate(1 + 4 + 4).order(ByteOrder.BIG_ENDIAN);
        buffer.put((byte) selectedVersion);
        buffer.putInt(maxFrameSize);
        buffer.putInt(features);
        return buffer.array();
    }

    private static byte[] safeMessage(String message) {
        byte[] messageBytes = (message == null ? new byte[0] : message.getBytes(StandardCharsets.UTF_8));
        if (messageBytes.length > 65535)
            throw new IllegalArgumentException("message too long");
        return messageBytes;
    }
}

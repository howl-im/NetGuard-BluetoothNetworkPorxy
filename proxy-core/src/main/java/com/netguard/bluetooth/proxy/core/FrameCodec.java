package com.netguard.bluetooth.proxy.core;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class FrameCodec {
    private final int maxFrameSize;

    public FrameCodec() {
        this(FrameConstants.DEFAULT_MAX_FRAME_SIZE);
    }

    public FrameCodec(int maxFrameSize) {
        if (maxFrameSize < FrameConstants.FIXED_HEADER_LENGTH)
            throw new IllegalArgumentException("maxFrameSize too small");
        this.maxFrameSize = maxFrameSize;
    }

    public void encode(ProxyFrame frame, OutputStream out) throws IOException {
        byte[] payload = frame.payloadUnsafe();
        int frameSize = FrameConstants.FIXED_HEADER_LENGTH + payload.length;
        if (frameSize > maxFrameSize)
            throw new FrameSizeException("Frame too large: " + frameSize);

        ByteBuffer header = ByteBuffer.allocate(FrameConstants.FIXED_HEADER_LENGTH);
        header.order(ByteOrder.BIG_ENDIAN);
        header.putShort((short) FrameConstants.MAGIC);
        header.put((byte) frame.version());
        header.put((byte) frame.type().code());
        header.putShort((short) frame.flags());
        header.putShort((short) FrameConstants.FIXED_HEADER_LENGTH);
        header.putLong(frame.sessionId());
        header.putInt((int) frame.sequence());
        header.putInt(payload.length);

        out.write(header.array());
        out.write(payload);
    }

    public ProxyFrame decode(InputStream in) throws IOException {
        byte[] fixedHeader = new byte[FrameConstants.FIXED_HEADER_LENGTH];
        readFully(in, fixedHeader, 0, fixedHeader.length);

        ByteBuffer header = ByteBuffer.wrap(fixedHeader).order(ByteOrder.BIG_ENDIAN);
        int magic = unsignedShort(header.getShort());
        if (magic != FrameConstants.MAGIC)
            throw new FrameParseException("Invalid magic " + magic);

        int version = unsignedByte(header.get());
        if (version != FrameConstants.VERSION)
            throw new UnsupportedVersionException("Unsupported version " + version);

        FrameType type = FrameType.fromCode(unsignedByte(header.get()));
        int flags = unsignedShort(header.getShort());
        int headerLength = unsignedShort(header.getShort());
        if (headerLength < FrameConstants.FIXED_HEADER_LENGTH)
            throw new FrameParseException("Invalid header length " + headerLength);

        long sessionId = header.getLong();
        long sequence = Integer.toUnsignedLong(header.getInt());
        long payloadLengthLong = Integer.toUnsignedLong(header.getInt());

        long frameSize = headerLength + payloadLengthLong;
        if (frameSize > maxFrameSize)
            throw new FrameSizeException("Frame too large: " + frameSize);

        int extensionLength = headerLength - FrameConstants.FIXED_HEADER_LENGTH;
        if (extensionLength > 0)
            skipFully(in, extensionLength);

        int payloadLength = (int) payloadLengthLong;
        byte[] payload = new byte[payloadLength];
        readFully(in, payload, 0, payload.length);
        return new ProxyFrame(version, type, flags, sessionId, sequence, payload);
    }

    private static void readFully(InputStream in, byte[] buffer, int offset, int length) throws IOException {
        int total = 0;
        while (total < length) {
            int read = in.read(buffer, offset + total, length - total);
            if (read < 0)
                throw new EOFException("Unexpected EOF");
            total += read;
        }
    }

    private static void skipFully(InputStream in, int length) throws IOException {
        long remaining = length;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                if (in.read() < 0)
                    throw new EOFException("Unexpected EOF while skipping extension header");
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    private static int unsignedByte(byte value) {
        return value & 0xFF;
    }

    private static int unsignedShort(short value) {
        return value & 0xFFFF;
    }
}

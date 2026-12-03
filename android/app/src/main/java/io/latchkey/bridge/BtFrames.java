package io.latchkey.bridge;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Length-prefixed frames for the Bluetooth RFCOMM transport. */
final class BtFrames {
    static final int MAX_FRAME = 8 * 1024 * 1024;

    static final int PAIR_REQUEST = 1;
    static final int PAIR_RESPONSE = 2;
    static final int RPC_REQUEST = 3;
    static final int RPC_RESPONSE = 4;
    static final int ERROR = 5;

    private BtFrames() {
    }

    static void write(OutputStream out, int kind, byte[] payload) throws IOException {
        if (kind < PAIR_REQUEST || kind > ERROR) {
            throw new ProtocolException("bad_frame", "unknown frame kind " + kind);
        }
        if (payload == null) payload = new byte[0];
        long total = 1L + payload.length;
        if (total > MAX_FRAME) {
            throw new ProtocolException("frame_too_large", "frame exceeds limit");
        }
        int length = (int) total;
        out.write((length >>> 24) & 0xff);
        out.write((length >>> 16) & 0xff);
        out.write((length >>> 8) & 0xff);
        out.write(length & 0xff);
        out.write(kind);
        out.write(payload);
        out.flush();
    }

    static Frame read(InputStream in, int expectedKind) throws IOException {
        byte[] header = new byte[4];
        readFully(in, header, 0, header.length);
        long length = ((long) (header[0] & 0xff) << 24)
                | ((long) (header[1] & 0xff) << 16)
                | ((long) (header[2] & 0xff) << 8)
                | (header[3] & 0xff);
        if (length < 1) {
            throw new ProtocolException("bad_frame", "empty frame");
        }
        if (length > MAX_FRAME) {
            throw new ProtocolException("frame_too_large", "frame exceeds limit");
        }
        byte[] body = new byte[(int) length];
        readFully(in, body, 0, body.length);
        int kind = body[0] & 0xff;
        if (kind < PAIR_REQUEST || kind > ERROR) {
            throw new ProtocolException("bad_frame", "unknown frame kind " + kind);
        }
        if (expectedKind >= 0 && kind != expectedKind) {
            throw new ProtocolException("bad_frame", "unexpected frame kind " + kind);
        }
        byte[] payload = new byte[body.length - 1];
        System.arraycopy(body, 1, payload, 0, payload.length);
        return new Frame(kind, payload);
    }

    private static void readFully(InputStream in, byte[] buffer, int offset, int length)
            throws IOException {
        int remaining = length;
        while (remaining > 0) {
            int read = in.read(buffer, offset, remaining);
            if (read < 0) {
                throw new EOFException("connection closed mid-frame");
            }
            if (read == 0) continue;
            offset += read;
            remaining -= read;
        }
    }

    static final class Frame {
        final int kind;
        final byte[] payload;

        Frame(int kind, byte[] payload) {
            this.kind = kind;
            this.payload = payload;
        }
    }

    static final class ProtocolException extends IOException {
        private static final long serialVersionUID = 1L;
        final String code;

        ProtocolException(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}

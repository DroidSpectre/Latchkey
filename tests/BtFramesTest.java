package io.latchkey.bridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/**
 * JVM regression test for the Bluetooth RFCOMM framing used by file transfer.
 * Run with: javac BtFrames.java BtFramesTest.java && java io.latchkey.bridge.BtFramesTest
 */
public final class BtFramesTest {
    public static void main(String[] args) throws Exception {
        roundTrip(4 * 1024 * 1024, 42, 4093);
        roundTrip(BtFrames.MAX_FRAME - 1, 7, 8191);
        roundTrip(0, 1, 1);

        expectCode("frame_too_large", new Checked() {
            public void run() throws Exception {
                BtFrames.write(new ByteArrayOutputStream(), BtFrames.RPC_REQUEST,
                        new byte[BtFrames.MAX_FRAME]);
            }
        });
        expectCode("bad_frame", new Checked() {
            public void run() throws Exception {
                BtFrames.write(new ByteArrayOutputStream(), 0, new byte[1]);
            }
        });
        expectCode("bad_frame", new Checked() {
            public void run() throws Exception {
                BtFrames.write(new ByteArrayOutputStream(), 6, new byte[1]);
            }
        });
        expectCode("frame_too_large", new Checked() {
            public void run() throws Exception {
                BtFrames.read(new ByteArrayInputStream(new byte[]{
                        (byte) 0x80, 0x00, 0x00, 0x00}), -1);
            }
        });
        expectCode("bad_frame", new Checked() {
            public void run() throws Exception {
                BtFrames.read(new ByteArrayInputStream(new byte[]{0, 0, 0, 0}), -1);
            }
        });
        expectCode("bad_frame", new Checked() {
            public void run() throws Exception {
                BtFrames.read(new ByteArrayInputStream(new byte[]{0, 0, 0, 1, 0}), -1);
            }
        });
        expectCode("bad_frame", new Checked() {
            public void run() throws Exception {
                BtFrames.read(new ByteArrayInputStream(new byte[]{0, 0, 0, 2,
                        BtFrames.RPC_RESPONSE, 0}), BtFrames.RPC_REQUEST);
            }
        });
        expectEof(new Checked() {
            public void run() throws Exception {
                BtFrames.read(new ByteArrayInputStream(new byte[]{0, 0, 0, 4, 1}), -1);
            }
        });

        System.out.println("bt frames ok");
    }

    private static void roundTrip(int size, int seed, int maxRead) throws Exception {
        byte[] payload = pattern(size, seed);
        ByteArrayOutputStream out = new ByteArrayOutputStream(size + 16);
        BtFrames.write(out, BtFrames.RPC_REQUEST, payload);
        byte[] wire = out.toByteArray();
        if (wire.length != size + 5) {
            throw new AssertionError("unexpected wire length " + wire.length);
        }
        InputStream in = new ChoppyInputStream(new ByteArrayInputStream(wire), maxRead);
        BtFrames.Frame frame = BtFrames.read(in, BtFrames.RPC_REQUEST);
        if (frame.kind != BtFrames.RPC_REQUEST) {
            throw new AssertionError("unexpected kind " + frame.kind);
        }
        if (!Arrays.equals(payload, frame.payload)) {
            throw new AssertionError("payload mismatch at size " + size);
        }
        if (in.read() != -1) {
            throw new AssertionError("trailing bytes after frame");
        }
    }

    private static byte[] pattern(int size, int seed) {
        byte[] payload = new byte[size];
        int value = seed;
        for (int i = 0; i < size; i++) {
            value = value * 1103515245 + 12345;
            payload[i] = (byte) (value >>> 16);
        }
        return payload;
    }

    private static void expectCode(String code, Checked body) throws Exception {
        try {
            body.run();
        } catch (BtFrames.ProtocolException e) {
            if (!code.equals(e.code)) {
                throw new AssertionError("expected " + code + ", got " + e.code);
            }
            return;
        }
        throw new AssertionError("expected ProtocolException " + code);
    }

    private static void expectEof(Checked body) throws Exception {
        try {
            body.run();
        } catch (EOFException expected) {
            return;
        }
        throw new AssertionError("expected EOFException");
    }

    private interface Checked {
        void run() throws Exception;
    }

    private static final class ChoppyInputStream extends FilterInputStream {
        private final int maxRead;

        ChoppyInputStream(InputStream in, int maxRead) {
            super(in);
            this.maxRead = maxRead;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            return super.read(buffer, offset, Math.min(length, maxRead));
        }
    }

    private BtFramesTest() {
    }
}

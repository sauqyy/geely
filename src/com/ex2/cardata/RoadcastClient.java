package com.ex2.cardata;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Client for "roadcast" protocol 3 (github.com/Timoteohss/roadcast), the read-only CAN reader that
 * other EX2 apps share on the local socket @roadcast. All integers are big-endian.
 * Order: hello, schema pages, frame pages, signal pages, subscribe, then live updates.
 */
public final class RoadcastClient {
    static final int MAGIC = 0x52444354, VERSION = 3, HEADER = 32, MAX_PAYLOAD = 65536;
    static final int HELLO = 1, WELCOME = 2, GET_FRAMES = 3, FRAMES = 4, SUBSCRIBE = 5, HEARTBEAT = 7,
            RESYNC = 8, GET_SCHEMA = 12, SCHEMA = 13, GET_SIGNALS = 14, SIGNALS = 15, SIGNAL_UPDATE = 16;

    public interface Listener { void onSignal(String name, double value, boolean valid); }

    private static final class Message {
        final int type;
        final ByteBuffer body;
        Message(int type, byte[] body) { this.type = type; this.body = ByteBuffer.wrap(body); }
    }

    private final DataInputStream in;
    private final OutputStream out;
    private final Set<String> wanted;
    private final Map<Integer, String> names = new HashMap<>();

    public RoadcastClient(InputStream in, OutputStream out, String... wanted) {
        this.in = new DataInputStream(in);
        this.out = out;
        this.wanted = new HashSet<>(Arrays.asList(wanted));
    }

    /** Blocks until the connection fails. The caller reconnects. */
    public void run(Listener listener) throws IOException {
        try {
            send(HELLO, ByteBuffer.allocate(8).putShort((short) VERSION).putShort((short) VERSION).putInt(3).array());
            ByteBuffer welcome = await(WELCOME);
            int frames = welcome.getInt(4), signals = welcome.getInt(8);
            for (int next = 0; next < signals; ) next = schemaPage(next);
            if (names.isEmpty()) throw new IOException("none of the wanted signals exist");
            for (int next = 0; next < frames; ) {
                ByteBuffer b = request(GET_FRAMES, next, FRAMES);
                next = advance(next, b.getInt(12), b.getShort(16) & 0xffff);
            }
            for (int next = 0; next < signals; ) {
                ByteBuffer b = request(GET_SIGNALS, next, SIGNALS);
                next = advance(next, b.getInt(12), signals(b, listener));
            }
            send(SUBSCRIBE, new byte[0]);
            while (true) {
                Message m = read();
                if (m.type == SIGNAL_UPDATE) signals(m.body, listener);
                else if (m.type == HEARTBEAT && m.body.get(36) == 0) throw new IOException("CAN source unavailable");
            }
        } catch (IndexOutOfBoundsException | IllegalArgumentException | java.nio.BufferUnderflowException e) {
            throw new IOException("malformed message", e);
        }
    }

    private int schemaPage(int next) throws IOException {
        ByteBuffer b = request(GET_SCHEMA, next, SCHEMA);
        int start = b.getInt(8), count = b.getInt(12), p = 24;
        for (int i = 0; i < count; i++) {
            int index = b.getInt(p + 8), nameLen = b.getShort(p + 22) & 0xffff, unitLen = b.getShort(p + 24) & 0xffff;
            String name = new String(b.array(), p + 44, nameLen, StandardCharsets.UTF_8);
            if (wanted.contains(name)) names.put(index, name);
            p += 44 + nameLen + unitLen;
        }
        return advance(next, start, count);
    }

    private int signals(ByteBuffer b, Listener listener) {
        int count = b.getShort(16) & 0xffff;
        for (int i = 0, p = 20; i < count; i++, p += 40) {
            String name = names.get(b.getInt(p));
            if (name != null) listener.onSignal(name, b.getDouble(p + 16), b.get(p + 4) == 2);
        }
        return count;
    }

    private static int advance(int next, int start, int count) throws IOException {
        if (start != next || count <= 0) throw new IOException("bad page");
        return next + count;
    }

    private ByteBuffer request(int type, int index, int reply) throws IOException {
        send(type, ByteBuffer.allocate(4).putInt(index).array());
        return await(reply);
    }

    private void send(int type, byte[] body) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(HEADER + body.length);
        b.putInt(MAGIC).putShort((short) VERSION).putShort((short) type).putInt(0).putInt(body.length).putLong(0).putLong(0).put(body);
        out.write(b.array());
        out.flush();
    }

    private ByteBuffer await(int type) throws IOException {
        for (int i = 0; i < 10000; i++) {
            Message m = read();
            if (m.type == type) return m.body;
        }
        throw new IOException("no reply");
    }

    private Message read() throws IOException {
        byte[] h = new byte[HEADER];
        in.readFully(h);
        ByteBuffer b = ByteBuffer.wrap(h);
        int length = b.getInt(12), type = b.getShort(6);
        if (b.getInt(0) != MAGIC || b.getShort(4) != VERSION || length < 0 || length > MAX_PAYLOAD) throw new IOException("bad header");
        byte[] body = new byte[length];
        in.readFully(body);
        if (type == RESYNC) throw new IOException("resync required");
        return new Message(type, body);
    }
}

package com.ex2.cardata;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

/** Keeps a connection to @roadcast open while running. Battery kW and accelerator % come from here. */
final class CanSource implements Runnable {
    private final CarState state;
    private volatile boolean running;
    private volatile LocalSocket socket;
    volatile boolean connected;

    CanSource(CarState state) { this.state = state; }

    void start() { running = true; new Thread(this, "can").start(); }

    void stop() { running = false; close(); }

    @Override public void run() {
        while (running) {
            try {
                LocalSocket s = new LocalSocket();
                socket = s;
                s.connect(new LocalSocketAddress("roadcast", LocalSocketAddress.Namespace.ABSTRACT));
                s.setSoTimeout(5000); // a heartbeat arrives every second
                CanDecoder decoder = new CanDecoder(state);
                new RoadcastClient(s.getInputStream(), s.getOutputStream(), CanDecoder.WANTED).run((name, value, valid) -> {
                    if (!running) return;
                    connected = true;
                    decoder.onSignal(name, value, valid);
                });
            } catch (Exception e) {
                android.util.Log.i("EX2Data", "CAN reader: " + e);
            }
            close();
            connected = false;
            if (!running) return;
            state.clear(CanDecoder.FIELDS);
            try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
        }
    }

    private void close() {
        LocalSocket s = socket;
        socket = null;
        if (s == null) return;
        try { s.shutdownInput(); } catch (Exception ignored) { }
        try { s.close(); } catch (Exception ignored) { }
    }
}

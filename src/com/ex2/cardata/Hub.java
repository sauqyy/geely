package com.ex2.cardata;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.LinkedHashSet;
import java.util.Set;

/** One shared connection to the car. Runs while the screen or the recorder needs it. Main thread only. */
final class Hub {
    static final long TICK_MS = 100;
    private static Hub instance;

    final CarState state = new CarState();
    final SoundSettings sound = new SoundSettings();
    final Paint3D paint = new Paint3D();
    private final EnergyLog energy = new EnergyLog(), demoEnergy = EnergyLog.invented();
    volatile String soundError = "";
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Runnable> users = new LinkedHashSet<>();
    private VhalSource vhal;
    private CanSource can;
    private boolean demo;

    static Hub get(Context c) {
        if (instance == null) instance = new Hub(c.getApplicationContext());
        return instance;
    }

    private Hub(Context c) {
        context = c;
        sound.load(prefs().getString("sound", ""));
        paint.load(prefs().getString("paint", ""));
        energy.load(prefs().getString("energy", ""));
    }

    void add(Runnable onTick) { if (users.add(onTick) && users.size() == 1) open(); }

    void remove(Runnable onTick) { if (users.remove(onTick) && users.isEmpty()) close(); }

    private SharedPreferences prefs() { return context.getSharedPreferences("ui", Context.MODE_PRIVATE); }

    EnergyLog energy() { return demo ? demoEnergy : energy; }

    boolean isDemo() { return demo; }

    void setDemo(boolean on) {
        if (demo == on) return;
        boolean active = !users.isEmpty();
        if (active) close();
        demo = on;
        state.reset();
        if (active) open();
    }

    /** Connects again, after a permission was given. */
    void reconnect() { if (!users.isEmpty()) { close(); open(); } }

    VhalSource vhal() { return vhal; }

    String status() {
        if (demo) return "DEMO: these numbers are invented";
        if (vhal == null) return "";
        return vhal.status + (can.connected ? "  ·  CAN reader connected" : "  ·  no CAN reader, so no live kW");
    }

    private void open() {
        if (!demo) {
            vhal = new VhalSource(context, state);
            can = new CanSource(state);
            vhal.start();
            can.start();
        }
        main.post(tick);
    }

    private void close() {
        main.removeCallbacks(tick);
        if (vhal != null) { vhal.stop(); can.stop(); vhal = null; can = null; }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = SystemClock.elapsedRealtime();
            if (demo) Demo.fill(state, now / 1000.0);
            state.tick(now);
            if (!demo && energy.update(state.energyKwh(), state.distanceKm())) prefs().edit().putString("energy", energy.save()).apply();
            for (Runnable r : new java.util.ArrayList<>(users)) r.run();
            if (!users.isEmpty()) main.postDelayed(this, TICK_MS);
        }
    };
}

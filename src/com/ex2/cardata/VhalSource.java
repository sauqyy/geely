package com.ex2.cardata;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Reads the car through android.car's CarPropertyManager. Uses reflection because that library exists
 * only on the head unit. All car calls run on one thread. This class never calls a set method.
 */
final class VhalSource {
    private static final long POLL_MS = 200, QUIET_MS = 1000;
    private static final int SLOW_EVERY = 10; // polls
    private static final Set<Integer> FAST = new HashSet<>(Arrays.asList(VhalDecoder.GEAR, VhalDecoder.GEAR_LEVER, VhalDecoder.GEAR_MAKER, VhalDecoder.PARKED,
            VhalDecoder.DOORS, VhalDecoder.DOORS_ALT, VhalDecoder.HOOD, VhalDecoder.TAILGATE, VhalDecoder.SPEED, VhalDecoder.STEERING, VhalDecoder.BRAKE, VhalDecoder.TURN));
    private static final int SCAN_CHUNK = 40;

    private final Context context;
    private final VhalDecoder decoder;
    private final HandlerThread thread = new HandlerThread("vhal");
    private final Handler handler;
    private final CarState state;
    private final Map<Integer, Long> lastEvent = new HashMap<>(); // when each property last reported by itself
    private final Map<Integer, String> refused = new HashMap<>(); // why a property could not be read
    private final Set<Long> answered = new HashSet<>();
    private int polls, readable;
    private final Map<Long, String> raw = new TreeMap<>();
    private final List<Integer> allIds = new ArrayList<>();
    private Object car, manager, callback;
    private Class<?> callbackType;
    private Method getProperty, getInt, getFloat;
    private int scanAt;
    private volatile boolean stopped, scanning;
    volatile boolean connected;
    volatile String status = "Connecting to the car";

    VhalSource(Context context, CarState state) {
        this.context = context.getApplicationContext();
        this.state = state;
        decoder = new VhalDecoder(state);
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    void start() { handler.post(this::connect); }

    void stop() {
        stopped = true;
        connected = false;
        handler.removeCallbacksAndMessages(null);
        handler.post(() -> {
            if (manager != null && callback != null) for (Method m : manager.getClass().getMethods()) {
                if ((m.getName().equals("unregisterListener") || m.getName().equals("unregisterCallback")) && m.getParameterTypes().length == 1) {
                    try { m.invoke(manager, callback); } catch (Exception ignored) { }
                }
            }
            try { if (car != null) car.getClass().getMethod("disconnect").invoke(car); } catch (Exception ignored) { }
            thread.quitSafely();
        });
    }

    /** While on, slowly reads every property the car lists, for the "All signals" screen. */
    void setScanning(boolean on) {
        if (scanning == on || stopped) return;
        scanning = on;
        if (on) handler.post(this::scan);
    }

    /** Copy of all raw values seen, keyed by (id << 32 | area). */
    Map<Long, String> rawValues() { synchronized (raw) { return new TreeMap<>(raw); } }

    private void connect() {
        if (stopped) return;
        try {
            Class<?> type = Class.forName("android.car.Car");
            car = type.getMethod("createCar", Context.class, ServiceConnection.class).invoke(null, context, new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName n, IBinder b) { handler.post(VhalSource.this::setup); }
                @Override public void onServiceDisconnected(ComponentName n) {
                    connected = false;
                    status = "Car service stopped, reconnecting";
                    handler.post(() -> retry(null));
                }
            });
            type.getMethod("connect").invoke(car);
        } catch (ClassNotFoundException e) {
            status = "This device is not a car. Try the demo.";
        } catch (Exception e) { retry(e); }
    }

    private void retry(Exception e) {
        if (e != null) { status = "Car error: " + cause(e); Log.w("EX2Data", status); }
        connected = false;
        manager = null;
        decoder.clear();
        handler.removeCallbacksAndMessages(null);
        try { if (car != null) car.getClass().getMethod("disconnect").invoke(car); } catch (Exception ignored) { }
        car = null;
        if (!stopped) handler.postDelayed(this::connect, 5000);
    }

    private void setup() {
        if (stopped || car == null) return;
        try {
            manager = car.getClass().getMethod("getCarManager", String.class).invoke(car, "property");
            if (manager == null) throw new IllegalStateException("no property service");
            Class<?> m = manager.getClass();
            getProperty = m.getMethod("getProperty", int.class, int.class);
            getInt = m.getMethod("getIntProperty", int.class, int.class);
            getFloat = m.getMethod("getFloatProperty", int.class, int.class);
        } catch (Exception e) { retry(e); return; }

        allIds.clear();
        try {
            for (Object config : (List<?>) manager.getClass().getMethod("getPropertyList").invoke(manager))
                allIds.add((Integer) config.getClass().getMethod("getPropertyId").invoke(config));
        } catch (Exception e) { Log.w("EX2Data", "property list: " + cause(e)); }

        lastEvent.clear();
        refused.clear();
        answered.clear();
        readable = 0;
        for (int id : VhalDecoder.ALL) {
            try { register(id); } catch (Exception e) { Log.i("EX2Data", String.format("0x%08X: ", id) + cause(e)); }
            boolean ok = false;
            for (int area : VhalDecoder.areasOf(id)) ok |= read(id, area);
            if (ok) readable++;
        }
        connected = readable > 0;
        describe();
        Log.i("EX2Data", status + ", listed " + allIds.size());
        handler.postDelayed(this::poll, POLL_MS);
        if (scanning) scan();
    }

    /** Android 9 calls it registerListener, Android 10 registerCallback. */
    private boolean register(int id) throws Exception {
        String base = "android.car.hardware.property.CarPropertyManager$CarPropertyEvent", method = "registerListener";
        if (callback == null) {
            try { callbackType = Class.forName(base + "Listener"); }
            catch (ClassNotFoundException e) { callbackType = Class.forName(base + "Callback"); }
            callback = Proxy.newProxyInstance(callbackType.getClassLoader(), new Class<?>[]{callbackType}, (proxy, m, args) -> {
                switch (m.getName()) {
                    case "onChangeEvent": Object v = args[0]; handler.post(() -> event(v)); return null;
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    case "toString": return "EX2Data";
                    default: return null;
                }
            });
        }
        if (callbackType.getName().endsWith("Callback")) method = "registerCallback";
        Object ok = manager.getClass().getMethod(method, callbackType, int.class, float.class).invoke(manager, callback, id, 10f);
        return !(ok instanceof Boolean) || (Boolean) ok;
    }

    private void poll() {
        if (stopped || manager == null) return;
        // Accepting a registration doesn't mean the head unit will report changes, so whatever is quiet is asked.
        boolean slow = ++polls % SLOW_EVERY == 0;
        long now = SystemClock.elapsedRealtime();
        for (int id : VhalDecoder.ALL) {
            Long last = lastEvent.get(id);
            if ((slow || FAST.contains(id)) && (last == null || now - last > QUIET_MS)) for (int area : VhalDecoder.areasOf(id)) read(id, area);
        }
        if (slow) describe();
        handler.postDelayed(this::poll, POLL_MS);
    }

    /** Says what is missing, and why if the car told us. */
    private void describe() {
        StringBuilder s = new StringBuilder(readable > 0 ? "Car connected" : "Connected, but the car gave no signal");
        missing(s, Field.GEAR, "gear", VhalDecoder.GEAR);
        missing(s, Field.SOC, "battery %", VhalDecoder.SOC);
        missing(s, Field.SPEED, "speed", VhalDecoder.SPEED);
        missing(s, Field.DOORS_MASK, "doors", VhalDecoder.DOORS);
        status = s.toString();
    }

    private void missing(StringBuilder s, Field f, String name, int id) {
        if (state.get(f) != null) return;
        String why = refused.get(id);
        if (f == Field.SPEED && why == null) return; // standing still can look like no answer
        s.append("  ·  no ").append(name).append(why == null ? "" : " (" + why + ")");
    }

    private void event(Object v) {
        try { lastEvent.put((Integer) v.getClass().getMethod("getPropertyId").invoke(v), SystemClock.elapsedRealtime()); } catch (Exception ignored) { }
        accept(v);
    }

    private void scan() {
        if (stopped || !scanning || manager == null || allIds.isEmpty()) return;
        for (int i = 0; i < SCAN_CHUNK; i++) {
            int id = allIds.get(scanAt++ % allIds.size());
            read(id, 0);
        }
        handler.postDelayed(this::scan, 60);
    }

    private boolean read(int id, int area) {
        try {
            Object v = getProperty.invoke(manager, id, area);
            if (v != null && v.getClass().getMethod("getValue").invoke(v) != null) { accept(v); refused.remove(id); return true; }
        } catch (Exception e) { refused.put(id, reason(e)); }
        // Some properties answer only through the typed getters. Steering is a float without the float type bit.
        boolean isFloat = (id & 0x00FF0000) == 0x00600000 || id == VhalDecoder.STEERING || id == VhalDecoder.SOC_ALT;
        try {
            Object v = (isFloat ? getFloat : getInt).invoke(manager, id, area);
            refused.remove(id);
            // These getters also give 0 for "no answer", so 0 only counts once this property has shown something else.
            long key = ((long) id << 32) | (area & 0xffffffffL);
            boolean real = ((Number) v).doubleValue() != 0;
            if (real) answered.add(key);
            if (real || answered.contains(key)) store(id, area, v, 0);
            return real;
        } catch (Exception e) { refused.put(id, reason(e)); return false; }
    }

    private void accept(Object v) {
        if (stopped) return;
        try {
            Class<?> c = v.getClass();
            int status = 0;
            try { status = (Integer) c.getMethod("getStatus").invoke(v); } catch (NoSuchMethodException ignored) { }
            store((Integer) c.getMethod("getPropertyId").invoke(v), (Integer) c.getMethod("getAreaId").invoke(v),
                    c.getMethod("getValue").invoke(v), status);
        } catch (Exception e) { Log.w("EX2Data", "value: " + cause(e)); }
    }

    private void store(int id, int area, Object value, int status) {
        decoder.onValue(id, area, value, status);
        String text = value instanceof Object[] ? java.util.Arrays.toString((Object[]) value)
                : value instanceof byte[] ? java.util.Arrays.toString((byte[]) value) : String.valueOf(value);
        synchronized (raw) { raw.put(((long) id << 32) | (area & 0xffffffffL), text); }
    }

    private static String reason(Exception e) {
        Throwable t = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
        return t instanceof SecurityException ? "not allowed" : t.getClass().getSimpleName();
    }

    private static String cause(Exception e) {
        Throwable t = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }
}

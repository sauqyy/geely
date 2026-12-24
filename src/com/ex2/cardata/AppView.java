package com.ex2.cardata;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * The whole interface, drawn on a grid at least 1600 x 800 that is scaled to fill the screen.
 * Parked: a big car, with battery, range, paint and sound in a panel on the right. Driving: speed, power and the road stay
 * on the left, and one page at a time is open on the right.
 */
final class AppView extends View {
    /** What the screen needs from the rest of the app. */
    interface Host {
        CarState state();
        SoundSettings sound();
        EnergyLog energy();
        Paint3D paint();
        void paintChanged();
        /** null while no sound is running. */
        Synth synth();
        String status();
        boolean demo();
        boolean recording();
        void toggleDemo();
        void toggleRecording();
        /** Settings changed: save them, and start the sound if it is now on. */
        void soundChanged();
        void flipped(boolean flip);
        void pageChanged(int page);
        String version();
        /** The newer version waiting on GitHub, or null. */
        String newer();
        /** What the update is doing, in a few words, or empty. */
        String updateText();
        boolean updating();
        void update();
    }

    static final int CAR = 0, ENERGY = 1, SOUND = 2, DETAILS = 3, SIGNALS = 4;
    private static final String[] PAGES = {"Car", "Energy", "Sound", "Details", "Signals"};
    private static final String[] SPANS = {"Now", "5 km", "15 km", "30 km"};
    private static final String[] OPENINGS = {"front left", "front right", "rear left", "rear right", "front trunk", "tailgate"};
    private static final int BAR = 88, LEFT = 533, PAD = 53, WHITE = 0xFFFFFFFF, RED = 0xFFE0383E, ORANGE = 0xFFE07B1A;

    private interface Drag { void to(float x); }

    private static final class Hit {
        float l, t, r, b;
        Runnable tap, release;
        Drag drag;
    }

    private final Host host;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
    private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private final List<Hit> hits = new ArrayList<>();
    private final float[] history = new float[150], spot = new float[3]; // battery kW, 15 seconds
    private int historyCount, span = 3, lastPage = ENERGY;
    private Hit active;
    private boolean night, turning;
    private Boolean wasParked;
    private int bg, ink, dim, field, line, off, blue, green;
    private float w = 1600, h = 800, bottom = 712; // grid size, and where the bottom bar starts
    private float yaw = .7f, dragX = Float.NaN, steer;
    private double rolled;
    private long lastFrame;
    /** Finished pictures of the car, so blinking and braking don't work it out again each time. */
    private final Map<String, Bitmap> cars = new LinkedHashMap<String, Bitmap>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > 8; }
    };
    private final Map<String, Bitmap> shown = new HashMap<>(); // the latest picture for the parked and the road view
    /** Draws the car away from the screen's own thread, so touches and the road never wait for it. */
    Executor worker = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "car picture"); t.setDaemon(true); return t; });
    private final float[] doors = new float[CarModel.OPENINGS]; // how far each is open on screen, 0 to 1
    private boolean swinging; // a door is on its way
    private boolean drawing, mixing; // mixing: the sliders for "Your colour" are open
    private final Runnable nextFrame = this::invalidate;
    float scale = 1;
    int page = CAR;
    boolean flipSteering;

    AppView(Context c, Host host) { super(c); this.host = host; setNight(true); }

    void setNight(boolean on) {
        night = on;
        bg = on ? 0xFF17181A : 0xFFFFFFFF;
        ink = on ? 0xFFF1F2F3 : 0xFF171A20;
        dim = on ? 0xFF9A9DA3 : 0xFF686B71;
        field = on ? 0xFF242628 : 0xFFECEEF0;
        line = on ? 0xFF3B3E42 : 0xFFD4D7DA;
        off = on ? 0xFF666A70 : 0xFFA9ADB3;
        blue = on ? 0xFF5B86F5 : 0xFF3E6AE1;
        green = on ? 0xFF35C98E : 0xFF1FA971;
        invalidate();
    }

    /** Called 10 times a second. */
    void tick() {
        Double kw = host.state().get(Field.POWER);
        if (kw == null) historyCount = 0;
        else {
            if (historyCount == history.length) System.arraycopy(history, 1, history, 0, --historyCount);
            history[historyCount++] = kw.floatValue();
        }
        followGear();
        invalidate();
    }

    /** Shifting into P shows the car, leaving P shows the driving screen. Signals stays open, so the shifter can be explored. */
    private void followGear() {
        boolean now = parked();
        if (wasParked != null && wasParked == now) return;
        wasParked = now;
        if (page != SIGNALS) open(now ? CAR : lastPage);
        else if (!now) lastPage = SIGNALS;
    }

    private boolean parked() {
        String gear = VhalDecoder.gear(host.state().get(Field.GEAR));
        Double v = host.state().get(Field.SPEED);
        return (gear == null || gear.equals("P")) && (v == null || Math.abs(v) < 3);
    }

    private void open(int to) {
        if (to != CAR) lastPage = to;
        host.sound().rev = false;
        mixing = false;
        page = to;
        host.pageChanged(to);
    }

    /** Screen position of the area below the "Signals" heading. */
    int[] listArea() {
        return new int[]{Math.round((LEFT + PAD) * scale), Math.round(112 * scale), Math.round((w - LEFT - 2 * PAD) * scale), Math.round((bottom - 160) * scale)};
    }

    @Override protected void onDraw(Canvas c) {
        scale = Math.min(getWidth() / 1600f, getHeight() / 800f);
        if (scale <= 0) return;
        w = getWidth() / scale;
        h = getHeight() / scale;
        bottom = h - BAR;
        boolean moving = roll();
        p.setStyle(Paint.Style.FILL);
        p.setColor(bg);
        c.drawRect(0, 0, getWidth(), getHeight(), p);
        c.save();
        c.scale(scale, scale);
        hits.clear();
        if (page == CAR) car(c);
        else {
            box(c, LEFT, 0, w + 20, bottom, 15, field);
            driver(c);
            if (page == ENERGY) energy(c);
            else if (page == SOUND) sound(c);
            else if (page == DETAILS) details(c);
            else signals(c);
            fitted(c, host.status(), LEFT + PAD, bottom - 16, 18, w - LEFT - 2 * PAD, host.demo() ? ORANGE : dim);
        }
        bar(c);
        c.restore();
        if (page != CAR && moving || page == SOUND && host.synth() != null || turning || swinging || gliding) {
            removeCallbacks(nextFrame); // never more than one waiting
            postDelayed(nextFrame, 33);
        }
    }

    /** Moves the road by the distance driven since the last frame, and eases the steering between readings. */
    private boolean roll() {
        long now = System.nanoTime();
        double dt = Math.min(.2, (now - lastFrame) / 1e9);
        lastFrame = now;
        Double v = host.state().get(Field.SPEED), a = host.state().get(Field.STEERING);
        double kmh = v == null ? 0 : "R".equals(VhalDecoder.gear(host.state().get(Field.GEAR))) ? -Math.abs(v) : v;
        rolled += kmh / 3.6 * dt;
        float to = a == null ? 0 : (float) (flipSteering ? -a : a);
        steer += (to - steer) * Math.min(1, dt * 8);
        swing((float) dt / .7f);
        follow((float) dt);
        return Math.abs(kmh) > .5 || Math.abs(to - steer) > .5;
    }

    /** Moves each door on screen towards what the car says. */
    private void swing(float step) {
        Double mask = host.state().get(Field.DOORS_MASK);
        swinging = false;
        for (int i = 0; i < doors.length; i++) {
            float to = mask != null && (mask.intValue() >> i & 1) == 1 ? 1 : 0;
            if (doors[i] == to) continue;
            doors[i] = to > doors[i] ? Math.min(to, doors[i] + step) : Math.max(to, doors[i] - step);
            swinging = true;
        }
    }

    /* ---------------- bottom bar ---------------- */

    private void bar(Canvas c) {
        float mid = h - BAR / 2f, tab = 138, start = w / 2 - tab * 2.5f;
        for (int i = 0; i < PAGES.length; i++) {
            if (i == CAR && !parked()) continue; // the parked view; the other tabs keep their places
            float l = start + i * tab;
            int index = i;
            if (page == i) box(c, l + 5, mid - 32, l + tab - 5, mid + 32, 9, field);
            text(c, PAGES[i], l + tab / 2, mid + 8, 23, page == i ? ink : dim, Paint.Align.CENTER);
            tap(l, h - BAR, l + tab, h, () -> open(index));
        }
        boolean rec = host.recording();
        if (!host.demo()) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(rec ? RED : dim);
            if (rec) c.drawRoundRect(43, mid - 9, 61, mid + 9, 4, 4, p); else c.drawCircle(52, mid, 9, p);
            text(c, rec ? "Stop recording" : "Record drive", 74, mid + 8, 23, rec ? RED : dim, Paint.Align.LEFT);
            tap(20, h - BAR, 270, h, host::toggleRecording);
        }
        if (!rec) {
            text(c, host.demo() ? "Exit demo" : "Try demo", w - 43, mid + 8, 23, host.demo() ? ORANGE : dim, Paint.Align.RIGHT);
            tap(w - 190, h - BAR, w, h, host::toggleDemo);
        }
    }

    /* ---------------- pieces shared by the parked and driving screens ---------------- */

    private void gears(Canvas c, float x, float y) {
        String gear = VhalDecoder.gear(host.state().get(Field.GEAR));
        String[] all = {"P", "R", "N", "D"};
        for (int i = 0; i < 4; i++) text(c, all[i], x + i * 37, y, 28, all[i].equals(gear) ? ink : off, Paint.Align.LEFT);
    }

    private Double charge() {
        Double soc = host.state().get(Field.SOC);
        return soc != null ? soc : host.state().get(Field.SOC_CAN);
    }

    private void battery(Canvas c, float right, float y) {
        Double soc = charge();
        text(c, soc == null ? "–" : Math.round(soc) + "%", right - 56, y, 23, ink, Paint.Align.RIGHT);
        stroke(dim, 2, false);
        c.drawRoundRect(right - 45, y - 18, right, y + 2, 4, 4, p);
        if (soc != null) box(c, right - 42, y - 15, right - 42 + 39 * SoundSettings.clamp((float) (soc / 100)), y - 1, 2, soc <= 15 ? RED : green);
    }

    /** Black to the right while using energy, green to the left while getting it back. */
    private void powerLine(Canvas c, float l, float y, float r) {
        Double kw = host.state().get(Field.POWER);
        float zero = l + (r - l) / 3;
        box(c, l, y, r, y + 6, 3, line);
        if (kw == null) return;
        float x = (float) (kw > 0 ? zero + (r - zero) * Math.min(1, kw / 85) : zero - (zero - l) * Math.min(1, -kw / 45));
        if (Math.abs(x - zero) > 1) box(c, Math.min(x, zero), y, Math.max(x, zero), y + 6, 3, kw > 0 ? ink : green);
    }

    private String flow() {
        Double kw = host.state().get(Field.POWER);
        return kw == null ? "Power" : kw < 0 ? "Returning to battery" : "From battery";
    }

    private String doors() {
        Double d = host.state().get(Field.DOORS_OPEN);
        return d == null ? "–" : d == 0 ? "Closed" : Math.round(d) + " open";
    }

    /** Names what is open, below the number. */
    private String doorNames() {
        Double mask = host.state().get(Field.DOORS_MASK);
        StringBuilder s = new StringBuilder();
        if (mask != null) for (int i = 0; i < OPENINGS.length; i++) if ((mask.intValue() >> i & 1) == 1) s.append(s.length() > 0 ? ", " : "").append(OPENINGS[i]);
        return s.length() == 0 ? "Doors" : s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1);
    }

    private int blink() {
        Double t = host.state().get(Field.TURN);
        return t == null || System.nanoTime() / 1000000 % 700 > 400 ? 0 : t.intValue();
    }

    private boolean braking() { Double b = host.state().get(Field.BRAKE); return b != null && b == 1; }

    /** Shows the 3D car. A new picture is made in the background; until it is ready the last one stays. */
    private void carPicture(Canvas c, Camera cam, String kind, int angle, float l, float t, float r, float b, int detail, float wheels) {
        int pw = Math.round((r - l) * scale), ph = Math.round((b - t) * scale), blink = blink();
        Paint3D paint = host.paint();
        int color = paint.color();
        Double beam = host.state().get(Field.HEADLIGHTS);
        boolean lit = beam != null && beam == 1, dark = night, brake = braking(), reverse = "R".equals(VhalDecoder.gear(host.state().get(Field.GEAR))), roof = paint.blackRoof, quick = detail == 1;
        String size = kind + " " + pw + "x" + ph, key = size + angle + detail + dark + brake + reverse + lit + blink + Math.round(wheels / 20) + " " + color + roof + java.util.Arrays.toString(doors);
        float[] open = doors.clone();
        for (int i = 0; i < open.length; i++) open[i] *= open[i] * (3 - 2 * open[i]); // starts and stops gently
        Bitmap ready = cars.get(key);
        if (ready != null) shown.put(size, ready);
        else if (!drawing) {
            drawing = true;
            Camera local = cam.shifted(-l, -t, pw / (r - l));
            worker.execute(() -> {
                int[] px = CarModel.render(local, pw, ph, detail, dark, brake, reverse, lit, blink, wheels, color, roof, open);
                post(() -> {
                    drawing = false;
                    Bitmap made = Bitmap.createBitmap(px, pw, ph, Bitmap.Config.ARGB_8888);
                    shown.put(size, made);
                    if (!quick) cars.put(key, made);
                    invalidate();
                });
            });
        }
        Bitmap show = shown.get(size);
        if (show != null) c.drawBitmap(show, null, new RectF(l, t, r, b), picture);
    }

    /* ---------------- parked: the car, with a panel beside it ---------------- */

    private static final int PANEL = 460;
    /** For each opening: where to stand to see into it, around the car and up. */
    private static final float[][] LOOK = {{-2.25f, .27f}, {2.25f, .27f}, {-2.4f, .27f}, {2.4f, .27f}, {.55f, .42f}, {2.75f, .3f}};
    private float pitch = .27f, home = Float.NaN, homePitch; // home: the view to go back to after showing an open door
    private int seenOpen, shownDoor = -1;
    private boolean gliding;

    /** Turns to a door that opens, and back once everything is closed. Dragging the car takes over. */
    private void follow(float dt) {
        Double m = host.state().get(Field.DOORS_MASK);
        int mask = m == null ? 0 : m.intValue();
        for (int i = 0; i < LOOK.length; i++) if ((mask & ~seenOpen) >> i != 0 && ((mask & ~seenOpen) >> i & 1) == 1) {
            if (Float.isNaN(home)) { home = yaw; homePitch = pitch; }
            shownDoor = i;
        }
        seenOpen = mask;
        if (shownDoor >= 0 && (mask >> shownDoor & 1) == 0) { // closed again: show another open one, if any
            shownDoor = -1;
            for (int i = 0; i < LOOK.length; i++) if ((mask >> i & 1) == 1) shownDoor = i;
        }
        gliding = false;
        if (Float.isNaN(home)) return;
        float toYaw = shownDoor >= 0 ? LOOK[shownDoor][0] : home, toPitch = shownDoor >= 0 ? LOOK[shownDoor][1] : homePitch;
        float turn = (float) Math.IEEEremainder(toYaw - yaw, 2 * Math.PI), lift = toPitch - pitch, k = Math.min(1, dt * 4.5f); // the short way round
        gliding = Math.abs(turn) > .01f || Math.abs(lift) > .005f;
        yaw += gliding ? turn * k : turn;
        pitch += gliding ? lift * k : lift;
        if (!gliding && shownDoor < 0) home = Float.NaN;
    }

    private void car(Canvas c) {
        CarState s = host.state();
        float edge = w - PANEL, cx = edge / 2, cy = bottom / 2 + 24;
        Camera cam = new Camera(yaw, pitch, 9.2, .74f, 0, cx, cy, Math.min(1900, 1900 * edge / 1140));
        boolean quick = turning && !mixing || swinging || gliding;
        carPicture(c, cam, "parked", Math.round(yaw * 200) * 100 + Math.round(pitch * 100), 0, 92, edge, bottom, quick ? 1 : 2, steer);
        Hit turn = tap(0, 100, edge, bottom, null);
        turn.drag = x -> {
            if (!Float.isNaN(dragX)) yaw -= (x - dragX) * .007f;
            dragX = x;
            home = Float.NaN; // stay where the finger leaves it
            shownDoor = -1;
            turning = true;
        };
        turn.release = () -> { dragX = Float.NaN; turning = false; };
        gears(c, 53, 72);
        fitted(c, host.status(), 221, 70, 18, edge - 260, host.demo() ? ORANGE : dim);
        if (seenOpen != 0) text(c, doorNames() + " open", 53, 118, 23, ink, Paint.Align.LEFT);

        box(c, edge, 0, w + 20, bottom, 15, field);
        float l = edge + 44, r = w - 44;
        Double soc = charge();
        p.setTypeface(light);
        draw(c, num(soc, 0), l - 5, 142, 108, ink, Paint.Align.LEFT);
        float wide = p.measureText(num(soc, 0));
        text(c, "%", l + wide + 6, 142, 34, dim, Paint.Align.LEFT);
        value(c, num(s.get(Field.RANGE), 0), "km", r, 142, 42, Paint.Align.RIGHT);
        box(c, l, 172, r, 182, 5, line);
        if (soc != null) box(c, l, 172, l + (r - l) * Math.max(.03f, SoundSettings.clamp((float) (soc / 100))), 182, 5, soc <= 15 ? RED : green);
        rule(c, l, 222, r);
        text(c, "Outside", l, 275, 23, dim, Paint.Align.LEFT);
        value(c, num(s.get(Field.OUTSIDE), 1), "°", r, 279, 42, Paint.Align.RIGHT);
        rule(c, l, 316, r);
        if (mixing) mixer(c, l, r); else { swatches(c, l, r); version(c, l, r); }
    }

    /** The version at the foot of the panel, and the button that fetches a newer one. */
    private void version(Canvas c, float l, float r) {
        float y = bottom - 74;
        rule(c, l, y, r);
        String newer = host.newer(), state = host.updateText();
        text(c, "Version " + host.version(), l, y + (state.isEmpty() ? 43 : 30), 20, dim, Paint.Align.LEFT);
        if (!state.isEmpty()) fitted(c, state, l, y + 57, 19, r - l - 145, newer != null ? blue : ink);
        if (host.updating()) return;
        box(c, r - 130, y + 14, r, y + 60, 9, newer != null ? blue : bg);
        text(c, "Update", r - 65, y + 45, 21, newer != null ? WHITE : ink, Paint.Align.CENTER);
        tap(r - 145, y + 4, r + 20, y + 74, host::update);
    }

    private void rule(Canvas c, float l, float y, float r) {
        stroke(line, 2, false);
        c.drawLine(l, y, r, y, p);
    }

    /** The factory colours, one of your own, the black roof, and the engine sound. */
    private void swatches(Canvas c, float l, float r) {
        Paint3D paint = host.paint();
        text(c, "Paint", l, 366, 23, dim, Paint.Align.LEFT);
        text(c, Paint3D.NAMES[paint.choice], r, 366, 23, ink, Paint.Align.RIGHT);
        int n = Paint3D.NAMES.length;
        float step = (r - l - 42) / (n - 1), y = 412;
        for (int i = 0; i < n; i++) {
            float x = l + 21 + i * step;
            int index = i;
            swatch(c, x, y, paint.color(i), paint.choice == i);
            if (i == Paint3D.OWN) { // a plus sign: this one can be mixed
                stroke(0xFF000000 | (light(paint.color(i)) ? 0x171A20 : 0xFFFFFF), 2.5f, true);
                c.drawLine(x - 6, y, x + 6, y, p);
                c.drawLine(x, y - 6, x, y + 6, p);
            }
            tap(x - step / 2, y - 32, x + step / 2, y + 32, () -> { paint.choice = index; mixing = index == Paint3D.OWN; host.paintChanged(); });
        }
        text(c, "Black roof", l, 489, 23, ink, Paint.Align.LEFT);
        flip(c, r - 77, 459, paint.blackRoof, () -> { paint.blackRoof = !paint.blackRoof; host.paintChanged(); });
        rule(c, l, 534, r);
        SoundSettings snd = host.sound();
        text(c, "Engine sound", l, 584, 23, ink, Paint.Align.LEFT);
        text(c, snd.title(), l, 616, 20, dim, Paint.Align.LEFT);
        toggle(c, r - 77, 570);
        tap(l - 20, 552, r - 100, 640, () -> open(SOUND));
    }

    private void swatch(Canvas c, float x, float y, int color, boolean on) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawCircle(x, y, 16, p);
        stroke(on ? blue : off, on ? 3 : 1.5f, false);
        c.drawCircle(x, y, on ? 21 : 16, p);
    }

    private static boolean light(int c) { return (c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255) > 1500; }

    private void mixer(Canvas c, float l, float r) {
        Paint3D paint = host.paint();
        for (int i = 0; i < 3; i++) {
            int index = i;
            float y = 402 + i * 82, wide = r - l;
            text(c, Paint3D.SLIDERS[i], l, y - 28, 21, dim, Paint.Align.LEFT);
            for (int k = 0; k < 40; k++) { // the track shows what each position gives
                float a = k / 39f, h = i == 0 ? a : paint.own[0], s = i == 1 ? a : i == 0 ? 1 : paint.own[1], v = i == 2 ? a : i == 0 ? 1 : paint.own[2];
                box(c, l + wide * k / 40, y - 5, l + wide * (k + 1) / 40 + .5f, y + 5, 0, 0xFF000000 | Paint3D.hsv(h, s, v));
            }
            knob(c, l + wide * paint.own[i], y);
            Hit hit = tap(l - 20, y - 40, r + 20, y + 36, null);
            hit.drag = px -> { paint.own[index] = SoundSettings.clamp((px - l) / wide); turning = true; };
            hit.release = () -> { turning = false; host.paintChanged(); };
        }
        box(c, l, 622, r, 676, 9, bg);
        text(c, "Done", (l + r) / 2, 656, 23, ink, Paint.Align.CENTER);
        tap(l, 612, r, 690, () -> mixing = false);
    }

    /* ---------------- driving: always on the left ---------------- */

    private void driver(Canvas c) {
        CarState s = host.state();
        Double v = s.get(Field.SPEED), turn = s.get(Field.TURN);
        road(c, 246, bottom);
        gears(c, 43, 60);
        battery(c, 490, 58);
        powerLine(c, 43, 86, 490);
        p.setTypeface(light);
        draw(c, v == null ? "–" : String.valueOf(Math.round(Math.abs(v))), 38, 222, 142, ink, Paint.Align.LEFT);
        text(c, "km/h", 43, 258, 21, dim, Paint.Align.LEFT);
        value(c, num(s.get(Field.POWER), 0), "kW", 490, 158, 44, Paint.Align.RIGHT);
        text(c, flow(), 490, 189, 21, dim, Paint.Align.RIGHT);
        arrow(c, 434, 228, -1, turn != null && turn == 1 ? green : line);
        arrow(c, 477, 228, 1, turn != null && turn == 2 ? green : line);
    }

    private void road(Canvas c, float top, float b) {
        float cx = LEFT / 2f, cy = top + (b - top) * .56f, focal = 440;
        Camera cam = new Camera(Math.PI, .36, 8.4, .6f, 1.2f, cx, cy, focal);
        float bend = Math.max(-.03f, Math.min(.03f, steer / 15.5f * .0011f));
        c.save();
        c.clipRect(0, top, LEFT, b);
        p.setStyle(Paint.Style.FILL);
        p.setColor(night ? 0xFF222426 : 0xFFF4F5F5);
        Path path = new Path();
        strip(path, cam, bend, 0, 5.4f, -5.6f, 92);
        c.drawPath(path, p);
        p.setColor(night ? 0xFF8E9194 : 0xFF9A9DA1);
        path = new Path();
        strip(path, cam, bend, -5.3f, .07f, -5.6f, 92);
        strip(path, cam, bend, 5.3f, .07f, -5.6f, 92);
        double phase = ((rolled % 9) + 9) % 9;
        for (int side = -1; side <= 1; side += 2) for (int i = 0; i < 11; i++) {
            float z = (float) (i * 9 - 9 - phase), from = Math.max(z, -5.6f);
            if (z + 3.6f > from) strip(path, cam, bend, side * 1.75f, .075f, from, z + 3.6f);
        }
        c.drawPath(path, p);
        cam.project(0, 0, 92, spot, 0);
        float far = spot[1];
        cam.project(0, 0, 16, spot, 0);
        p.setColor(WHITE);
        p.setShader(new LinearGradient(0, far, 0, spot[1], bg, bg & 0xFFFFFF, Shader.TileMode.CLAMP)); // distance fades out
        c.drawRect(0, top, LEFT, spot[1], p);
        p.setShader(null);
        carPicture(c, cam, "road", 0, cx - 130, cy - 90, cx + 130, cy + 200, swinging ? 1 : 2, 0);
        c.restore();
    }

    /** A line painted on the road, bending with the steering wheel. */
    private void strip(Path path, Camera cam, float bend, float x, float half, float from, float to) {
        int n = Math.max(1, (int) Math.ceil((to - from) / 4));
        for (int k = 0; k <= 2 * n + 1; k++) {
            boolean back = k > n;
            float z = from + (to - from) * (back ? 2 * n + 1 - k : k) / n, ahead = Math.max(0, z + 2);
            cam.project(x + (back ? half : -half) + bend * ahead * ahead, 0, z, spot, 0);
            if (k == 0) path.moveTo(spot[0], spot[1]); else path.lineTo(spot[0], spot[1]);
        }
        path.close();
    }

    /* ---------------- energy ---------------- */

    private void energy(Canvas c) {
        CarState s = host.state();
        float l = LEFT + PAD, r = w - PAD;
        heading(c, "Energy");
        boolean live = s.get(Field.POWER) != null;
        text(c, span == 0 ? "Power over the last 15 seconds, in kW" : live ? "Consumption, in kWh/100 km" : "Consumption, in kWh/100 km, estimated from battery %", l, 104, 21, dim, Paint.Align.LEFT);
        segments(c, SPANS, r - 440, 36, 110, span, i -> span = i);
        float t = 150, b = bottom - 196;
        if (span == 0) power(c, l, t, r, b); else consumption(c, l, t, r, b, span == 1 ? 20 : span == 2 ? 60 : 120);
        boolean known = live || s.estimated();
        Double soc = charge(), average = s.get(Field.AVERAGE);
        float step = (r - l) / 4, y = bottom - 82;
        String about = known && !live ? "~" : "";
        fact(c, l, y, known ? about + String.format(Locale.US, "%.2f", s.energyKwh()) : "–", "kWh", "Used since opening");
        boolean far = known && s.distanceKm() >= .5;
        fact(c, l + step, y, far ? about + String.format(Locale.US, "%.1f", s.energyKwh() / s.distanceKm() * 100) : num(average, 1), "", far || average == null ? "kWh/100 km since then" : "kWh/100 km, from car");
        fact(c, l + 2 * step, y, soc == null ? "–" : "~" + num(soc / 100 * CarState.USABLE_KWH, 1), "kWh", "Left in the battery");
        fact(c, l + 3 * step, y, num(s.get(Field.RANGE), 0), "km", "Range, from the car");
    }

    private void power(Canvas c, float l, float t, float r, float b) {
        float zero = t + (b - t) * .66f, step = (r - l) / (history.length - 1);
        stroke(line, 2, false);
        c.drawLine(l, zero, r, zero, p);
        if (historyCount < 2) { note(c, "Live power needs a CAN reader app, such as Drive Assist", l, r, zero - 40); return; }
        float start = r - step * (historyCount - 1);
        for (int i = 1; i < historyCount; i++) {
            stroke(history[i] >= 0 ? blue : green, 4, true);
            c.drawLine(start + step * (i - 1), level(history[i - 1], zero, t, b), start + step * i, level(history[i], zero, t, b), p);
        }
    }

    private static float level(float kw, float zero, float t, float b) {
        return kw > 0 ? zero - (zero - t) * Math.min(1, kw / 90) : zero + (b - zero) * Math.min(1, -kw / 50);
    }

    private void consumption(Canvas c, float l, float t, float r, float b, int want) {
        EnergyLog e = host.energy();
        int n = Math.min(want, e.size());
        String ago = Math.round(want * EnergyLog.STEP_KM) + " km ago";
        text(c, ago, l, b + 32, 20, dim, Paint.Align.LEFT);
        text(c, "Now", r, b + 32, 20, dim, Paint.Align.RIGHT);
        stroke(line, 2, false);
        if (n < 2) {
            c.drawLine(l, b, r, b, p);
            note(c, host.state().get(Field.POWER) == null ? "Fills in as the battery % drops while you drive" : "Fills in as you drive", l, r, (t + b) / 2);
            return;
        }
        float max = 26, min = 0;
        for (int i = 0; i < n; i++) { max = Math.max(max, e.get(i, n)); min = Math.min(min, e.get(i, n)); }
        float k = (b - t) / (max - min), zero = b + min * k, step = (r - l) / (want - 1), start = r - step * (n - 1);
        c.drawLine(l, zero, r, zero, p);
        Path top = new Path(), area = new Path();
        area.moveTo(start, zero);
        for (int i = 0; i < n; i++) {
            float x = start + step * i, y = zero - e.get(i, n) * k;
            if (i == 0) top.moveTo(x, y); else top.lineTo(x, y);
            area.lineTo(x, y);
        }
        area.lineTo(r, zero);
        area.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(WHITE);
        p.setShader(new LinearGradient(0, t, 0, b, blue & 0x55FFFFFF, blue & 0x08FFFFFF, Shader.TileMode.CLAMP));
        c.drawPath(area, p);
        p.setShader(null);
        stroke(blue, 4, true);
        c.drawPath(top, p);
        float avg = e.average(n), y = zero - avg * k;
        stroke(ink, 3, true);
        for (float x = l; x < r; x += 13) c.drawLine(x, y, Math.min(r, x + 4), y, p);
        String label = String.format(Locale.US, "Average %.1f", avg);
        p.setTypeface(medium);
        p.setTextSize(21);
        box(c, r - p.measureText(label) - 24, y - 42, r, y - 8, 8, field);
        text(c, label, r - 12, y - 18, 21, ink, Paint.Align.RIGHT);
    }

    private void note(Canvas c, String t, float l, float r, float y) { text(c, t, (l + r) / 2, y, 23, dim, Paint.Align.CENTER); }

    private void fact(Canvas c, float x, float y, String v, String unit, String name) {
        value(c, v, unit, x, y, 40, Paint.Align.LEFT);
        text(c, name, x, y + 30, 20, dim, Paint.Align.LEFT);
    }

    /* ---------------- details ---------------- */

    private void details(Canvas c) {
        CarState s = host.state();
        heading(c, "Details");
        float l = LEFT + PAD, r = w - PAD;
        box(c, r - 170, 36, r, 92, 9, bg);
        text(c, "Flip steering", r - 85, 72, 21, ink, Paint.Align.CENTER);
        tap(r - 190, 24, r + 20, 104, () -> { flipSteering = !flipSteering; host.flipped(flipSteering); });
        Double deg = s.get(Field.STEERING), pct = s.get(Field.ACCEL), raw = s.get(Field.ACCEL_RAW), brake = s.get(Field.BRAKE);
        long a = deg == null ? 0 : Math.round(flipSteering ? -deg : deg);
        String[][] all = {
                {deg == null ? "–" : String.valueOf(Math.abs(a)), "°", a == 0 ? "Steering" : a < 0 ? "Steering left" : "Steering right"},
                {pct != null ? num(pct, 0) : num(raw, 0), pct != null ? "%" : "", pct == null && raw != null ? "Accelerator, raw value" : "Accelerator"},
                {brake == null ? "–" : brake == 1 ? "Pressed" : "Released", "", "Brake"},
                {num(s.get(Field.VOLTS), 0), "V", "Battery voltage"}, {num(s.get(Field.AMPS), 0), "A", "Battery current"}, {num(s.get(Field.MOTOR_POWER), 1), "kW", "Motor"},
                {num(s.get(Field.CLIMATE_POWER), 1), "kW", "Climate"}, {num(s.get(Field.AUX12V), 1), "V", "12 V battery"}, {num(s.get(Field.OUTSIDE), 1), "°", "Outside"},
                {pick(s.get(Field.DRIVE_MODE), "Eco", "Comfort", "Sport"), "", "Drive mode"}, {pick(s.get(Field.REGEN), "Low", "Mid", "High"), "", "Regen"}, {doors(), "", "Doors"},
                {num(s.get(Field.ODOMETER), 0), "km", "Odometer"}, {num(s.get(Field.RANGE), 0), "km", "Range"}, {num(charge(), 0), "%", "Battery"}};
        float row = (bottom - 180) / 5;
        for (int i = 0; i < all.length; i++) fact(c, l + (r - l) / 3 * (i % 3), 165 + row * (i / 3), all[i][0], all[i][1], all[i][2]);
    }

    /* ---------------- sound studio ---------------- */

    private void sound(Canvas c) {
        SoundSettings s = host.sound();
        float l = LEFT + PAD, r = w - PAD, x = LEFT + 345;
        heading(c, "Engine sound");
        toggle(c, r - 77, 42);
        text(c, "Volume", x, 72, 21, dim, Paint.Align.LEFT);
        slider(c, x + 105, 64, r - 180, s.volume, line, v -> s.volume = v);
        text(c, Math.round(s.volume * 100) + "%", r - 100, 72, 21, ink, Paint.Align.RIGHT);

        Preset[] all = Preset.values();
        float row = Math.min(56, (bottom - 170) / 11);
        for (int i = 0; i <= all.length; i++) {
            float y = 126 + row * i;
            int index = i;
            boolean on = s.choice == i;
            p.setTypeface(on ? medium : regular);
            draw(c, i == SoundSettings.EV ? "My EV sound" : all[i].title, l, y + row / 2 + 10, 30, on ? ink : dim, Paint.Align.LEFT);
            tap(l - 20, y, x - 25, y + row, () -> { s.choice = index; host.soundChanged(); });
        }
        Double v = host.state().get(Field.SPEED);
        boolean still = v == null || Math.abs(v) <= 3; // revving by hand only works when stopped
        if (s.choice == SoundSettings.EV) evPanel(c, s, x, r); else engine(c, s, x, r);
        if (s.enabled && !still) return;
        box(c, x, bottom - 116, r, bottom - 48, 10, s.rev ? ORANGE : blue);
        text(c, !s.enabled ? "Turn sound on" : s.rev ? "Release to stop" : s.choice == SoundSettings.EV ? "Hold to hear it speed up" : "Hold to rev",
                (x + r) / 2, bottom - 73, 25, WHITE, Paint.Align.CENTER);
        tap(x, bottom - 122, r, bottom - 42, () -> {
            if (s.enabled) s.rev = true; else { s.enabled = true; host.soundChanged(); }
        }).release = () -> s.rev = false;
    }

    private void engine(Canvas c, SoundSettings s, float l, float r) {
        Preset e = Preset.values()[s.choice];
        Synth synth = host.synth();
        float rpm = synth == null || !s.enabled ? 0 : synth.box.rpm;
        firing(c, e, rpm, l, 140, r, bottom - 330);
        float y = bottom - 190;
        p.setTypeface(light);
        draw(c, rpm == 0 ? "–" : String.format(Locale.US, "%,d", Math.round(rpm / 50) * 50), l - 4, y, 128, ink, Paint.Align.LEFT);
        text(c, "rpm", l, y + 36, 21, dim, Paint.Align.LEFT);
        int gear = synth == null ? 0 : synth.box.gear;
        value(c, rpm == 0 ? "–" : gear == 0 ? "Neutral" : "Gear " + gear, "", r, y, 40, Paint.Align.RIGHT);
        text(c, e.note, r, y + 36, 21, dim, Paint.Align.RIGHT);
    }

    /** Bars at the engine's real firing points. They move faster with the revs and grow with the accelerator. */
    private void firing(Canvas c, Preset e, float rpm, float l, float t, float r, float b) {
        int n = (int) ((r - l) / 9), count = e.angles.length;
        float mid = (t + b) / 2, cycles = 3 + 4 * rpm / e.redline;
        double move = rpm == 0 ? 0 : System.nanoTime() / 1e9 * .7;
        Double pct = host.state().get(Field.ACCEL);
        float push = rpm == 0 ? .25f : .4f + .6f * Math.max(host.sound().rev ? 1 : 0, pct == null ? rpm / e.redline : SoundSettings.clamp((float) (pct / 100)));
        for (int i = 0; i < n; i++) {
            double at = ((double) i / n * cycles + move) % 1 * 720;
            float bar = 0;
            for (int k = 0; k < count; k++) {
                double since = (at - e.angles[k] + 720) % 720 / 720 * count;
                bar = Math.max(bar, (float) Math.exp(-since * 3.4) * e.levels[k] * e.levels[k]);
            }
            float half = Math.max(2.5f, bar * (b - t) / 2 * push * (float) Math.sqrt(Math.sin(Math.PI * (i + .5) / n)));
            stroke(half > (b - t) * .33f ? blue : rpm == 0 ? off : ink, 4, true);
            c.drawLine(l + 2 + i * 9, mid - half, l + 2 + i * 9, mid + half, p);
        }
    }

    private void evPanel(Canvas c, SoundSettings s, float l, float r) {
        segments(c, SoundSettings.EV_VOICES, l, 128, 125, s.evVoice, i -> { s.evVoice = i; host.soundChanged(); });
        box(c, r - 120, 128, r, 184, 9, bg);
        text(c, "Reset", r - 60, 164, 21, ink, Paint.Align.CENTER);
        tap(r - 130, 120, r + 10, 192, () -> { s.resetEv(); host.soundChanged(); });

        float t = 205, b = bottom - 390, mid = (t + b) / 2;
        double move = s.enabled && host.synth() != null ? System.nanoTime() / 1e9 : 0;
        for (int j = 0; j < 4; j++) {
            Path wave = new Path();
            for (int i = 0; i <= 90; i++) {
                double u = i / 90.0, y = mid + Math.sin(u * (9 + j * 4) * (.6 + s.ev[0]) + move * (2 + j)) * (b - t) * .42 * Math.sin(u * Math.PI) / (1 + j * .35);
                if (i == 0) wave.moveTo(l, (float) y); else wave.lineTo((float) (l + (r - l) * u), (float) y);
            }
            stroke(blue & 0xFFFFFF | (255 - j * 55) << 24, 4 - j * .7f, true);
            c.drawPath(wave, p);
        }
        float half = (r - l - 60) / 2;
        for (int i = 0; i < s.ev.length; i++) {
            int index = i;
            float x = l + i % 2 * (half + 60), y = bottom - 352 + i / 2 * 78;
            text(c, SoundSettings.EV_SLIDERS[i], x, y, 21, ink, Paint.Align.LEFT);
            text(c, String.valueOf(Math.round(s.ev[i] * 100)), x + half, y, 21, dim, Paint.Align.RIGHT);
            slider(c, x + 15, y + 29, x + half - 15, s.ev[i], line, v -> s.ev[index] = v);
        }
    }

    /* ---------------- signals ---------------- */

    private void signals(Canvas c) {
        heading(c, "Signals");
        text(c, "Latest change first. Press something in the car and watch the top.", LEFT + PAD + 170, 74, 21, dim, Paint.Align.LEFT);
        if (host.demo()) note(c, "This list needs the real car. Exit the demo to see it.", LEFT, w, bottom / 2);
    }

    int textColor() { return ink; }
    int accentColor() { return blue; }

    /* ---------------- controls ---------------- */

    private void heading(Canvas c, String t) {
        p.setTypeface(medium);
        draw(c, t, LEFT + PAD, 75, 36, ink, Paint.Align.LEFT);
    }

    private void toggle(Canvas c, float x, float y) {
        SoundSettings s = host.sound();
        flip(c, x, y, s.enabled, () -> { s.enabled = !s.enabled; host.soundChanged(); });
    }

    private void flip(Canvas c, float x, float y, boolean on, Runnable change) {
        box(c, x, y, x + 77, y + 44, 22, on ? blue : night ? off : line);
        p.setStyle(Paint.Style.FILL);
        p.setColor(WHITE);
        c.drawCircle(on ? x + 55 : x + 22, y + 22, 18, p);
        tap(x - 16, y - 16, x + 97, y + 60, change);
    }

    private interface Pick { void at(int i); }

    private void segments(Canvas c, String[] names, float l, float t, float each, int chosen, Pick pick) {
        box(c, l, t, l + each * names.length, t + 56, 9, night ? 0xFF323538 : 0xFFDFE2E5);
        for (int i = 0; i < names.length; i++) {
            float x = l + each * i;
            int index = i;
            if (i == chosen) box(c, x + 5, t + 5, x + each - 5, t + 51, 6, bg);
            text(c, names[i], x + each / 2, t + 36, 21, i == chosen ? ink : dim, Paint.Align.CENTER);
            tap(x, t - 10, x + each, t + 66, () -> pick.at(index));
        }
    }

    private void knob(Canvas c, float x, float y) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(night ? 0xFF17181A : 0xFFC3C7CB);
        c.drawCircle(x, y, 17, p);
        p.setColor(WHITE);
        c.drawCircle(x, y, 15.5f, p);
    }

    private void slider(Canvas c, float l, float y, float r, float v, int track, Drag set) {
        float x = l + (r - l) * v;
        box(c, l, y - 4, r, y + 4, 4, track);
        if (v > .01f) box(c, l, y - 4, x, y + 4, 4, blue);
        knob(c, x, y);
        Hit h = tap(l - 22, y - 34, r + 22, y + 32, null);
        h.drag = px -> set.to(SoundSettings.clamp((px - l) / (r - l)));
        h.release = host::soundChanged;
    }

    private Hit tap(float l, float t, float r, float b, Runnable action) {
        Hit h = new Hit();
        h.l = l; h.t = t; h.r = r; h.b = b; h.tap = action;
        hits.add(h);
        return h;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX() / scale, y = e.getY() / scale;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                active = null;
                for (Hit h : hits) if (x >= h.l && x <= h.r && y >= h.t && y <= h.b) active = h;
                if (active == null) return true;
                if (active.drag != null) active.drag.to(x);
                else if (active.release != null) active.tap.run(); // "hold" buttons act at once
                break;
            case MotionEvent.ACTION_MOVE:
                if (active != null && active.drag != null) active.drag.to(x);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                Hit h = active;
                active = null;
                if (h == null) break;
                if (h.release != null) h.release.run();
                else if (e.getActionMasked() == MotionEvent.ACTION_UP && x >= h.l && x <= h.r && y >= h.t && y <= h.b) h.tap.run();
                break;
            default: break;
        }
        invalidate();
        return true;
    }

    /* ---------------- drawing helpers ---------------- */

    private void box(Canvas c, float l, float t, float r, float b, float radius, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRoundRect(l, t, r, b, radius, radius, p);
    }

    private void arrow(Canvas c, float x, float y, int dir, int color) {
        stroke(color, 6, true);
        c.drawLine(x + 11 * dir, y, x - 11 * dir, y, p);
        c.drawLine(x + 11 * dir, y, x, y - 11, p);
        c.drawLine(x + 11 * dir, y, x, y + 11, p);
    }

    private void stroke(int color, float width, boolean round) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(round ? Paint.Cap.ROUND : Paint.Cap.BUTT);
        p.setStrokeWidth(width);
        p.setColor(color);
    }

    private void text(Canvas c, String t, float x, float y, float size, int color, Paint.Align align) {
        p.setTypeface(medium);
        draw(c, t, x, y, size, color, align);
    }

    private void draw(Canvas c, String t, float x, float y, float size, int color, Paint.Align align) {
        p.setStyle(Paint.Style.FILL);
        p.setTextSize(size);
        p.setTextAlign(align);
        p.setColor(color);
        c.drawText(t, x, y, p);
    }

    /** A number with its unit smaller and dimmer. */
    private void value(Canvas c, String v, String unit, float x, float y, float size, Paint.Align align) {
        if (v.equals("–")) unit = "";
        float small = unit.startsWith("°") ? size : Math.max(20, size * .5f), gap = unit.isEmpty() || unit.startsWith("°") ? 2 : 6;
        p.setTypeface(regular);
        p.setTextSize(size);
        float a = p.measureText(v);
        p.setTextSize(small);
        float b = unit.isEmpty() ? 0 : gap + p.measureText(unit), left = align == Paint.Align.RIGHT ? x - a - b : x;
        draw(c, v, left, y, size, ink, Paint.Align.LEFT);
        if (b > 0) draw(c, unit, left + a + gap, y, small, unit.startsWith("°") ? ink : dim, Paint.Align.LEFT);
    }

    private void fitted(Canvas c, String t, float x, float y, float size, float width, int color) {
        p.setTypeface(medium);
        p.setTextSize(size);
        if (p.measureText(t) > width) {
            while (t.length() > 1 && p.measureText(t + "…") > width) t = t.substring(0, t.length() - 1);
            t += "…";
        }
        text(c, t, x, y, size, color, Paint.Align.LEFT);
    }

    private static String num(Double v, int decimals) { return v == null ? "–" : String.format(Locale.US, "%." + decimals + "f", v); }

    private static String pick(Double v, String... names) { return v == null ? "–" : v < 1 || v > names.length ? "–" : names[v.intValue() - 1]; }
}

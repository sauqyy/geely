package com.ex2.cardata;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MainActivity extends Activity implements AppView.Host {
    private Hub hub;
    private Updater updater;
    private SharedPreferences prefs;
    private AppView view;
    private LinearLayout explorer;
    private EditText filter;
    private final List<Row> rows = new ArrayList<>();
    private final Map<Long, Row> known = new HashMap<>();
    private final Runnable onTick = this::refresh;
    private int ticks;

    private static final class Row { long key; String value; int changes; long changedAt; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        hub = Hub.get(this);
        updater = Updater.get(this);
        prefs = getSharedPreferences("ui", MODE_PRIVATE);
        view = new AppView(this, this);
        view.flipSteering = prefs.getBoolean("flip", false);

        filter = new EditText(this);
        filter.setHint("Filter by ID or value");
        filter.setSingleLine();
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        explorer = new LinearLayout(this);
        explorer.setOrientation(LinearLayout.VERTICAL);
        explorer.addView(filter);
        explorer.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        explorer.setVisibility(View.GONE);

        FrameLayout root = new FrameLayout(this);
        root.setFitsSystemWindows(true);
        root.addView(view);
        root.addView(explorer, new FrameLayout.LayoutParams(0, 0));
        setContentView(root);
        applyTheme(getResources().getConfiguration());
        if (b == null) { askPermissions(); updater.check(true); }
    }

    @Override public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); applyTheme(c); }

    /** Follows the car's own day and night switch. */
    private void applyTheme(Configuration c) {
        view.setNight((c.uiMode & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_NO);
        filter.setTextColor(view.textColor());
        filter.setHintTextColor(view.textColor() & 0x80FFFFFF);
        adapter.notifyDataSetChanged();
    }

    @Override protected void onStart() {
        super.onStart();
        hub.add(onTick);
        startSound();
    }

    /** Some car permissions have to be asked for on some firmware. Asked once each time the app opens. */
    private void askPermissions() {
        List<String> ask = new ArrayList<>();
        for (String p : new String[]{"CAR_SPEED", "CAR_ENERGY", "CAR_POWERTRAIN", "CAR_INFO", "CAR_MILEAGE", "CAR_EXTERIOR_ENVIRONMENT", "CAR_VENDOR_EXTENSION"})
            if (checkSelfPermission("android.car.permission." + p) != PackageManager.PERMISSION_GRANTED) ask.add("android.car.permission." + p);
        if (!ask.isEmpty()) requestPermissions(ask.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        for (int r : results) if (r == PackageManager.PERMISSION_GRANTED) { hub.reconnect(); return; }
    }

    @Override protected void onStop() {
        hub.sound.rev = false;
        if (hub.vhal() != null) hub.vhal().setScanning(false);
        hub.remove(onTick);
        super.onStop();
    }

    private void refresh() {
        view.tick();
        VhalSource v = hub.vhal();
        boolean exploring = view.page == AppView.SIGNALS && v != null;
        explorer.setVisibility(exploring ? View.VISIBLE : View.GONE);
        if (v == null) return;
        v.setScanning(exploring);
        if (!exploring) return;
        int[] a = view.listArea();
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) explorer.getLayoutParams();
        if (p.leftMargin != a[0] || p.topMargin != a[1] || p.width != a[2] || p.height != a[3]) {
            p.leftMargin = a[0]; p.topMargin = a[1]; p.width = a[2]; p.height = a[3];
            explorer.setLayoutParams(p);
        }
        if (++ticks % 5 == 0) updateRows(v.rawValues());
    }

    /* ---------------- AppView.Host ---------------- */

    @Override public CarState state() { return hub.state; }
    @Override public EnergyLog energy() { return hub.energy(); }
    @Override public Paint3D paint() { return hub.paint; }
    @Override public void paintChanged() { prefs.edit().putString("paint", hub.paint.save()).apply(); }
    @Override public SoundSettings sound() { return hub.sound; }
    @Override public Synth synth() { return SoundService.synth; }
    @Override public boolean demo() { return hub.isDemo(); }
    @Override public boolean recording() { return RecordService.file != null; }
    @Override public void toggleDemo() { hub.setDemo(!hub.isDemo()); }
    @Override public void pageChanged(int page) { refresh(); }

    @Override public String status() {
        if (recording()) return "Recording to " + RecordService.file.getName();
        String s = hub.status();
        if (!hub.soundError.isEmpty()) s = hub.soundError + "  ·  " + s;
        return RecordService.lastResult.isEmpty() ? s : s + "  ·  " + RecordService.lastResult;
    }

    @Override public void toggleRecording() {
        Intent i = new Intent(this, RecordService.class);
        if (RecordService.file == null) startForegroundService(i); else stopService(i);
    }

    @Override public void soundChanged() {
        prefs.edit().putString("sound", hub.sound.save()).apply();
        startSound();
    }

    /** Switching off needs no call: the service fades out and stops by itself. */
    private void startSound() {
        if (!hub.sound.enabled || SoundService.synth != null) return;
        hub.soundError = "";
        startForegroundService(new Intent(this, SoundService.class));
    }

    @Override public String version() { return updater.name; }
    @Override public String newer() { return updater.newer(); }
    @Override public String updateText() { return updater.message; }
    @Override public boolean updating() { return updater.busy(); }

    @Override public void update() {
        if (RecordService.file != null) updater.message = "Stop recording first";
        else if (updater.newer() != null) updater.install();
        else updater.check(false);
    }

    @Override public void flipped(boolean flip) { prefs.edit().putBoolean("flip", flip).apply(); }

    /* ---------------- all signals ---------------- */

    /** Signals that changed most recently come first: press a pedal and watch what jumps to the top. */
    private void updateRows(Map<Long, String> raw) {
        long now = System.currentTimeMillis();
        String q = filter.getText().toString().trim().toLowerCase(Locale.US);
        rows.clear();
        for (Map.Entry<Long, String> e : raw.entrySet()) {
            Row r = known.get(e.getKey());
            if (r == null) {
                r = new Row();
                r.key = e.getKey();
                r.value = e.getValue();
                known.put(r.key, r);
            } else if (!r.value.equals(e.getValue())) {
                r.value = e.getValue();
                r.changes++;
                r.changedAt = now;
            }
            if (q.isEmpty() || describe(r).toLowerCase(Locale.US).contains(q)) rows.add(r);
        }
        rows.sort((x, y) -> Long.compare(y.changedAt, x.changedAt));
        adapter.notifyDataSetChanged();
    }

    private static String describe(Row r) {
        int id = (int) (r.key >> 32), area = (int) r.key;
        return String.format(Locale.US, "0x%08X  %-11d area 0x%-8X  %s   (%d changes)", id, id, area, r.value, r.changes);
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View old, ViewGroup parent) {
            TextView t = old != null ? (TextView) old : new TextView(MainActivity.this);
            Row r = rows.get(i);
            int pad = Math.round(6 * getResources().getDisplayMetrics().density);
            t.setTypeface(Typeface.MONOSPACE);
            t.setTextSize(16);
            t.setPadding(0, pad, 0, pad);
            t.setTextColor(System.currentTimeMillis() - r.changedAt < 2000 ? view.accentColor() : view.textColor());
            t.setText(describe(r));
            return t;
        }
    };
}

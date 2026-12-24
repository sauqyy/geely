package com.ex2.cardata;

import java.io.*;
import java.nio.*;
import java.nio.file.*;

/** java -cp out com.ex2.cardata.SoundTests [folder for WAV files] */
public final class SoundTests {
    static int count;
    static void ok(String what, boolean good) { count++; if (!good) throw new AssertionError(what); }

    public static void main(String[] a) throws Exception {
        gearbox(); pedal(); settings();
        double min = 9, max = 0;
        StringBuilder levels = new StringBuilder();
        long audio = 0, start = System.nanoTime();
        for (int c = 0; c <= SoundSettings.EV; c++) {
            float[] d = drive(c, 14);
            audio += 14;
            double rms = rms(d, 2, 9), peak = 0, jump = 0;
            for (int i = 1; i < d.length; i++) { peak = Math.max(peak, Math.abs(d[i])); jump = Math.max(jump, Math.abs(d[i] - d[i - 1])); }
            ok(c + " finite", !Double.isNaN(rms(d, 0, 13)));
            ok(c + " peak " + peak, peak <= .96);
            ok(c + " click " + jump, jump < .5);
            if (c < SoundSettings.EV) { min = Math.min(min, rms); max = Math.max(max, rms); }
            ok(c + " louder when accelerating", rms(d, 3, 7) > 1.25 * rms(d, .5, 1.4));
            levels.append(String.format(java.util.Locale.US, "%s rms %.3f peak %.2f%n", c == SoundSettings.EV ? "EV" : Preset.values()[c].title, rms, peak));
            if (a.length > 0) wav(new File(a[0], String.format("%02d-%s.wav", c + 1, c == SoundSettings.EV ? "my-ev-sound" : Preset.values()[c].title.replace(' ', '-').toLowerCase())), d);
        }
        double speed = audio / ((System.nanoTime() - start) / 1e9);
        System.out.print(levels);
        ok("presets equally loud, ratio " + max / min, max / min < 1.25);
        silence();
        System.out.printf(java.util.Locale.US, "%d sound checks passed, %.0fx faster than real time%n", count, speed);
    }

    static float[] run(Synth s, float[] out, int from, int to) {
        float[] b = new float[64];
        for (int i = from; i + 64 <= to; i += 64) { s.render(b, 64); System.arraycopy(b, 0, out, i, 64); }
        return out;
    }

    /** 1.5 s idle, 7 s full throttle to about 105 km/h, then lift off. */
    static float[] drive(int choice, int seconds) {
        SoundSettings set = new SoundSettings();
        set.enabled = true; set.choice = choice; set.volume = 1;
        Synth s = new Synth(set);
        int n = seconds * Synth.RATE / 64 * 64, step = 4416;
        float[] out = new float[n];
        for (int i = 0; i < n; i += step) {
            float t = i / (float) Synth.RATE, kmh = t < 1.5 ? 0 : t < 8.5 ? 15 * (t - 1.5f) : Math.max(0, 105 - 11 * (t - 8.5f));
            s.input(kmh, t > 1.4 && t < 8.5 ? .95f : 0, true, true);
            run(s, out, i, Math.min(n, i + step));
        }
        return out;
    }

    static double rms(float[] d, double from, double to) {
        double p = 0; int a = (int) (from * Synth.RATE), b = (int) (to * Synth.RATE);
        for (int i = a; i < b; i++) p += d[i] * d[i];
        return Math.sqrt(p / (b - a));
    }

    static void gearbox() {
        for (Preset p : Preset.values()) {
            Gearbox g = new Gearbox();
            int shifts = 0, last = 1; float top = 0;
            for (int i = 0; i < 14000; i++) { // 0 to 140 km/h in 14 s, flat out
                g.update(p, .001f, i / 100f, 1, true);
                if (g.gear != last) { ok(p + " shifts up one at a time", g.gear == last + 1); shifts++; last = g.gear; }
                top = Math.max(top, g.rpm);
            }
            ok(p + " revs high, " + top, top > p.redline * .8 && top <= p.redline);
            ok(p + " shifts, " + shifts, shifts >= 3);
            int hunting = 0; last = g.gear;
            for (int i = 0; i < 10000; i++) { g.update(p, .001f, 60, .15f, true); if (g.gear != last) { if (i > 4000) hunting++; last = g.gear; } }
            ok(p + " holds a gear at steady speed", hunting == 0);
            for (int i = 0; i < 12000; i++) g.update(p, .001f, Math.max(0, 60 - i * .01f), 0, true);
            ok(p + " back to first and idle, gear " + g.gear, g.gear == 1 && Math.abs(g.rpm - p.idle) < 30);
            for (int i = 0; i < 2000; i++) g.update(p, .001f, 0, 1, false);
            ok(p + " revs freely in neutral", g.gear == 0 && g.rpm > p.redline * .9);
        }
    }

    static void pedal() {
        CarState s = new CarState(); Pedal p = new Pedal();
        ok("no data", p.read(s, 0) == 0);
        s.set(Field.ACCEL_RAW, 230.0); ok("raw half", p.read(s, 0) == .5f);
        s.set(Field.ACCEL_RAW, 920.0); ok("raw top adapts", p.read(s, 0) == 1);
        s.set(Field.ACCEL, 30.0); ok("percent wins", Math.abs(p.read(s, 0) - .3f) < 1e-6);
        s.clear(Field.ACCEL, Field.ACCEL_RAW);
        for (int t = 0; t < 4000; t += 100) { s.set(Field.SPEED, 20 + t * .012); p.read(s, t); }
        ok("estimated from speed", p.read(s, 4000) > .9);
    }

    static void settings() {
        SoundSettings a = new SoundSettings(), b = new SoundSettings();
        a.enabled = true; a.choice = 10; a.volume = .7f; a.evVoice = 2; a.ev[4] = .9f;
        b.load(a.save()); ok("settings survive saving", b.save().equals(a.save()));
        b.load("1 99 junk"); ok("damaged settings are ignored", b.save().equals(a.save()));
    }

    static void silence() {
        SoundSettings set = new SoundSettings(); set.enabled = true;
        Synth s = new Synth(set); float[] out = new float[Synth.RATE / 64 * 64];
        s.input(0, 0, false, true); run(s, out, 0, out.length); ok("idles", !s.isSilent());
        s.input(0, 0, false, false); run(s, out, 0, out.length); run(s, out, 0, out.length); ok("silent without car data", s.isSilent());
        set.rev = true; run(s, out, 0, out.length); ok("hold to rev works without a car", !s.isSilent() && s.box.rpm > 5000);
        s.input(50, 0, true, true); run(s, out, 0, out.length); ok("rev button does nothing while driving", s.box.rpm < 4000);
        set.rev = false; set.enabled = false; run(s, out, 0, out.length); run(s, out, 0, out.length); ok("switched off is silent", s.isSilent());
    }

    static void wav(File f, float[] d) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(44 + d.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + d.length * 2).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(Synth.RATE).putInt(Synth.RATE * 2).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(d.length * 2);
        for (float x : d) b.putShort((short) (x * 32767));
        Files.write(f.toPath(), b.array());
    }
}

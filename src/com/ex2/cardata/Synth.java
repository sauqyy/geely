package com.ex2.cardata;

/**
 * Makes the sound, sample by sample. No Android in here, so it also runs on a PC.
 * Engine: a table holds one full cycle of exhaust pulses and is played at the engine's speed, then
 * goes through distortion and two resonances (pipe and throat). EV: a chord of soft tones.
 */
public final class Synth {
    public static final int RATE = 44100;
    private static final int BLOCK = 64, SIZE = 4096;
    private static final float DT = BLOCK / (float) RATE;

    // Inputs, set about 10 times a second
    private volatile float inSpeed, inThrottle;
    private volatile boolean inGear, inAudible;

    private final SoundSettings settings;
    public final Gearbox box = new Gearbox();
    private final float[] cycle = new float[SIZE + 1], sine = new float[SIZE + 1], voice = new float[SIZE + 1];
    private int cycleFor = -1, voiceFor = -1;
    private float voiceBright = -1;
    private Preset preset = Preset.TRIPLE;
    private float level = 1;

    private float speed, throttle, previewKmh, gain, choiceFade = 1, boost, lastThrottle, hiss, pop, lift;
    private int playing = -1;
    private double phase, whine, blower, pulse;
    private final double[] tones = new double[6];
    private final Resonator body = new Resonator(), throat = new Resonator(), evLow = new Resonator();
    private float lp1, lp2, rumble, dcIn, dcOut;
    private int seed = 12345;

    public Synth(SoundSettings settings) {
        this.settings = settings;
        for (int i = 0; i <= SIZE; i++) sine[i] = (float) Math.sin(2 * Math.PI * i / SIZE);
    }

    public void input(float kmh, float throttle, boolean inGear, boolean audible) {
        inSpeed = kmh; inThrottle = throttle; this.inGear = inGear; inAudible = audible;
    }

    /** Silent and safe to stop. */
    public boolean isSilent() { return gain < .0005f; }

    /** Fills out[0..n), n a multiple of 64. Values stay within -1..1. */
    public void render(float[] out, int n) {
        for (int at = 0; at < n; at += BLOCK) block(out, at);
    }

    private void block(float[] out, int at) {
        // Changing sound: fade out, swap, fade in, so there is no click.
        int want = settings.choice;
        if (playing < 0) playing = want;
        choiceFade = approach(choiceFade, want == playing ? 1 : 0, DT / .06f);
        if (want != playing && choiceFade == 0) { playing = want; box.rpm = 0; }

        boolean parked = inSpeed < 3, preview = settings.rev && parked;
        speed += (inSpeed - speed) * .02f;
        throttle += ((preview ? 1 : inThrottle) - throttle) * .03f;
        boolean on = settings.enabled && (inAudible || preview || previewKmh > 1);
        float goal = on ? settings.volume * settings.volume * choiceFade : 0, from = gain;
        gain += (goal - gain) * .03f;
        if (playing == SoundSettings.EV) {
            previewKmh = parked ? Math.max(0, previewKmh + (preview ? 32 : -45) * DT) : 0;
            previewKmh = Math.min(140, previewKmh);
            ev(out, at, preview || previewKmh > 1 ? previewKmh : speed);
        } else {
            previewKmh = 0;
            engine(out, at, preview);
        }
        for (int i = 0; i < BLOCK; i++) {
            float x = out[at + i], y = x - dcIn + .9985f * dcOut; // removes any constant offset
            dcIn = x; dcOut = y;
            out[at + i] = soft(y * 1.1f) * (from + (gain - from) * i / BLOCK) * .95f;
        }
    }

    /* ---------------- petrol ---------------- */

    private void engine(float[] out, int at, boolean preview) {
        if (cycleFor != playing) loadEngine(playing);
        Preset p = preset;
        box.update(p, DT, speed, throttle, inGear && !preview);
        float rev = Math.min(1, box.rpm / p.redline), load = throttle * box.drive;
        boost += (load * Math.min(1, rev * 1.8f) - boost) * DT / (load > boost ? .5f : .15f);
        if (lastThrottle - throttle > .0015f && boost > .4f && p.turbo > 0) hiss = Math.max(hiss, p.turbo * boost);
        if (throttle < .08f && rev > .35f && p.pops > 0 && lift < 1.3f) {
            if (random() * .5f + .5f < p.pops * DT * 13) pop = .5f + .5f * Math.abs(random());
        }
        lift = throttle < .08f ? lift + DT : 0;
        lastThrottle = throttle;

        // Uneven combustion: strongest at idle, gone at high revs.
        double step = box.rpm / 120.0 / RATE * (1 + random() * .012f * (1 - rev));
        float drive = 1 + p.grit * (1.2f + 3.2f * load), cut = lowpass(700 + p.bright * (900 + 7000 * (.45f * rev + .55f * load * (.35f + .65f * rev))));
        float loud = level * (.34f + .30f * rev + .36f * load), noise = (.03f + .10f * load) * (.4f + rev);
        body.tune(p.bodyHz * (1 + .25f * rev), 2.2f);
        throat.tune(p.throatHz * (1 + .15f * rev), 1.6f);
        double whineStep = (900 + 7600 * boost) / RATE, blowerStep = box.rpm / 60 * 11 / RATE;
        float whineLevel = p.turbo * boost * boost * .05f, blowerLevel = p.blower * load * rev * .13f;
        for (int i = 0; i < BLOCK; i++) {
            float pulse = at(cycle, phase += step);
            if (phase >= 1) phase -= 1;
            float r = random();
            float x = pulse * (1 + noise * 2 * r) + r * noise * .25f;
            if (pop > .001f) { x += r * pop * 2.2f; pop *= .9965f; }
            x = soft(x * drive) / (.55f + .45f * drive);
            rumble += (x - rumble) * .012f; // about 85 Hz: thin out what small speakers cannot play
            x = (x - rumble * .75f) * .5f + body.band(x) * .5f + throat.band(x) * (.7f + 1.1f * load) * (.5f + p.bright);
            lp1 += (x - lp1) * cut; lp2 += (lp1 - lp2) * cut;
            float y = lp2 * loud;
            if (whineLevel > .0005f) { y += at(sine, whine += whineStep) * whineLevel; if (whine >= 1) whine -= 1; }
            if (blowerLevel > .0005f) { y += at(sine, blower += blowerStep) * blowerLevel; if (blower >= 1) blower -= 1; }
            if (hiss > .001f) { y += r * hiss * .10f; hiss *= .99985f; }
            out[at + i] = y;
        }
    }

    private void loadEngine(int choice) {
        preset = Preset.values()[choice];
        cycleFor = choice;
        double sum = 0;
        for (int i = 0; i < SIZE; i++) {
            float v = 0;
            for (int c = 0; c < preset.angles.length; c++) {
                float d = i / (float) SIZE - preset.angles[c] / 720;
                if (d < 0) d += 1;
                // Pressure jumps when the valve opens, then swings slightly negative.
                float t = d / (preset.width * .09f);
                v += preset.levels[c] * t * (float) (Math.exp(1 - t) - .28 * Math.exp((1 - t) * .45));
            }
            cycle[i] = v;
            sum += v;
        }
        double power = 0;
        for (int i = 0; i < SIZE; i++) { cycle[i] -= sum / SIZE; power += cycle[i] * cycle[i]; }
        float k = (float) (.33 / Math.sqrt(power / SIZE));
        for (int i = 0; i < SIZE; i++) cycle[i] *= k;
        cycle[SIZE] = cycle[0];
        level = LEVEL[choice];
    }

    /** Makes the presets equally loud. Measured by SoundTests, which fails if they drift apart. */
    static final float[] LEVEL = {0.95f, 0.93f, 0.89f, 0.83f, 0.74f, 0.88f, 0.55f, 0.72f, 0.66f, 1.28f};

    /* ---------------- electric ---------------- */

    private static final float[] CHORD = {1, 1.4983f, 2, 2.9966f, 4, .5f};
    private static final float[] CHORD_LEVEL = {.5f, .28f, .26f, .13f, .09f, .5f};

    private void ev(float[] out, int at, float kmh) {
        float[] e = settings.ev;
        if (voiceFor != settings.evVoice || Math.abs(voiceBright - e[2]) > .01f) loadVoice(settings.evVoice, e[2]);
        double base = 70 * Math.pow(4, e[0]) * Math.pow(2, e[1] * 2.6 * Math.min(1, kmh / 130)) * (1 + .05 * throttle);
        float move = Math.min(1, kmh / 12), loud = (.10f + .34f * move + .5f * throttle * (.4f + .6f * move)) * .62f;
        float cut = lowpass(300 + 900 * e[2] + (5200 * e[2] + 900) * (.35f * Math.min(1, kmh / 110) + .65f * throttle));
        double pulseStep = (1.5 + kmh / 14) / RATE;
        evLow.tune((float) base * .5f, 1.2f);
        for (int i = 0; i < BLOCK; i++) {
            float x = 0;
            for (int t = 0; t < 6; t++) {
                // Shimmer: each tone is slightly out of tune, so they slowly beat against each other.
                double detune = 1 + e[4] * .007 * ((t & 1) == 0 ? t : -t);
                tones[t] += base * CHORD[t] * detune / RATE;
                if (tones[t] >= 1) tones[t] -= 1;
                x += t == 5 ? at(sine, tones[t]) * CHORD_LEVEL[t] * e[3] * 1.5f : at(voice, tones[t]) * CHORD_LEVEL[t] * (t < 2 ? 1 : .35f + e[4]);
            }
            pulse += pulseStep;
            if (pulse >= 1) pulse -= 1;
            x *= 1 - e[5] * .75f * (.5f + .5f * at(sine, pulse));
            if (settings.evVoice == 3) x += random() * .05f;
            x += evLow.band(x) * e[3] * .4f;
            lp1 += (x - lp1) * cut; lp2 += (lp1 - lp2) * cut;
            out[at + i] = lp2 * loud;
        }
    }

    private void loadVoice(int v, float bright) {
        voiceFor = v;
        voiceBright = bright;
        double power = 0;
        java.util.Arrays.fill(voice, 0);
        for (int h = 1; h <= 14; h++) {
            double a;
            switch (v) {
                case 0: a = h == 1 ? 1 : Math.pow(bright * .5, h - 1); break;             // smooth: nearly a sine
                case 1: a = Math.exp(-(h - 1) * (1.1 - .7 * bright)); break;               // warm: soft saw
                case 2: a = h % 2 == 1 ? 1.0 / Math.pow(h, 1.5 - .8 * bright) : 0; break;  // digital: square-like
                default: a = 1.0 / h * (Math.exp(-sq((h - 3) / 1.2)) + .5 * Math.exp(-sq((h - 7) / 2.0)) * (.3 + bright) + (h == 1 ? .5 : .08));
            }
            for (int i = 0; i <= SIZE; i++) voice[i] += (float) (a * Math.sin(2 * Math.PI * h * i / SIZE));
        }
        for (int i = 0; i < SIZE; i++) power += voice[i] * voice[i];
        float k = (float) (.6 / Math.sqrt(power / SIZE));
        for (int i = 0; i <= SIZE; i++) voice[i] *= k;
    }

    /* ---------------- helpers ---------------- */

    private static double sq(double x) { return x * x; }

    private static float approach(float x, float goal, float step) {
        return x < goal ? Math.min(goal, x + step) : Math.max(goal, x - step);
    }

    private static float lowpass(float hz) { return (float) (1 - Math.exp(-2 * Math.PI * Math.min(hz, 15000) / RATE)); }

    private static float at(float[] table, double phase) {
        double p = (phase >= 1 ? phase - 1 : phase) * SIZE;
        int i = (int) p;
        return table[i] + (table[i + 1] - table[i]) * (float) (p - i);
    }

    /** Rounds peaks off instead of clipping. Never exceeds 1. */
    private static float soft(float x) { return x > 3 ? 1 : x < -3 ? -1 : x * (27 + x * x) / (27 + 9 * x * x); }

    /** -1..1 */
    private float random() { seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5; return seed * 4.6566e-10f; }

    /** Band-pass filter that stays stable while its pitch moves. */
    private static final class Resonator {
        private float a1, a2, a3, k, s1, s2;
        void tune(float hz, float q) {
            float g = (float) Math.tan(Math.PI * hz / RATE);
            k = 1 / q;
            a1 = 1 / (1 + g * (g + k));
            a2 = g * a1;
            a3 = g * a2;
        }
        float band(float x) {
            float v3 = x - s2, v1 = a1 * s1 + a2 * v3, v2 = s2 + a2 * s1 + a3 * v3;
            s1 = 2 * v1 - s1;
            s2 = 2 * v2 - s2;
            return v1 * k;
        }
    }
}

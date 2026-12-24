package com.ex2.cardata;

/** What the driver chose. Written by the screen, read by the audio thread. */
public final class SoundSettings {
    public static final int EV = Preset.values().length; // "choice" value of the EV sound
    public static final String[] EV_SLIDERS = {"Pitch", "Rise with speed", "Brightness", "Bass", "Shimmer", "Pulse"};
    public static final String[] EV_VOICES = {"Smooth", "Warm", "Digital", "Choir"};
    private static final float[] EV_DEFAULT = {.35f, .55f, .45f, .5f, .4f, .15f};

    public volatile boolean enabled;
    public volatile int choice;
    public volatile float volume = .4f;
    public volatile int evVoice;
    public final float[] ev = EV_DEFAULT.clone();
    /** True while the "Hold to rev" button is down. */
    public volatile boolean rev;

    public void resetEv() { System.arraycopy(EV_DEFAULT, 0, ev, 0, ev.length); evVoice = 0; }

    public String title() { return choice == EV ? "My EV sound" : Preset.values()[choice].title; }

    /** One line of text, so all settings are saved as a single value. */
    public String save() {
        StringBuilder b = new StringBuilder().append(enabled ? 1 : 0).append(' ').append(choice).append(' ').append(volume).append(' ').append(evVoice);
        for (float f : ev) b.append(' ').append(f);
        return b.toString();
    }

    public void load(String s) {
        try {
            String[] p = s.split(" ");
            float[] e = new float[ev.length];
            for (int i = 0; i < e.length; i++) e[i] = clamp(Float.parseFloat(p[4 + i]));
            int c = Integer.parseInt(p[1]), voice = Integer.parseInt(p[3]);
            float v = clamp(Float.parseFloat(p[2]));
            if (c < 0 || c > EV || voice < 0 || voice >= EV_VOICES.length) return;
            enabled = p[0].equals("1");
            choice = c;
            volume = v;
            evVoice = voice;
            System.arraycopy(e, 0, ev, 0, e.length);
        } catch (RuntimeException ignored) { } // nothing saved yet, or damaged: keep the defaults
    }

    public static float clamp(float x) { return x > 0 ? Math.min(1, x) : 0; } // also turns NaN into 0
}

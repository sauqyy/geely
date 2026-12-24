package com.ex2.cardata;

import java.util.Locale;

/** The colour of the 3D car. Names are Geely's; the shades are matched by eye, not official values. */
public final class Paint3D {
    public static final String[] NAMES = {"Moon White", "Star Silver", "Comet Grey", "Nebula Beige", "Stellar Blue", "Aurora Pink", "Aether Green", "Your colour"};
    private static final int[] COLORS = {0xF2F2EF, 0xC2C6CA, 0x575C64, 0xE4DBC4, 0x6E95BD, 0xD6BFC8, 0xA6BDAF};
    public static final int OWN = COLORS.length;
    public static final String[] SLIDERS = {"Colour", "Strength", "Brightness"};

    public int choice;
    public boolean blackRoof;
    public final float[] own = {.6f, .7f, .7f}; // hue, saturation, value

    public int color() { return color(choice); }

    public int color(int i) { return 0xFF000000 | (i == OWN ? hsv(own[0], own[1], own[2]) : COLORS[i]); }

    public static int hsv(float h, float s, float v) {
        int rgb = 0;
        for (int n = 5; n > 0; n -= 2) { // red, green, blue
            float k = (n + h * 6) % 6;
            rgb = rgb << 8 | Math.round(255 * (v - v * s * Math.max(0, Math.min(Math.min(k, 4 - k), 1))));
        }
        return rgb;
    }

    public String save() { return String.format(Locale.US, "%d %d %.3f %.3f %.3f", choice, blackRoof ? 1 : 0, own[0], own[1], own[2]); }

    public void load(String s) {
        try {
            String[] p = s.split(" ");
            int c = Integer.parseInt(p[0]);
            float[] o = {Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[4])};
            if (c < 0 || c > OWN) return;
            choice = c;
            blackRoof = p[1].equals("1");
            for (int i = 0; i < 3; i++) own[i] = SoundSettings.clamp(o[i]);
        } catch (RuntimeException ignored) { } // nothing saved yet, or damaged: keep the defaults
    }
}

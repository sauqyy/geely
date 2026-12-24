package com.ex2.cardata;

/** The ten petrol engines. Angles are firing points in one 720 degree cycle; levels are how loud each one is. */
public enum Preset {
    TRIPLE("Turbo triple", "3 cylinders, thrummy", 850, 6500, even(3), new float[]{1, .8f, .92f}, .16f, 105, 480, .45f, .25f, .5f, 0, 0),
    CITY("City four", "4 cylinders, light", 800, 6500, even(4), new float[]{1, .93f, .97f, .9f}, .15f, 130, 620, .4f, .1f, 0, 0, 0),
    HOT_HATCH("Hot hatch", "Turbo four with pops", 900, 7000, even(4), new float[]{1, .85f, .96f, .8f}, .11f, 95, 540, .6f, .5f, .8f, 0, .9f),
    BOXER("Rally boxer", "Uneven flat-four burble", 850, 7000, new float[]{0, 150, 360, 530}, new float[]{1, .55f, .9f, .6f}, .13f, 85, 420, .55f, .5f, .6f, 0, .6f),
    STRAIGHT_SIX("Straight six", "6 cylinders, silky", 750, 7200, even(6), new float[]{1, .95f, .98f, .94f, .97f, .96f}, .1f, 115, 700, .6f, .25f, 0, 0, .2f),
    V6("Sport V6", "6 cylinders, raspy", 800, 7000, new float[]{0, 110, 240, 350, 480, 590}, new float[]{1, .75f, .9f, .8f, .95f, .7f}, .09f, 100, 820, .7f, .5f, 0, 0, .4f),
    MUSCLE("Muscle V8", "Deep and supercharged", 650, 6200, even(8), new float[]{1, .45f, .85f, .95f, .4f, .9f, .5f, .75f}, .13f, 70, 330, .55f, .55f, 0, .5f, .5f),
    FLAT_V8("Flat-plane V8", "8 cylinders, screaming", 950, 8800, even(8), new float[]{1, .88f, 1, .88f, 1, .88f, 1, .88f}, .07f, 140, 1050, .85f, .55f, 0, 0, .6f),
    V10("V10 supercar", "10 cylinders, wailing", 950, 8700, new float[]{0, 72, 144, 216, 288, 360, 432, 504, 576, 648}, new float[]{1, .8f, .95f, .85f, .9f, 1, .8f, .95f, .85f, .9f}, .06f, 150, 1250, .9f, .45f, 0, 0, .4f),
    TWIN("V-twin cruiser", "2 cylinders, loping", 700, 5500, new float[]{0, 315}, new float[]{1, .9f}, .12f, 75, 300, .45f, .6f, 0, 0, .3f);

    public final String title, note;
    public final float idle, redline, width, bodyHz, throatHz, bright, grit, turbo, blower, pops;
    public final float[] angles, levels;

    Preset(String title, String note, float idle, float redline, float[] angles, float[] levels, float width,
           float bodyHz, float throatHz, float bright, float grit, float turbo, float blower, float pops) {
        this.title = title; this.note = note; this.idle = idle; this.redline = redline; this.angles = angles;
        this.levels = levels; this.width = width; this.bodyHz = bodyHz; this.throatHz = throatHz; this.bright = bright;
        this.grit = grit; this.turbo = turbo; this.blower = blower; this.pops = pops;
    }

    private static float[] even(int n) {
        float[] a = new float[n];
        for (int i = 0; i < n; i++) a[i] = 720f * i / n;
        return a;
    }
}

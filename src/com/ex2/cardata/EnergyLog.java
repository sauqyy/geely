package com.ex2.cardata;

/** Energy use over the last 30 km, one value per 250 m. Kept between drives. */
public final class EnergyLog {
    public static final double STEP_KM = .25;
    public static final int MAX = 120;
    private final float[] v = new float[MAX]; // kWh/100 km, oldest first
    private int n;
    private double fromKwh, fromKm;

    /** Takes the running totals. Returns true when a new value was added. */
    public boolean update(double kwh, double km) {
        if (km < fromKm) { fromKm = 0; fromKwh = 0; } // totals started again from zero
        if (km - fromKm < STEP_KM) return false;
        int steps = (int) Math.min(MAX, Math.max(1, Math.round((km - fromKm) / STEP_KM))); // an estimate comes in longer stretches
        for (int i = 0; i < steps; i++) add((float) ((kwh - fromKwh) / (km - fromKm) * 100));
        fromKwh = kwh;
        fromKm = km;
        return true;
    }

    private void add(float x) {
        if (n == MAX) System.arraycopy(v, 1, v, 0, --n);
        v[n++] = x;
    }

    public int size() { return n; }

    /** Value i of the latest count values. */
    public float get(int i, int count) { return v[n - count + i]; }

    public float average(int count) {
        float sum = 0;
        for (int i = 0; i < count; i++) sum += get(i, count);
        return sum / count;
    }

    public String save() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(i == 0 ? "" : " ").append(Math.round(v[i] * 10) / 10f);
        return b.toString();
    }

    public void load(String s) {
        n = 0;
        try {
            for (String x : s.split(" ")) if (!x.isEmpty()) { float f = Float.parseFloat(x); if (Math.abs(f) < 1000) add(f); }
        } catch (NumberFormatException damaged) { n = 0; }
    }

    static EnergyLog invented() {
        EnergyLog e = new EnergyLog();
        for (int i = 0; i < MAX; i++) e.add((float) (13.5 + 5 * Math.sin(i * .21) + 3.4 * Math.sin(i * .57 + 1) + 2 * Math.sin(i * 1.31)));
        return e;
    }
}

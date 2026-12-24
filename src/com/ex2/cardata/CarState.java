package com.ex2.cardata;

/** Latest value of each field. null means "the car has not told us", never zero. */
public final class CarState {
    private final Double[] v = new Double[Field.values().length];
    private double energyKwh, distanceKm;
    private long lastTick = -1;
    /** Usable energy of the battery. Only used to estimate consumption when no battery kW is known. */
    public static final double USABLE_KWH = 39.4;
    private double waitingKwh, waitingKm;
    private Double lastSoc;
    private boolean stepSeen, estimated;

    public synchronized void set(Field f, Double value) {
        v[f.ordinal()] = value == null || value.isNaN() || value.isInfinite() ? null : value;
    }

    public synchronized Double get(Field f) { return v[f.ordinal()]; }

    public synchronized void clear(Field... fields) { for (Field f : fields) v[f.ordinal()] = null; }

    public synchronized void reset() {
        java.util.Arrays.fill(v, null);
        energyKwh = distanceKm = waitingKwh = waitingKm = 0;
        lastSoc = null;
        stepSeen = estimated = false;
        lastTick = -1;
    }

    /** Adds up energy and distance. Only counts while both are known, so their ratio is honest. */
    public synchronized void tick(long nowMs) {
        long dt = lastTick < 0 ? 0 : nowMs - lastTick;
        lastTick = nowMs;
        Double kw = v[Field.POWER.ordinal()], kmh = v[Field.SPEED.ordinal()];
        if (dt <= 0 || dt > 2000 || kmh == null) return;
        if (kw == null) { estimate(Math.abs(kmh) * dt / 3600000.0, Math.abs(kmh) > 1); return; }
        lastSoc = null;
        estimated = false;
        energyKwh += kw * dt / 3600000.0;
        distanceKm += Math.abs(kmh) * dt / 3600000.0;
    }

    /**
     * Without battery kW: every time the battery % moves, that much energy went into the distance since it last moved.
     * Counted per kilometre or more, because the % moves in steps.
     */
    private void estimate(double km, boolean moving) {
        Double soc = v[Field.SOC.ordinal()] != null ? v[Field.SOC.ordinal()] : v[Field.SOC_CAN.ordinal()];
        if (soc == null) return;
        if (lastSoc == null) { lastSoc = soc; stepSeen = false; waitingKm = waitingKwh = 0; return; }
        waitingKm += km;
        double used = lastSoc - soc;
        if (used == 0) return;
        lastSoc = soc;
        if (Math.abs(used) > 3 || used < 0 && !moving) { stepSeen = false; waitingKm = waitingKwh = 0; return; } // charging, or a gap
        if (!stepSeen) { stepSeen = true; waitingKm = 0; return; } // the first step began before we were looking
        waitingKwh += used / 100 * USABLE_KWH;
        if (waitingKm < 1) return;
        energyKwh += waitingKwh;
        distanceKm += waitingKm;
        waitingKwh = waitingKm = 0;
        estimated = true;
    }

    /** True while energy and distance come from battery % instead of kW. */
    public synchronized boolean estimated() { return estimated; }

    public synchronized double energyKwh() { return energyKwh; }
    public synchronized double distanceKm() { return distanceKm; }
}

package com.ex2.cardata;

/** Pretends the car has an engine and a six-speed automatic, and works out the revs. */
public final class Gearbox {
    private static final float[] KMH_PER_1000 = {7.5f, 13, 19.5f, 27, 35.5f, 46}; // for a 6500 rpm engine
    private float sinceShift = 9;
    public float rpm;
    public int gear = 1; // 0 is neutral
    /** 1 normally, near 0 for a moment during a gear change. */
    public float drive = 1;

    public void update(Preset p, float dt, float kmh, float throttle, boolean inGear) {
        sinceShift += dt;
        float target, time;
        if (!inGear) {
            gear = 0;
            target = p.idle + throttle * (p.redline * .93f - p.idle);
            time = throttle > .1f ? .16f : .32f;
            drive = 1;
        } else {
            if (gear == 0) gear = 1;
            float up = p.redline * (.36f + .56f * throttle);
            if (sinceShift > .55f) {
                if (gear < 6 && wheel(p, kmh, gear) > up) { gear++; sinceShift = 0; }
                else if (gear > 1 && wheel(p, kmh, gear) < up * .5f && wheel(p, kmh, gear - 1) < up * .88f) { gear--; sinceShift = 0; }
            }
            // The clutch slips when pulling away, so the engine revs before the car moves.
            target = Math.max(wheel(p, kmh, gear), p.idle + throttle * p.redline * .2f);
            time = .07f;
            drive = sinceShift < .16f ? .25f : 1;
        }
        if (rpm < 1) rpm = p.idle;
        rpm += (Math.min(target, p.redline) - rpm) * Math.min(1, dt / time);
    }

    private static float wheel(Preset p, float kmh, int gear) {
        return kmh / (KMH_PER_1000[gear - 1] * 6500 / p.redline) * 1000;
    }
}

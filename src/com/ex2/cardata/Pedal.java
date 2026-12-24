package com.ex2.cardata;

/** Best available answer to "how hard is the driver accelerating", from 0 to 1. */
public final class Pedal {
    private double rawTop = 460; // highest raw pedal value seen in the published logs; grows if this car goes higher
    private double lastSpeed, estimate;
    private long lastMs = -1;

    public float read(CarState s, long nowMs) {
        Double pct = s.get(Field.ACCEL), raw = s.get(Field.ACCEL_RAW), speed = s.get(Field.SPEED);
        // Fallback: work it out from how fast the speed rises. 12 km/h per second counts as full throttle.
        if (speed == null) { lastMs = -1; estimate = 0; }
        else if (lastMs < 0) { lastMs = nowMs; lastSpeed = speed; }
        else if (nowMs - lastMs >= 300) {
            double rate = (speed - lastSpeed) * 1000 / (nowMs - lastMs);
            double cruise = speed > 3 ? .12 : 0;
            estimate += (Math.max(0, Math.min(1, cruise + rate / 12)) - estimate) * .5;
            lastMs = nowMs;
            lastSpeed = speed;
        }
        if (pct != null) return SoundSettings.clamp((float) (pct / 100));
        if (raw != null) { rawTop = Math.max(rawTop, raw); return SoundSettings.clamp((float) (raw / rawTop)); }
        return (float) estimate;
    }
}

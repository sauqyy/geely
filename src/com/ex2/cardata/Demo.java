package com.ex2.cardata;

/** Invented values, to try the screen away from the car. */
final class Demo {
    private static final double[][] PLAN = {{0, 0}, {10, 0}, {16.5, 52}, {21, 52}, {26, 88}, {33, 88}, {40.5, 30}, {44, 0}, {48, 0}};

    private static double speed(double t) {
        t %= 48;
        for (int i = 1; i < PLAN.length; i++) if (t <= PLAN[i][0]) {
            double k = (t - PLAN[i - 1][0]) / (PLAN[i][0] - PLAN[i - 1][0]);
            return PLAN[i - 1][1] + (PLAN[i][1] - PLAN[i - 1][1]) * k * k * (3 - 2 * k);
        }
        return 0;
    }

    /** A 48 second loop: 8 seconds in P, then a drive. */
    static void fill(CarState s, double t) {
        double speed = speed(t), a = (speed(t + .05) - speed(t + 47.95)) / .36, ms = speed / 3.6, at = t % 48;
        double kw = Math.max(-45, Math.min(85, ms * (1485 * a + 150 + .42 * ms * ms) / 1000 + .9));
        s.set(Field.SPEED, speed);
        s.set(Field.STEERING, 70 * Math.sin(t * .45) * Math.min(1, speed / 15) / (1 + speed / 45));
        s.set(Field.ACCEL, kw < 1.5 ? 0 : Math.pow(kw / 85, .75) * 100);
        s.set(Field.BRAKE, a < -1.75 ? 1.0 : 0.0);
        s.set(Field.POWER, kw);
        s.set(Field.VOLTS, 398 - kw / 8);
        s.set(Field.AMPS, kw * 1000 / (398 - kw / 8));
        s.set(Field.SOC, 72.0);
        s.set(Field.RANGE, 246.0);
        s.set(Field.ODOMETER, 15151.2);
        s.set(Field.GEAR, at < 8 ? 4.0 : 8.0);
        s.set(Field.IGNITION, 4.0);
        s.set(Field.MOTOR_POWER, kw - .9);
        s.set(Field.OUTSIDE, 30.5);
        s.set(Field.AUX12V, 13.9);
        s.set(Field.DRIVE_MODE, 2.0);
        s.set(Field.REGEN, 3.0);
        s.set(Field.CLIMATE_POWER, .8);
        s.set(Field.TURN, at > 16 && at < 20 ? 1.0 : at > 37 && at < 42 ? 2.0 : 0.0);
        int mask = (at > 1 && at < 4.5 ? 2 : 0) | (at > 2.5 && at < 6 ? 32 : 0); // front right door, then the tailgate
        s.set(Field.DOORS_MASK, (double) mask);
        s.set(Field.DOORS_OPEN, (double) Integer.bitCount(mask));
    }
    private Demo() { }
}

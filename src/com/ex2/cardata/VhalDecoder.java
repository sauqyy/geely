package com.ex2.cardata;

import java.util.HashMap;
import java.util.Map;

/**
 * Car property IDs of the Geely EX2 (IHU629G, Android 9) and how to turn them into units.
 * Sources: the signal catalogs of saullomiguel-lab/Ex2-Live-3D and SuspiciousRepair/drive_assist,
 * both logged on real cars. ACCEL_RAW is the only one those catalogs mark as unconfirmed.
 */
public final class VhalDecoder {
    public static final int SPEED = 0x11600207;       // float, already km/h
    public static final int SPEED_RAW = 0x2140A319;   // x 0.05625 = km/h
    public static final int STEERING = 0x00101000;    // float, wheel degrees, about +-540
    public static final int BRAKE = 0x2140800C;       // 1 pressed, 0 released (a switch, not pressure)
    public static final int ACCEL = 0x21408016;       // position in unknown units
    public static final int SOC = 0x2140A6ED;         // %, sometimes x10
    public static final int RANGE = 0x11400308;
    public static final int RANGE_ALT = 0x11600308;
    public static final int ODOMETER = 0x11400204;
    public static final int ODOMETER_ALT = 0x11600204;
    public static final int GEAR = 0x11400401;        // 1 N, 2 R, 4 P, 8 D
    // The same thing from other places. Which of them answer differs between cars and firmware.
    public static final int GEAR_LEVER = 0x11400400;  // coded like GEAR
    public static final int GEAR_MAKER = 0x2140A605;  // 1 P, 2 R, 3 N, 4 D
    public static final int PARKED = 0x20061000;      // 1 in P. Can stay on 1, so it only counts when nothing else answers and the car stands still
    public static final int SOC_ALT = 0x00404000;     // float, one decimal
    public static final int AVERAGE = 0x2140A6AA;     // x 0.1 - 20 = kWh/100 km, from the instrument cluster
    public static final int OUTSIDE = 0x2140A377;     // (raw - 80) / 2
    public static final int AUX12V = 0x21408006;      // tenths of a volt
    public static final int DRIVE_MODE = 570491136;   // ...137 eco, 138 comfort, 139 sport
    public static final int REGEN = 537003264;        // ...265 low, 266 mid, 267 high
    public static final int TURN = 0x2140A205;        // 0 none, 1 left, 2 right
    public static final int DOORS = 0x16400B00;       // 1 open, 2 closed, one area per door

    // The maker's own door signals (Ex2-Energia), used where DOORS gives no answer. 1 open, 0 closed; the tailgate gives more than 0 when open.
    public static final int DOORS_ALT = 0x264020A9;   // same areas, cabin doors only
    public static final int HOOD = 0x2140801E;
    public static final int TAILGATE = 0x21402013;

    public static final int LOW_BEAM = 0x21121400;    // 1 on, 0 off
    public static final int HIGH_BEAM = 0x21121300;

    public static final int IGNITION = 0x2140800B;    // 4 is on; it drops to 2 when the car is switched off

    public static final int[] ALL = {SPEED, SPEED_RAW, STEERING, BRAKE, ACCEL, SOC, RANGE, RANGE_ALT,
            ODOMETER, ODOMETER_ALT, GEAR, OUTSIDE, AUX12V, DRIVE_MODE, REGEN, TURN, IGNITION, DOORS, DOORS_ALT, HOOD, TAILGATE, LOW_BEAM, HIGH_BEAM,
            GEAR_LEVER, GEAR_MAKER, PARKED, SOC_ALT, AVERAGE};
    /** Front left, front right, rear left, rear right, front trunk, tailgate. */
    public static final int[] DOOR_AREAS = {0x1, 0x4, 0x10, 0x40, 0x10000000, 0x20000000};
    private static final int[] GLOBAL = {0};

    private final CarState state;
    private static final int[] CABIN_AREAS = {0x1, 0x4, 0x10, 0x40};
    private final Map<Integer, Boolean> doors = new HashMap<>(), doorsAlt = new HashMap<>();
    private final double[] gears = new double[4]; // from GEAR, GEAR_LEVER, GEAR_MAKER, PARKED; 0 is no answer
    private boolean socSeen, low, high, speedSeen, rangeSeen, odoSeen;

    public VhalDecoder(CarState state) { this.state = state; }

    /** The connection is gone: forget everything, so old numbers are not shown (or heard) as live. */
    public synchronized void clear() {
        doors.clear();
        doorsAlt.clear();
        java.util.Arrays.fill(gears, 0);
        socSeen = low = high = speedSeen = rangeSeen = odoSeen = false;
        for (Field f : Field.values()) if (!java.util.Arrays.asList(CanDecoder.FIELDS).contains(f)) state.clear(f);
    }

    public static int[] areasOf(int id) { return id == DOORS ? DOOR_AREAS : id == DOORS_ALT ? CABIN_AREAS : GLOBAL; }

    /** status: 0 is normal. This head unit marks most good values with 3. 1 and 2 are "no value". */
    public synchronized void onValue(int id, int area, Object value, int status) {
        Double d = number(value);
        if ((status == 1 || status == 2) && !anyStatus(id)) d = null;
        switch (id) {
            case SPEED:
                if (d != null) speedSeen = true;
                state.set(Field.SPEED, d == null ? null : Math.abs(d));
                break;
            case SPEED_RAW: if (!speedSeen) state.set(Field.SPEED, d == null ? null : d * 0.05625); break;
            case STEERING: state.set(Field.STEERING, between(d, -900, 900)); break;
            case BRAKE: state.set(Field.BRAKE, d == null ? null : d == 1 ? 1.0 : 0.0); break;
            case ACCEL: state.set(Field.ACCEL_RAW, d); break;
            case SOC:
                d = between(d != null && d > 100 ? Double.valueOf(d / 10) : d, 0.01, 100);
                if (d != null) socSeen = true;
                state.set(Field.SOC, d);
                break;
            case SOC_ALT: if (!socSeen) state.set(Field.SOC, between(d, 0.01, 100)); break;
            case AVERAGE: state.set(Field.AVERAGE, d == null || d <= 0 ? null : between(d / 10 - 20, 1, 60)); break;
            case RANGE: d = between(d, 0.01, 2000); if (d != null) rangeSeen = true; state.set(Field.RANGE, d); break;
            case RANGE_ALT: if (!rangeSeen) state.set(Field.RANGE, between(d, 0.01, 2000)); break;
            case ODOMETER: d = between(d, 0.01, 2e6); if (d != null) odoSeen = true; state.set(Field.ODOMETER, d); break;
            case ODOMETER_ALT: if (!odoSeen) state.set(Field.ODOMETER, between(d, 0.01, 2e6)); break;
            case GEAR: gear(0, gear(d) == null ? 0 : d); break;
            case GEAR_LEVER: gear(1, gear(d) == null ? 0 : d); break;
            case GEAR_MAKER: gear(2, d == null || d < 1 || d > 4 ? 0 : new double[]{4, 2, 1, 8}[d.intValue() - 1]); break;
            case PARKED: gear(3, d != null && d == 1 ? 4 : 0); break;
            case OUTSIDE: state.set(Field.OUTSIDE, d == null || d < 1 || d > 250 ? null : (d - 80) / 2); break;
            case AUX12V: state.set(Field.AUX12V, d == null || d <= 0 ? null : d / 10); break;
            case DRIVE_MODE: state.set(Field.DRIVE_MODE, step(d, DRIVE_MODE)); break;
            case REGEN: state.set(Field.REGEN, step(d, REGEN)); break;
            case IGNITION: state.set(Field.IGNITION, d); break;
            case LOW_BEAM: low = d != null && d == 1; state.set(Field.HEADLIGHTS, low || high ? 1.0 : 0.0); break;
            case HIGH_BEAM: high = d != null && d == 1; state.set(Field.HEADLIGHTS, low || high ? 1.0 : 0.0); break;
            case TURN: state.set(Field.TURN, d); break;
            case DOORS: if (d != null && (d == 1 || d == 2)) door(doors, area, d == 1); break;
            case DOORS_ALT: if (d != null) door(doorsAlt, area, d == 1); break;
            case HOOD: if (d != null) door(doorsAlt, DOOR_AREAS[4], d == 1); break;
            case TAILGATE: if (d != null) door(doorsAlt, DOOR_AREAS[5], d > 0); break;
            default: break;
        }
    }

    /** Gears and doors are right whatever status the head unit gives them. */
    private static boolean anyStatus(int id) {
        return id == GEAR || id == GEAR_LEVER || id == GEAR_MAKER || id == DOORS || id == DOORS_ALT || id == HOOD || id == TAILGATE;
    }

    private void gear(int from, double code) {
        gears[from] = code;
        double best = gears[0] != 0 ? gears[0] : gears[1] != 0 ? gears[1] : gears[2];
        Double kmh = state.get(Field.SPEED);
        if (best == 0 && (kmh == null || kmh < 2)) best = gears[3];
        state.set(Field.GEAR, best == 0 ? null : best);
    }

    private void door(Map<Integer, Boolean> from, int area, boolean open) {
        from.put(area, open);
        int count = 0, mask = 0;
        for (int i = 0; i < DOOR_AREAS.length; i++) {
            Boolean b = doors.get(DOOR_AREAS[i]);
            if (b == null) b = doorsAlt.get(DOOR_AREAS[i]);
            if (b != null && b) { count++; mask |= 1 << i; }
        }
        state.set(Field.DOORS_OPEN, (double) count);
        state.set(Field.DOORS_MASK, (double) mask);
    }

    public static String gear(Double g) {
        if (g == null) return null;
        switch (g.intValue()) {
            case 1: return "N";
            case 2: return "R";
            case 4: return "P";
            case 8: return "D";
            default: return null;
        }
    }

    static Double number(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        if (o instanceof Boolean) return (Boolean) o ? 1.0 : 0.0;
        return null;
    }

    private static Double between(Double d, double min, double max) {
        return d == null || d < min || d > max ? null : d;
    }

    /** 1, 2 or 3: how far the value is above the base ID. */
    private static Double step(Double d, int base) {
        return d == null ? null : between(d - base, 1, 3);
    }
}

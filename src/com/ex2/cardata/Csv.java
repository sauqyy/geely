package com.ex2.cardata;

import java.util.Locale;

/** CSV text. Unknown values stay empty. */
final class Csv {
    static String header() {
        StringBuilder b = new StringBuilder("time_ms");
        for (Field f : Field.values()) b.append(',').append(f.label);
        return b.append('\n').toString();
    }

    static String row(long timeMs, CarState s) {
        StringBuilder b = new StringBuilder().append(timeMs);
        for (Field f : Field.values()) {
            b.append(',');
            Double v = s.get(f);
            if (v == null) continue;
            if (f == Field.GEAR && VhalDecoder.gear(v) != null) b.append(VhalDecoder.gear(v));
            else if (v == Math.rint(v)) b.append(v.longValue());
            else b.append(String.format(Locale.US, "%.3f", v));
        }
        return b.append('\n').toString();
    }
    private Csv() { }
}

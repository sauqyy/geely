package com.ex2.cardata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.InflaterInputStream;

/**
 * The 3D car. Its shape comes from the Blender model (Untitled.blend), reduced to the parts that show from outside and
 * packed into car.bin next to this class. No Android classes, so it can be tested on a PC.
 *
 * car.bin is zlib-packed, big-endian: counts of vertices, triangles and runs; per run its material, moving part (0 none, 1 and 2 the
 * front wheels, 3 and up as in HINGES; plus 16 if it only shows while something is open) and number of triangles; then x, y, z as varint steps in 1/15000 m, the three parts of
 * the normals as bytes, and the triangle corners as varint steps.
 */
final class CarModel {
    private static final int PAINT = 0, GLASS = 1, TRIM = 2, GAP = 3, LAMP = 4, CLEAR = 5, RED = 6, TURN = 7, PLATE = 8, SILVER = 9, HANDLE = 10,
            INSIDE = 11, TYRE = 12, RIM = 13, STOP = 14, DRL = 15, ROOF = 16, SEAT = 17, CABIN = 18, LINING = 19, DASH = 20, BAR = 21, GLOW = 22, MAIN = 23;
    private static final float PIVOT_X = .775f, PIVOT_Z = 1.265f; // a front wheel turns around this upright line

    /** Doors front left, front right, rear left, rear right, front trunk, tailgate: a point on the hinge, then how far each opens, in degrees. */
    private static final float[][] HINGES = {{-.839f, .908f, .799f, 62}, {.84f, .879f, .804f, -62}, {-.838f, .938f, -.289f, 62}, {.84f, .932f, -.29f, -62},
            {0, 1, .983f, -48}, {0, 1.464f, -1.396f, 78}};
    static final int OPENINGS = HINGES.length;

    private static final float[] P, N; // x, y, z of each vertex and its normal
    private static final int[] T, RUNS; // corners of each triangle; material, moving part and triangle count of each run

    static {
        ByteBuffer b;
        try (InputStream in = CarModel.class.getResourceAsStream("car.bin")) {
            if (in == null) throw new IOException("car.bin is missing");
            InflaterInputStream z = new InflaterInputStream(in);
            ByteArrayOutputStream all = new ByteArrayOutputStream(1 << 19);
            byte[] part = new byte[1 << 14];
            for (int n; (n = z.read(part)) > 0; ) all.write(part, 0, n);
            b = ByteBuffer.wrap(all.toByteArray());
        } catch (IOException e) { throw new IllegalStateException(e); }
        int nv = b.getInt(), nt = b.getInt(), nr = b.getInt();
        P = new float[nv * 3]; N = new float[nv * 3]; T = new int[nt * 3]; RUNS = new int[nr * 3];
        for (int i = 0; i < nr; i++) { RUNS[i * 3] = b.get(); RUNS[i * 3 + 1] = b.get(); RUNS[i * 3 + 2] = b.getInt(); }
        for (int k = 0; k < 3; k++) for (int i = 0, v = 0; i < nv; i++) P[i * 3 + k] = (v += step(b)) / 15000f;
        for (int k = 0; k < 3; k++) for (int i = 0; i < nv; i++) N[i * 3 + k] = b.get() / 127f;
        for (int i = 0, v = 0; i < T.length; i++) T[i] = (v += step(b)) * 3;
    }

    private static int step(ByteBuffer b) {
        int v = 0, shift = 0, c;
        do { c = b.get(); v |= (c & 127) << shift; shift += 7; } while (c < 0);
        return v >>> 1 ^ -(v & 1);
    }

    /* ---------------- one picture ---------------- */

    private final int w, h, detail, blink;
    private final int[] pixels, front; // front: the first corner of the triangle seen in each pixel, plus 1
    private final float[] depth, s = new float[9];
    private final Camera cam;
    private final boolean night, brake, reverse, headlights, blackRoof;
    private final float pr, pg, pb;

    private CarModel(Camera cam, int w, int h, int detail, boolean night, boolean brake, boolean reverse, boolean headlights, int blink, int paint, boolean blackRoof) {
        this.cam = cam; this.w = w * detail; this.h = h * detail; this.detail = detail;
        this.night = night; this.brake = brake; this.reverse = reverse; this.headlights = headlights; this.blink = blink; this.blackRoof = blackRoof;
        pr = paint >> 16 & 255; pg = paint >> 8 & 255; pb = paint & 255;
        pixels = new int[this.w * this.h];
        front = new int[this.w * this.h];
        depth = new float[this.w * this.h];
        Arrays.fill(depth, Float.MAX_VALUE);
    }

    /**
     * @param cam    must place the car inside w x h pixels
     * @param detail 1 = quick, 2 = smooth edges
     * @param blink  0 none, 1 left, 2 right
     * @param paint  body colour, RGB
     * @param open   how far each door is open, 0 to 1, in the order of HINGES
     * @return w x h ARGB pixels on a clear background
     */
    static int[] render(Camera cam, int w, int h, int detail, boolean night, boolean brake, boolean reverse, boolean headlights, int blink, float steering, int paint, boolean blackRoof, float[] open) {
        CarModel m = new CarModel(cam, w, h, detail, night, brake, reverse, headlights, blink, paint, blackRoof);
        m.shadow();
        m.car((float) Math.toRadians(steering / 15.5 * 1.6), open);
        return m.finish(w, h);
    }

    private void shadow() {
        int n = 48, dark = night ? 0xB0000000 : 0x60000000;
        for (int k = 0; k < n; k++) {
            float[] a = blob(k, n, .8f), b = blob(k + 1, n, .8f), c = blob(k + 1, n, 1.27f), d = blob(k, n, 1.27f);
            blend(new float[]{0, 0, 0}, a, b, dark, dark, dark);
            blend(a, b, c, dark, dark, 0);
            blend(a, c, d, dark, 0, 0);
        }
    }

    private static float[] blob(int k, int n, float size) {
        double a = 2 * Math.PI * k / n, c = Math.cos(a), d = Math.sin(a);
        return new float[]{(float) (.98 * size * Math.signum(c) * Math.pow(Math.abs(c), .55)), 0, (float) (2.1 * size * Math.signum(d) * Math.pow(Math.abs(d), .55))};
    }

    private void car(float turn, float[] open) {
        float[] p = P, n = N;
        boolean anyOpen = false;
        for (float o : open) anyOpen |= o > 0;
        if (turn != 0 || anyOpen) {
            p = P.clone(); n = N.clone();
            boolean[] done = new boolean[P.length];
            for (int r = 0, t = 0; r < RUNS.length; t += RUNS[r + 2] * 3, r += 3) {
                int part = RUNS[r + 1] & 15;
                boolean wheel = part == 1 || part == 2;
                if (part == 0 || (wheel ? turn == 0 : open[part - 3] <= 0)) continue;
                float[] h = wheel ? new float[]{part == 1 ? -PIVOT_X : PIVOT_X, 0, PIVOT_Z} : HINGES[part - 3];
                double angle = wheel ? turn : Math.toRadians(h[3] * open[part - 3]);
                float c = (float) Math.cos(angle), d = (float) Math.sin(angle);
                boolean lid = part >= 7; // lids turn around a line across the car, doors and wheels around an upright one
                for (int k = t; k < t + RUNS[r + 2] * 3; k++) {
                    int i = T[k];
                    if (done[i]) continue;
                    done[i] = true;
                    float x = P[i] - h[0], y = P[i + 1] - h[1], z = P[i + 2] - h[2];
                    if (lid) {
                        p[i + 1] = h[1] + y * c - z * d; p[i + 2] = h[2] + y * d + z * c;
                        n[i + 1] = N[i + 1] * c - N[i + 2] * d; n[i + 2] = N[i + 1] * d + N[i + 2] * c;
                    } else {
                        p[i] = h[0] + x * c + z * d; p[i + 2] = h[2] - x * d + z * c;
                        n[i] = N[i] * c + N[i + 2] * d; n[i + 2] = N[i + 2] * c - N[i] * d;
                    }
                }
            }
        }
        float[] at = new float[p.length];
        boolean[] away = new boolean[p.length];
        for (int i = 0; i < p.length; i += 3) {
            cam.project(p[i], p[i + 1], p[i + 2], at, i);
            float x = cam.eye[0] - p[i], y = cam.eye[1] - p[i + 1], z = cam.eye[2] - p[i + 2], d = n[i] * x + n[i + 1] * y + n[i + 2] * z;
            away[i] = !anyOpen && d < 0 && d * d > .04f * (x * x + y * y + z * z); // clearly facing the other way
        }
        byte[] material = new byte[T.length / 3];
        for (int r = 0, t = 0; r < RUNS.length; t += RUNS[r + 2] * 3, r += 3) Arrays.fill(material, t / 3, t / 3 + RUNS[r + 2], (byte) RUNS[r]);
        final float[] fp = p, fn = n;
        final boolean open3 = anyOpen;
        inBands((from, to) -> band(from, to, open3, fp, fn, at, away, material));
    }

    private interface Band { void rows(int from, int to); }

    /** Splits the picture into strips of rows and works on them at the same time. */
    private void inBands(Band work) {
        int n = Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() - 1)), strips = n * 4;
        AtomicInteger next = new AtomicInteger();
        Runnable some = () -> { for (int i; (i = next.getAndIncrement()) < strips; ) work.rows(h * i / strips, h * (i + 1) / strips); };
        Thread[] others = new Thread[n - 1];
        for (int i = 0; i < others.length; i++) { others[i] = new Thread(some, "car strip"); others[i].start(); }
        some.run();
        boolean interrupted = false;
        for (Thread t : others) while (true) try { t.join(); break; } catch (InterruptedException e) { interrupted = true; }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private void band(int from, int to, boolean anyOpen, float[] p, float[] n, float[] at, boolean[] away, byte[] material) {
        if (anyOpen) { // the model has no underbody; this floor keeps the ground from showing through the open car
            float[] f = new float[12];
            cam.project(-.62f, .27f, -1.95f, f, 0);
            cam.project(.62f, .27f, -1.95f, f, 3);
            cam.project(.62f, .27f, 1.8f, f, 6);
            cam.project(-.62f, .27f, 1.8f, f, 9);
            cover(-1, f, 0, 3, 6, from, to);
            cover(-1, f, 0, 6, 9, from, to);
        }
        for (int r = 0, t = 0; r < RUNS.length; r += 3) for (int end = t + RUNS[r + 2] * 3; t < end; t += 3) {
            if (RUNS[r + 1] >= 16 && !anyOpen) { t = end; break; }
            int a = T[t], b = T[t + 1], c = T[t + 2];
            if (away[a] && away[b] && away[c]) continue;
            cover(t, at, a, b, c, from, to);
        }
        // Colours are worked out last, only for what ended up in front.
        for (int y = from, i = from * w; y < to; y++) for (int x = 0; x < w; x++, i++) {
            int t = front[i] - 1;
            if (t < 0) continue;
            int a = T[t], b = T[t + 1], c = T[t + 2];
            float px = (x + .5f) / detail, py = (y + .5f) / detail, x0 = at[a], y0 = at[a + 1], x1 = at[b], y1 = at[b + 1], x2 = at[c], y2 = at[c + 1];
            float k = 1 / ((x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0));
            float u = ((x1 - px) * (y2 - py) - (x2 - px) * (y1 - py)) * k, v = ((x2 - px) * (y0 - py) - (x0 - px) * (y2 - py)) * k, q = 1 - u - v;
            pixels[i] = shade(material[t / 3], u * p[a] + v * p[b] + q * p[c], u * p[a + 1] + v * p[b + 1] + q * p[c + 1], u * p[a + 2] + v * p[b + 2] + q * p[c + 2],
                    u * n[a] + v * n[b] + q * n[c], u * n[a + 1] + v * n[b + 1] + q * n[c + 1], u * n[a + 2] + v * n[b + 2] + q * n[c + 2]);
        }
    }

    /** Notes a triangle as the front one wherever nothing is nearer, in rows from..to. q holds screen x, y and depth of its corners at a, b and c. -1 is the floor. */
    private void cover(int triangle, float[] q, int a, int b, int c, int from, int to) {
        float y0 = q[a + 1] * detail, y1 = q[b + 1] * detail, y2 = q[c + 1] * detail;
        int top = Math.max(from, (int) Math.ceil(Math.min(y0, Math.min(y1, y2)) - .5f)), bottom = Math.min(to - 1, (int) Math.floor(Math.max(y0, Math.max(y1, y2)) - .5f));
        if (top > bottom) return;
        float x0 = q[a] * detail, x1 = q[b] * detail, x2 = q[c] * detail, area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
        if (Math.abs(area) < 1e-5f) return;
        int left = Math.max(0, (int) Math.ceil(Math.min(x0, Math.min(x1, x2)) - .5f)), right = Math.min(w - 1, (int) Math.floor(Math.max(x0, Math.max(x1, x2)) - .5f));
        float k = 1 / area;
        for (int y = top; y <= bottom; y++) for (int x = left; x <= right; x++) {
            float px = x + .5f, py = y + .5f;
            float u = ((x1 - px) * (y2 - py) - (x2 - px) * (y1 - py)) * k, v = ((x2 - px) * (y0 - py) - (x0 - px) * (y2 - py)) * k, t = 1 - u - v;
            if (u < 0 || v < 0 || t < 0) continue;
            float z = u * q[a + 2] + v * q[b + 2] + t * q[c + 2];
            int i = y * w + x;
            if (z >= depth[i]) continue;
            depth[i] = z;
            front[i] = triangle + 1;
            if (triangle < 0) pixels[i] = 0xFF101113;
        }
    }

    private int shade(int m, float x, float y, float z, float nx, float ny, float nz) {
        float vx = cam.eye[0] - x, vy = cam.eye[1] - y, vz = cam.eye[2] - z, l = 1 / (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        vx *= l; vy *= l; vz *= l;
        l = 1 / (float) Math.sqrt(nx * nx + ny * ny + nz * nz + 1e-9f);
        nx *= l; ny *= l; nz *= l;
        float facing = nx * vx + ny * vy + nz * vz;
        if (facing < -.05f) { nx = -nx; ny = -ny; nz = -nz; facing = -facing; } // the back of a thin panel
        facing = Math.max(0, facing);
        float light = Math.max(0, -.35f * nx + .85f * ny - .39f * nz), edge = 1 - facing;
        edge *= edge; edge *= edge;
        // What the surface mirrors: bright sky above, a soft horizon, dark ground.
        float up = 2 * facing * ny - vy, sky = up > .25f ? .75f + .25f * Math.min(1, up) : up > -.1f ? .18f + (up + .1f) / .35f * .632f : .18f;
        float body = (.76f + .24f * light + .05f * ny) * (night ? .72f : 1), shine = 255 * sky * (.05f + .5f * edge) * (night ? .7f : 1);
        boolean on = blink == (x < 0 ? 1 : 2);
        switch (m) {
            case ROOF: // roof, spoiler and mirrors
                if (blackRoof) return rgb(24, 25, 27, body, shine * 1.5f);
            case PAINT:
                if (night) return rgb(pr, pg, pb, body, shine);
                return rgb(pr, pg, pb, body * (.86f - .3f * edge), shine * .5f); // darker edges, so white stands out on a white screen
            case HANDLE: return rgb(pr, pg, pb, body * .78f, shine);
            case GLASS: return rgb(24, 28, 34, 1, shine * 1.6f + 255 * sky * sky * .24f * (night ? .6f : 1));
            case GAP: return rgb(18, 19, 21, 1, shine * .2f);
            case LAMP:
                if (brake && z < -1.7f && y > .95f && y < 1 && Math.abs(x) > .685f && Math.abs(x) < .757f) return 0xFFD8242A; // glow around the bars, so they show from afar
                return rgb(28, 29, 32, 1, shine * 1.2f);
            case CLEAR:
                if (z < 0 && Math.abs(x) > .607f) { if (on) return 0xFFFFB02E; } // rear lamp: the outer piece is the turn signal,
                else if (z < 0 && reverse) return 0xFFFFFFFF; // the inner one the reverse light
                return rgb(150, 158, 168, night ? 1.1f : body, shine);
            case DRL: return 0xFFFFFFFF; // the light loop and the lens
            case RED: return rgb(222, 44, 38, night ? 1.05f : .95f, shine * .5f); // the tail light loop
            case BAR: return brake ? 0xFFFF2A30 : rgb(186, 190, 194, body, shine * .5f); // the two ribbed bars light up when braking
            case STOP: return brake ? 0xFFFF2A30 : 0xFF5A1518;
            case MAIN: return headlights ? 0xFFFFFFFF : rgb(150, 154, 160, night ? .9f : body, shine); // the headlight
            case GLOW: return on ? 0xFFC9851F : rgb(28, 29, 32, 1, shine * 1.2f); // around the front turn signal
            case TURN: return on ? 0xFFFFB02E : 0xFFFFFFFF; // the three bars: running light, yellow when signalling
            case PLATE: return rgb(236, 238, 240, night ? .75f : .95f, 0);
            case SILVER: return rgb(196, 200, 204, night ? .72f : .7f + .3f * light, 12);
            case RIM: return rgb(38, 40, 43, 1, shine * .3f);
            case TYRE: return rgb(33, 34, 36, .8f + .5f * Math.max(0, ny), 0);
            case SEAT: return rgb(98, 100, 105, body * .85f, 0);
            case CABIN: return rgb(38, 39, 42, body, 0);
            case LINING: return rgb(150, 151, 153, body * .8f, 0);
            case DASH: return rgb(56, 58, 62, body * .9f, shine * .2f);
            case INSIDE: return night ? 0xFF0E0F10 : 0xFF17191B;
            default: return rgb(48, 50, 53, body * 1.1f, shine * .35f);
        }
    }

    private static int rgb(float r, float g, float b, float k, float add) { return 0xFF000000 | channel(r * k + add) << 16 | channel(g * k + add) << 8 | channel(b * k + add); }
    private static int channel(float v) { return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + .5f); }

    /** Shadow on the ground: see-through colours, drawn first. */
    private void blend(float[] a, float[] b, float[] c, int ca, int cb, int cc) {
        cam.project(a[0], a[1], a[2], s, 0);
        cam.project(b[0], b[1], b[2], s, 3);
        cam.project(c[0], c[1], c[2], s, 6);
        float x0 = s[0] * detail, y0 = s[1] * detail, x1 = s[3] * detail, y1 = s[4] * detail, x2 = s[6] * detail, y2 = s[7] * detail;
        float area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
        if (Math.abs(area) < 1e-5f) return;
        int left = Math.max(0, (int) Math.min(x0, Math.min(x1, x2))), right = Math.min(w - 1, (int) Math.max(x0, Math.max(x1, x2)));
        int top = Math.max(0, (int) Math.min(y0, Math.min(y1, y2))), bottom = Math.min(h - 1, (int) Math.max(y0, Math.max(y1, y2)));
        for (int y = top; y <= bottom; y++) for (int x = left; x <= right; x++) {
            float px = x + .5f, py = y + .5f;
            float u = ((x1 - px) * (y2 - py) - (x2 - px) * (y1 - py)) / area, v = ((x2 - px) * (y0 - py) - (x0 - px) * (y2 - py)) / area, t = 1 - u - v;
            if (u >= 0 && v >= 0 && t >= 0) pixels[y * w + x] = Math.round((ca >>> 24) * u + (cb >>> 24) * v + (cc >>> 24) * t) << 24;
        }
    }

    /** Averages detail x detail samples into each pixel. */
    private int[] finish(int ow, int oh) {
        if (detail == 1) return pixels;
        int[] out = new int[ow * oh];
        inBands((from, to) -> { for (int y = (from + detail - 1) / detail; y * detail < to; y++) for (int x = 0; x < ow; x++) {
            int a = 0, r = 0, g = 0, b = 0;
            for (int j = 0; j < detail; j++) for (int i = 0; i < detail; i++) {
                int p = pixels[(y * detail + j) * w + x * detail + i], pa = p >>> 24;
                a += pa; r += (p >> 16 & 255) * pa; g += (p >> 8 & 255) * pa; b += (p & 255) * pa;
            }
            if (a > 0) out[y * ow + x] = a / (detail * detail) << 24 | r / a << 16 | g / a << 8 | b / a;
        }
        });
        return out;
    }
}

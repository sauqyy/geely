package com.ex2.cardata;

/** Looks at a point from a distance and turns metres into screen positions. x is right, y is up, z is ahead of the car. */
final class Camera {
    final float cx, cy, focal;
    final float[] eye = new float[3];
    private final float[] f = new float[3], r = new float[3], u = new float[3];

    /** cx, cy: where the point (0, atY, atZ) lands. focal: screen units per metre at one metre. */
    Camera(double yaw, double pitch, double dist, float atY, float atZ, float cx, float cy, float focal) {
        this.cx = cx; this.cy = cy; this.focal = focal;
        double sy = Math.sin(yaw), cyaw = Math.cos(yaw), sp = Math.sin(pitch), cp = Math.cos(pitch);
        f[0] = (float) (-sy * cp); f[1] = (float) -sp; f[2] = (float) (-cyaw * cp);
        eye[0] = (float) (-f[0] * dist); eye[1] = (float) (atY - f[1] * dist); eye[2] = (float) (atZ - f[2] * dist);
        r[0] = (float) -cyaw; r[2] = (float) sy;
        u[0] = f[1] * r[2]; u[1] = f[2] * r[0] - f[0] * r[2]; u[2] = -f[1] * r[0];
    }

    private Camera(Camera o, float cx, float cy, float focal) {
        this.cx = cx; this.cy = cy; this.focal = focal;
        System.arraycopy(o.eye, 0, eye, 0, 3);
        System.arraycopy(o.f, 0, f, 0, 3);
        System.arraycopy(o.r, 0, r, 0, 3);
        System.arraycopy(o.u, 0, u, 0, 3);
    }

    /** The same view with everything moved by dx, dy and then scaled by k. */
    Camera shifted(float dx, float dy, float k) { return new Camera(this, (cx + dx) * k, (cy + dy) * k, focal * k); }

    /** Writes screen x, screen y and depth into out, starting at o. */
    void project(float x, float y, float z, float[] out, int o) {
        float dx = x - eye[0], dy = y - eye[1], dz = z - eye[2];
        float depth = Math.max(.05f, dx * f[0] + dy * f[1] + dz * f[2]), k = focal / depth;
        out[o] = cx + (dx * r[0] + dy * r[1] + dz * r[2]) * k;
        out[o + 1] = cy - (dx * u[0] + dy * u[1] + dz * u[2]) * k;
        out[o + 2] = depth;
    }
}

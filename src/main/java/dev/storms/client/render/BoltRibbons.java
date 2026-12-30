package dev.storms.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4fc;

/**
 * Draws a lightning channel as ribbons that always face the eye: a thin, blinding core and a
 * broad soft glow around it (the shader, core/bolt.fsh, shades them across). Both stay at least
 * a pixel or two wide however far away the bolt is, and branches taper as they die out.
 */
final class BoltRibbons {
    private BoltRibbons() {
    }

    /**
     * @param o where the shape's origin is, in the pose's frame
     * @param cos the shape is turned by this angle about the vertical (for crawlers)
     * @param eye the eye, in the pose's frame
     * @param brightness 0..1 how brightly it's lit now
     */
    static void emit(VertexConsumer out, Matrix4fc pose, BoltShape shape, double ox, double oy, double oz, double cos, double sin,
                     double eyeX, double eyeY, double eyeZ, float brightness) {
        if (brightness <= 0.01F) {
            return;
        }
        for (BoltShape.Channel ch : shape.channels()) {
            float[] p = ch.points();
            float s = ch.strength();
            int n = p.length / 3;
            boolean main = s >= 0.8F;
            for (int i = 0; i + 1 < n; i++) {
                int a = i * 3;
                int b = a + 3;
                double ax = ox + p[a] * cos - p[a + 2] * sin;
                double ay = oy + p[a + 1];
                double az = oz + p[a] * sin + p[a + 2] * cos;
                double bx = ox + p[b] * cos - p[b + 2] * sin;
                double by = oy + p[b + 1];
                double bz = oz + p[b] * sin + p[b + 2] * cos;
                double mx = (ax + bx) * 0.5 - eyeX;
                double my = (ay + by) * 0.5 - eyeY;
                double mz = (az + bz) * 0.5 - eyeZ;
                double dx = bx - ax;
                double dy = by - ay;
                double dz = bz - az;
                // Across the segment, square to the line of sight.
                double sx = dy * mz - dz * my;
                double sy = dz * mx - dx * mz;
                double sz = dx * my - dy * mx;
                double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
                if (sl < 1e-6) {
                    continue;
                }
                sx /= sl;
                sy /= sl;
                sz /= sl;
                double dist = Math.sqrt(mx * mx + my * my + mz * mz);
                double taper = main ? 1.0 - 0.25 * i / n : 1.0 - 0.75 * i / n;
                double core = Math.max((0.1 + 0.24 * s) * taper, dist * 0.0024) * (0.7 + 0.3 * brightness);
                double glow = Math.max((2.0 + 3.5 * s) * taper, dist * 0.02);
                float bright = brightness * s;
                ribbon(out, pose, ax, ay, az, bx, by, bz, sx * glow, sy * glow, sz * glow, 1.0F, bright * 0.6F);
                ribbon(out, pose, ax, ay, az, bx, by, bz, sx * core, sy * core, sz * core, 0.0F, bright);
            }
        }
    }

    private static void ribbon(VertexConsumer out, Matrix4fc pose, double ax, double ay, double az, double bx, double by, double bz,
                               double sx, double sy, double sz, float kind, float bright) {
        float c = Math.min(1.0F, bright);
        out.addVertex(pose, (float) (ax - sx), (float) (ay - sy), (float) (az - sz)).setUv(kind, 0.0F).setColor(c, c, c, 1.0F);
        out.addVertex(pose, (float) (ax + sx), (float) (ay + sy), (float) (az + sz)).setUv(kind, 1.0F).setColor(c, c, c, 1.0F);
        out.addVertex(pose, (float) (bx + sx), (float) (by + sy), (float) (bz + sz)).setUv(kind, 1.0F).setColor(c, c, c, 1.0F);
        out.addVertex(pose, (float) (bx - sx), (float) (by - sy), (float) (bz - sz)).setUv(kind, 0.0F).setColor(c, c, c, 1.0F);
    }
}

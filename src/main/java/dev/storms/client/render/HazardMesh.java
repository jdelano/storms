package dev.storms.client.render;

import dev.storms.client.ClientHazards;
import dev.storms.physics.Noise;
import dev.storms.sim.Meteor;
import dev.storms.sim.Sinkhole;
import dev.storms.sim.Slide;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Meteors, landslides, avalanches and sinkholes, drawn. A meteor comes in as a blinding head
 * trailing a glowing train of plasma and a long smoke trail that lingers and spreads; it strikes
 * in a fireball that rises into a column of dust and smoke with a billowing head, while a ring of
 * dust races out over the ground. A landslide rolls down under a churning cloud of brown dust, an
 * avalanche under a towering white powder cloud. A sinkhole's ground cracks before it gives way
 * ({@code lava.fsh}), and dust boils up out of it. All but the cracks use the fire pipeline.
 */
public final class HazardMesh {
    public static final int FIREBALL = 7;
    public static final int TRAIL = 8;
    /** The cracks in the ground over a sinkhole, in the lava pipeline. */
    public static final int CRACKS = 4;
    /** A landslide's or avalanche's moving mass, in the lava pipeline. */
    public static final int MASS = 5;
    private static final int MASS_ACROSS = 7;
    private final Drape drape = new Drape();
    private final double[] mx = new double[MASS_ACROSS];
    private final double[] my = new double[MASS_ACROSS];
    private final double[] mz = new double[MASS_ACROSS];
    private final double[] qx = new double[MASS_ACROSS];
    private final double[] qy = new double[MASS_ACROSS];
    private final double[] qz = new double[MASS_ACROSS];
    private static final int SMOKE_POINTS = 40;

    private final FireMesh smoke = new FireMesh();
    private final double[] rx = new double[SMOKE_POINTS + 1];
    private final double[] ry = new double[SMOKE_POINTS + 1];
    private final double[] rz = new double[SMOKE_POINTS + 1];
    private final double[] rw = new double[SMOKE_POINTS + 1];
    private final float[] ra = new float[SMOKE_POINTS + 1];

    /** Everything drawn in the fire pipeline. */
    void build(MeshBuffer out, ClientLevel level, double camX, double camY, double camZ, double partial) {
        for (Meteor m : ClientHazards.meteors()) {
            meteor(out, level, m, camX, camY, camZ, partial);
        }
        for (Slide s : ClientHazards.slides()) {
            slide(out, level, s, camX, camY, camZ, partial);
        }
        for (Sinkhole h : ClientHazards.sinkholes()) {
            holeDust(out, h, camX, camY, camZ, partial);
        }
    }

    /**
     * The moving mass of each landslide and avalanche, in the lava pipeline: a churning surface of
     * rubble or snow, thick and lumpy, riding down the slope over its last stretch of path.
     */
    void buildMasses(MeshBuffer out, ClientLevel level, double camX, double camY, double camZ, double partial) {
        drape.clear();
        for (Slide s : ClientHazards.slides()) {
            if (!s.moving() && s.stoppedFor > 20) {
                continue;
            }
            boolean snow = s.kind == Slide.Kind.AVALANCHE;
            double front = Math.min(s.count - 1, s.front + s.frontSpeed() * partial);
            double length = snow ? 30.0 : 18.0;
            double start = Math.max(0.0, front - length);
            float fade = s.moving() ? 1.0F : (float) Math.max(0.0, 1.0 - s.stoppedFor / 20.0);
            float speed = (float) Math.min(1.0, s.frontSpeed() / 4.0);
            float seed = (float) (Math.floorMod(s.seed, 900L) / 10.0);
            boolean have = false;
            double prevAlong = 0.0;
            float prevA = 0.0F;
            for (double along = start; along <= front + 1e-6; along += 0.5) {
                int i = Math.min(s.count - 1, (int) along);
                int j = Math.min(s.count - 1, i + 1);
                double f = along - i;
                double cx = Noise.lerp(f, s.xs[i], s.xs[j]);
                double cz = Noise.lerp(f, s.zs[i], s.zs[j]);
                double tx = s.xs[j] - s.xs[Math.max(0, i - 1)];
                double tz = s.zs[j] - s.zs[Math.max(0, i - 1)];
                double tl = Math.max(1e-3, Math.hypot(tx, tz));
                double nx = -tz / tl;
                double nz = tx / tl;
                double head = (along - start) / Math.max(1.0, front - start);
                double width = s.widths[i] * (0.55 + 0.45 * Math.sqrt(Math.min(1.0, (front - along) / 3.0 + 0.2)));
                double thick = (snow ? 1.2 : 0.9) * (0.4 + 0.8 * head) * Math.min(1.0, (front - along) / 2.0 + 0.3);
                float a = (float) (fade * Math.min(1.0, head * 4.0));
                for (int k = 0; k < MASS_ACROSS; k++) {
                    double o = (double) k / (MASS_ACROSS - 1) * 2.0 - 1.0;
                    double x = cx + nx * o * width * 0.5;
                    double z = cz + nz * o * width * 0.5;
                    mx[k] = x;
                    mz[k] = z;
                    my[k] = drape.height(level, x, z) + 0.05 + thick * (1.0 - o * o) * (0.75 + 0.5 * Noise.smooth2(s.seed, x / 2.0, z / 2.0));
                }
                if (have) {
                    for (int k = 0; k < MASS_ACROSS - 1; k++) {
                        float u0 = (float) k / (MASS_ACROSS - 1);
                        float u1 = (float) (k + 1) / (MASS_ACROSS - 1);
                        out.vertex(qx[k] - camX, qy[k] - camY, qz[k] - camZ, u0, prevAlong + seed, speed, 0, snow ? 1 : 0, prevA, 0, 1, 0, MASS, seed);
                        out.vertex(qx[k + 1] - camX, qy[k + 1] - camY, qz[k + 1] - camZ, u1, prevAlong + seed, speed, 0, snow ? 1 : 0, prevA, 0, 1, 0,
                            MASS, seed);
                        out.vertex(mx[k + 1] - camX, my[k + 1] - camY, mz[k + 1] - camZ, u1, along + seed, speed, 0, snow ? 1 : 0, a, 0, 1, 0, MASS, seed);
                        out.vertex(mx[k] - camX, my[k] - camY, mz[k] - camZ, u0, along + seed, speed, 0, snow ? 1 : 0, a, 0, 1, 0, MASS, seed);
                    }
                }
                System.arraycopy(mx, 0, qx, 0, MASS_ACROSS);
                System.arraycopy(my, 0, qy, 0, MASS_ACROSS);
                System.arraycopy(mz, 0, qz, 0, MASS_ACROSS);
                prevAlong = along;
                prevA = a;
                have = true;
            }
        }
    }

    /** The cracks over sinkholes, in the lava pipeline. */
    void buildCracks(MeshBuffer out, ClientLevel level, double camX, double camY, double camZ) {
        for (Sinkhole h : ClientHazards.sinkholes()) {
            double reach = h.crackReach();
            if (reach < 0.5 || h.phase() == Sinkhole.Phase.SETTLED) {
                continue;
            }
            int n = (int) Math.ceil(reach * 1.2);
            float seed = (float) (Math.floorMod(h.seed, 900L) / 10.0);
            float fade = h.phase() == Sinkhole.Phase.CRUMBLING ? (float) Math.max(0.0, 1.0 - h.sinceCollapse() / 300.0) : 1.0F;
            for (int dx = -n; dx < n; dx++) {
                for (int dz = -n; dz < n; dz++) {
                    if (dx * dx + dz * dz > n * n) {
                        continue;
                    }
                    int bx = (int) Math.floor(h.x) + dx;
                    int bz = (int) Math.floor(h.z) + dz;
                    int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                    if (Math.abs(top - h.surfaceY) > 8) {
                        continue;
                    }
                    double y = top + 0.02;
                    for (int c = 0; c < 4; c++) {
                        double x = bx + (c == 1 || c == 2 ? 1 : 0);
                        double z = bz + (c >= 2 ? 1 : 0);
                        out.vertex(x - camX, y - camY, z - camZ, x - h.x, z - h.z, (float) (reach / 32.0), 0, 0, fade, 0, 1, 0, CRACKS, seed);
                    }
                }
            }
        }
    }

    // ---- Meteors ------------------------------------------------------------------------------

    private void meteor(MeshBuffer out, ClientLevel level, Meteor m, double camX, double camY, double camZ, double partial) {
        double t = m.age + partial;
        if (t < 0) {
            return;
        }
        float seed = (float) (Math.floorMod(m.seed, 900L) / 10.0);
        double[] dir = m.direction();
        double fall = Math.min(t, Meteor.FALL_TICKS);
        double limit = skyLimit();
        // The smoke trail: left along the track behind it, spreading and fading as it lingers.
        int n = 0;
        for (int i = 0; i <= SMOKE_POINTS; i++) {
            double ti = fall * i / SMOKE_POINTS;
            double since = t - ti;
            double[] p = m.position(ti);
            double spread = 2.0 + 1.0 * m.size + since * (0.05 + 0.012 * m.size);
            rx[n] = p[0] + Noise.smooth(m.seed + 3, ti / 20.0) * since * 0.03;
            ry[n] = p[1] - since * 0.01;
            rz[n] = p[2] + Noise.smooth(m.seed + 5, ti / 20.0) * since * 0.03;
            rw[n] = spread;
            ra[n] = (float) (Math.min(1.0, since / 4.0) * Math.exp(-since / 500.0) * 0.85 * Math.min(1.0, ti / 15.0 + 0.35));
            n++;
        }
        if (n > 1) {
            pullIn(n, camX, camY, camZ, limit, 0.004);
            ribbon(out, n, FireMesh.SMOKE, 0.0F, 0.75F, seed, camX, camY, camZ);
        }
        if (t < Meteor.FALL_TICKS) {
            double[] head = m.position(t);
            // The plasma train, bright behind the head and fading.
            double len = Math.min(t * Meteor.SPEED, 120.0 + 90.0 * m.size);
            int k = 0;
            for (int i = 0; i <= 16; i++) {
                double back = len * i / 16.0;
                rx[k] = head[0] - dir[0] * back;
                ry[k] = head[1] - dir[1] * back;
                rz[k] = head[2] - dir[2] * back;
                rw[k] = (3.0 + 2.2 * m.size) * (1.0 - 0.7 * i / 16.0);
                ra[k] = 1.0F;
                k++;
            }
            pullIn(k, camX, camY, camZ, limit, 0.0035);
            trail(out, k, seed, camX, camY, camZ);
            // The head: a blinding fireball, never smaller than a spark to the eye.
            rx[0] = head[0];
            ry[0] = head[1];
            rz[0] = head[2];
            rw[0] = 14.0 + 10.0 * m.size;
            pullIn(1, camX, camY, camZ, limit, 0.032);
            FireMesh.sprite(out, rx[0], ry[0], rz[0], rw[0], 1.0F, 0.0F, 0.0F, 1.0F, FIREBALL, seed, camX, camY, camZ);
            return;
        }
        double since = t - Meteor.FALL_TICKS;
        double r = m.craterRadius();
        if (m.ocean) {
            // A great plume of steam and spray out of the sea.
            double height = Math.min(60.0 + 30.0 * m.size, since * (2.0 + m.size * 0.2));
            float fade = (float) Math.max(0.0, 1.0 - since / Meteor.AFTER_TICKS);
            smoke.plume(out, m.x, m.y, m.z, height, r * 0.6, r * 1.6, 1.0, 0.0, 0.1, FireMesh.STEAM, 0.3F, 0.0F, 0.95F * fade, m.seed,
                camX, camY, camZ);
        }
        if (since < 70.0) {
            // The fireball of the explosion.
            double fr = m.fireballRadius(since);
            float heat = (float) Math.max(0.0, 1.0 - since / 70.0);
            FireMesh.sprite(out, m.x, m.y + fr * 0.4 + since * 0.15, m.z, fr * 2.2, heat, 1.0F, 0.0F, (float) Math.min(1.0, heat * 1.5), FIREBALL,
                seed, camX, camY, camZ);
        }
        if (!m.ocean && m.size >= 1.0) {
            // A column of dust and smoke rising from the crater, its head billowing out.
            double height = Math.min(25.0 + 18.0 * m.size, since * (1.2 + 0.1 * m.size));
            float fade = (float) Math.max(0.0, 1.0 - since / Meteor.AFTER_TICKS);
            float glow = (float) Math.max(0.0, 1.0 - since / 120.0);
            smoke.plume(out, m.x, m.y, m.z, height, r * 0.7, r * 1.3, 1.0, 0.0, 0.08, FireMesh.SMOKE, glow, 0.5F, 0.92F * fade, m.seed,
                camX, camY, camZ);
            if (m.size >= 3.0 && height > 15.0) {
                int cap = 12;
                for (int i = 0; i < cap; i++) {
                    double a = Math.PI * 2.0 * i / cap + Noise.hash(m.seed, i) * 0.3;
                    double cr = r * (0.5 + 0.3 * Math.min(1.0, since / 200.0)) + since * 0.02;
                    double size = r * 0.8 + 6.0;
                    FireMesh.sprite(out, m.x + Math.cos(a) * cr, m.y + height + Noise.hash(m.seed, i + 50) * 4.0, m.z + Math.sin(a) * cr, size,
                        glow * 0.6F, 0.35F, 0.0F, 0.85F * fade, FireMesh.BILLOW, (float) (i * 7.3 % 90), camX, camY, camZ);
                }
            }
        }
        if (since < 90.0 && !m.ocean) {
            // The shock wave: a ring of dust racing out over the ground.
            double rr = Math.min(m.blastRadius() * 1.3, since * (5.0 + 0.6 * m.size)) + r * 0.6;
            float fade = (float) Math.max(0.0, 1.0 - since / 90.0) * 0.85F;
            int billows = 30;
            double size = 4.0 + 1.3 * m.size + since * 0.05;
            for (int i = 0; i < billows; i++) {
                double a = Math.PI * 2.0 * i / billows;
                double x = m.x + Math.cos(a) * rr;
                double z = m.z + Math.sin(a) * rr;
                double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z)) + size * 0.3;
                FireMesh.sprite(out, x, y, z, size, 0.0F, 0.3F, 0.0F, fade, FireMesh.BILLOW, (float) (i * 3.7 % 90), camX, camY, camZ);
            }
        }
    }

    /**
     * How far out things in the sky can be drawn: inside the far clip plane, which is only a few
     * times the render distance, while a meteor is first seen a thousand blocks off and more.
     */
    private static double skyLimit() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        double far = Math.max(mc.options.getEffectiveRenderDistance() * 16 * 4.0, mc.options.cloudRange().get() * 16.0);
        return far * 0.8;
    }

    /**
     * Brings the points in rx..rw that are beyond {@code limit} in along their lines of sight to it,
     * shrinking their widths by as much, so they look just the same but aren't clipped away; and
     * keeps every width at least {@code minAngle} radians across as seen from the eye.
     */
    private void pullIn(int n, double camX, double camY, double camZ, double limit, double minAngle) {
        for (int i = 0; i < n; i++) {
            double dx = rx[i] - camX;
            double dy = ry[i] - camY;
            double dz = rz[i] - camZ;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double f = d > limit ? limit / d : 1.0;
            rx[i] = camX + dx * f;
            ry[i] = camY + dy * f;
            rz[i] = camZ + dz * f;
            rw[i] = Math.max(rw[i] * f, d * f * minAngle);
        }
    }

    /** A ribbon of smoke along the points set up in rx..ra, facing the camera. */
    private void ribbon(MeshBuffer out, int n, int part, float burn, float pale, float seed, double camX, double camY, double camZ) {
        double prx = 0;
        double pry = 0;
        double prz = 0;
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - 1);
            int b = Math.min(n - 1, i + 1);
            double tx = rx[b] - rx[a];
            double ty = ry[b] - ry[a];
            double tz = rz[b] - rz[a];
            double vx = camX - rx[i];
            double vy = camY - ry[i];
            double vz = camZ - rz[i];
            double cx = ty * vz - tz * vy;
            double cy = tz * vx - tx * vz;
            double cz = tx * vy - ty * vx;
            double cl = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (cl < 1e-5) {
                cx = 1;
                cy = 0;
                cz = 0;
            } else {
                cx /= cl;
                cy /= cl;
                cz /= cl;
            }
            if (i > 0) {
                int j = i - 1;
                double v0 = 0.12 + 0.43 * j / (n - 1);
                double v1 = 0.12 + 0.43 * i / (n - 1);
                out.vertex(rx[j] - prx * rw[j] - camX, ry[j] - pry * rw[j] - camY, rz[j] - prz * rw[j] - camZ, 0, v0, burn, pale, 1, ra[j],
                    0, 1, 0, part, seed);
                out.vertex(rx[j] + prx * rw[j] - camX, ry[j] + pry * rw[j] - camY, rz[j] + prz * rw[j] - camZ, 1, v0, burn, pale, 1, ra[j],
                    0, 1, 0, part, seed);
                out.vertex(rx[i] + cx * rw[i] - camX, ry[i] + cy * rw[i] - camY, rz[i] + cz * rw[i] - camZ, 1, v1, burn, pale, 1, ra[i],
                    0, 1, 0, part, seed);
                out.vertex(rx[i] - cx * rw[i] - camX, ry[i] - cy * rw[i] - camY, rz[i] - cz * rw[i] - camZ, 0, v1, burn, pale, 1, ra[i],
                    0, 1, 0, part, seed);
            }
            prx = cx;
            pry = cy;
            prz = cz;
        }
    }

    /** The glowing plasma train behind a meteor's head: UV y runs from the head (0) to the tail (1). */
    private void trail(MeshBuffer out, int n, float seed, double camX, double camY, double camZ) {
        double prx = 0;
        double pry = 0;
        double prz = 0;
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - 1);
            int b = Math.min(n - 1, i + 1);
            double tx = rx[b] - rx[a];
            double ty = ry[b] - ry[a];
            double tz = rz[b] - rz[a];
            double vx = camX - rx[i];
            double vy = camY - ry[i];
            double vz = camZ - rz[i];
            double cx = ty * vz - tz * vy;
            double cy = tz * vx - tx * vz;
            double cz = tx * vy - ty * vx;
            double cl = Math.max(1e-5, Math.sqrt(cx * cx + cy * cy + cz * cz));
            cx /= cl;
            cy /= cl;
            cz /= cl;
            if (i > 0) {
                int j = i - 1;
                double v0 = (double) j / (n - 1);
                double v1 = (double) i / (n - 1);
                out.vertex(rx[j] - prx * rw[j] - camX, ry[j] - pry * rw[j] - camY, rz[j] - prz * rw[j] - camZ, 0, v0, 1, 0, 0, 1, 0, 1, 0, TRAIL, seed);
                out.vertex(rx[j] + prx * rw[j] - camX, ry[j] + pry * rw[j] - camY, rz[j] + prz * rw[j] - camZ, 1, v0, 1, 0, 0, 1, 0, 1, 0, TRAIL, seed);
                out.vertex(rx[i] + cx * rw[i] - camX, ry[i] + cy * rw[i] - camY, rz[i] + cz * rw[i] - camZ, 1, v1, 1, 0, 0, 1, 0, 1, 0, TRAIL, seed);
                out.vertex(rx[i] - cx * rw[i] - camX, ry[i] - cy * rw[i] - camY, rz[i] - cz * rw[i] - camZ, 0, v1, 1, 0, 0, 1, 0, 1, 0, TRAIL, seed);
            }
            prx = cx;
            pry = cy;
            prz = cz;
        }
    }

    // ---- Landslides and avalanches ------------------------------------------------------------------

    private static void slide(MeshBuffer out, ClientLevel level, Slide s, double camX, double camY, double camZ, double partial) {
        boolean snow = s.kind == Slide.Kind.AVALANCHE;
        double front = Math.min(s.count - 1, s.front + s.frontSpeed() * partial);
        float settle = (float) Math.max(0.0, 1.0 - (s.stoppedFor + partial) / 400.0);
        if (settle <= 0.0F) {
            return;
        }
        // The cloud rides on the moving mass: biggest at its head, trailing off behind.
        double length = snow ? 42.0 : 16.0;
        int billows = snow ? 56 : 28;
        for (int k = 0; k < billows; k++) {
            double h1 = Noise.hash(s.seed, k * 3) * 0.5 + 0.5;
            double h2 = Noise.hash(s.seed, k * 3 + 1);
            double h3 = Noise.hash(s.seed, k * 3 + 2) * 0.5 + 0.5;
            double along = front - h1 * Math.min(length, front);
            int i = Math.max(0, Math.min(s.count - 1, (int) along));
            int j = Math.min(s.count - 1, i + 1);
            double f = along - i;
            double cx = Noise.lerp(f, s.xs[i], s.xs[j]);
            double cz = Noise.lerp(f, s.zs[i], s.zs[j]);
            double tx = s.xs[j] - s.xs[Math.max(0, i - 1)];
            double tz = s.zs[j] - s.zs[Math.max(0, i - 1)];
            double tl = Math.max(1e-3, Math.hypot(tx, tz));
            double lateral = h2 * s.widths[i] * 0.5;
            double x = cx - tz / tl * lateral;
            double z = cz + tx / tl * lateral;
            double head = 1.0 - h1;
            double size = (snow ? 10.0 + s.width * 0.9 : 4.0 + s.width * 0.5) * (0.55 + 0.75 * head) * (0.8 + 0.4 * h3);
            if (!s.moving()) {
                size *= 1.0 + (s.stoppedFor + partial) / 200.0;
            }
            double ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            double y = ground + size * (snow ? 0.42 : 0.32) + (s.moving() ? 0.0 : (s.stoppedFor + partial) * 0.02);
            float opacity = (float) ((0.55 + 0.4 * head) * settle);
            FireMesh.sprite(out, x, y, z, size, 0.0F, snow ? 0.0F : 0.45F, snow ? 1.0F : 0.0F, opacity, FireMesh.BILLOW, (float) (k * 5.9 % 90),
                camX, camY, camZ);
        }
    }

    // ---- Sinkholes -----------------------------------------------------------------------------

    private static void holeDust(MeshBuffer out, Sinkhole h, double camX, double camY, double camZ, double partial) {
        double since = h.sinceCollapse() + partial;
        if (since < 0 || since > 320) {
            return;
        }
        float fade = (float) (Math.min(1.0, since / 10.0) * Math.max(0.0, 1.0 - since / 320.0));
        int billows = 8 + (int) h.radius;
        for (int k = 0; k < billows; k++) {
            double a = Noise.hash(h.seed, k) * Math.PI;
            double r = (Noise.hash(h.seed, k + 40) * 0.5 + 0.5) * h.radius * 0.8;
            double rise = since * (0.12 + 0.05 * (Noise.hash(h.seed, k + 80) * 0.5 + 0.5));
            double size = 4.0 + h.radius * 0.7 + since * 0.03;
            double y = h.surfaceY - h.depth * 0.6 + rise;
            FireMesh.sprite(out, h.x + Math.cos(a) * r, y, h.z + Math.sin(a) * r, size, 0.0F, 0.45F, 0.0F, 0.8F * fade, FireMesh.BILLOW,
                (float) (k * 4.1 % 90), camX, camY, camZ);
        }
    }
}

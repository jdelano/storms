package dev.storms.client.render;

import dev.storms.client.ClientLeaks;
import dev.storms.network.LeakPayload;
import net.minecraft.core.BlockPos;

/**
 * Water forcing its way through a wall, as it does in the films just before the wall goes: jets
 * spraying out of the cracks between its blocks on the dry side, as fast as the depth of water
 * behind drives them (√(2gh)), arcing down, with mist hanging round them; and when a block gives
 * way, a burst. Each jet is worked out from the time, so they stream smoothly without particles.
 */
final class LeakMesh {
    /** Water spray, in the fire pipeline's shader. */
    static final int SPRAY = 10;
    private static final double GRAVITY = 0.04;
    private int quads;

    int quads() {
        return quads;
    }

    void build(MeshBuffer out, double seconds, double camX, double camY, double camZ) {
        quads = 0;
        double ticks = seconds * 20.0;
        for (LeakPayload.Leak l : ClientLeaks.leaks()) {
            int bx = BlockPos.getX(l.pos());
            int by = BlockPos.getY(l.pos());
            int bz = BlockPos.getZ(l.pos());
            double dx = bx + 0.5 - camX;
            double dy = by + 0.5 - camY;
            double dz = bz + 0.5 - camZ;
            if (dx * dx + dy * dy + dz * dz > 110.0 * 110.0) {
                continue;
            }
            boolean burst = l.force() > 1.5F;
            double force = Math.min(1.0, l.force());
            int jets = burst ? 28 : (int) (3 + 13 * force);
            // The jets come out as fast as the water behind drives them.
            double head = Math.max(1.0, l.head());
            double v0 = Math.min(0.9, Math.sqrt(2.0 * 9.81 * head) / 20.0) * (burst ? 1.25 : 0.6 + 0.5 * force);
            double ox = l.dirX();
            double oz = l.dirZ();
            double tx = -oz;
            double tz = ox;
            float seed = (float) (Math.floorMod(l.pos() * 31L, 97L) / 10.0);
            for (int k = 0; k < jets; k++) {
                double life = 14.0 + 10.0 * rnd(l.pos(), k, 1);
                double cycle = ticks / life + rnd(l.pos(), k, 2);
                long round = (long) Math.floor(cycle);
                double t = (cycle - round) * life;
                long key = l.pos() ^ round * 0x9E3779B97F4A7C15L;
                // Out of a crack: a seam up the side of the block or along its top or bottom.
                double along;
                double up;
                double r = rnd(key, k, 3);
                if (r < 0.5) {
                    along = rnd(key, k, 4) < 0.5 ? -0.5 : 0.5;
                    up = rnd(key, k, 5);
                } else {
                    along = rnd(key, k, 4) - 0.5;
                    up = rnd(key, k, 5) < 0.5 ? 0.0 : 1.0;
                }
                double sx = bx + 0.5 + ox * 0.52 + tx * along;
                double sy = by + up;
                double sz = bz + 0.5 + oz * 0.52 + tz * along;
                double speed = v0 * (0.65 + 0.5 * rnd(key, k, 6));
                double spread = (rnd(key, k, 7) - 0.5) * (burst ? 0.9 : 0.35);
                double lift = (rnd(key, k, 8) - 0.35) * (burst ? 0.5 : 0.2);
                double vx = (ox + tx * spread) * speed;
                double vz = (oz + tz * spread) * speed;
                double vy = lift * speed;
                double x = sx + vx * t;
                double y = sy + vy * t - 0.5 * GRAVITY * t * t;
                double z = sz + vz * t;
                if (y < by - 6.0) {
                    continue;
                }
                double fall = vy - GRAVITY * t;
                double blur = 1.6;
                double w = (burst ? 0.18 + 0.3 * rnd(key, k, 9) : 0.06 + 0.12 * rnd(key, k, 9)) * (1.0 + t / life);
                FireMesh.streak(out, x, y, z, vx * blur, fall * blur, vz * blur, w, 1.0F, 0.0F, (float) (0.9 - 0.5 * t / life), SPRAY, seed,
                    camX, camY, camZ);
                quads++;
            }
            // Mist hanging off the face.
            double mist = burst ? 3.5 : 1.2 + 1.2 * force;
            FireMesh.sprite(out, bx + 0.5 + ox * (0.6 + mist * 0.4), by + 0.5, bz + 0.5 + oz * (0.6 + mist * 0.4), mist, 1.0F, 0.0F, 1.0F,
                (float) (burst ? 0.9 : 0.35 + 0.4 * force), SPRAY, seed, camX, camY, camZ);
            quads++;
        }
    }

    private static double rnd(long seed, int k, int j) {
        long z = seed * 0x9E3779B97F4A7C15L + k * 0xBF58476D1CE4E5B9L + j * 0x94D049BB133111EBL;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (z >>> 11) * 0x1.0p-53;
    }
}

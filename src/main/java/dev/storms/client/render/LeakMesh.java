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

    void build(MeshBuffer out, net.minecraft.client.multiplayer.ClientLevel level, double seconds, double camX, double camY, double camZ) {
        quads = 0;
        double ticks = seconds * 20.0;
        BlockPos.MutableBlockPos open = new BlockPos.MutableBlockPos();
        for (LeakPayload.Leak l : ClientLeaks.leaks()) {
            int bx = BlockPos.getX(l.pos());
            int by = BlockPos.getY(l.pos());
            int bz = BlockPos.getZ(l.pos());
            double dx = bx + 0.5 - camX;
            double dy = by + 0.5 - camY;
            double dz = bz + 0.5 - camZ;
            if (dx * dx + dy * dy + dz * dz > 80.0 * 80.0) {
                continue;
            }
            // The water only sprays out where the dry side is open air.
            open.set(bx + l.dirX(), by, bz + l.dirZ());
            if (!level.getBlockState(open).isAir()) {
                continue;
            }
            // How far down it can fall before it hits the ground on the dry side.
            int drop = 0;
            while (drop < 4) {
                open.set(bx + l.dirX(), by - drop - 1, bz + l.dirZ());
                if (!level.getBlockState(open).isAir()) {
                    break;
                }
                drop++;
            }
            boolean burst = l.force() > 1.5F;
            double force = Math.min(1.0, l.force());
            int jets = burst ? 24 : (int) (3 + 11 * force);
            // Forced through narrow cracks, the jets come out slower than the head behind would
            // drive free water, and no faster than a fire hose.
            double head = Math.max(1.0, l.head());
            double v0 = Math.min(burst ? 0.5 : 0.38, 0.45 * Math.sqrt(2.0 * 9.81 * head) / 20.0) * (burst ? 1.0 : 0.6 + 0.4 * force);
            double ox = l.dirX();
            double oz = l.dirZ();
            double tx = -oz;
            double tz = ox;
            float seed = (float) (Math.floorMod(l.pos() * 31L, 97L) / 10.0);
            for (int k = 0; k < jets; k++) {
                // Out of a crack: a seam up the side of the block or along its top or bottom.
                double along;
                double up;
                long base = l.pos() * 131L + k;
                double r = rnd(base, k, 3);
                if (r < 0.5) {
                    along = rnd(base, k, 4) < 0.5 ? -0.5 : 0.5;
                    up = rnd(base, k, 5);
                } else {
                    along = rnd(base, k, 4) - 0.5;
                    up = rnd(base, k, 5) < 0.5 ? 0.05 : 0.95;
                }
                double speed = v0 * (0.6 + 0.5 * rnd(base, k, 6));
                double spread = (rnd(base, k, 7) - 0.5) * (burst ? 0.8 : 0.3);
                double vy = (rnd(base, k, 8) - 0.6) * (burst ? 0.3 : 0.12) * speed;
                // Its flight: from the crack down to the ground on the dry side.
                double fallTo = up + drop + 0.05;
                double life = (vy + Math.sqrt(vy * vy + 2.0 * GRAVITY * fallTo)) / GRAVITY;
                life = Math.max(3.0, life);
                double cycle = ticks / life + rnd(base, k, 2);
                double t = (cycle - Math.floor(cycle)) * life;
                double vx = (ox + tx * spread) * speed;
                double vz = (oz + tz * spread) * speed;
                double x = bx + 0.5 + ox * 0.52 + tx * along + vx * t;
                double y = by + up + vy * t - 0.5 * GRAVITY * t * t;
                double z = bz + 0.5 + oz * 0.52 + tz * along + vz * t;
                double fall = vy - GRAVITY * t;
                double blur = 1.4;
                double w = (burst ? 0.15 + 0.22 * rnd(base, k, 9) : 0.05 + 0.09 * rnd(base, k, 9)) * (1.0 + 0.6 * t / life);
                FireMesh.streak(out, x, y, z, vx * blur, fall * blur, vz * blur, w, 1.0F, 0.0F, (float) (0.9 - 0.4 * t / life), SPRAY, seed,
                    camX, camY, camZ);
                quads++;
            }
            // Mist hanging off the face, and where the jets land.
            double mist = burst ? 2.4 : 0.9 + 0.8 * force;
            double reach = v0 * Math.sqrt(2.0 * (drop + 0.5) / GRAVITY);
            FireMesh.sprite(out, bx + 0.5 + ox * (0.55 + mist * 0.35), by + 0.5, bz + 0.5 + oz * (0.55 + mist * 0.35), mist, 1.0F, 0.0F, 1.0F,
                (float) (burst ? 0.8 : 0.3 + 0.35 * force), SPRAY, seed, camX, camY, camZ);
            FireMesh.sprite(out, bx + 0.5 + ox * (0.5 + reach), by - drop + 0.3, bz + 0.5 + oz * (0.5 + reach), mist * 0.9, 1.0F, 0.0F, 1.0F,
                (float) (burst ? 0.6 : 0.2 + 0.25 * force), SPRAY, seed + 1.0F, camX, camY, camZ);
            quads += 2;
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

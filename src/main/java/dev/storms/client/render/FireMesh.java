package dev.storms.client.render;

import dev.storms.client.ClientFires;
import dev.storms.network.FireSyncPayload;
import dev.storms.sim.Wildfire;
import java.util.HashMap;
import java.util.Map;

/**
 * A wildfire, drawn: sheets of flame along the burning ground, standing taller where the crowns
 * of trees burn, leaning before the wind, with a glow on the ground beneath; a column of smoke
 * boiling up from each stretch of the front and bending over downwind; and where rain has put the
 * fire out, great white-grey plumes of steam and smoke rising straight up, spreading aloft into a
 * cloud of ash over the burn. The shader ({@code fire.fsh}) draws the flames and the billowing.
 */
public final class FireMesh {
    public static final int FLAME = 0;
    public static final int SMOKE = 1;
    public static final int STEAM = 2;
    public static final int ASH_CLOUD = 3;
    public static final int GLOW = 4;
    public static final int BILLOW = 5;
    /** The fire's light in the smoke over it. */
    public static final int HAZE = 6;
    /** Incandescent lava, spatter or a bomb, blurred into a streak along its flight (or, colour b 1, the glow around a fountain). */
    public static final int SPATTER = 9;
    /** Smoke columns rise from patches of the front this many cells across. */
    private static final int PLUME_CELLS = 4;
    private static final int SEGMENTS = 9;

    private final Map<Long, double[]> plumes = new HashMap<>();
    private final Map<Long, double[]> steam = new HashMap<>();
    private final double[] px = new double[SEGMENTS + 1];
    private final double[] py = new double[SEGMENTS + 1];
    private final double[] pz = new double[SEGMENTS + 1];

    void build(MeshBuffer out, double camX, double camY, double camZ, double partial, double range) {
        for (FireSyncPayload.Fire f : ClientFires.fires()) {
            double ws = Math.hypot(f.windX(), f.windZ());
            double wx = ws > 0.1 ? f.windX() / ws : 1.0;
            double wz = ws > 0.1 ? f.windZ() / ws : 0.0;
            plumes.clear();
            steam.clear();
            double burnSum = 0.0;
            double smokeSum = 0.0;
            double sx = 0.0;
            double sz = 0.0;
            double sy = 0.0;
            for (FireSyncPayload.Cell c : f.cells()) {
                double x = (c.cx() + 0.5) * Wildfire.CELL;
                double z = (c.cz() + 0.5) * Wildfire.CELL;
                double d = Math.hypot(x - camX, z - camZ);
                float strength = Math.max(c.heat(), c.smoke());
                sx += x * strength;
                sz += z * strength;
                sy += c.top() * strength;
                burnSum += c.heat();
                smokeSum += c.smoke();
                long bin = Wildfire.key(Math.floorDiv(c.cx(), PLUME_CELLS), Math.floorDiv(c.cz(), PLUME_CELLS));
                if (c.heat() > 0.0F) {
                    if (d < range) {
                        flames(out, c, x, z, d, camX, camY, camZ, wx, wz, ws, ClientFires.grown(c.cx(), c.cz(), partial));
                    }
                    accumulate(plumes, bin, x, z, c.top(), c.heat() * (0.6 + c.crown()));
                } else if (c.smoke() > 0.0F) {
                    accumulate(steam, bin, x, z, c.top(), c.smoke());
                }
            }
            for (Map.Entry<Long, double[]> e : plumes.entrySet()) {
                double[] p = e.getValue();
                double w = p[3];
                double x = p[0] / w;
                double z = p[1] / w;
                if (Math.hypot(x - camX, z - camZ) > range * 1.6) {
                    continue;
                }
                double power = Math.min(1.0, w / 5.0);
                long seed = e.getKey();
                // The glow of this stretch of the front in the smoke over it.
                double hs = 22.0 + 30.0 * power;
                sprite(out, x, p[2] / w + hs * 0.32, z, hs, (float) (0.5 + 0.5 * power), 0.0F, 0.0F, 0.85F, HAZE,
                    (float) Math.floorMod(seed * 31L, 900L) / 10.0F, camX, camY, camZ);
                double height = 26.0 + 40.0 * power;
                plume(out, x, p[2] / w + 1.0, z, height, 4.0 + 3.0 * power, 18.0 + 22.0 * power, wx, wz,
                    0.45 + Math.min(1.6, ws / 7.0), SMOKE, (float) power, 0.0F, 0.9F, seed, camX, camY, camZ);
                plume(out, x + wz * 3.0, p[2] / w + 4.0, z - wx * 3.0, height * 0.8, 3.0 + 2.0 * power, 14.0 + 16.0 * power, wx, wz,
                    0.4 + Math.min(1.6, ws / 7.0), SMOKE, (float) power, 0.0F, 0.75F, seed * 31 + 7, camX, camY, camZ);
            }
            for (Map.Entry<Long, double[]> e : steam.entrySet()) {
                double[] p = e.getValue();
                double w = p[3];
                double x = p[0] / w;
                double z = p[1] / w;
                if (Math.hypot(x - camX, z - camZ) > range * 1.8) {
                    continue;
                }
                double power = Math.min(1.0, w / 4.0);
                long seed = e.getKey();
                // Steam and smoke from a soaked fire rise in great billows, standing straighter
                // than a fire's smoke for the rain and the heat beneath, and spreading out aloft.
                double height = 70.0 + 120.0 * power;
                plume(out, x, p[2] / w, z, height, 9.0 + 6.0 * power, 44.0 + 66.0 * power, wx, wz, 0.25 + Math.min(0.8, ws / 14.0),
                    STEAM, (float) power, 0.0F, 0.97F, seed, camX, camY, camZ);
                plume(out, x - wz * 6.0, p[2] / w, z + wx * 6.0, height * 0.7, 7.0 + 4.0 * power, 30.0 + 40.0 * power, wx, wz,
                    0.3 + Math.min(0.8, ws / 14.0), SMOKE, (float) power * 0.3F, 0.0F, 0.9F, seed * 17 + 3, camX, camY, camZ);
            }
            if (burnSum > 6.0) {
                // The whole fire lighting up the pall of smoke over it, seen from afar.
                double gx = sx / Math.max(1e-3, burnSum + smokeSum);
                double gz = sz / Math.max(1e-3, burnSum + smokeSum);
                double gy = sy / Math.max(1e-3, burnSum + smokeSum);
                double extent = Math.sqrt(f.cells().size()) * Wildfire.CELL;
                double size = 50.0 + extent * 1.6;
                sprite(out, gx + wx * extent * 0.2, gy + size * 0.28, gz + wz * extent * 0.2, size, (float) Math.min(1.0, burnSum / 60.0),
                    0.0F, 0.0F, 0.9F, HAZE, (float) (f.id() * 7 % 90), camX, camY, camZ);
            }
            double total = burnSum + smokeSum * 2.0;
            if (total > 12.0) {
                // The cloud of smoke and ash that spreads over a big fire, or over one rain is putting out.
                double cx = sx / Math.max(1e-3, burnSum + smokeSum);
                double cz = sz / Math.max(1e-3, burnSum + smokeSum);
                double top = sy / Math.max(1e-3, burnSum + smokeSum);
                double size = 50.0 + Math.min(160.0, Math.sqrt(f.cells().size()) * Wildfire.CELL * 1.2);
                float pale = (float) Math.min(1.0, smokeSum / Math.max(1e-3, burnSum + smokeSum));
                float opacity = (float) Math.min(0.92, (total - 12.0) / 30.0 + 0.3);
                double drift = 30.0 + 10.0 * Math.min(4.0, ws / 4.0);
                for (int layer = 0; layer < 3; layer++) {
                    double y = top + 62.0 + layer * 9.0 + 25.0 * pale;
                    double s = size * (1.0 - 0.15 * layer);
                    deck(out, cx + wx * drift * (1 + layer * 0.3), y, cz + wz * drift * (1 + layer * 0.3), s, layer * 1.1 + f.seed() % 7,
                        pale, opacity * (layer == 0 ? 1.0F : 0.7F), f.id() * 13 + layer, camX, camY, camZ);
                }
            }
        }
    }

    private static void accumulate(Map<Long, double[]> bins, long bin, double x, double z, double top, double weight) {
        double[] p = bins.computeIfAbsent(bin, k -> new double[4]);
        p[0] += x * weight;
        p[1] += z * weight;
        p[2] += top * weight;
        p[3] += weight;
    }

    /**
     * Flames over a burning cell: many single flames facing the camera, of different heights,
     * leaning downwind, low ones in the grass and tall ones up in burning crowns, and the glow
     * beneath them.
     */
    private void flames(MeshBuffer out, FireSyncPayload.Cell c, double x, double z, double dist, double camX, double camY, double camZ,
                        double wx, double wz, double ws, float grown) {
        int count = dist < 48.0 ? 7 : dist < 110.0 ? 4 : 2;
        long h = hash(c.cx(), c.cz());
        float heat = c.heat() * grown;
        // Grass flames stand a couple of blocks high; burning crowns tower over the trees.
        double grass = 1.6 + 1.8 * heat;
        double crownTall = (6.0 + 9.0 * c.crown()) * (0.4 + 0.6 * heat);
        double lean = Math.min(0.85, ws / 12.0);
        for (int i = 0; i < count; i++) {
            long hi = h * 6364136223846793005L + i * 1442695040888963407L;
            double ox = ((hi >>> 8) & 1023) / 1023.0 - 0.5;
            double oz = ((hi >>> 20) & 1023) / 1023.0 - 0.5;
            double vary = 0.55 + 0.75 * (((hi >>> 32) & 1023) / 1023.0);
            boolean crown = c.crown() > 0.15 && (i % 2 == 1 || ((hi >>> 44) & 3) == 0);
            double fx = x + ox * Wildfire.CELL;
            double fz = z + oz * Wildfire.CELL;
            double height = (crown ? crownTall : grass) * vary * (count <= 2 ? 1.25 : 1.0);
            if (height < 0.4) {
                continue;
            }
            double width = Math.max(1.0, height * (0.38 + 0.22 * (((hi >>> 50) & 255) / 255.0))) * (count <= 2 ? 1.6 : 1.0);
            double baseY = c.top() - 0.25 + (crown ? 1.5 + 3.0 * c.crown() * (((hi >>> 12) & 255) / 255.0) : 0.0);
            double tx = fx - camX;
            double tz = fz - camZ;
            double len = Math.max(1e-3, Math.hypot(tx, tz));
            double rx = -tz / len * width * 0.5;
            double rz = tx / len * width * 0.5;
            double topX = fx + wx * lean * height;
            double topZ = fz + wz * lean * height;
            float seed = (float) ((hi >>> 40) & 1023) / 10.0F;
            float aspect = (float) (width / height);
            out.vertex(fx - rx - camX, baseY - camY, fz - rz - camZ, 0, 0, heat, c.crown(), aspect, grown, 0, 1, 0, FLAME, seed);
            out.vertex(fx + rx - camX, baseY - camY, fz + rz - camZ, 1, 0, heat, c.crown(), aspect, grown, 0, 1, 0, FLAME, seed);
            out.vertex(topX + rx - camX, baseY + height - camY, topZ + rz - camZ, 1, 1, heat, c.crown(), aspect, grown, 0, 1, 0, FLAME, seed);
            out.vertex(topX - rx - camX, baseY + height - camY, topZ - rz - camZ, 0, 1, heat, c.crown(), aspect, grown, 0, 1, 0, FLAME, seed);
        }
        if (dist < 110.0) {
            double g = Wildfire.CELL * (1.1 + 0.6 * c.crown());
            double y = c.top() + 0.06 - camY;
            float seed = (float) (h & 1023) / 10.0F;
            out.vertex(x - g - camX, y, z - g - camZ, 0, 0, heat, c.crown(), 0, grown, 0, 1, 0, GLOW, seed);
            out.vertex(x + g - camX, y, z - g - camZ, 1, 0, heat, c.crown(), 0, grown, 0, 1, 0, GLOW, seed);
            out.vertex(x + g - camX, y, z + g - camZ, 1, 1, heat, c.crown(), 0, grown, 0, 1, 0, GLOW, seed);
            out.vertex(x - g - camX, y, z + g - camZ, 0, 1, heat, c.crown(), 0, grown, 0, 1, 0, GLOW, seed);
        }
    }

    /**
     * A column of smoke or steam: a ribbon facing the camera that rises from the ground, widens
     * as it climbs and bends over downwind ({@code bend}: how far, per block of height, at the
     * top).
     */
    void plume(MeshBuffer out, double x, double y, double z, double height, double baseWidth, double topWidth, double wx, double wz,
                       double bend, int part, float burn, float pale, float opacity, long seed, double camX, double camY, double camZ) {
        for (int i = 0; i <= SEGMENTS; i++) {
            double s = (double) i / SEGMENTS;
            double drift = bend * height * Math.pow(s, 1.7) * 0.9;
            px[i] = x + wx * drift;
            py[i] = y + height * s;
            pz[i] = z + wz * drift;
        }
        float sd = (float) (Math.floorMod(seed * 2654435761L, 1024L) / 10.0);
        double prevRx = 0;
        double prevRy = 0;
        double prevRz = 0;
        for (int i = 0; i <= SEGMENTS; i++) {
            int a = Math.max(0, i - 1);
            int b = Math.min(SEGMENTS, i + 1);
            double tx = px[b] - px[a];
            double ty = py[b] - py[a];
            double tz = pz[b] - pz[a];
            double vx = camX - px[i];
            double vy = camY - py[i];
            double vz = camZ - pz[i];
            double rx = ty * vz - tz * vy;
            double ry = tz * vx - tx * vz;
            double rz = tx * vy - ty * vx;
            double rl = Math.sqrt(rx * rx + ry * ry + rz * rz);
            if (rl < 1e-4) {
                rx = 1;
                ry = 0;
                rz = 0;
            } else {
                rx /= rl;
                ry /= rl;
                rz /= rl;
            }
            double s = (double) i / SEGMENTS;
            double w = 0.5 * (baseWidth + (topWidth - baseWidth) * Math.pow(s, 0.8));
            if (i > 0) {
                double s0 = (double) (i - 1) / SEGMENTS;
                double w0 = 0.5 * (baseWidth + (topWidth - baseWidth) * Math.pow(s0, 0.8));
                int j = i - 1;
                out.vertex(px[j] - prevRx * w0 - camX, py[j] - prevRy * w0 - camY, pz[j] - prevRz * w0 - camZ, 0, s0,
                    burn, pale, 0, opacity, 0, 1, 0, part, sd);
                out.vertex(px[j] + prevRx * w0 - camX, py[j] + prevRy * w0 - camY, pz[j] + prevRz * w0 - camZ, 1, s0,
                    burn, pale, 0, opacity, 0, 1, 0, part, sd);
                out.vertex(px[i] + rx * w - camX, py[i] + ry * w - camY, pz[i] + rz * w - camZ, 1, s,
                    burn, pale, 0, opacity, 0, 1, 0, part, sd);
                out.vertex(px[i] - rx * w - camX, py[i] - ry * w - camY, pz[i] - rz * w - camZ, 0, s,
                    burn, pale, 0, opacity, 0, 1, 0, part, sd);
            }
            prevRx = rx;
            prevRy = ry;
            prevRz = rz;
        }
    }

    /** A spreading deck of smoke and ash aloft: a big horizontal patch, billowing in the shader. */
    static void deck(MeshBuffer out, double x, double y, double z, double size, double turn, float pale, float opacity, long seed,
                             double camX, double camY, double camZ) {
        double c = Math.cos(turn) * size;
        double s = Math.sin(turn) * size;
        float sd = (float) (Math.floorMod(seed * 2654435761L, 1024L) / 10.0);
        out.vertex(x - c + s - camX, y - camY, z - s - c - camZ, 0, 0, 0, pale, 0, opacity, 0, -1, 0, ASH_CLOUD, sd);
        out.vertex(x + c + s - camX, y - camY, z + s - c - camZ, 1, 0, 0, pale, 0, opacity, 0, -1, 0, ASH_CLOUD, sd);
        out.vertex(x + c - s - camX, y - camY, z + s + c - camZ, 1, 1, 0, pale, 0, opacity, 0, -1, 0, ASH_CLOUD, sd);
        out.vertex(x - c - s - camX, y - camY, z - s + c - camZ, 0, 1, 0, pale, 0, opacity, 0, -1, 0, ASH_CLOUD, sd);
    }

    /** A square facing the camera head on: a puff, a glow. UV y runs down it, 0 at the top. */
    static void sprite(MeshBuffer out, double x, double y, double z, double size, float r, float g, float b, float a, int part, float seed,
                       double camX, double camY, double camZ) {
        double dx = x - camX;
        double dy = y - camY;
        double dz = z - camZ;
        double len = Math.max(1e-3, Math.sqrt(dx * dx + dy * dy + dz * dz));
        dx /= len;
        dy /= len;
        dz /= len;
        double rx = -dz;
        double rz = dx;
        double rl = Math.max(1e-3, Math.hypot(rx, rz));
        rx /= rl;
        rz /= rl;
        double ux = dy * rz;
        double uy = dz * rx - dx * rz;
        double uz = -dy * rx;
        double h = size * 0.5;
        out.vertex(x - rx * h - ux * h - camX, y - uy * h - camY, z - rz * h - uz * h - camZ, 0, 1, r, g, b, a, 0, 1, 0, part, seed);
        out.vertex(x + rx * h - ux * h - camX, y - uy * h - camY, z + rz * h - uz * h - camZ, 1, 1, r, g, b, a, 0, 1, 0, part, seed);
        out.vertex(x + rx * h + ux * h - camX, y + uy * h - camY, z + rz * h + uz * h - camZ, 1, 0, r, g, b, a, 0, 1, 0, part, seed);
        out.vertex(x - rx * h + ux * h - camX, y + uy * h - camY, z - rz * h + uz * h - camZ, 0, 0, r, g, b, a, 0, 1, 0, part, seed);
    }

    /**
     * A sheet facing the eye, drawn out from a head at (x, y, z) back along (dx, dy, dz): a glowing
     * clot blurred along its flight. UV x runs across it, y from the head's front (0) to the tail
     * (1); colour b carries the share of its length the round head takes.
     */
    static void streak(MeshBuffer out, double x, double y, double z, double dx, double dy, double dz, double width, float r, float g, float a,
                       int part, float seed, double camX, double camY, double camZ) {
        double hw = width * 0.5;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double tx = camX - x;
        double ty = camY - y;
        double tz = camZ - z;
        double ax = len > 1e-4 ? dx / len : 0.0;
        double ay = len > 1e-4 ? dy / len : 1.0;
        double az = len > 1e-4 ? dz / len : 0.0;
        double sx = ay * tz - az * ty;
        double sy = az * tx - ax * tz;
        double sz = ax * ty - ay * tx;
        double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
        double tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
        if (sl < 1e-3 * tl || len < 1e-4) {
            // Coming straight at the eye (or not moving): only its round head shows.
            sprite(out, x, y, z, width, r, g, 0.97F, a, part, seed, camX, camY, camZ);
            return;
        }
        sx = sx / sl * hw;
        sy = sy / sl * hw;
        sz = sz / sl * hw;
        double total = len + width;
        float head = (float) Math.min(0.97, width / total);
        double fx = x + ax * hw;
        double fy = y + ay * hw;
        double fz = z + az * hw;
        double bx = fx - ax * total;
        double by = fy - ay * total;
        double bz = fz - az * total;
        out.vertex(fx - sx - camX, fy - sy - camY, fz - sz - camZ, 0, 0, r, g, head, a, 0, 1, 0, part, seed);
        out.vertex(fx + sx - camX, fy + sy - camY, fz + sz - camZ, 1, 0, r, g, head, a, 0, 1, 0, part, seed);
        out.vertex(bx + sx - camX, by + sy - camY, bz + sz - camZ, 1, 1, r, g, head, a, 0, 1, 0, part, seed);
        out.vertex(bx - sx - camX, by - sy - camY, bz - sz - camZ, 0, 1, r, g, head, a, 0, 1, 0, part, seed);
    }

    private static long hash(int cx, int cz) {
        long h = cx * 0x9E3779B97F4A7C15L ^ cz * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        return h ^ (h >>> 32);
    }
}

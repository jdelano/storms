package dev.storms.client.render;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.RandomSource;

/**
 * The path of a lightning channel: a main stroke made jagged at every scale by repeated
 * midpoint displacement, with branches forking off it that wander outward and down and die out
 * in mid-air, some forking again. Points are relative to where the bolt strikes.
 */
public final class BoltShape {
    /** One channel: its points {x, y, z, ...} and how bright and thick it is (1 for the main stroke). */
    public record Channel(float[] points, float strength) {
    }

    private final List<Channel> channels = new ArrayList<>();

    public List<Channel> channels() {
        return channels;
    }

    /**
     * A cloud-to-ground stroke from the cloud base {@code height} blocks above the strike point,
     * leaning a little as real strokes do, branching on the way down.
     */
    public static BoltShape strike(long seed, double height) {
        RandomSource r = RandomSource.create(seed);
        BoltShape shape = new BoltShape();
        double lean = height * (0.06 + 0.16 * r.nextDouble());
        double dir = r.nextDouble() * Math.PI * 2.0;
        float[] main = path(r, Math.cos(dir) * lean, height, Math.sin(dir) * lean, 0.0, 0.0, 0.0, 0.22, 7, 0.35);
        shape.channels.add(new Channel(main, 1.0F));
        int n = main.length / 3;
        for (int i = 6; i < n * 0.78; i++) {
            if (r.nextDouble() > 0.075) {
                continue;
            }
            float strength = (float) (0.32 + 0.3 * r.nextDouble());
            float[] branch = branch(r, main, i, height, 0.14 + 0.32 * r.nextDouble(), 5);
            shape.channels.add(new Channel(branch, strength));
            // Some branches fork again.
            int bn = branch.length / 3;
            if (bn > 6 && r.nextDouble() < 0.4) {
                int at = 2 + r.nextInt(bn - 4);
                shape.channels.add(new Channel(branch(r, branch, at, height, 0.08 + 0.15 * r.nextDouble(), 4), strength * 0.55F));
            }
        }
        return shape;
    }

    /**
     * A crawler: lightning running along the underside of the cloud for {@code length} blocks,
     * mostly level, branching sideways as it goes. It runs along +x; the caller turns it.
     */
    public static BoltShape crawler(long seed, double length) {
        RandomSource r = RandomSource.create(seed);
        BoltShape shape = new BoltShape();
        float[] main = path(r, 0.0, 0.0, 0.0, length, (r.nextDouble() - 0.5) * 0.1 * length, (r.nextDouble() - 0.5) * 0.3 * length,
            0.2, 7, 1.6);
        shape.channels.add(new Channel(main, 0.85F));
        int n = main.length / 3;
        for (int i = 4; i < n - 4; i++) {
            if (r.nextDouble() > 0.06) {
                continue;
            }
            int b = i * 3;
            double side = (r.nextBoolean() ? 1.0 : -1.0) * length * (0.08 + 0.25 * r.nextDouble());
            double fwd = length * (0.04 + 0.12 * r.nextDouble());
            float[] branch = path(r, main[b], main[b + 1], main[b + 2], main[b] + fwd, main[b + 1] - Math.abs(side) * 0.12 * r.nextDouble(),
                main[b + 2] + side, 0.25, 5, 1.6);
            shape.channels.add(new Channel(branch, (float) (0.3 + 0.25 * r.nextDouble())));
        }
        return shape;
    }

    /** A branch off {@code from} at point {@code at}: outward and down, for a share of the height. */
    private static float[] branch(RandomSource r, float[] from, int at, double height, double share, int depth) {
        int a = Math.max(0, at - 1) * 3;
        int b = Math.min(from.length / 3 - 1, at + 1) * 3;
        double dx = from[b] - from[a];
        double dy = from[b + 1] - from[a + 1];
        double dz = from[b + 2] - from[a + 2];
        double len = Math.max(1e-3, Math.sqrt(dx * dx + dy * dy + dz * dz));
        double out = r.nextDouble() * Math.PI * 2.0;
        double spread = 0.6 + 0.8 * r.nextDouble();
        double ex = dx / len + Math.cos(out) * spread;
        double ey = dy / len - 0.25 * r.nextDouble();
        double ez = dz / len + Math.sin(out) * spread;
        double el = Math.sqrt(ex * ex + ey * ey + ez * ez);
        double length = height * share;
        int s = at * 3;
        return path(r, from[s], from[s + 1], from[s + 2], from[s] + ex / el * length, from[s + 1] + ey / el * length,
            from[s + 2] + ez / el * length, 0.24, depth, 0.5);
    }

    /**
     * A jagged path from a to b: each segment's midpoint is pushed aside by {@code rough} of its
     * length, {@code depth} times over. {@code level} scales the push along y (small for a
     * stroke falling from the cloud, more for one running across it).
     */
    private static float[] path(RandomSource r, double ax, double ay, double az, double bx, double by, double bz, double rough, int depth,
                                double level) {
        int n = (1 << depth) + 1;
        double[] p = new double[n * 3];
        p[0] = ax;
        p[1] = ay;
        p[2] = az;
        p[(n - 1) * 3] = bx;
        p[(n - 1) * 3 + 1] = by;
        p[(n - 1) * 3 + 2] = bz;
        for (int step = n - 1; step > 1; step /= 2) {
            for (int i = 0; i + step < n; i += step) {
                int i0 = i * 3;
                int i1 = (i + step) * 3;
                int m = (i + step / 2) * 3;
                double dx = p[i1] - p[i0];
                double dy = p[i1 + 1] - p[i0 + 1];
                double dz = p[i1 + 2] - p[i0 + 2];
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                double push = len * rough;
                p[m] = (p[i0] + p[i1]) * 0.5 + (r.nextDouble() * 2.0 - 1.0) * push;
                p[m + 1] = (p[i0 + 1] + p[i1 + 1]) * 0.5 + (r.nextDouble() * 2.0 - 1.0) * push * level;
                p[m + 2] = (p[i0 + 2] + p[i1 + 2]) * 0.5 + (r.nextDouble() * 2.0 - 1.0) * push;
            }
        }
        float[] out = new float[p.length];
        for (int i = 0; i < p.length; i++) {
            out[i] = (float) p[i];
        }
        return out;
    }
}

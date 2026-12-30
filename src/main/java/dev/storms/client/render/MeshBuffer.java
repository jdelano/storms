package dev.storms.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;

/**
 * Quads for the storm meshes, built once a frame and handed to more than one pass (a depth-only
 * pass of the dense parts, then the colour pass). Positions are relative to the camera. Each
 * vertex carries the shader's coordinates, a colour, a normal and a part number that the shader
 * reads (which shell of a funnel, which part of a wave).
 */
public final class MeshBuffer {
    /** Full sky light and no block light: lit by the lightmap like the open sky. */
    public static final int SKY_LIGHT = 15 << 20;
    private static final int STRIDE = 14;

    private float[] data = new float[STRIDE * 4 * 1024];
    private int vertices;

    public void clear() {
        vertices = 0;
    }

    public boolean isEmpty() {
        return vertices == 0;
    }

    public int quads() {
        return vertices / 4;
    }

    /** Adds one vertex; four in a row make a quad. */
    public void vertex(double x, double y, double z, double u, double v, float r, float g, float b, float a,
                       double nx, double ny, double nz, int part) {
        vertex(x, y, z, u, v, r, g, b, a, nx, ny, nz, part, 0.0);
    }

    /**
     * Adds one vertex with a third coordinate for the shader, in blocks (a funnel's radius
     * there), sent in eighths of a block.
     */
    public void vertex(double x, double y, double z, double u, double v, float r, float g, float b, float a,
                       double nx, double ny, double nz, int part, double w) {
        int i = vertices * STRIDE;
        if (i + STRIDE > data.length) {
            data = Arrays.copyOf(data, data.length * 2);
        }
        data[i] = (float) x;
        data[i + 1] = (float) y;
        data[i + 2] = (float) z;
        data[i + 3] = (float) u;
        data[i + 4] = (float) v;
        data[i + 5] = r;
        data[i + 6] = g;
        data[i + 7] = b;
        data[i + 8] = a;
        data[i + 9] = (float) nx;
        data[i + 10] = (float) ny;
        data[i + 11] = (float) nz;
        data[i + 12] = part;
        data[i + 13] = (float) w;
        vertices++;
    }

    /**
     * Sends the quads to a pass: all of them, or with {@code onlyPart} set only those of that
     * part, and leaving out quads that are wholly transparent.
     */
    public void emit(VertexConsumer out, int onlyPart, float minAlpha) {
        emit(out, onlyPart, minAlpha, 0.0, 0.0, 0.0);
    }

    /** As {@link #emit(VertexConsumer, int, float)}, moving every vertex by an offset. */
    public void emit(VertexConsumer out, int onlyPart, float minAlpha, double dx, double dy, double dz) {
        for (int q = 0; q < vertices; q += 4) {
            int base = q * STRIDE;
            if (onlyPart >= 0 && (int) data[base + 12] != onlyPart) {
                continue;
            }
            float maxA = Math.max(Math.max(data[base + 8], data[base + 8 + STRIDE]),
                Math.max(data[base + 8 + 2 * STRIDE], data[base + 8 + 3 * STRIDE]));
            if (maxA < minAlpha) {
                continue;
            }
            for (int k = 0; k < 4; k++) {
                int i = base + k * STRIDE;
                out.addVertex((float) (data[i] + dx), (float) (data[i + 1] + dy), (float) (data[i + 2] + dz))
                    .setColor(clamp(data[i + 5]), clamp(data[i + 6]), clamp(data[i + 7]), clamp(data[i + 8]))
                    .setUv(data[i + 3], data[i + 4])
                    .setUv1((int) data[i + 12], (int) Math.min(32767, Math.round(data[i + 13] * 8.0F)))
                    .setLight(SKY_LIGHT)
                    .setNormal(data[i + 9], data[i + 10], data[i + 11]);
            }
        }
    }

    private static float clamp(float v) {
        return v < 0.0F ? 0.0F : Math.min(v, 1.0F);
    }
}

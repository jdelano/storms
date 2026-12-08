package dev.storms.client.particle;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * A soft puff that drifts, slows, grows and fades: dust thrown up where an earthquake splits the
 * ground, and spray and foam on a tsunami's crest.
 */
public final class PuffParticle extends StormParticle {
    private double vx;
    private double vy;
    private double vz;
    private final double drag;
    private double horizontalDrag;
    private final double rise;
    private final float growth;

    public PuffParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
                        float[] color, float alpha, float size, float maxSize, int lifetime, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
        this.vx = vx;
        this.vy = vy;
        this.vz = vz;
        this.lifetime = lifetime;
        this.fadeIn = Math.max(2, lifetime / 8);
        this.fadeOut = Math.max(6, lifetime / 2);
        this.quadSize = size;
        this.growth = (maxSize - size) / Math.max(1, lifetime);
        this.drag = 0.94;
        this.horizontalDrag = drag;
        this.rise = 0.002;
        this.baseAlpha = alpha;
        float v = 0.9F + random.nextFloat() * 0.15F;
        setColor(Math.min(1.0F, color[0] * v), Math.min(1.0F, color[1] * v), Math.min(1.0F, color[2] * v));
        this.roll = random.nextFloat() * (float) Math.PI * 2.0F;
        this.oRoll = roll;
    }

    /** Keeps its horizontal speed instead of slowing: spray riding along on a wave. */
    public PuffParticle keepPace() {
        this.horizontalDrag = 1.0;
        return this;
    }

    @Override
    protected void update() {
        x += vx;
        y += vy;
        z += vz;
        vx *= horizontalDrag;
        vy = vy * drag + rise;
        vz *= horizontalDrag;
        quadSize += growth;
        oRoll = roll;
        roll += 0.004F;
    }
}

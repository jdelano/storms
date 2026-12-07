package dev.storms.client.particle;

import dev.storms.client.ClientStormManager;
import dev.storms.sim.StormState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * One segment of a distant curtain of rain or hail hanging from the storm's base. Segments are
 * stacked into columns that stay upright (they turn only around the vertical axis to face the
 * viewer). Rain close to the player is drawn by vanilla weather instead.
 */
public final class RainShaftParticle extends StormParticle {
    private final int stormId;
    private final double ox;
    private final double oz;
    private final double height;

    public RainShaftParticle(ClientLevel level, StormState s, double ox, double oz, double y, float size, float shade,
                             float alpha, int lifetime, TextureAtlasSprite sprite) {
        super(level, s.x + ox, y, s.z + oz, sprite);
        this.stormId = s.id;
        this.ox = ox;
        this.oz = oz;
        this.height = y;
        this.quadSize = size;
        this.baseAlpha = alpha;
        this.lifetime = lifetime;
        this.fadeIn = 40;
        this.fadeOut = 60;
        setColor(shade, shade * 1.02F, shade * 1.08F);
        this.xo = x;
        this.yo = y;
        this.zo = z;
    }

    @Override
    public FacingCameraMode getFacingCameraMode() {
        return FacingCameraMode.LOOKAT_Y;
    }

    @Override
    protected void update() {
        StormState s = ClientStormManager.storm(stormId);
        if (s == null) {
            fadeAway(60);
            return;
        }
        x = s.x + ox;
        y = height;
        z = s.z + oz;
        if ((age & 31) == 0 && s.rainAt(x, z) < 0.15) {
            fadeAway(60);
        }
    }
}

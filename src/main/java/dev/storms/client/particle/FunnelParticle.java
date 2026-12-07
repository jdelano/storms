package dev.storms.client.particle;

import dev.storms.client.ClientStormManager;
import dev.storms.physics.Noise;
import dev.storms.sim.TornadoState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * A patch of the condensation funnel. It rides on the funnel's surface at a fixed height and
 * fraction of the local funnel radius, circling the vortex axis at the speed of the air there
 * (cyclonically: counter-clockwise seen from above) and drifting slowly upward, as cloud
 * features on a real funnel do. The funnel's shape comes entirely from the physics: the radius
 * at each height is where the vortex's pressure drop is enough for condensation.
 */
public final class FunnelParticle extends StormParticle {
    private static final double DT = 0.05;
    /** Visible rotation is capped so sprites don't smear between frames. */
    private static final double MAX_SPIN = 3.2;

    private final int stormId;
    private final int tornadoId;
    private final double rho;
    private final float sizeFactor;
    private final float shade;
    private final float[] debrisTint;
    private double theta;
    private double height;
    private final double[] axis = new double[2];

    public FunnelParticle(ClientLevel level, TornadoState t, int stormId, double height, double theta, double rho,
                          float sizeFactor, float shade, float[] debrisTint, int lifetime, TextureAtlasSprite sprite) {
        super(level, t.x, t.groundY + height, t.z, sprite);
        this.stormId = stormId;
        this.tornadoId = t.id;
        this.height = height;
        this.theta = theta;
        this.rho = rho;
        this.sizeFactor = sizeFactor;
        this.shade = shade;
        this.debrisTint = debrisTint;
        this.lifetime = lifetime;
        this.fadeIn = Math.min(14, lifetime / 4);
        this.fadeOut = Math.min(24, lifetime / 3);
        this.baseAlpha = 0.62F + random.nextFloat() * 0.22F;
        place(t, true);
    }

    @Override
    protected void update() {
        TornadoState t = ClientStormManager.tornado(stormId, tornadoId);
        if (t == null) {
            fadeAway(16);
            return;
        }
        double radius = t.funnelRadius(t.groundY + height);
        if (radius < 0.25) {
            fadeAway(10);
            return;
        }
        double r = radius * rho;
        double omega = Math.min(MAX_SPIN, t.vortex.angularVelocity(Math.max(r, 0.5), height));
        theta -= omega * DT;
        // The funnel's cloud features creep upward with the core updraft.
        double rise = Math.min(5.0, 0.06 * t.vortex.updraftMax);
        height += rise * DT;
        if (height > t.height() * 1.02) {
            fadeAway(12);
        }
        place(t, false);
    }

    private void place(TornadoState t, boolean initial) {
        double y = t.groundY + height;
        double radius = t.funnelRadius(y);
        t.axisCenter(y, axis);
        double r = radius * rho;
        double nx = axis[0] + Math.cos(theta) * r;
        double nz = axis[1] + Math.sin(theta) * r;
        if (initial) {
            xo = nx;
            yo = y;
            zo = nz;
        }
        x = nx;
        this.y = y;
        z = nz;
        quadSize = (float) Math.max(0.7, radius * sizeFactor);

        // Lighting: shadowed under the storm's base, and stained by dust and debris near the ground.
        double frac = Noise.clamp(height / t.height(), 0.0, 1.0);
        float s = shade * (float) (1.0 - 0.32 * frac);
        float debris = (float) (1.0 - Noise.smoothstep(0.0, 0.22, frac)) * debrisTint[3];
        rCol = Noise.lerpF(s, debrisTint[0] * s * 1.25F, debris);
        gCol = Noise.lerpF(s, debrisTint[1] * s * 1.25F, debris);
        bCol = Noise.lerpF(s * 1.03F, debrisTint[2] * s * 1.25F, debris);
    }
}

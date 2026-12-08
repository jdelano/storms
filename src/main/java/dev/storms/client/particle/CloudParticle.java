package dev.storms.client.particle;

import dev.storms.client.ClientStormManager;
import dev.storms.physics.Noise;
import dev.storms.sim.StormState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * A puff of the supercell's cloud structure. Puffs are attached to their storm, travel with it
 * and turn with the storm's rotation, so the whole structure moves and rotates as one.
 */
public final class CloudParticle extends StormParticle {
    private static final double DT = 0.05;

    public enum Kind {
        /** The broad, dark, flat-bottomed base of the storm. */
        BASE(0.18),
        /** The lowered, rotating cloud under the updraft that tornadoes descend from. */
        WALL(1.0),
        /** Ragged fragments drawn into the wall cloud from the rain-cooled air. */
        SCUD(0.8),
        /** The towering updraft rising above the base, lit by the sun from above. */
        TOWER(0.06),
        /** The flat top the updraft spreads into, streaming downwind. It doesn't turn with the storm. */
        ANVIL(0.0);

        final double spin;

        Kind(double spin) {
            this.spin = spin;
        }
    }

    private final int stormId;
    private final Kind kind;
    private double ox;
    private double oz;
    private double dy;
    private final float shade;
    private int checkTimer;

    /**
     * @param ox     east offset from the storm's centre
     * @param oz     south offset from the storm's centre
     * @param dy     height relative to the cloud base
     */
    public CloudParticle(ClientLevel level, StormState s, Kind kind, double ox, double oz, double dy, float size, float shade,
                         float alpha, int lifetime, TextureAtlasSprite sprite) {
        super(level, s.x + ox, s.cloudBaseY + dy, s.z + oz, sprite);
        this.stormId = s.id;
        this.kind = kind;
        this.ox = ox;
        this.oz = oz;
        this.dy = dy;
        this.quadSize = size;
        this.shade = shade;
        this.baseAlpha = alpha;
        this.lifetime = lifetime;
        this.fadeIn = Math.min(60, lifetime / 4);
        this.fadeOut = Math.min(80, lifetime / 3);
        this.roll = random.nextFloat() * (float) Math.PI * 2.0F;
        this.oRoll = roll;
        this.checkTimer = random.nextInt(40);
        place(s, true);
    }

    @Override
    protected void update() {
        StormState s = ClientStormManager.storm(stormId);
        if (s == null) {
            fadeAway(80);
            return;
        }
        // Cyclonic rotation about the updraft (counter-clockwise from above).
        double a = -s.mesoAngularVelocity() * kind.spin * DT;
        double cos = Math.cos(a);
        double sin = Math.sin(a);
        double nx = ox * cos - oz * sin;
        double nz = ox * sin + oz * cos;
        ox = nx;
        oz = nz;
        if (kind == Kind.SCUD) {
            // Drawn inward and upward into the wall cloud, where it merges and vanishes.
            double r = Math.sqrt(ox * ox + oz * oz);
            if (r > 1.0) {
                double inflow = 4.0 * DT;
                ox -= ox / r * inflow;
                oz -= oz / r * inflow;
            }
            dy += 0.9 * DT;
            if (dy > -2.0 || r < 25.0) {
                fadeAway(30);
            }
        }
        place(s, false);
        if (--checkTimer <= 0) {
            checkTimer = 40;
            if (kind == Kind.BASE && s.coverageAt(x, z) < 0.12) {
                fadeAway(100);
            }
        }
    }

    /** Keeps the sprite level, as flat slabs of cloud must be. */
    public CloudParticle level() {
        this.roll = 0.0F;
        this.oRoll = 0.0F;
        return this;
    }

    private void place(StormState s, boolean initial) {
        double nx = s.x + ox;
        double ny = s.cloudBaseY + dy;
        double nz = s.z + oz;
        if (initial) {
            xo = nx;
            yo = ny;
            zo = nz;
        }
        x = nx;
        y = ny;
        z = nz;
        float sh = shade;
        float g = 1.0F;
        float b = 1.04F;
        if (kind == Kind.BASE) {
            // Darkest under the heavy precipitation, with the faint green cast of a hail core.
            double rain = s.rainAt(x, z);
            double hail = s.hailAt(x, z);
            sh *= (float) (1.0 - (s.isBlizzard() ? 0.15 : 0.3) * rain);
            g += (float) (0.06 * hail);
            b -= (float) (0.02 * hail);
        } else if (kind == Kind.TOWER || kind == Kind.ANVIL) {
            sh *= (float) Noise.clamp(0.75 + dy / 300.0, 0.7, 1.2);
        }
        setColor(Math.min(1.0F, sh), Math.min(1.0F, sh * g), Math.min(1.0F, sh * b));
    }
}

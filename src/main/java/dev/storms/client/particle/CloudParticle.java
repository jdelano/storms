package dev.storms.client.particle;

import dev.storms.client.ClientStormManager;
import dev.storms.physics.Noise;
import dev.storms.sim.StormState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A puff of the supercell's cloud structure. Puffs are attached to their storm, travel with it
 * and turn with the storm's rotation, so the whole structure moves and rotates as one.
 *
 * <p>A hurricane's puffs turn faster the nearer they are to the eye, as its wind does: the
 * eyewall whirls round while the outer bands crawl.
 *
 * <p>A sand storm's wall of dust is made of puffs too, but they keep to the ground, rising and
 * falling with the land beneath them as the storm carries them along.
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
        ANVIL(0.0),
        /** Billowing dust in a sand storm's wall, held at a height above the ground. */
        DUST(0.0),
        /** The towering wall of cloud round a hurricane's eye, lit from above where the eye is clear. */
        EYEWALL(1.0);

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
    /** For dust: the ground beneath, eased toward {@link #groundTarget}; {@code dy} is the height above it. */
    private double ground = Double.NaN;
    private double groundTarget = Double.NaN;
    /** For dust: how fast it churns upward, blocks per tick. */
    private double rise;

    /**
     * @param ox     east offset from the storm's centre
     * @param oz     south offset from the storm's centre
     * @param dy     height relative to the cloud base
     */
    public CloudParticle(ClientLevel level, StormState s, Kind kind, double ox, double oz, double dy, float size, float shade,
                         float alpha, int lifetime, TextureAtlasSprite sprite) {
        this(level, s, kind, ox, oz, dy, Double.NaN, size, shade, alpha, lifetime, sprite);
    }

    /**
     * A puff of a sand storm's dust.
     *
     * @param ground the height of the ground beneath it
     * @param height how high above the ground it is
     */
    public static CloudParticle dust(ClientLevel level, StormState s, double ox, double oz, double ground, double height, float size,
                                     float shade, float alpha, int lifetime, TextureAtlasSprite sprite) {
        return new CloudParticle(level, s, Kind.DUST, ox, oz, height, ground, size, shade, alpha, lifetime, sprite);
    }

    private CloudParticle(ClientLevel level, StormState s, Kind kind, double ox, double oz, double dy, double ground, float size,
                          float shade, float alpha, int lifetime, TextureAtlasSprite sprite) {
        super(level, s.x + ox, (Double.isNaN(ground) ? s.cloudBaseY : ground) + dy, s.z + oz, sprite);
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
        this.ground = ground;
        this.groundTarget = ground;
        if (kind == Kind.DUST) {
            // The head of the wall churns, rolling dust up from the ground and over the top.
            this.rise = (0.2 + 0.5 * random.nextDouble()) * DT;
        }
        place(s, true);
    }

    @Override
    protected void update() {
        StormState s = ClientStormManager.storm(stormId);
        if (s == null) {
            fadeAway(80);
            return;
        }
        // Cyclonic rotation about the updraft (counter-clockwise from above); in a hurricane, about
        // the eye, fastest near the eyewall.
        double a = s.isHurricane() ? -s.hurricaneSpin(Math.sqrt(ox * ox + oz * oz)) * DT
            : -s.mesoAngularVelocity() * kind.spin * DT;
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
        } else if (kind == Kind.DUST) {
            dy += rise;
            ground += (groundTarget - ground) * 0.05;
        }
        place(s, false);
        if (--checkTimer <= 0) {
            checkTimer = 40;
            if ((kind == Kind.BASE || kind == Kind.EYEWALL) && s.coverageAt(x, z) < 0.12) {
                fadeAway(100);
            } else if (kind == Kind.DUST) {
                if (s.dustAt(x, z) < 0.08 || y > s.cloudBaseY + quadSize * 0.3) {
                    fadeAway(100);
                }
                int bx = (int) Math.floor(x);
                int bz = (int) Math.floor(z);
                if (level.hasChunk(bx >> 4, bz >> 4)) {
                    groundTarget = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                }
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
        double ny = (Double.isNaN(ground) ? s.cloudBaseY : ground) + dy;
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
        } else if (kind == Kind.DUST) {
            // Sand and dust: ochre, browner where it is thickest.
            double dust = s.dustAt(x, z);
            sh *= (float) (1.0 - 0.18 * dust);
            g = 0.8F;
            b = 0.6F;
        } else if (kind == Kind.EYEWALL) {
            // Grey low down in the rain, bright white higher up, where the sun reaches it.
            sh *= (float) Noise.clamp(0.75 + dy / 150.0, 0.7, 1.45);
        } else if (kind == Kind.TOWER || kind == Kind.ANVIL) {
            sh *= (float) Noise.clamp(0.75 + dy / 300.0, 0.7, 1.2);
        }
        setColor(Math.min(1.0F, sh), Math.min(1.0F, sh * g), Math.min(1.0F, sh * b));
    }
}

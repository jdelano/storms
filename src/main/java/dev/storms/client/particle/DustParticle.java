package dev.storms.client.particle;

import dev.storms.client.ClientStormManager;
import dev.storms.physics.Noise;
import dev.storms.sim.TornadoState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * Dust and fine debris raised by the tornado. Each puff is advected by the vortex's actual wind
 * field: the surface inflow drags it inward along a spiral, the core updraft lifts it, and it
 * spreads and thins out as it rises, which together build the churning debris cloud at the base
 * of the funnel.
 */
public final class DustParticle extends StormParticle {
    private static final double DT = 0.05;

    private final int stormId;
    private final int tornadoId;
    private final float growth;
    private final float maxSize;
    private final double settle;
    private double vx;
    private double vy;
    private double vz;
    private double groundY;
    private final double[] wind = new double[3];
    private final double[] axis = new double[2];

    public DustParticle(ClientLevel level, TornadoState t, int stormId, double x, double y, double z,
                        float[] color, float size, float maxSize, int lifetime, TextureAtlasSprite sprite) {
        super(level, x, y, z, sprite);
        this.stormId = stormId;
        this.tornadoId = t.id;
        this.groundY = t.groundY;
        this.lifetime = lifetime;
        this.fadeIn = 8;
        this.fadeOut = Math.max(10, lifetime / 2);
        this.quadSize = size;
        this.maxSize = maxSize;
        this.growth = (maxSize - size) / Math.max(1, lifetime);
        this.settle = 1.5 + random.nextDouble() * 3.0;
        this.baseAlpha = 0.5F + random.nextFloat() * 0.3F;
        float v = 0.85F + random.nextFloat() * 0.25F;
        setColor(color[0] * v, color[1] * v, color[2] * v);
        this.roll = random.nextFloat() * (float) Math.PI * 2.0F;
        this.oRoll = roll;
        // Start moving with the local wind so the puff doesn't hang still for a moment.
        sampleWind(t);
        vx = wind[0] * 0.8;
        vy = Math.max(0.0, wind[1] * 0.4);
        vz = wind[2] * 0.8;
    }

    private void sampleWind(TornadoState t) {
        t.axisCenter(y, axis);
        double dx = x - axis[0];
        double dz = z - axis[1];
        t.vortex.wind(dx, dz, Math.max(0.0, y - t.groundY), wind);
        double r = Math.sqrt(dx * dx + dz * dz);
        double q = r / (4.0 * t.coreRadius);
        double carry = 1.0 / (1.0 + q * q * q * q);
        wind[0] += t.vx * carry;
        wind[2] += t.vz * carry;
    }

    @Override
    protected void update() {
        TornadoState t = ClientStormManager.tornado(stormId, tornadoId);
        double kh;
        double kv;
        if (t != null) {
            groundY = t.groundY;
            sampleWind(t);
            kh = 0.16;
            kv = 0.07;
        } else {
            wind[0] = 0;
            wind[1] = 0;
            wind[2] = 0;
            kh = 0.05;
            kv = 0.05;
            fadeAway(30);
        }
        // Dust follows the air closely sideways; vertically it lags and slowly settles out.
        vx += (wind[0] - vx) * kh;
        vz += (wind[2] - vz) * kh;
        double lift = Math.min(wind[1], 22.0);
        vy += (lift - settle - vy) * kv;
        double nx = x + vx * DT;
        double ny = y + vy * DT;
        double nz = z + vz * DT;
        if (ny < groundY + 0.3) {
            ny = groundY + 0.3;
            vy = Math.max(0.0, vy);
        }
        x = nx;
        y = ny;
        z = nz;
        oRoll = roll;
        roll += 0.02F;
        quadSize = Math.min(maxSize, quadSize + growth);
        // Thin out as it is lifted and mixed into the surrounding air.
        double above = y - groundY;
        if (above > 45.0 && dyingTicks < 0) {
            fadeAway(20);
        }
        baseAlpha = Math.max(0.0F, baseAlpha - (float) Noise.smoothstep(15.0, 60.0, above) * 0.01F);
    }
}

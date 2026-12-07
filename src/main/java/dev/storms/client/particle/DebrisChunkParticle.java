package dev.storms.client.particle;

import dev.storms.client.ClientStormManager;
import dev.storms.sim.TornadoState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Small pieces of whatever the tornado is passing over (soil, leaves, planks, gravel) whirled
 * around the core. Each piece has its own terminal velocity, so quadratic drag sorts them
 * naturally: light leaves ride the updraft high into the funnel while heavy clods are flung
 * outward and fall back.
 */
public final class DebrisChunkParticle extends SingleQuadParticle {
    private static final double DT = 0.05;
    private static final double G = 9.81;

    private final int stormId;
    private final int tornadoId;
    /** Drag constant k = g / v_terminal², per metre. */
    private final double drag;
    private final float spin;
    private double wvx;
    private double wvy;
    private double wvz;
    private final double[] wind = new double[3];
    private final double[] axis = new double[2];
    private final Layer layer;
    private StormParticle.Population population;

    public DebrisChunkParticle(ClientLevel level, TornadoState t, int stormId, double x, double y, double z,
                               BlockState state, TextureAtlasSprite sprite, double terminalVelocity, float size) {
        super(level, x, y, z, sprite);
        this.stormId = stormId;
        this.tornadoId = t.id;
        this.layer = Layer.bySprite(sprite);
        this.drag = G / (terminalVelocity * terminalVelocity);
        this.quadSize = size;
        this.lifetime = 50 + random.nextInt(110);
        this.hasPhysics = true;
        this.gravity = 0.0F;
        this.friction = 1.0F;
        this.spin = (random.nextFloat() - 0.5F) * 0.9F;
        // Crop a random part of the block texture so pieces don't all look the same.
        float u = random.nextFloat() * 0.75F;
        float v = random.nextFloat() * 0.75F;
        this.uo = u;
        this.vo = v;
        setSize(size, size);
        // Kicked off the ground.
        wvx = t.vx + (random.nextDouble() - 0.5) * 8.0;
        wvy = 6.0 + random.nextDouble() * 10.0;
        wvz = t.vz + (random.nextDouble() - 0.5) * 8.0;
        float shade = 0.65F + random.nextFloat() * 0.25F;
        setColor(shade, shade, shade);
        BlockTintSource tintSource = Minecraft.getInstance().getBlockColors().getTintSource(state, 0);
        if (tintSource != null) {
            int col = tintSource.colorAsTerrainParticle(state, level, BlockPos.containing(x, y - 1.0, z));
            setColor(shade * ((col >> 16) & 0xFF) / 255.0F, shade * ((col >> 8) & 0xFF) / 255.0F, shade * (col & 0xFF) / 255.0F);
        }
    }

    private float uo;
    private float vo;

    public DebrisChunkParticle countIn(StormParticle.Population population) {
        this.population = population;
        population.count++;
        return this;
    }

    @Override
    public void remove() {
        if (!removed && population != null) {
            population.count--;
        }
        super.remove();
    }

    @Override
    protected float getU0() {
        return sprite.getU(uo);
    }

    @Override
    protected float getU1() {
        return sprite.getU(uo + 0.25F);
    }

    @Override
    protected float getV0() {
        return sprite.getV(vo);
    }

    @Override
    protected float getV1() {
        return sprite.getV(vo + 0.25F);
    }

    @Override
    protected Layer getLayer() {
        return layer;
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        oRoll = roll;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        TornadoState t = ClientStormManager.tornado(stormId, tornadoId);
        if (t != null) {
            t.axisCenter(y, axis);
            double dx = x - axis[0];
            double dz = z - axis[1];
            t.vortex.wind(dx, dz, Math.max(0.0, y - t.groundY), wind);
            double r = Math.sqrt(dx * dx + dz * dz);
            double q = r / (4.0 * t.coreRadius);
            double carry = 1.0 / (1.0 + q * q * q * q);
            wind[0] += t.vx * carry;
            wind[2] += t.vz * carry;
        } else {
            wind[0] = 0;
            wind[1] = 0;
            wind[2] = 0;
        }
        // Implicit quadratic drag toward the wind, then gravity.
        double rx = wind[0] - wvx;
        double ry = wind[1] - wvy;
        double rz = wind[2] - wvz;
        double rel = Math.sqrt(rx * rx + ry * ry + rz * rz);
        double c = drag * rel * DT;
        double f = c / (1.0 + c);
        wvx += rx * f;
        wvy += ry * f - G * DT;
        wvz += rz * f;
        roll += spin * (float) Math.min(1.0, rel / 20.0);
        move(wvx * DT, wvy * DT, wvz * DT);
        if (onGround) {
            wvx *= 0.6;
            wvz *= 0.6;
            wvy = 0;
            lifetime = Math.min(lifetime, age + 30);
        }
    }
}

package dev.storms.client;

import dev.storms.StormsConfig;
import dev.storms.client.particle.PuffParticle;
import dev.storms.client.particle.StormSprites;
import dev.storms.network.QuakeSyncPayload;
import dev.storms.physics.Noise;
import dev.storms.registry.ModSounds;
import dev.storms.sim.Earthquake;
import dev.storms.sim.Tsunami;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Earthquakes and tsunamis as the player experiences them: the camera shakes and the ground
 * rumbles while the seismic waves pass, dust pours up out of a splitting fault and sifts down from
 * ceilings, and a tsunami shows as a line of white water racing in across the sea with a roar.
 */
public final class ClientQuakes {
    private static final float[] DUST = {0.55F, 0.5F, 0.44F};
    private static final float[] FOAM = {0.93F, 0.96F, 1.0F};
    /** The face of the wave: churned-up sea water. */
    private static final float[] FACE = {0.2F, 0.38F, 0.45F};
    private static List<Earthquake> quakes = List.of();
    private static List<Tsunami> tsunamis = List.of();
    private static double shake;
    private static double rumble;
    private static double roar;
    private static float rumblePitch = 1.0F;
    private static StormSounds.LoopSound rumbleSound;
    private static StormSounds.LoopSound roarSound;
    private static final double[] point = new double[2];

    private ClientQuakes() {
    }

    public static void onSync(QuakeSyncPayload payload) {
        quakes = payload.quakes();
        tsunamis = payload.tsunamis();
    }

    public static List<Earthquake> quakes() {
        return quakes;
    }

    public static List<Tsunami> tsunamis() {
        return tsunamis;
    }

    public static void clear() {
        quakes = List.of();
        tsunamis = List.of();
        shake = 0;
        stopSounds();
    }

    /** How hard the camera shakes from earthquakes now, 0..1. */
    public static double cameraShake() {
        return shake;
    }

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            clear();
            return;
        }
        if (!mc.isPaused()) {
            for (Earthquake q : quakes) {
                q.age++;
                if (q.ruptures()) {
                    q.ruptureFront = Math.min(0.5 * q.faultLength(), q.ruptureFront + Earthquake.RUPTURE_SPEED);
                }
            }
            for (Tsunami t : tsunamis) {
                t.age++;
            }
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        double strongest = 0;
        double sum = 0;
        double magnitude = 0;
        for (Earthquake q : quakes) {
            double s = q.shakingAt(cam.x, cam.z, q.age);
            sum += s * s;
            if (s > strongest) {
                strongest = s;
                magnitude = q.magnitude;
            }
        }
        double target = Math.min(1.0, Math.sqrt(sum));
        shake += (target - shake) * 0.25;
        rumble += (target - rumble) * 0.15;
        if (magnitude > 0) {
            // Bigger quakes rumble deeper.
            rumblePitch = (float) Noise.clamp(1.25 - magnitude * 0.06, 0.6, 1.15);
        }
        rumbleSound = StormSounds.keepPlaying(mc, rumbleSound, ModSounds.EARTHQUAKE_RUMBLE.get(), Math.pow(rumble, 0.6), rumblePitch);

        double wave = 0;
        for (Tsunami t : tsunamis) {
            wave = Math.max(wave, roarAt(t, cam, level));
        }
        roar += (wave - roar) * 0.05;
        roarSound = StormSounds.keepPlaying(mc, roarSound, ModSounds.TSUNAMI_ROAR.get(), roar, 0.9F);

        if (mc.isPaused() || !StormSprites.ready()) {
            return;
        }
        double amount = switch (mc.options.particles().get()) {
            case ALL -> 1.0;
            case DECREASED -> 0.45;
            case MINIMAL -> 0.12;
        };
        amount *= StormsConfig.CLIENT.cloudDetail.get();
        RandomSource random = level.getRandom();
        for (Earthquake q : quakes) {
            if (q.ruptures() && q.age < q.durationTicks() + 200) {
                spawnRiftDust(mc, level, q, cam, amount, random);
            }
        }
        if (shake > 0.15) {
            spawnShakenDust(mc, level, cam, amount, random);
        }
        for (Tsunami t : tsunamis) {
            spawnCrest(mc, level, t, cam, amount, random);
        }
    }

    private static void stopSounds() {
        if (rumbleSound != null) {
            rumbleSound.target = 0;
            rumbleSound = null;
        }
        if (roarSound != null) {
            roarSound.target = 0;
            roarSound = null;
        }
        rumble = 0;
        roar = 0;
    }

    /** How loud a tsunami is here: it roars louder as it comes in, and loudest pouring past. */
    private static double roarAt(Tsunami t, Vec3 cam, ClientLevel level) {
        double d = Math.hypot(cam.x - t.x, cam.z - t.z);
        double gap = d - t.frontDistance();
        double size = Noise.clamp(t.heightAt(d) / 8.0, 0.25, 1.0);
        double coming = gap > 0 ? 1.0 - Noise.smoothstep(40.0, 450.0, gap) : 0.0;
        double here = Noise.clamp(t.pulse(t.secondsSinceArrival(d, t.age)) * 1.5, 0.0, 1.0)
            * (0.4 + 0.6 * Math.max(0.0, t.flowAt(cam.x, cam.z)));
        return size * Math.max(coming, here);
    }

    /** Dust boiling up out of a fault as it splits open, thickest at the rupture's leading tips. */
    private static void spawnRiftDust(Minecraft mc, ClientLevel level, Earthquake q, Vec3 cam, double amount, RandomSource random) {
        double alongCam = q.alongOf(cam.x, cam.z);
        double lo = Math.max(-q.ruptureFront, alongCam - 140.0);
        double hi = Math.min(q.ruptureFront, alongCam + 140.0);
        if (hi <= lo) {
            return;
        }
        double half = 0.5 * q.faultLength();
        boolean opening = q.ruptureFront < half;
        double fresh = 1.0 - Noise.smoothstep(0.0, q.durationTicks() + 200.0, q.age);
        int n = (int) ((4.0 + 8.0 * fresh) * amount + random.nextDouble());
        double wide = Earthquake.chasmHalfWidth(q.magnitude);
        for (int i = 0; i < n; i++) {
            double along;
            if (opening && random.nextFloat() < 0.5F) {
                // At the tips, where the ground is tearing right now.
                double tip = random.nextBoolean() ? q.ruptureFront : -q.ruptureFront;
                along = tip - Math.signum(tip) * random.nextDouble() * 8.0;
                if (along < lo || along > hi) {
                    continue;
                }
            } else {
                along = lo + random.nextDouble() * (hi - lo);
            }
            q.tracePoint(along, (random.nextDouble() * 2.0 - 1.0) * (wide + 1.5), point);
            int bx = (int) Math.floor(point[0]);
            int bz = (int) Math.floor(point[1]);
            if (!level.hasChunk(bx >> 4, bz >> 4)) {
                continue;
            }
            // The lip of the chasm, which is where the dust spills out.
            double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            if (y <= level.getMinY() + 2) {
                y = cam.y;
            }
            float size = (float) (1.5 + random.nextDouble() * (1.5 + wide * 0.4));
            mc.particleEngine.add(new PuffParticle(level, point[0], y - 1.0 + random.nextDouble() * 2.0, point[1],
                (random.nextDouble() - 0.5) * 0.08, 0.05 + random.nextDouble() * 0.12, (random.nextDouble() - 0.5) * 0.08,
                DUST, 0.55F, size, size * 2.5F, 50 + random.nextInt(50), StormSprites.dust(random)));
        }
    }

    /**
     * In strong shaking, dust and grit sift down from the ceiling overhead and crumbs jump off the
     * ground around you.
     */
    private static void spawnShakenDust(Minecraft mc, ClientLevel level, Vec3 cam, double amount, RandomSource random) {
        int n = (int) (shake * 14.0 * amount + random.nextDouble());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < n; i++) {
            int x = (int) Math.floor(cam.x + (random.nextDouble() - 0.5) * 16.0);
            int z = (int) Math.floor(cam.z + (random.nextDouble() - 0.5) * 16.0);
            int y0 = (int) Math.floor(cam.y);
            // A ceiling within a few blocks above: dust falls from it.
            for (int dy = 1; dy <= 6; dy++) {
                pos.set(x, y0 + dy, z);
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() && state.getFluidState().isEmpty()) {
                    level.addParticle(new BlockParticleOption(ParticleTypes.FALLING_DUST, state),
                        x + random.nextDouble(), y0 + dy - 0.05, z + random.nextDouble(), 0, 0, 0);
                    break;
                }
            }
            // The ground: crumbs jump.
            for (int dy = 0; dy >= -4; dy--) {
                pos.set(x, y0 + dy - 1, z);
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() && state.getFluidState().isEmpty()) {
                    level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, state),
                        x + random.nextDouble(), y0 + dy + 0.05, z + random.nextDouble(),
                        0, 0.1 + 0.2 * shake * random.nextDouble(), 0);
                    break;
                }
            }
        }
    }

    /**
     * The tsunami's front as it races in across the sea: a long line of white water and spray. Near
     * the shore the real water takes over (see the server's flooding).
     */
    private static void spawnCrest(Minecraft mc, ClientLevel level, Tsunami t, Vec3 cam, double amount, RandomSource random) {
        double front = t.frontDistance();
        double dCam = Math.hypot(cam.x - t.x, cam.z - t.z);
        if (front < 4.0 || Math.abs(dCam - front) > 420.0) {
            return;
        }
        double height = t.heightAt(front);
        double bearing = Math.atan2(cam.z - t.z, cam.x - t.x);
        double arc = Math.min(Math.PI, 360.0 / front);
        int sea = level.getSeaLevel();
        int n = (int) (48.0 * amount * Noise.clamp(height / 6.0, 0.4, 1.5) + random.nextDouble());
        double speed = Tsunami.SPEED;
        for (int i = 0; i < n; i++) {
            double ang = bearing + (random.nextDouble() * 2.0 - 1.0) * arc;
            double r = front - random.nextDouble() * Math.min(12.0, 2.0 + height);
            double x = t.x + Math.cos(ang) * r;
            double z = t.z + Math.sin(ang) * r;
            if (Math.hypot(x - cam.x, z - cam.z) > 360.0) {
                continue;
            }
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            if (!level.hasChunk(bx >> 4, bz >> 4)) {
                continue;
            }
            // Over the sea, or low land the water is pouring over.
            int ground = level.getHeight(Heightmap.Types.OCEAN_FLOOR, bx, bz);
            if (ground > sea + height) {
                continue;
            }
            // A wall of water from the sea surface up: green-grey sea in its face, white where it
            // breaks along the top.
            double up = Math.pow(random.nextDouble(), 0.8);
            double y = sea - 0.5 + up * height;
            float foam = (float) Noise.smoothstep(0.45, 0.85, up);
            float[] color = {
                FACE[0] + (FOAM[0] - FACE[0]) * foam,
                FACE[1] + (FOAM[1] - FACE[1]) * foam,
                FACE[2] + (FOAM[2] - FACE[2]) * foam};
            float size = (float) (1.5 + random.nextDouble() * (1.0 + 0.2 * height));
            double vx = Math.cos(ang) * speed;
            double vz = Math.sin(ang) * speed;
            mc.particleEngine.add(new PuffParticle(level, x, y, z, vx, 0.02 + foam * random.nextDouble() * 0.12, vz,
                color, 0.75F + 0.15F * (1.0F - foam), size, size * 1.6F, 20 + random.nextInt(25), StormSprites.cloud(random)).keepPace());
        }
    }
}

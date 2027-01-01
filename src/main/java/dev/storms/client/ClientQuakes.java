package dev.storms.client;

import dev.storms.StormsConfig;
import dev.storms.client.particle.PuffParticle;
import dev.storms.client.particle.StormSprites;
import dev.storms.client.render.ShaderCompat;
import dev.storms.network.QuakeSyncPayload;
import dev.storms.physics.Noise;
import dev.storms.registry.ModAttributes;
import dev.storms.registry.ModSounds;
import dev.storms.server.StormShelter;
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
 * ceilings, and a tsunami roars as it comes in (its wave is drawn by TsunamiMesh).
 */
public final class ClientQuakes {
    private static final float[] DUST = {0.55F, 0.5F, 0.44F};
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

    /** The game time the tsunamis were last synced at, and their ages then. */
    private static long tsunamiSyncTime = Long.MIN_VALUE;
    private static int[] tsunamiBaseAges = new int[0];

    public static void onSync(QuakeSyncPayload payload) {
        quakes = payload.quakes();
        tsunamis = payload.tsunamis();
        ClientLevel level = Minecraft.getInstance().level;
        tsunamiSyncTime = level == null ? Long.MIN_VALUE : level.getGameTime();
        tsunamiBaseAges = new int[tsunamis.size()];
        for (int i = 0; i < tsunamis.size(); i++) {
            tsunamiBaseAges[i] = tsunamis.get(i).age;
        }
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
        Minecraft mc = Minecraft.getInstance();
        // The local player's quake resistance steadies the view.
        // A volcano heaving up its mountain, or erupting, shakes the ground too.
        double s = Math.max(Math.max(shake, ClientVolcanoes.tremor() * 0.6), ClientHazards.shake());
        return mc.player == null ? s : s * (1.0 - StormShelter.of(mc.player, ModAttributes.QUAKE_RESISTANCE));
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
            // A tsunami's age follows the game's clock (which the server keeps in step), not the
            // client's own ticks: when the server falls behind, the water seen here doesn't run
            // on ahead of the water doing the damage.
            long now = level.getGameTime();
            for (int i = 0; i < tsunamis.size(); i++) {
                Tsunami t = tsunamis.get(i);
                if (tsunamiSyncTime != Long.MIN_VALUE && i < tsunamiBaseAges.length) {
                    t.age = tsunamiBaseAges[i] + (int) Math.max(0L, now - tsunamiSyncTime);
                } else {
                    t.age++;
                }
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
        // Fewer, more opaque puffs with a shader pack on (see ShaderCompat).
        double puffs = amount * ShaderCompat.detailScale();
        for (Earthquake q : quakes) {
            if (q.ruptures() && q.age < q.durationTicks() + 200) {
                spawnRiftDust(mc, level, q, cam, puffs, random);
            }
        }
        if (shake > 0.15) {
            spawnShakenDust(mc, level, cam, amount, random);
        }
        // A tsunami's front is a mesh (see dev.storms.client.render.TsunamiMesh).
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

    private static final int[] tops = new int[128];
    private static final double MARCH_STEP = 4.0;

    /**
     * How high the wave stands, above sea level, {@code r} blocks out from its source along the
     * bearing (cos, sin): its height there, less what it has lost running over land on the way.
     * NaN if something higher than the wave stood in its way: its distance and the wave's height
     * there go in {@code stop}. Looks back toward the source until it reaches open sea.
     */
    public static double reach(ClientLevel level, Tsunami t, double cos, double sin, double r, int sea, double[] stop) {
        int n = 0;
        int open = 0;
        for (double s = r; s > MARCH_STEP && n < tops.length; s -= MARCH_STEP) {
            int top = surfaceAt(level, t.x + cos * s, t.z + sin * s);
            tops[n++] = top;
            open = top <= sea ? open + 1 : 0;
            if (open >= 3) {
                break;
            }
        }
        double land = 0.0;
        for (int i = n - 1; i >= 0; i--) {
            double s = r - i * MARCH_STEP;
            if (tops[i] > sea) {
                land += MARCH_STEP;
            }
            double h = t.heightAt(s) - Tsunami.INLAND_LOSS * land;
            if (tops[i] > sea + h + 1.0) {
                stop[0] = s;
                stop[1] = Math.max(1.0, h);
                return Double.NaN;
            }
        }
        return t.heightAt(r) - Tsunami.INLAND_LOSS * land;
    }

    /** Top of what the water can't run through here (the water surface at sea), or below sea level if not loaded. */
    public static int surfaceAt(ClientLevel level, double x, double z) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!level.hasChunk(bx >> 4, bz >> 4)) {
            return Integer.MIN_VALUE;
        }
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
    }
}

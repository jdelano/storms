package dev.storms.client;

import dev.storms.StormsConfig;
import dev.storms.client.particle.BlowingSnowParticle;
import dev.storms.client.particle.CloudParticle;
import dev.storms.client.particle.DebrisChunkParticle;
import dev.storms.client.particle.DustParticle;
import dev.storms.client.particle.FunnelParticle;
import dev.storms.client.particle.HailParticle;
import dev.storms.client.particle.RainShaftParticle;
import dev.storms.client.particle.StormParticle;
import dev.storms.client.particle.StormSprites;
import dev.storms.client.render.ShaderCompat;
import dev.storms.physics.Noise;
import dev.storms.registry.ModAttributes;
import dev.storms.server.StormShelter;
import dev.storms.sim.StormPhase;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Builds each storm's visible structure out of particles and keeps it populated: the dark base,
 * the lowered rotating wall cloud and the scud feeding it, the towering updraft, distant rain
 * curtains, and for a tornado its condensation funnel, debris cloud and flying debris. Near the
 * player it also drops hail. A sand storm is a wall of dust instead, rolling over the ground.
 */
public final class StormEffects {
    private static final Map<Integer, Emitter> EMITTERS = new HashMap<>();
    private static ClientLevel lastLevel;

    private StormEffects() {
    }

    public static void reset() {
        EMITTERS.clear();
    }

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level != lastLevel) {
            EMITTERS.clear();
            lastLevel = level;
        }
        if (level == null || !StormSprites.ready() || mc.isPaused()) {
            return;
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        double range = StormsConfig.CLIENT.renderDistance.get();
        Set<Integer> alive = new HashSet<>();
        for (StormState s : ClientStormManager.storms()) {
            alive.add(s.id);
            EMITTERS.computeIfAbsent(s.id, id -> new Emitter()).tick(mc, level, s, cam, range);
        }
        EMITTERS.keySet().retainAll(alive);
        spawnHail(mc, level, cam);
        spawnBlowingSnow(mc, level, cam);
        spawnBlowingSand(mc, level, cam);
    }

    /** 1 − the local player's storm sight: how much of the snow and sand around them still blinds them. */
    private static double clearView(Minecraft mc) {
        return mc.player == null ? 1.0 : 1.0 - StormShelter.of(mc.player, ModAttributes.STORM_SIGHT);
    }

    /** Sand and grit streaming past on a sand storm's wind, in the brownout. */
    private static void spawnBlowingSand(Minecraft mc, ClientLevel level, Vec3 cam) {
        double sand = LocalWeather.sandDust();
        if (sand < 0.05) {
            return;
        }
        double amount = switch (mc.options.particles().get()) {
            case ALL -> 1.0;
            case DECREASED -> 0.45;
            case MINIMAL -> 0.12;
        };
        RandomSource random = level.getRandom();
        double[] wind = LocalWeather.wind();
        // m/s to blocks per tick.
        double wx = wind[0] * 0.05;
        double wz = wind[2] * 0.05;
        int n = (int) (sand * 70.0 * amount * clearView(mc) + random.nextDouble());
        for (int i = 0; i < n; i++) {
            double x = cam.x + (random.nextDouble() - 0.5) * 24.0 - wx * 16.0;
            double z = cam.z + (random.nextDouble() - 0.5) * 24.0 - wz * 16.0;
            // Most of the sand skims low over the ground.
            double y = cam.y + (Math.pow(random.nextDouble(), 1.8) - 0.45) * 10.0;
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            if (!level.hasChunk(bx >> 4, bz >> 4) || y <= level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz)) {
                continue;
            }
            mc.particleEngine.add(new BlowingSnowParticle(level, x, y, z, wx, wz, StormSprites.snowflake(random)).sand());
        }
    }

    /**
     * Snow streaming past on the wind around the camera, in a blizzard or a chunk held in a
     * snowstorm. Vanilla's falling snow is drawn too; this adds the driven snow that makes a
     * blizzard, and goes with the whiteout fog.
     */
    private static void spawnBlowingSnow(Minecraft mc, ClientLevel level, Vec3 cam) {
        double snow = LocalWeather.snowfall();
        if (snow < 0.05) {
            return;
        }
        double amount = switch (mc.options.particles().get()) {
            case ALL -> 1.0;
            case DECREASED -> 0.45;
            case MINIMAL -> 0.12;
        };
        RandomSource random = level.getRandom();
        double[] wind = LocalWeather.wind();
        double wx = wind[0];
        double wz = wind[2];
        double speed = Math.hypot(wx, wz);
        if (speed < 6.0) {
            // Even a snowstorm held over one chunk has a wind to it.
            double a = Math.PI / 8.0 + 0.4 * Noise.fractal(31, ClientStormManager.clientTicks() / 600.0);
            double add = 6.0 - speed;
            wx += Math.cos(a) * add;
            wz += Math.sin(a) * add;
        }
        // m/s to blocks per tick.
        wx *= 0.05;
        wz *= 0.05;
        int n = (int) (snow * 40.0 * amount * clearView(mc) + random.nextDouble());
        for (int i = 0; i < n; i++) {
            // Start upwind, so the flakes stream across the view instead of popping in beside it.
            double x = cam.x + (random.nextDouble() - 0.5) * 28.0 - wx * 20.0;
            double z = cam.z + (random.nextDouble() - 0.5) * 28.0 - wz * 20.0;
            double y = cam.y + (random.nextDouble() - 0.35) * 14.0;
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            if (!level.hasChunk(bx >> 4, bz >> 4) || y <= level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz)) {
                continue;
            }
            mc.particleEngine.add(new BlowingSnowParticle(level, x, y, z, wx, wz, StormSprites.snowflake(random)));
        }
    }

    private static void spawnHail(Minecraft mc, ClientLevel level, Vec3 cam) {
        double hail = 0.0;
        for (StormState s : ClientStormManager.storms()) {
            hail = Math.max(hail, s.hailAt(cam.x, cam.z));
        }
        if (hail < 0.04) {
            return;
        }
        RandomSource random = level.getRandom();
        int n = (int) (hail * 14.0 + random.nextDouble());
        for (int i = 0; i < n; i++) {
            double x = cam.x + (random.nextDouble() - 0.5) * 36.0;
            double z = cam.z + (random.nextDouble() - 0.5) * 36.0;
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            double y = Math.max(ground, cam.y) + 10.0 + random.nextDouble() * 12.0;
            mc.particleEngine.add(new HailParticle(level, x, y, z, (random.nextDouble() - 0.5) * 0.08, -1.0 - random.nextDouble() * 0.35,
                (random.nextDouble() - 0.5) * 0.08, StormSprites.hail(random)));
        }
    }

    /** Surface height at a column, or {@code fallback} if that part of the world isn't loaded. */
    static double surface(ClientLevel level, double x, double z, double fallback) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (!level.hasChunk(bx >> 4, bz >> 4)) {
            return fallback;
        }
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
    }

    /** Per-storm particle populations and spawning. */
    private static final class Emitter {
        private final StormParticle.Population base = new StormParticle.Population();
        private final StormParticle.Population wall = new StormParticle.Population();
        private final StormParticle.Population scud = new StormParticle.Population();
        private final StormParticle.Population tower = new StormParticle.Population();
        private final StormParticle.Population towerCore = new StormParticle.Population();
        private final StormParticle.Population anvil = new StormParticle.Population();
        private final List<CloudParticle> baseLive = new ArrayList<>();
        private final StormParticle.Population rain = new StormParticle.Population();
        private final StormParticle.Population dust = new StormParticle.Population();
        private final StormParticle.Population chunks = new StormParticle.Population();
        private final float[] debrisColor = {0.42F, 0.36F, 0.3F, 0.0F};
        private int colorTimer;
        private final double[] point = new double[2];

        void tick(Minecraft mc, ClientLevel level, StormState s, Vec3 cam, double range) {
            double distToStorm = Math.hypot(s.x - cam.x, s.z - cam.z);
            if (distToStorm > range + s.radius * 1.5) {
                return;
            }
            RandomSource random = level.getRandom();
            double shaderScale = ShaderCompat.detailScale();
            double cloudDetail = StormsConfig.CLIENT.cloudDetail.get() * shaderScale;
            if (cloudDetail > 0.0 && s.isSandstorm()) {
                spawnDustWall(mc, level, s, cam, range, cloudDetail, random);
            } else if (cloudDetail > 0.0 && s.isHurricane()) {
                spawnHurricaneDeck(mc, level, s, cam, range, cloudDetail, random);
                spawnEyewall(mc, level, s, cam, range, cloudDetail, random);
                spawnRainShafts(mc, level, s, cam, range, cloudDetail, random);
            } else if (cloudDetail > 0.0) {
                spawnBase(mc, level, s, cam, range, cloudDetail, random);
                if (s.isBlizzard()) {
                    spawnSnowVeils(mc, level, s, cam, range, cloudDetail, random);
                } else if (s.isRainstorm()) {
                    spawnRainShafts(mc, level, s, cam, range, cloudDetail, random);
                } else {
                    spawnWallCloud(mc, level, s, cloudDetail, random);
                    spawnTower(mc, level, s, cloudDetail, random);
                    spawnRainShafts(mc, level, s, cam, range, cloudDetail, random);
                }
            }
            TornadoState t = s.tornado;
            if (t != null && Math.hypot(t.x - cam.x, t.z - cam.z) < range) {
                double detail = StormsConfig.CLIENT.funnelDetail.get();
                if (--colorTimer <= 0) {
                    colorTimer = 20;
                    sampleDebrisColor(level, t);
                }
                spawnFunnel(mc, level, s, t, detail * shaderScale, random);
                spawnDust(mc, level, s, t, detail * shaderScale, random);
                if (StormsConfig.CLIENT.debrisParticles.get()) {
                    spawnChunks(mc, level, s, t, detail, random);
                }
            }
        }

        private double scale(StormState s) {
            return s.radius / 220.0;
        }

        // ---- Storm structure ----------------------------------------------------------------

        /**
         * The storm's base: a deck of flat slabs of cloud, plus rounder puffs on top. Each new
         * piece goes where the deck is thinnest (the best of several random spots), so it fills
         * evenly instead of clumping and leaving holes of open sky. A blizzard's deck is low,
         * flat and a paler grey: a blanket of snow cloud with no towers above it.
         */
        private void spawnBase(Minecraft mc, ClientLevel level, StormState s, Vec3 cam, double range, double detail, RandomSource random) {
            double sc = scale(s);
            int target = (int) (680 * detail * Noise.clamp(s.intensity * 1.3, 0.3, 1.0));
            if (base.count >= target) {
                return;
            }
            baseLive.removeIf(p -> !p.isAlive());
            for (int n = 0; n < 12 && base.count < target; n++) {
                double bestX = 0.0;
                double bestZ = 0.0;
                double best = -1.0;
                for (int c = 0; c < 6; c++) {
                    double f = 40 * sc + (random.nextDouble() * 2 - 1) * 1.35 * s.radius;
                    double l = 10 * sc + (random.nextDouble() * 2 - 1) * 1.05 * s.radius;
                    s.stormPoint(f, l, point);
                    double coverage = s.coverageAt(point[0], point[1]);
                    if (coverage < 0.15 || random.nextDouble() > coverage) {
                        continue;
                    }
                    if (Math.hypot(point[0] - cam.x, point[1] - cam.z) > range) {
                        continue;
                    }
                    double gap = nearestBase(point[0], point[1]);
                    if (gap > best) {
                        best = gap;
                        bestX = point[0];
                        bestZ = point[1];
                    }
                }
                if (best < 0.0) {
                    continue;
                }
                CloudParticle p;
                boolean blizzard = s.isBlizzard();
                boolean showers = s.isRainstorm();
                if (random.nextDouble() < (blizzard ? 0.9 : showers ? 0.85 : 0.78)) {
                    // A slab, its flat underside on the cloud base.
                    float size = (float) ((32 + random.nextDouble() * 22) * Math.max(0.6, sc));
                    float shade = blizzard ? 0.62F + random.nextFloat() * 0.1F
                        : showers ? 0.4F + random.nextFloat() * 0.1F : 0.29F + random.nextFloat() * 0.09F;
                    p = new CloudParticle(level, s, CloudParticle.Kind.BASE, bestX - s.x, bestZ - s.z,
                        size * 0.28 + random.nextDouble() * 3.0, size, shade, 0.92F + random.nextFloat() * 0.08F,
                        900 + random.nextInt(600), StormSprites.slab(random)).level();
                } else {
                    // A rounder puff heaped on the deck, so its top isn't flat too.
                    float size = (float) ((16 + random.nextDouble() * 16) * Math.max(0.6, sc));
                    float shade = blizzard ? 0.68F + random.nextFloat() * 0.1F
                        : showers ? 0.46F + random.nextFloat() * 0.1F : 0.34F + random.nextFloat() * 0.1F;
                    p = new CloudParticle(level, s, CloudParticle.Kind.BASE, bestX - s.x, bestZ - s.z,
                        size * 0.8 + random.nextDouble() * 6.0, size, shade, 0.88F + random.nextFloat() * 0.12F,
                        900 + random.nextInt(600), StormSprites.cloud(random));
                }
                mc.particleEngine.add(p.countIn(base));
                baseLive.add(p);
            }
        }

        /**
         * A hurricane's deck of cloud, far too big to fill all at once: it is filled within the
         * render distance of the camera, where it is thinnest first. Grey, lower and more ragged
         * than a supercell's base, and darkest over the heaviest rain.
         */
        private void spawnHurricaneDeck(Minecraft mc, ClientLevel level, StormState s, Vec3 cam, double range, double detail,
                                        RandomSource random) {
            int target = (int) (900 * detail * Noise.clamp(s.intensity * 1.3, 0.3, 1.0));
            if (base.count >= target) {
                return;
            }
            baseLive.removeIf(p -> !p.isAlive());
            for (int n = 0; n < 14 && base.count < target; n++) {
                double bestX = 0.0;
                double bestZ = 0.0;
                double best = -1.0;
                for (int c = 0; c < 6; c++) {
                    double ang = random.nextDouble() * Math.PI * 2.0;
                    double rr = range * Math.sqrt(random.nextDouble());
                    double x = cam.x + Math.cos(ang) * rr;
                    double z = cam.z + Math.sin(ang) * rr;
                    double coverage = s.coverageAt(x, z);
                    if (coverage < 0.15 || random.nextDouble() > coverage) {
                        continue;
                    }
                    double gap = nearestBase(x, z);
                    if (gap > best) {
                        best = gap;
                        bestX = x;
                        bestZ = z;
                    }
                }
                if (best < 0.0) {
                    continue;
                }
                CloudParticle p;
                if (random.nextDouble() < 0.8) {
                    float size = (float) (40 + random.nextDouble() * 26);
                    p = new CloudParticle(level, s, CloudParticle.Kind.BASE, bestX - s.x, bestZ - s.z,
                        size * 0.28 + random.nextDouble() * 4.0, size, 0.4F + random.nextFloat() * 0.1F,
                        0.9F + random.nextFloat() * 0.1F, 600 + random.nextInt(400), StormSprites.slab(random)).level();
                } else {
                    float size = (float) (22 + random.nextDouble() * 18);
                    p = new CloudParticle(level, s, CloudParticle.Kind.BASE, bestX - s.x, bestZ - s.z,
                        size * 0.8 + random.nextDouble() * 8.0, size, 0.46F + random.nextFloat() * 0.1F,
                        0.88F + random.nextFloat() * 0.12F, 600 + random.nextInt(400), StormSprites.cloud(random));
                }
                mc.particleEngine.add(p.countIn(base));
                baseLive.add(p);
            }
        }

        /**
         * The eyewall: a ring of towering cloud round the clear eye, grey and rain-soaked low down
         * and brilliant white at the top, like the walls of a stadium seen from inside the eye.
         */
        private void spawnEyewall(Minecraft mc, ClientLevel level, StormState s, Vec3 cam, double range, double detail,
                                  RandomSource random) {
            if (Math.hypot(s.x - cam.x, s.z - cam.z) > range + s.eyewallRadius()) {
                return;
            }
            int target = (int) (300 * detail * Noise.smoothstep(0.3, 0.8, s.intensity));
            double wall = s.eyewallRadius();
            for (int n = 0; n < 6 && tower.count < target; n++) {
                double ang = random.nextDouble() * Math.PI * 2.0;
                double rr = wall * (0.85 + 0.4 * random.nextDouble());
                // Taller toward the inside: the wall slopes outward as it rises.
                double height = 150.0 * Math.pow(random.nextDouble(), 0.8);
                rr += height * 0.25;
                float size = (float) (26 + random.nextDouble() * 18);
                CloudParticle p = new CloudParticle(level, s, CloudParticle.Kind.EYEWALL, Math.cos(ang) * rr, Math.sin(ang) * rr,
                    height - 10.0, size, 0.66F + random.nextFloat() * 0.12F, 0.9F + random.nextFloat() * 0.1F,
                    500 + random.nextInt(400), StormSprites.cloud(random));
                mc.particleEngine.add(p.countIn(tower));
            }
        }

        /**
         * A sand storm's wall of dust: a tall, billowing front along its leading edge, lit tan on
         * top and darker near the ground, with lower, thinner dust trailing behind it.
         */
        private void spawnDustWall(Minecraft mc, ClientLevel level, StormState s, Vec3 cam, double range, double detail,
                                   RandomSource random) {
            double sc = scale(s);
            int target = (int) (620 * detail * Noise.clamp(s.intensity * 1.3, 0.3, 1.0));
            for (int n = 0; n < 14 && base.count < target; n++) {
                double l = (random.nextDouble() * 2 - 1) * 1.1 * s.radius;
                boolean head = random.nextDouble() < 0.7;
                double behind = head ? Math.abs(random.nextGaussian()) * 0.1 * s.radius - 4.0 : (0.1 + 0.8 * random.nextDouble()) * s.radius;
                s.stormPoint(s.dustFront(l) - behind, l, point);
                double dust = s.dustAt(point[0], point[1]);
                if (dust < 0.15 || random.nextDouble() > dust * 1.4) {
                    continue;
                }
                if (Math.hypot(point[0] - cam.x, point[1] - cam.z) > range) {
                    continue;
                }
                // Where the land isn't loaded yet, stand on the lowest ground the wall could be over:
                // a wall sunk into a far hill is hidden by it, but one standing too high floats.
                double ground = surface(level, point[0], point[1], Math.max(level.getSeaLevel(), s.cloudBaseY - 80.0));
                // The head stands tallest; the dust behind it settles lower.
                double height = Math.max(14.0, (s.cloudBaseY - ground) * (head ? 0.85 + 0.15 * random.nextDouble()
                    : 0.35 + 0.3 * random.nextDouble()));
                float alpha = head ? 0.86F + random.nextFloat() * 0.12F : 0.45F + random.nextFloat() * 0.2F;
                CloudParticle p;
                if (random.nextDouble() < 0.3) {
                    // A dense skirt of dust hugging the ground, flat along its underside.
                    float size = (float) ((26 + random.nextDouble() * 16) * Math.max(0.7, sc));
                    float shade = (float) (0.56 + random.nextDouble() * 0.06);
                    p = CloudParticle.dust(level, s, point[0] - s.x, point[1] - s.z, ground, size * 0.22 + random.nextDouble() * 3.0, size,
                        shade, alpha, 400 + random.nextInt(400), StormSprites.slab(random)).level();
                } else {
                    // Billows heaped up above it, bigger and sunlit toward the top.
                    double h = 0.15 + 0.85 * random.nextDouble();
                    float size = (float) ((16 + 20 * h + random.nextDouble() * 10) * Math.max(0.7, sc) * (head ? 1.0 : 1.3));
                    double y = size * 0.3 + h * Math.max(0.0, height - size * 0.6);
                    float shade = (float) (0.56 + 0.26 * h + random.nextDouble() * 0.06);
                    p = CloudParticle.dust(level, s, point[0] - s.x, point[1] - s.z, ground, y, size, shade, alpha,
                        400 + random.nextInt(400), StormSprites.cloud(random));
                }
                mc.particleEngine.add(p.countIn(base));
            }
        }

        /** Horizontal distance from a point to the nearest piece of the cloud base. */
        private double nearestBase(double x, double z) {
            double best = Double.MAX_VALUE;
            for (CloudParticle p : baseLive) {
                double dx = p.px() - x;
                double dz = p.pz() - z;
                best = Math.min(best, dx * dx + dz * dz);
            }
            return Math.sqrt(best);
        }

        private void spawnWallCloud(Minecraft mc, ClientLevel level, StormState s, double detail, RandomSource random) {
            double sc = scale(s);
            boolean organised = s.tornado != null || s.phase == StormPhase.MATURE;
            int target = (int) ((organised ? 210 : 60) * detail * Noise.clamp(s.intensity, 0.3, 1.0));
            double rw = (30 + 20 * s.intensity) * sc;
            // Lowered enough to stand out beneath the base, but leaving most of a funnel in view.
            double lower = (6 + 12 * s.intensity) * (s.tornado != null ? 1.15 : 0.75);
            for (int i = 0; i < 8 && wall.count < target; i++) {
                double r = rw * Math.sqrt(random.nextDouble());
                double a = random.nextDouble() * Math.PI * 2;
                double q = r / rw;
                double dy = -lower * (1.0 - q * q) + (random.nextDouble() - 0.5) * 5.0;
                float size = (float) (7 + random.nextDouble() * 8);
                float shade = 0.24F + random.nextFloat() * 0.08F;
                CloudParticle p = new CloudParticle(level, s, CloudParticle.Kind.WALL, Math.cos(a) * r, Math.sin(a) * r, dy, size,
                    shade, 0.95F, 400 + random.nextInt(300), StormSprites.cloud(random));
                mc.particleEngine.add(p.countIn(wall));
            }
            // Scud and the tail cloud, streaming in from the rain-cooled forward flank.
            int scudTarget = organised ? (int) (55 * detail * s.intensity) : 0;
            for (int i = 0; i < 3 && scud.count < scudTarget; i++) {
                double d = (55 + random.nextDouble() * 85) * sc;
                double f = d * 0.86 + (random.nextDouble() - 0.5) * 30 * sc;
                double l = d * 0.5 + (random.nextDouble() - 0.5) * 30 * sc;
                s.stormPoint(f, l, point);
                float size = (float) (2.5 + random.nextDouble() * 4.5);
                float shade = 0.4F + random.nextFloat() * 0.14F;
                CloudParticle p = new CloudParticle(level, s, CloudParticle.Kind.SCUD, point[0] - s.x, point[1] - s.z,
                    -(12 + random.nextDouble() * 20), size, shade, 0.6F, 140 + random.nextInt(120), StormSprites.cloud(random));
                mc.particleEngine.add(p.countIn(scud));
            }
        }

        /**
         * The updraft tower and its anvil. Puffs crowd toward the column's surface, where they
         * make its cauliflower outline, while a few big puffs fill its inside so no sky shows
         * through. At the top the tower spreads downwind into a flat anvil of slabs.
         */
        private void spawnTower(Minecraft mc, ClientLevel level, StormState s, double detail, RandomSource random) {
            double sc = scale(s);
            double grow = Noise.clamp(s.intensity, 0.25, 1.0);
            double topHeight = 140 + 90 * s.intensity;
            int target = (int) (200 * detail * grow);
            for (int i = 0; i < 6 && tower.count < target; i++) {
                double h = random.nextDouble();
                double dy = 18 + h * topHeight;
                double spread = (30 + h * h * 120) * sc;
                double r = spread * (0.45 + 0.55 * Math.sqrt(random.nextDouble()));
                double a = random.nextDouble() * Math.PI * 2;
                double fwd = h * h * 130 * sc;
                s.stormPoint(fwd + Math.cos(a) * r, Math.sin(a) * r * (1.0 + h), point);
                float size = (float) ((24 + random.nextDouble() * 20 + h * 24) * Math.max(0.6, sc));
                float shade = (float) (0.5 + 0.32 * h + random.nextDouble() * 0.08);
                CloudParticle p = new CloudParticle(level, s, CloudParticle.Kind.TOWER, point[0] - s.x, point[1] - s.z, dy, size,
                    shade, 0.96F, 1200 + random.nextInt(800), StormSprites.cloud(random));
                mc.particleEngine.add(p.countIn(tower));
            }
            int coreTarget = (int) (22 * Math.min(1.0, detail) * grow);
            for (int i = 0; i < 2 && towerCore.count < coreTarget; i++) {
                double h = 0.04 + 0.82 * random.nextDouble();
                double dy = 18 + h * topHeight;
                double r = (30 + h * h * 120) * sc * 0.4 * Math.sqrt(random.nextDouble());
                double a = random.nextDouble() * Math.PI * 2;
                s.stormPoint(h * h * 130 * sc + Math.cos(a) * r, Math.sin(a) * r, point);
                float size = (float) ((40 + random.nextDouble() * 24) * (0.8 + 0.6 * h) * Math.max(0.6, sc));
                float shade = (float) (0.46 + 0.3 * h + random.nextDouble() * 0.06);
                CloudParticle p = new CloudParticle(level, s, CloudParticle.Kind.TOWER, point[0] - s.x, point[1] - s.z, dy, size,
                    shade, 1.0F, 1400 + random.nextInt(800), StormSprites.cloud(random));
                mc.particleEngine.add(p.countIn(towerCore));
            }
            // The anvil only spreads once the updraft reaches the top of the troposphere.
            int anvilTarget = (int) (44 * detail * Noise.smoothstep(0.35, 0.8, s.intensity));
            for (int i = 0; i < 3 && anvil.count < anvilTarget; i++) {
                double along = random.nextDouble();
                double dy = 18 + topHeight * (0.9 + 0.1 * random.nextDouble()) + along * 8.0;
                double fwd = (25 + along * 230) * sc;
                double side = (random.nextDouble() * 2 - 1) * (55 + along * 105) * sc;
                s.stormPoint(fwd, side, point);
                float size = (float) ((62 + random.nextDouble() * 46) * Math.max(0.6, sc));
                float shade = (float) (0.8 + random.nextDouble() * 0.1 - 0.08 * along);
                CloudParticle p = new CloudParticle(level, s, CloudParticle.Kind.ANVIL, point[0] - s.x, point[1] - s.z, dy, size,
                    shade, (float) (0.9 - 0.25 * along), 1400 + random.nextInt(800), StormSprites.slab(random)).level();
                mc.particleEngine.add(p.countIn(anvil));
            }
        }

        private void spawnRainShafts(Minecraft mc, ClientLevel level, StormState s, Vec3 cam, double range, double detail,
                                     RandomSource random) {
            double sc = scale(s);
            int target = (int) ((s.isHurricane() ? 480 : 360) * detail * Noise.clamp(s.precipitation, 0.0, 1.5)
                * Noise.clamp(s.intensity * 1.4, 0.0, 1.0));
            if (rain.count >= target) {
                return;
            }
            for (int tries = 0; tries < 6; tries++) {
                if (s.isHurricane()) {
                    // A hurricane's rain is everywhere: look for it around the camera.
                    double ang = random.nextDouble() * Math.PI * 2.0;
                    double rr = 56.0 + (range - 56.0) * Math.sqrt(random.nextDouble());
                    point[0] = cam.x + Math.cos(ang) * rr;
                    point[1] = cam.z + Math.sin(ang) * rr;
                } else {
                    // A supercell's rain falls ahead and left of its updraft; a rain storm's all over.
                    double f = s.isRainstorm() ? 0.05 * s.radius + random.nextGaussian() * 0.45 * s.radius : 80 * sc + random.nextGaussian() * 110 * sc;
                    double l = s.isRainstorm() ? random.nextGaussian() * 0.4 * s.radius : 40 * sc + random.nextGaussian() * 90 * sc;
                    s.stormPoint(f, l, point);
                }
                double intensity = s.rainAt(point[0], point[1]);
                if (intensity < 0.3 || random.nextDouble() > intensity) {
                    continue;
                }
                double dist = Math.hypot(point[0] - cam.x, point[1] - cam.z);
                if (dist < 56 || dist > range) {
                    continue;
                }
                double fallback = s.tornado != null ? s.tornado.groundY
                    : s.isHurricane() ? Math.max(level.getSeaLevel(), s.cloudBaseY - 52.0) : s.cloudBaseY - 75.0;
                double ground = surface(level, point[0], point[1], fallback);
                double top = s.cloudBaseY + 4.0;
                float half = (float) (14 + random.nextDouble() * 10);
                double step = half * 1.6;
                float shade = 0.46F + random.nextFloat() * 0.08F;
                float alpha = (float) (0.15 + 0.3 * intensity);
                int life = 300 + random.nextInt(250);
                TextureAtlasSprite sprite = StormSprites.rain(random);
                for (double y = ground + half * 0.8; y < top; y += step) {
                    RainShaftParticle p = new RainShaftParticle(level, s, point[0] - s.x, point[1] - s.z, y, half, shade, alpha,
                        life, sprite);
                    mc.particleEngine.add(p.countIn(rain));
                }
                return;
            }
        }

        /**
         * Curtains of snow under a blizzard, seen from outside the whiteout: tall, pale, soft
         * columns from the low deck to the ground that blur into one another.
         */
        private void spawnSnowVeils(Minecraft mc, ClientLevel level, StormState s, Vec3 cam, double range, double detail,
                                    RandomSource random) {
            int target = (int) (560 * detail * Noise.clamp(s.precipitation, 0.0, 1.5) * Noise.clamp(s.intensity * 1.4, 0.0, 1.0));
            if (rain.count >= target) {
                return;
            }
            for (int tries = 0; tries < 6; tries++) {
                double f = 0.1 * s.radius + random.nextGaussian() * 0.42 * s.radius;
                double l = random.nextGaussian() * 0.36 * s.radius;
                s.stormPoint(f, l, point);
                double intensity = s.rainAt(point[0], point[1]);
                if (intensity < 0.25 || random.nextDouble() > intensity) {
                    continue;
                }
                double dist = Math.hypot(point[0] - cam.x, point[1] - cam.z);
                if (dist < 40 || dist > range) {
                    continue;
                }
                double ground = surface(level, point[0], point[1], s.cloudBaseY - 30.0);
                double top = s.cloudBaseY + 2.0;
                float half = (float) (16 + random.nextDouble() * 12);
                double step = half * 1.1;
                float shade = 0.8F + random.nextFloat() * 0.1F;
                float alpha = (float) (0.18 + 0.3 * intensity);
                int life = 260 + random.nextInt(200);
                TextureAtlasSprite sprite = StormSprites.snowVeil(random);
                for (double y = ground + half * 0.6; y < top; y += step) {
                    RainShaftParticle p = new RainShaftParticle(level, s, point[0] - s.x, point[1] - s.z, y, half, shade, alpha,
                        life, sprite);
                    mc.particleEngine.add(p.countIn(rain));
                }
                return;
            }
        }

        // ---- Tornado ------------------------------------------------------------------------

        private void sampleDebrisColor(ClientLevel level, TornadoState t) {
            int bx = (int) Math.floor(t.x);
            int bz = (int) Math.floor(t.z);
            float strength = (float) (0.9 * Noise.smoothstep(25.0, 70.0, t.vMax));
            debrisColor[3] = strength;
            if (!level.hasChunk(bx >> 4, bz >> 4)) {
                return;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) - 1;
            BlockPos pos = new BlockPos(bx, y, bz);
            BlockState state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty()) {
                // Over water the "debris cloud" is a ring of pale spray.
                debrisColor[0] = 0.7F;
                debrisColor[1] = 0.73F;
                debrisColor[2] = 0.76F;
                return;
            }
            if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL) || state.is(Blocks.MYCELIUM)) {
                // Turf goes first; what fills the debris cloud is mostly the soil beneath.
                state = Blocks.DIRT.defaultBlockState();
            }
            int col = state.getMapColor(level, pos).col;
            float r = ((col >> 16) & 0xFF) / 255.0F;
            float g = ((col >> 8) & 0xFF) / 255.0F;
            float b = (col & 0xFF) / 255.0F;
            // Mixed with generic grey-brown dust and darkened by shadow.
            debrisColor[0] = (0.42F * 0.5F + r * 0.5F) * 0.85F;
            debrisColor[1] = (0.36F * 0.5F + g * 0.5F) * 0.85F;
            debrisColor[2] = (0.30F * 0.5F + b * 0.5F) * 0.85F;
        }

        private void spawnFunnel(Minecraft mc, ClientLevel level, StormState s, TornadoState t, double detail, RandomSource random) {
            double height = t.height();
            double bottom = t.vortex.funnelBottom();
            // Enough patches at each height that they overlap into a solid column.
            double perRing = 22.0 * detail;
            double z = bottom + random.nextDouble() * 1.5;
            int spawned = 0;
            while (z < height && spawned < 80) {
                double radius = t.funnelRadius(t.groundY + z);
                if (radius < 0.3) {
                    z += 1.0;
                    continue;
                }
                double spacing = Math.max(0.8, 0.7 * radius);
                int life = 70 + random.nextInt(45);
                // Patches drift upward as they turn, so the lowest part is topped up more often.
                double boost = 1.0 + 0.8 * (1.0 - Noise.smoothstep(0.0, 0.3, z / height));
                if (random.nextDouble() < perRing * boost / life) {
                    double frac = z / height;
                    boolean puffy = random.nextDouble() < 0.15 + 0.7 * Noise.smoothstep(0.7, 1.0, frac);
                    TextureAtlasSprite sprite = puffy ? StormSprites.cloud(random) : StormSprites.funnel(random);
                    // Funnels usually look dark against the brighter rain and cloud behind them.
                    float shade = 0.26F + random.nextFloat() * 0.12F;
                    FunnelParticle fp = new FunnelParticle(level, t, s.id, z + random.nextDouble() * spacing * 0.5,
                        random.nextDouble() * Math.PI * 2, 0.12 + random.nextDouble() * 0.5,
                        0.8F + random.nextFloat() * 0.25F, shade, debrisColor, life, sprite);
                    mc.particleEngine.add(fp);
                    spawned++;
                }
                z += spacing;
            }
        }

        private void spawnDust(Minecraft mc, ClientLevel level, StormState s, TornadoState t, double detail, RandomSource random) {
            double strength = Noise.smoothstep(18.0, 60.0, t.vMax);
            if (strength <= 0.0) {
                return;
            }
            // Dust is raised wherever the wind is strong enough, but most of it close to the core,
            // where the inflow converges and the air rises.
            double reach = Math.max(t.coreRadius * 0.8, t.vortex.radiusAboveThreshold(20.0, t.translationSpeed(), 2.0));
            reach = Math.min(reach, 2.6 * t.coreRadius + 14.0);
            int target = (int) (Math.min(520, 90 + 9 * t.coreRadius) * detail * strength);
            float[] color = {debrisColor[0], debrisColor[1], debrisColor[2]};
            for (int i = 0; i < 12 && dust.count < target; i++) {
                double u = random.nextDouble();
                double r = reach * (0.1 + 0.9 * u);
                double a = random.nextDouble() * Math.PI * 2;
                double x = t.x + Math.cos(a) * r;
                double z = t.z + Math.sin(a) * r;
                double y = t.groundY + 0.4 + random.nextDouble() * 2.5;
                float size = (float) (1.2 + t.coreRadius * 0.06 + random.nextDouble());
                float max = (float) (Math.min(16.0, 3.5 + t.coreRadius * 0.3 + random.nextDouble() * 3.0) * (1.0 - 0.45 * u));
                DustParticle p = new DustParticle(level, t, s.id, x, y, z, color, size, max, 50 + random.nextInt(70),
                    StormSprites.dust(random));
                mc.particleEngine.add(p.countIn(dust));
            }
        }

        private void spawnChunks(Minecraft mc, ClientLevel level, StormState s, TornadoState t, double detail, RandomSource random) {
            if (t.vMax < 30.0) {
                return;
            }
            int target = (int) (Math.min(320, 70 + 5 * t.coreRadius) * detail * Noise.smoothstep(30.0, 75.0, t.vMax));
            for (int i = 0; i < 6 && chunks.count < target; i++) {
                double r = t.coreRadius * (0.3 + 1.3 * random.nextDouble());
                double a = random.nextDouble() * Math.PI * 2;
                double x = t.x + Math.cos(a) * r;
                double z = t.z + Math.sin(a) * r;
                int bx = (int) Math.floor(x);
                int bz = (int) Math.floor(z);
                if (!level.hasChunk(bx >> 4, bz >> 4)) {
                    continue;
                }
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                BlockPos pos = new BlockPos(bx, top - 1, bz);
                BlockState state = level.getBlockState(pos);
                if (state.isAir() || !state.getFluidState().isEmpty() || state.getRenderShape() != RenderShape.MODEL) {
                    continue;
                }
                if (state.is(Blocks.GRASS_BLOCK) && random.nextBoolean()) {
                    state = Blocks.DIRT.defaultBlockState();
                }
                boolean light = state.is(BlockTags.LEAVES) || state.is(BlockTags.FLOWERS) || state.is(BlockTags.WOOL);
                double vt = light ? 5.0 + random.nextDouble() * 5.0 : 14.0 + random.nextDouble() * 22.0;
                float size = (float) (light ? 0.06 + random.nextDouble() * 0.08 : 0.07 + random.nextDouble() * 0.16);
                TextureAtlasSprite sprite = mc.getModelManager().getBlockStateModelSet().getParticleMaterial(state).sprite();
                mc.particleEngine.add(new DebrisChunkParticle(level, t, s.id, x, top + 0.3, z, state, sprite, vt, size).countIn(chunks));
            }
        }
    }
}

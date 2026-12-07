package dev.storms.entity;

import dev.storms.StormsConfig;
import dev.storms.server.Remnants;
import dev.storms.weather.ChunkWeather;
import dev.storms.physics.Aerodynamics;
import dev.storms.registry.ModDamageTypes;
import dev.storms.registry.ModEntities;
import dev.storms.registry.ModSounds;
import dev.storms.server.BodyProperties;
import dev.storms.server.StormManager;
import dev.storms.sim.WindField;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/**
 * A block torn loose by a tornado. Flies under exactly the same aerodynamics as everything else
 * (drag relative to the moving air, gravity, turbulence) and injures whatever it hits according
 * to its kinetic energy. When it comes to rest it is either deposited as a block, which builds
 * realistic debris fields downstream of the damage path, or breaks apart.
 */
public class DebrisBlockEntity extends Entity {
    private static final EntityDataAccessor<net.minecraft.world.level.block.state.BlockState> DATA_BLOCK =
        SynchedEntityData.defineId(DebrisBlockEntity.class, EntityDataSerializers.BLOCK_STATE);
    private static final Aerodynamics.Integrator INTEGRATOR = Aerodynamics.Integrator.NONE_DRAG;
    private static final int MAX_LIFE = 20 * 75;

    private final WindField windField = new WindField();
    private final double[] wind = new double[3];
    private final double[] vel = new double[3];
    private final double[] delta = new double[3];
    private int restingTicks;
    private Aerodynamics.Body body;

    /** Client-side tumbling, degrees. */
    public float spinX;
    public float spinZ;
    public float oSpinX;
    public float oSpinZ;

    public DebrisBlockEntity(EntityType<? extends DebrisBlockEntity> type, Level level) {
        super(type, level);
        this.blocksBuilding = true;
    }

    public static DebrisBlockEntity launch(ServerLevel level, BlockPos pos, BlockState state, Vec3 velocity) {
        DebrisBlockEntity e = new DebrisBlockEntity(ModEntities.DEBRIS.get(), level);
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        e.setBlockState(state);
        e.setPos(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5);
        e.setDeltaMovement(velocity);
        e.xo = e.getX();
        e.yo = e.getY();
        e.zo = e.getZ();
        level.addFreshEntity(e);
        return e;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_BLOCK, Blocks.OAK_PLANKS.defaultBlockState());
    }

    public BlockState getBlockState() {
        return this.entityData.get(DATA_BLOCK);
    }

    public void setBlockState(BlockState state) {
        this.entityData.set(DATA_BLOCK, state);
        this.body = null;
    }

    /**
     * A tornado does not carry off solid cubic metres of material; it shreds structures into
     * boards, bricks and fragments. The debris "block" represents those pieces: tens of kilograms
     * with about 0.7 m² of area. Heavier, stronger materials make heavier debris.
     */
    public Aerodynamics.Body body() {
        if (body == null) {
            BlockState s = getBlockState();
            float hardness = Math.max(0.1F, s.getDestroySpeed(level(), blockPosition()));
            double mass = Mth.clamp(12.0 * (1.0 + 1.5 * hardness), 6.0, 140.0);
            if (s.is(BlockTags.LEAVES) || s.is(BlockTags.WOOL)) {
                mass *= 0.5;
            }
            body = new Aerodynamics.Body(mass, 0.7, 0.7, 1.15);
        }
        return body;
    }

    @Override
    protected double getDefaultGravity() {
        return INTEGRATOR.gravity();
    }

    @Override
    public void tick() {
        super.tick();
        if (getBlockState().isAir()) {
            discard();
            return;
        }
        if (level().isClientSide()) {
            Vec3 v = getDeltaMovement();
            double speed = v.length();
            oSpinX = spinX;
            oSpinZ = spinZ;
            float rate = (float) Math.min(40.0, speed * 35.0);
            spinX += rate * (0.6F + (getId() % 7) * 0.1F);
            spinZ += rate * (0.4F + (getId() % 5) * 0.12F);
            return;
        }
        ServerLevel level = (ServerLevel) level();
        Vec3 v = getDeltaMovement();
        vel[0] = v.x;
        vel[1] = v.y - INTEGRATOR.gravity();
        vel[2] = v.z;
        windField.sample(StormManager.get(level).storms(), getX(), getY() + 0.4, getZ(), wind);
        WindField.addTurbulence(getUUID().getLeastSignificantBits(), level.getGameTime() / 20.0, 0.28, wind);
        for (int i = 0; i < 3; i++) {
            wind[i] *= Aerodynamics.MS_TO_BT;
        }
        // Debris motion is fully physical: quadratic drag relative to the air at all times.
        Aerodynamics.step(body(), INTEGRATOR, vel, wind, false, 1.0, delta);
        vel[0] += delta[0];
        vel[1] += delta[1];
        vel[2] += delta[2];
        Aerodynamics.clampSpeed(vel);
        Vec3 before = new Vec3(vel[0], vel[1], vel[2]);
        setDeltaMovement(before);
        move(MoverType.SELF, before);
        hitEntities(level, before);

        Vec3 after = getDeltaMovement();
        if (horizontalCollision) {
            double impact = before.horizontalDistance() * Aerodynamics.BT_TO_MS;
            if (impact > 15.0) {
                smashFragileBlocks(level, before);
            }
            after = new Vec3(-before.x * 0.25, after.y, -before.z * 0.25);
        }
        if (onGround()) {
            double speed = before.length();
            if (speed < 0.12) {
                restingTicks++;
            }
            // Bounce and skid.
            after = new Vec3(after.x * 0.55, Math.max(0.0, -before.y * 0.2), after.z * 0.55);
            if (restingTicks > 6 || (speed < 0.06 && tickCount > 20)) {
                land(level);
                return;
            }
        } else {
            restingTicks = 0;
        }
        setDeltaMovement(after);
        needsSync = true;

        if (tickCount > MAX_LIFE || getY() < level.getMinY() - 16) {
            shatter(level, blockPosition());
        }
    }

    private void hitEntities(ServerLevel level, Vec3 velocity) {
        if (!StormsConfig.SERVER.debrisHurts.get() || velocity.lengthSqr() < 0.16) {
            return;
        }
        AABB box = getBoundingBox().expandTowards(velocity).inflate(0.15);
        List<Entity> hits = level.getEntities(this, box, e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator());
        if (hits.isEmpty()) {
            return;
        }
        double m = body().mass();
        for (Entity e : hits) {
            Vec3 rel = velocity.subtract(e.getDeltaMovement());
            double vRel = rel.length() * Aerodynamics.BT_TO_MS;
            if (vRel < 8.0) {
                continue;
            }
            double energy = 0.5 * m * vRel * vRel;
            float damage = (float) Math.min(26.0, Math.sqrt(energy) / 7.0);
            DamageSource source = level.damageSources().source(ModDamageTypes.FLYING_DEBRIS, this);
            if (e.hurtServer(level, source, damage)) {
                double me = Math.max(1.0, BodyProperties.of(e).mass());
                Vec3 push = rel.scale(0.6 * m / (m + me));
                e.push(push.x, push.y * 0.5 + 0.05, push.z);
                e.hurtMarked = true;
                level.playSound(null, getX(), getY(), getZ(), ModSounds.DEBRIS_IMPACT.get(), SoundSource.BLOCKS, 0.8F, 0.8F + random.nextFloat() * 0.4F);
            }
        }
    }

    /** Fast debris punches through windows and foliage it slams into. */
    private void smashFragileBlocks(ServerLevel level, Vec3 velocity) {
        if (!StormsConfig.SERVER.blockDamage.get()) {
            return;
        }
        Vec3 dir = new Vec3(velocity.x, 0, velocity.z).normalize();
        BlockPos target = BlockPos.containing(getX() + dir.x * 0.9, getY() + 0.4, getZ() + dir.z * 0.9);
        BlockState hit = level.getBlockState(target);
        if (hit.is(Tags.Blocks.GLASS_BLOCKS) || hit.is(Tags.Blocks.GLASS_PANES) || hit.is(BlockTags.LEAVES)) {
            level.destroyBlock(target, false, this);
        }
    }

    private void land(ServerLevel level) {
        BlockPos pos = blockPosition();
        BlockState state = getBlockState();
        boolean placed = false;
        if (StormsConfig.SERVER.blockDamage.get() && random.nextDouble() < StormsConfig.SERVER.debrisPlaceChance.get()
            && !ChunkWeather.isShielded(level, pos)) {
            BlockState there = level.getBlockState(pos);
            if (there.canBeReplaced() && there.getFluidState().isEmpty() && state.canSurvive(level, pos)
                && level.getEntities(this, new AABB(pos), e -> e instanceof LivingEntity).isEmpty()) {
                placed = level.setBlock(pos, state, Block.UPDATE_ALL);
                if (placed) {
                    level.playSound(null, pos, state.getSoundType(level, pos, this).getPlaceSound(), SoundSource.BLOCKS, 1.0F, 0.8F);
                }
            }
        }
        if (!placed) {
            shatter(level, pos);
            return;
        }
        discard();
    }

    private void shatter(ServerLevel level, BlockPos pos) {
        BlockState state = getBlockState();
        level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state));
        if (random.nextDouble() < StormsConfig.SERVER.debrisDropChance.get()) {
            spawnAtLocation(level, state.getBlock());
        }
        Remnants.maybeDropTimber(level, state, getX(), getY() + 0.25, getZ(), random);
        discard();
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean hurtServer(ServerLevel level, net.minecraft.world.damagesource.DamageSource source, float damage) {
        return false;
    }

    @Override
    protected MovementEmission getMovementEmission() {
        return MovementEmission.NONE;
    }

    @Override
    public boolean displayFireAnimation() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 160.0 * 160.0;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.store("BlockState", BlockState.CODEC, getBlockState());
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        setBlockState(input.read("BlockState", BlockState.CODEC).orElse(Blocks.OAK_PLANKS.defaultBlockState()));
    }
}

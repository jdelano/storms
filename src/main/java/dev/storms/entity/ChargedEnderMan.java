package dev.storms.entity;

import dev.storms.weather.LocalPrecipitation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;

/**
 * An enderman charged by a storm. Lightning striking an enderman turns it into one, and they also
 * wander out of thunderstorms on their own.
 *
 * <p>Unlike ordinary endermen they don't mind rain, so they keep coming in a storm. They are
 * tougher and hit harder, crackle with sparks, and drop a charged ender pearl when a player kills
 * them.
 */
public class ChargedEnderMan extends EnderMan {
    public ChargedEnderMan(EntityType<? extends EnderMan> type, Level level) {
        super(type, level);
        this.xpReward = 15;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return EnderMan.createAttributes()
            .add(Attributes.MAX_HEALTH, 60.0)
            .add(Attributes.ATTACK_DAMAGE, 10.0)
            .add(Attributes.MOVEMENT_SPEED, 0.33F);
    }

    /**
     * Charged endermen spawn like other monsters, but out in the open and only during a
     * thunderstorm: a world-wide one, a supercell's rain core, or a chunk a weather controller
     * holds in a thunderstorm. Spawners, eggs and commands work anywhere.
     */
    public static boolean checkSpawnRules(EntityType<ChargedEnderMan> type, ServerLevelAccessor level, EntitySpawnReason reason,
                                          BlockPos pos, RandomSource random) {
        if (!Monster.checkMonsterSpawnRules(type, level, reason, pos, random)) {
            return false;
        }
        if (reason != EntitySpawnReason.NATURAL && reason != EntitySpawnReason.CHUNK_GENERATION) {
            return true;
        }
        ServerLevel server = level.getLevel();
        return server.canSeeSky(pos) && LocalPrecipitation.isStormyAt(server, pos);
    }

    @Override
    public boolean isSensitiveToWater() {
        return false;
    }

    /** Lightning only tops up its charge. */
    @Override
    public void thunderHit(ServerLevel level, LightningBolt lightning) {
        heal(10.0F);
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        boolean hit = super.doHurtTarget(level, target);
        if (hit) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, target.getX(), target.getY(0.6), target.getZ(), 12, 0.3, 0.4, 0.3, 0.3);
        }
        return hit;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide() && random.nextInt(3) == 0) {
            level().addParticle(ParticleTypes.ELECTRIC_SPARK, getRandomX(0.6), getRandomY() - 0.25, getRandomZ(0.6),
                (random.nextDouble() - 0.5) * 0.2, 0.05, (random.nextDouble() - 0.5) * 0.2);
        }
    }
}

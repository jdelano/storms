package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.entity.ChargedEnderMan;
import dev.storms.mixin.CreeperAccessor;
import dev.storms.registry.ModBlocks;
import dev.storms.registry.ModEntities;
import dev.storms.registry.ModItems;
import dev.storms.registry.ModTags;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.LocalPrecipitation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.ConversionParams;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityStruckByLightningEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jspecify.annotations.Nullable;

/**
 * What storms leave behind, and the other rare things a weather controller is built from:
 * <ul>
 *   <li>twisted logs and twisted timber, left standing where a tornado tore wood apart;</li>
 *   <li>hailstones, from a storm's hail core;</li>
 *   <li>bottled rain, caught in a bottle from inside a storm;</li>
 *   <li>lightning in a bottle, taken from a charged creeper;</li>
 *   <li>charged ender pearls, from charged endermen, which lightning makes out of endermen.</li>
 * </ul>
 */
public final class Remnants {
    private Remnants() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(Remnants::onRightClickItem);
        bus.addListener(Remnants::onEntityInteract);
        bus.addListener(Remnants::onStruckByLightning);
    }

    /** Bottles a charged creeper's lightning, which takes its charge away. */
    private static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        ItemStack stack = event.getItemStack();
        if (!stack.is(Items.GLASS_BOTTLE) || !(event.getTarget() instanceof Creeper creeper) || !creeper.isPowered()) {
            return;
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Player player = event.getEntity();
        creeper.getEntityData().set(CreeperAccessor.storms$poweredData(), false);
        level.playSound(null, creeper.getX(), creeper.getY(), creeper.getZ(), SoundEvents.BOTTLE_FILL_DRAGONBREATH, SoundSource.NEUTRAL, 1.0F, 1.0F);
        level.playSound(null, creeper.getX(), creeper.getY(), creeper.getZ(), SoundEvents.TRIDENT_THUNDER.value(), SoundSource.HOSTILE, 0.5F, 1.6F);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, creeper.getX(), creeper.getY(0.5), creeper.getZ(), 30, 0.4, 0.6, 0.4, 0.4);
        level.gameEvent(player, GameEvent.ENTITY_INTERACT, creeper.position());
        player.awardStat(Stats.ITEM_USED.get(Items.GLASS_BOTTLE));
        player.setItemInHand(event.getHand(), ItemUtils.createFilledResult(stack, player, new ItemStack(ModItems.LIGHTNING_IN_A_BOTTLE.get())));
        // The creeper doesn't take kindly to it.
        creeper.setTarget(player);
    }

    /** Lightning striking an enderman charges it. */
    private static void onStruckByLightning(EntityStruckByLightningEvent event) {
        if (!(event.getEntity() instanceof EnderMan enderman) || enderman.getType() != EntityType.ENDERMAN
            || !(enderman.level() instanceof ServerLevel level)) {
            return;
        }
        ChargedEnderMan charged = enderman.convertTo(ModEntities.CHARGED_ENDERMAN.get(), ConversionParams.single(enderman, true, true), c -> {
            c.setCarriedBlock(enderman.getCarriedBlock());
        });
        if (charged != null) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, charged.getX(), charged.getY(0.5), charged.getZ(), 40, 0.4, 1.2, 0.4, 0.5);
            event.setCanceled(true);
        }
    }

    /**
     * Wrenches the wood around a wooden block a tornado has just torn away from {@code pos}: each
     * log or planks block it was attached to may be twisted where it stands. That is how a tornado
     * leaves twisted wood behind: it tears off the outer layers of a house or a tree, and the wood
     * underneath is left twisted. Twisted wood is a block, so it stays put until someone mines it.
     */
    public static void twistWoodAround(ServerLevel level, BlockPos pos, BlockState removed, RandomSource random) {
        if (!removed.is(ModTags.WOOD_FRAME)) {
            return;
        }
        double chance = StormsConfig.SERVER.twistChance.get();
        for (Direction direction : Direction.values()) {
            if (random.nextDouble() >= chance) {
                continue;
            }
            BlockPos at = pos.relative(direction);
            BlockState state = level.getBlockState(at);
            BlockState twisted = twistedForm(state);
            if (twisted == null || state.hasBlockEntity() || ChunkWeather.isShielded(level, at)) {
                continue;
            }
            if (level.setBlock(at, twisted, Block.UPDATE_ALL) && random.nextInt(3) == 0) {
                level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, at, Block.getId(state));
            }
        }
    }

    /** What a tornado twists a block into: a log into a twisted log lying the same way, planks into twisted timber. */
    public static @Nullable BlockState twistedForm(BlockState state) {
        if (state.is(ModTags.TWISTED_WOOD)) {
            return null;
        }
        if (state.is(ModTags.TWISTS_INTO_LOG)) {
            Direction.Axis axis = state.getOptionalValue(BlockStateProperties.AXIS).orElse(Direction.Axis.Y);
            return ModBlocks.TWISTED_LOG.get().defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
        }
        if (state.is(ModTags.TWISTS_INTO_TIMBER)) {
            return ModBlocks.TWISTED_TIMBER.get().defaultBlockState();
        }
        return null;
    }

    /** Drops a hailstone from the sky onto the ground at a column, unless it would land in water. */
    public static void dropHailstone(ServerLevel level, int x, int z, RandomSource random) {
        BlockPos ground = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, new BlockPos(x, 0, z));
        if (ground.getY() <= level.getMinY() || !level.getFluidState(ground.below()).isEmpty()) {
            return;
        }
        ItemEntity item = new ItemEntity(level, x + random.nextDouble(), ground.getY() + 6.0, z + random.nextDouble(),
            new ItemStack(ModItems.HAILSTONE.get()), 0.0, -1.0, 0.0);
        item.setPickUpDelay(10);
        level.addFreshEntity(item);
    }

    /**
     * Fills an empty glass bottle with storm rain when it is used out in a storm's rain. Using it
     * on water still fills it with water, as usual.
     */
    private static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        if (!stack.is(Items.GLASS_BOTTLE) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Player player = event.getEntity();
        Vec3 eye = player.getEyePosition();
        Vec3 reach = eye.add(player.getViewVector(1.0F).scale(player.blockInteractionRange()));
        BlockHitResult hit = level.clip(new ClipContext(eye, reach, ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
        if (hit.getType() == HitResult.Type.BLOCK && level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER)) {
            return;
        }
        BlockPos at = BlockPos.containing(eye);
        if (!LocalPrecipitation.canCatchStormRain(level, at)) {
            return;
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BOTTLE_FILL, SoundSource.NEUTRAL, 1.0F, 1.0F);
        level.gameEvent(player, GameEvent.FLUID_PICKUP, at);
        player.awardStat(Stats.ITEM_USED.get(Items.GLASS_BOTTLE));
        player.setItemInHand(event.getHand(), ItemUtils.createFilledResult(stack, player, new ItemStack(ModItems.BOTTLED_RAIN.get())));
        player.swing(event.getHand(), true);
        event.setCancellationResult(InteractionResult.SUCCESS_SERVER);
        event.setCanceled(true);
    }
}

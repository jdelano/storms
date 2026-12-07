package dev.storms.server;

import dev.storms.StormsConfig;
import dev.storms.registry.ModItems;
import dev.storms.registry.ModTags;
import dev.storms.weather.LocalPrecipitation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * What storms leave behind: twisted timber from wooden buildings and trees a tornado tears apart,
 * hailstones from a storm's hail core, and rain caught in a bottle from inside a storm.
 */
public final class Remnants {
    private Remnants() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(Remnants::onRightClickItem);
    }

    /** Sometimes leaves twisted timber where a tornado has torn apart a wooden block. */
    public static void maybeDropTimber(ServerLevel level, BlockState state, double x, double y, double z, RandomSource random) {
        if (!state.is(ModTags.YIELDS_TWISTED_TIMBER) || random.nextDouble() >= StormsConfig.SERVER.twistedTimberChance.get()) {
            return;
        }
        ItemEntity item = new ItemEntity(level, x, y, z, new ItemStack(ModItems.TWISTED_TIMBER.get()),
            (random.nextDouble() - 0.5) * 0.2, 0.2, (random.nextDouble() - 0.5) * 0.2);
        item.setDefaultPickUpDelay();
        level.addFreshEntity(item);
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

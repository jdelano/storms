package dev.storms.menu;

import dev.storms.block.WeatherControllerBlock;
import dev.storms.physics.EnhancedFujita;
import dev.storms.registry.ModBlocks;
import dev.storms.registry.ModMenus;
import dev.storms.weather.WeatherMode;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The weather controller's screen, server side: it keeps the client told which weather the
 * controller is set to, and carries out the button presses. Each weather setting is button
 * {@code mode.ordinal()}; calling a tornado of a given rating is {@link #CALL_TORNADO} plus
 * {@code rating.ordinal()}.
 */
public class WeatherControllerMenu extends AbstractContainerMenu {
    public static final int CALL_TORNADO = WeatherMode.values().length;

    private final ContainerLevelAccess access;
    private final BlockPos pos;
    private int clientMode;

    /** Client side: opened from the server's request, which carries the controller's position. */
    public WeatherControllerMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf extraData) {
        this(containerId, inventory, ContainerLevelAccess.NULL, extraData.readBlockPos());
    }

    public WeatherControllerMenu(int containerId, Inventory inventory, ContainerLevelAccess access, BlockPos pos) {
        super(ModMenus.WEATHER_CONTROLLER.get(), containerId);
        this.access = access;
        this.pos = pos;
        addDataSlot(new DataSlot() {
            @Override
            public int get() {
                return WeatherControllerMenu.this.access.evaluate((level, p) -> {
                    BlockState state = level.getBlockState(p);
                    return state.is(ModBlocks.WEATHER_CONTROLLER.get()) ? state.getValue(WeatherControllerBlock.MODE).ordinal() : 0;
                }, clientMode);
            }

            @Override
            public void set(int value) {
                clientMode = value;
            }
        });
    }

    public BlockPos pos() {
        return pos;
    }

    /** The weather the controller is set to, as last reported by the server. */
    public WeatherMode mode() {
        WeatherMode[] modes = WeatherMode.values();
        return modes[Math.floorMod(clientMode, modes.length)];
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id < 0 || id >= CALL_TORNADO + EnhancedFujita.values().length) {
            return false;
        }
        access.execute((level, p) -> {
            if (!(level instanceof ServerLevel server) || !(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            if (id >= CALL_TORNADO) {
                WeatherControllerBlock.callTornado(server, p, serverPlayer, EnhancedFujita.values()[id - CALL_TORNADO]);
            } else {
                WeatherControllerBlock.setMode(server, p, WeatherMode.values()[id], serverPlayer);
            }
        });
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, ModBlocks.WEATHER_CONTROLLER.get());
    }
}

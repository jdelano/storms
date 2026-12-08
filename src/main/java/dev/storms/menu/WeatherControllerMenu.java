package dev.storms.menu;

import dev.storms.block.WeatherControllerBlock;
import dev.storms.registry.ModBlocks;
import dev.storms.registry.ModMenus;
import dev.storms.weather.CalledStorm;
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
 * controller is set to and what it can call up there, and carries out the button presses. Each
 * weather setting is button {@code mode.ordinal()}; calling a storm is {@link #button}.
 */
public class WeatherControllerMenu extends AbstractContainerMenu {
    /** The first button that calls a storm, after the weather settings. */
    public static final int CALL = 16;
    /** A data slot's value goes as a short: the bearings are whole degrees plus one, 0 for none. */
    private static final int NO_BEARING = 0;

    private final ContainerLevelAccess access;
    private final BlockPos pos;
    private int clientMode;
    private final DataSlot relevant = DataSlot.standalone();
    private final DataSlot allowed = DataSlot.standalone();
    /** 0 until the server's survey arrives, then 1 where there is no weather and 2 where there is. */
    private final DataSlot storms = DataSlot.standalone();
    private final DataSlot seaBearing = DataSlot.standalone();
    private final DataSlot openSeaBearing = DataSlot.standalone();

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
        addDataSlot(relevant);
        addDataSlot(allowed);
        addDataSlot(storms);
        addDataSlot(seaBearing);
        addDataSlot(openSeaBearing);
        // Server side: look round once, as the screen opens.
        access.execute((level, p) -> {
            if (level instanceof ServerLevel server) {
                WeatherControllerBlock.Survey survey = WeatherControllerBlock.survey(server, p);
                relevant.set(survey.relevant());
                allowed.set(survey.allowed());
                storms.set(survey.storms() ? 2 : 1);
                seaBearing.set(encode(survey.seaBearing()));
                openSeaBearing.set(encode(survey.openSeaBearing()));
            }
        });
    }

    private static int encode(double bearing) {
        return Double.isNaN(bearing) ? NO_BEARING : 1 + Math.floorMod((int) Math.round(Math.toDegrees(bearing)), 360);
    }

    private static double decode(int value) {
        return value == NO_BEARING ? Double.NaN : Math.toRadians(value - 1);
    }

    /** The button that calls a storm of this kind and strength (counted from 0). */
    public static int button(CalledStorm kind, int strength) {
        return CALL + kind.ordinal() * CalledStorm.MAX_STRENGTHS + strength;
    }

    public BlockPos pos() {
        return pos;
    }

    /** The weather the controller is set to, as last reported by the server. */
    public WeatherMode mode() {
        WeatherMode[] modes = WeatherMode.values();
        return modes[Math.floorMod(clientMode, modes.length)];
    }

    /** Whether the place suits this kind: the climate, the sea nearby. */
    public boolean suits(CalledStorm kind) {
        return (relevant.get() & kind.bit()) != 0;
    }

    /** Whether the server lets controllers call this kind. */
    public boolean allowed(CalledStorm kind) {
        return (allowed.get() & kind.bit()) != 0;
    }

    /** Whether the server's look round the controller has reached the client yet. */
    public boolean surveyed() {
        return storms.get() != 0;
    }

    /** Whether this dimension has weather at all (the Nether and the End don't). */
    public boolean hasStorms() {
        return storms.get() == 2;
    }

    /** The direction (radians, atan2(z, x)) of the warm sea a hurricane would come from, or NaN. */
    public double seaBearing() {
        return decode(seaBearing.get());
    }

    /** The direction of the ocean a tsunami would come from, or NaN. */
    public double openSeaBearing() {
        return decode(openSeaBearing.get());
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        int kinds = CalledStorm.values().length;
        boolean mode = id >= 0 && id < WeatherMode.values().length;
        boolean call = id >= CALL && id < CALL + kinds * CalledStorm.MAX_STRENGTHS
            && (id - CALL) % CalledStorm.MAX_STRENGTHS < CalledStorm.values()[(id - CALL) / CalledStorm.MAX_STRENGTHS].strengths();
        if (!mode && !call) {
            return false;
        }
        access.execute((level, p) -> {
            if (!(level instanceof ServerLevel server) || !(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            if (call) {
                CalledStorm kind = CalledStorm.values()[(id - CALL) / CalledStorm.MAX_STRENGTHS];
                WeatherControllerBlock.call(server, p, serverPlayer, kind, (id - CALL) % CalledStorm.MAX_STRENGTHS);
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

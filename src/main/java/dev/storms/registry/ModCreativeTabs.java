package dev.storms.registry;

import dev.storms.Storms;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Storms.MODID);

    public static final Supplier<CreativeModeTab> STORMS = TABS.register("storms", () -> CreativeModeTab.builder()
        .title(Component.translatable("itemGroup.storms"))
        .icon(() -> new ItemStack(ModItems.WEATHER_CONTROLLER.get()))
        .displayItems((params, output) -> {
            output.accept(ModItems.TWISTED_LOG.get());
            output.accept(ModItems.TWISTED_TIMBER.get());
            output.accept(ModItems.TWISTED_PLANKS.get());
            output.accept(ModItems.SHAKEN_SAND.get());
            output.accept(ModItems.SHAKEN_RED_SAND.get());
            output.accept(ModItems.CHARRED_LOG.get());
            output.accept(ModItems.VOLCANIC_ASH.get());
            output.accept(ModItems.METEORITE.get());
            output.accept(ModItems.HAILSTONE.get());
            output.accept(ModItems.BOTTLED_RAIN.get());
            output.accept(ModItems.LIGHTNING_IN_A_BOTTLE.get());
            output.accept(ModItems.CHARGED_ENDER_PEARL.get());
            output.accept(ModItems.STORM_CORE.get());
            output.accept(ModItems.WEATHER_CONTROLLER.get());
            output.accept(ModItems.WEATHER_RADAR.get());
            output.accept(ModItems.TORNADO_SIREN.get());
            output.accept(ModItems.CHARGED_ENDERMAN_SPAWN_EGG.get());
        })
        .build());

    private ModCreativeTabs() {
    }
}

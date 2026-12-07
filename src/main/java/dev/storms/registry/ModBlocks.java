package dev.storms.registry;

import dev.storms.Storms;
import dev.storms.block.WeatherControllerBlock;
import dev.storms.weather.WeatherMode;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Storms.MODID);

    public static final DeferredBlock<WeatherControllerBlock> WEATHER_CONTROLLER = BLOCKS.registerBlock(
        "weather_controller", WeatherControllerBlock::new,
        p -> p.mapColor(MapColor.COLOR_GRAY)
            .requiresCorrectToolForDrops()
            .strength(30.0F, 1200.0F)
            .sound(SoundType.NETHERITE_BLOCK)
            .lightLevel(state -> state.getValue(WeatherControllerBlock.MODE) == WeatherMode.OFF ? 0 : 9)
            .pushReaction(PushReaction.BLOCK));

    private ModBlocks() {
    }
}

package dev.storms.registry;

import dev.storms.Storms;
import dev.storms.block.TornadoSirenBlock;
import dev.storms.block.TwistedLogBlock;
import dev.storms.block.TwistedWoodBlock;
import dev.storms.block.WeatherControllerBlock;
import dev.storms.block.WeatherRadarBlock;
import dev.storms.weather.WeatherMode;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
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

    /** A Doppler radar that shows the storms around it, and warns of tornadoes with a redstone signal. */
    public static final DeferredBlock<WeatherRadarBlock> WEATHER_RADAR = BLOCKS.registerBlock(
        "weather_radar", WeatherRadarBlock::new,
        p -> p.mapColor(MapColor.METAL)
            .requiresCorrectToolForDrops()
            .strength(3.5F, 6.0F)
            .sound(SoundType.METAL)
            .noOcclusion());

    /** An outdoor warning siren that wails while a tornado is near. */
    public static final DeferredBlock<TornadoSirenBlock> TORNADO_SIREN = BLOCKS.registerBlock(
        "tornado_siren", TornadoSirenBlock::new,
        p -> p.mapColor(MapColor.COLOR_YELLOW)
            .requiresCorrectToolForDrops()
            .strength(3.5F, 6.0F)
            .sound(SoundType.METAL)
            .lightLevel(state -> state.getValue(TornadoSirenBlock.SOUNDING) ? 10 : 0)
            .noOcclusion());

    /** A log a tornado wrenched but couldn't tear away. */
    public static final DeferredBlock<TwistedLogBlock> TWISTED_LOG = BLOCKS.registerBlock("twisted_log", TwistedLogBlock::new,
        p -> p.mapColor(MapColor.WOOD).instrument(NoteBlockInstrument.BASS).strength(2.0F).sound(SoundType.WOOD).ignitedByLava());

    /** What a tornado leaves of planks it wrenched but couldn't tear away. Mined, it gives twisted planks. */
    public static final DeferredBlock<TwistedWoodBlock> TWISTED_TIMBER = BLOCKS.registerBlock("twisted_timber", TwistedWoodBlock::new,
        p -> p.mapColor(MapColor.WOOD).instrument(NoteBlockInstrument.BASS).strength(2.0F, 3.0F).sound(SoundType.WOOD).ignitedByLava());

    /** Planks with the storm's swirl in their grain, from twisted logs and twisted timber. */
    public static final DeferredBlock<TwistedWoodBlock> TWISTED_PLANKS = BLOCKS.registerBlock("twisted_planks", TwistedWoodBlock::new,
        p -> p.mapColor(MapColor.WOOD).instrument(NoteBlockInstrument.BASS).strength(2.0F, 3.0F).sound(SoundType.WOOD).ignitedByLava());

    private ModBlocks() {
    }
}

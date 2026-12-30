package dev.storms.registry;

import dev.storms.Storms;
import dev.storms.block.CharredLogBlock;
import dev.storms.block.TornadoSirenBlock;
import dev.storms.block.TwistedLogBlock;
import dev.storms.block.TwistedWoodBlock;
import dev.storms.block.WeatherControllerBlock;
import dev.storms.block.WeatherRadarBlock;
import dev.storms.weather.WeatherMode;
import net.minecraft.util.ColorRGBA;
import net.minecraft.world.level.block.SandBlock;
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

    /** Sand an earthquake shook: packed down and rippled. It falls like sand, and smelts into glass. */
    public static final DeferredBlock<SandBlock> SHAKEN_SAND = BLOCKS.registerBlock("shaken_sand",
        p -> new SandBlock(new ColorRGBA(0xCBBB8A), p),
        p -> p.mapColor(MapColor.SAND).instrument(NoteBlockInstrument.SNARE).strength(0.5F).sound(SoundType.SAND));

    /** Red sand an earthquake shook. */
    public static final DeferredBlock<SandBlock> SHAKEN_RED_SAND = BLOCKS.registerBlock("shaken_red_sand",
        p -> new SandBlock(new ColorRGBA(0xAD6129), p),
        p -> p.mapColor(MapColor.COLOR_ORANGE).instrument(NoteBlockInstrument.SNARE).strength(0.5F).sound(SoundType.SAND));

    /**
     * A tree trunk a firestorm burned. It smoulders at first, glowing, smoking and burning what
     * stands on it, then cools to black charcoal.
     */
    public static final DeferredBlock<CharredLogBlock> CHARRED_LOG = BLOCKS.registerBlock("charred_log", CharredLogBlock::new,
        p -> p.mapColor(MapColor.COLOR_BLACK).instrument(NoteBlockInstrument.BASS).strength(1.5F).sound(SoundType.WOOD)
            .lightLevel(state -> CharredLogBlock.smouldering(state) ? 6 : 0)
            .emissiveRendering((state, level, pos) -> CharredLogBlock.smouldering(state))
            .isValidSpawn((state, level, pos, type) -> !CharredLogBlock.smouldering(state) || type.fireImmune()));

    public static final DeferredBlock<dev.storms.block.VolcanicAshBlock> VOLCANIC_ASH = BLOCKS.registerBlock("volcanic_ash",
        dev.storms.block.VolcanicAshBlock::new,
        p -> p.mapColor(MapColor.COLOR_GRAY).replaceable().forceSolidOff().strength(0.2F).sound(SoundType.SAND)
            .isViewBlocking((state, level, pos) -> state.getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS) >= 8)
            .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY));

    public static final DeferredBlock<dev.storms.block.MeteoriteBlock> METEORITE = BLOCKS.registerBlock("meteorite",
        dev.storms.block.MeteoriteBlock::new,
        p -> p.mapColor(MapColor.COLOR_BLACK).instrument(NoteBlockInstrument.BASEDRUM).requiresCorrectToolForDrops().strength(5.0F, 9.0F)
            .sound(SoundType.NETHERITE_BLOCK)
            .lightLevel(state -> dev.storms.block.MeteoriteBlock.hot(state) ? 10 : 0)
            .emissiveRendering((state, level, pos) -> dev.storms.block.MeteoriteBlock.hot(state))
            .isValidSpawn((state, level, pos, type) -> !dev.storms.block.MeteoriteBlock.hot(state) || type.fireImmune()));

    private ModBlocks() {
    }
}

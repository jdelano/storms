package dev.storms.registry;

import dev.storms.Storms;
import dev.storms.item.HailstoneItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Storms.MODID);

    public static final DeferredItem<BlockItem> TWISTED_LOG = ITEMS.registerSimpleBlockItem(ModBlocks.TWISTED_LOG);
    public static final DeferredItem<BlockItem> TWISTED_TIMBER = ITEMS.registerSimpleBlockItem(ModBlocks.TWISTED_TIMBER);
    public static final DeferredItem<BlockItem> TWISTED_PLANKS = ITEMS.registerSimpleBlockItem(ModBlocks.TWISTED_PLANKS);
    public static final DeferredItem<BlockItem> SHAKEN_SAND = ITEMS.registerSimpleBlockItem(ModBlocks.SHAKEN_SAND);
    public static final DeferredItem<BlockItem> SHAKEN_RED_SAND = ITEMS.registerSimpleBlockItem(ModBlocks.SHAKEN_RED_SAND);
    public static final DeferredItem<BlockItem> CHARRED_LOG = ITEMS.registerSimpleBlockItem(ModBlocks.CHARRED_LOG);
    public static final DeferredItem<BlockItem> VOLCANIC_ASH = ITEMS.registerSimpleBlockItem(ModBlocks.VOLCANIC_ASH);
    public static final DeferredItem<BlockItem> METEORITE = ITEMS.registerSimpleBlockItem(ModBlocks.METEORITE);

    /** Ice from a storm's hail core. It melts if it is left lying on the ground. */
    public static final DeferredItem<HailstoneItem> HAILSTONE = ITEMS.registerItem("hailstone", HailstoneItem::new);

    /** Rain caught in a glass bottle from inside a storm. */
    public static final DeferredItem<Item> BOTTLED_RAIN = ITEMS.registerSimpleItem("bottled_rain",
        p -> p.stacksTo(16).craftRemainder(Items.GLASS_BOTTLE).rarity(Rarity.UNCOMMON));

    /** A charged creeper's lightning, caught in a glass bottle. */
    public static final DeferredItem<Item> LIGHTNING_IN_A_BOTTLE = ITEMS.registerSimpleItem("lightning_in_a_bottle",
        p -> p.stacksTo(16).craftRemainder(Items.GLASS_BOTTLE).rarity(Rarity.RARE).component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true));

    /** Dropped by a charged enderman killed by a player. */
    public static final DeferredItem<Item> CHARGED_ENDER_PEARL = ITEMS.registerSimpleItem("charged_ender_pearl",
        p -> p.stacksTo(16).rarity(Rarity.RARE));

    public static final DeferredItem<SpawnEggItem> CHARGED_ENDERMAN_SPAWN_EGG = ITEMS.registerItem("charged_enderman_spawn_egg",
        SpawnEggItem::new, p -> p.spawnEgg(ModEntities.CHARGED_ENDERMAN.get()));

    /** The heart of a weather controller, made from the remnants of storms. */
    public static final DeferredItem<Item> STORM_CORE = ITEMS.registerSimpleItem("storm_core",
        p -> p.stacksTo(16).rarity(Rarity.EPIC).fireResistant().component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true));

    public static final DeferredItem<BlockItem> WEATHER_CONTROLLER = ITEMS.registerSimpleBlockItem(ModBlocks.WEATHER_CONTROLLER,
        p -> p.rarity(Rarity.EPIC).fireResistant());

    public static final DeferredItem<BlockItem> WEATHER_RADAR = ITEMS.registerSimpleBlockItem(ModBlocks.WEATHER_RADAR);

    public static final DeferredItem<BlockItem> TORNADO_SIREN = ITEMS.registerSimpleBlockItem(ModBlocks.TORNADO_SIREN);

    private ModItems() {
    }
}

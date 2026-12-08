package dev.storms.registry;

import dev.storms.Storms;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

public final class ModTags {
    /** Blocks tornadoes never remove. */
    public static final TagKey<Block> TORNADO_PROOF = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(Storms.MODID, "tornado_proof"));
    /** Blocks earthquakes never shake down or cut through, and floods never wash away. */
    public static final TagKey<Block> QUAKE_PROOF = block("quake_proof");
    /** Wooden blocks: when a tornado tears one away, the solid wood it was attached to can be twisted. */
    public static final TagKey<Block> WOOD_FRAME = block("wood_frame");
    /** Blocks a tornado twists into twisted logs. */
    public static final TagKey<Block> TWISTS_INTO_LOG = block("twists_into_log");
    /** Blocks a tornado twists into twisted timber. */
    public static final TagKey<Block> TWISTS_INTO_TIMBER = block("twists_into_timber");
    /** What a tornado leaves of the wood it twisted. It holds out against stronger winds than fresh wood. */
    public static final TagKey<Block> TWISTED_WOOD = block("twisted_wood");
    /** Remnants of storms: having any of them unlocks the storm core recipe. */
    public static final TagKey<Item> STORM_REMNANTS = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(Storms.MODID, "storm_remnants"));
    /** Entities the wind never moves. */
    public static final TagKey<EntityType<?>> WIND_IMMUNE = TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(Storms.MODID, "wind_immune"));

    private ModTags() {
    }

    private static TagKey<Block> block(String name) {
        return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(Storms.MODID, name));
    }
}

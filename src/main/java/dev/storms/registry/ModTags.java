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
    /** Wooden blocks that can leave twisted timber behind when a tornado tears them apart. */
    public static final TagKey<Block> YIELDS_TWISTED_TIMBER = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(Storms.MODID, "yields_twisted_timber"));
    /** Remnants of storms: having any of them unlocks the storm core recipe. */
    public static final TagKey<Item> STORM_REMNANTS = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(Storms.MODID, "storm_remnants"));
    /** Entities the wind never moves. */
    public static final TagKey<EntityType<?>> WIND_IMMUNE = TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(Storms.MODID, "wind_immune"));

    private ModTags() {
    }
}

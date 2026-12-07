package dev.storms.registry;

import dev.storms.Storms;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;

public final class ModTags {
    /** Blocks tornadoes never remove. */
    public static final TagKey<Block> TORNADO_PROOF = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(Storms.MODID, "tornado_proof"));
    /** Entities the wind never moves. */
    public static final TagKey<EntityType<?>> WIND_IMMUNE = TagKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(Storms.MODID, "wind_immune"));

    private ModTags() {
    }
}

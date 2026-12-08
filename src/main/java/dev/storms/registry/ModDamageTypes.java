package dev.storms.registry;

import dev.storms.Storms;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageType;

/** Data-driven damage types (see data/storms/damage_type). */
public final class ModDamageTypes {
    public static final ResourceKey<DamageType> TORNADO = key("tornado");
    public static final ResourceKey<DamageType> FLYING_DEBRIS = key("flying_debris");
    public static final ResourceKey<DamageType> HAIL = key("hail");
    public static final ResourceKey<DamageType> TSUNAMI = key("tsunami");

    private static ResourceKey<DamageType> key(String name) {
        return ResourceKey.create(Registries.DAMAGE_TYPE, Identifier.fromNamespaceAndPath(Storms.MODID, name));
    }

    private ModDamageTypes() {
    }
}

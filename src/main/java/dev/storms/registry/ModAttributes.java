package dev.storms.registry;

import dev.storms.Storms;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Attributes other mods raise to shelter one living entity from storms, wholly (1) or partly.
 * All three are 0 by default, every living entity has them, and they are synced to the owning
 * client, which moves its own player and draws its own fog.
 */
public final class ModAttributes {
    public static final DeferredRegister<Attribute> ATTRIBUTES = DeferredRegister.create(Registries.ATTRIBUTE, Storms.MODID);

    /** Scales the wind's push on the entity, a funnel's lift and throw included, by 1 − value. */
    public static final DeferredHolder<Attribute, Attribute> WIND_RESISTANCE = register("wind_resistance");
    /** Scales an earthquake's camera shake for a player, and its jostle of a mob, by 1 − value. */
    public static final DeferredHolder<Attribute, Attribute> QUAKE_RESISTANCE = register("quake_resistance");
    /** Scales the fog and the blowing snow and sand a storm brings around a player by 1 − value. */
    public static final DeferredHolder<Attribute, Attribute> STORM_SIGHT = register("storm_sight");

    private ModAttributes() {
    }

    private static DeferredHolder<Attribute, Attribute> register(String name) {
        return ATTRIBUTES.register(name, () -> new RangedAttribute("attribute.name." + Storms.MODID + "." + name, 0.0, 0.0, 1.0)
            .setSyncable(true));
    }

    /** Gives every kind of living entity the three attributes. */
    public static void onModifyAttributes(EntityAttributeModificationEvent event) {
        List<Holder<Attribute>> all = List.of(WIND_RESISTANCE, QUAKE_RESISTANCE, STORM_SIGHT);
        for (EntityType<? extends LivingEntity> type : event.getTypes()) {
            for (Holder<Attribute> attribute : all) {
                if (!event.has(type, attribute)) {
                    event.add(type, attribute);
                }
            }
        }
    }
}

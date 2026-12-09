package dev.storms.server;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;

/**
 * How far one of the shelter attributes ({@link dev.storms.registry.ModAttributes}) shelters an
 * entity from storms: 0 not at all, 1 wholly. Every use of the attributes goes through here.
 */
public final class StormShelter {
    private StormShelter() {
    }

    /** The attribute's value for the entity, 0..1: 0 for an entity that isn't living or lacks it. */
    public static double of(Entity e, Holder<Attribute> attribute) {
        if (!(e instanceof LivingEntity living)) {
            return 0.0;
        }
        AttributeInstance instance = living.getAttribute(attribute);
        if (instance == null) {
            return 0.0;
        }
        double v = instance.getValue();
        return v > 0.0 ? Math.min(v, 1.0) : 0.0;
    }
}

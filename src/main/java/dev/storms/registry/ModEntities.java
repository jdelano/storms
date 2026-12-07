package dev.storms.registry;

import dev.storms.Storms;
import dev.storms.entity.DebrisBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModEntities {
    public static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities(Storms.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<DebrisBlockEntity>> DEBRIS = ENTITIES.registerEntityType(
        "debris", DebrisBlockEntity::new, MobCategory.MISC,
        b -> b.noLootTable().noSave().sized(0.8F, 0.8F).clientTrackingRange(10).updateInterval(2));

    private ModEntities() {
    }
}

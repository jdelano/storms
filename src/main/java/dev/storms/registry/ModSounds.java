package dev.storms.registry;

import dev.storms.Storms;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, Storms.MODID);

    public static final DeferredHolder<SoundEvent, SoundEvent> TORNADO_ROAR = register("tornado.roar");
    public static final DeferredHolder<SoundEvent, SoundEvent> STORM_WIND = register("storm.wind");
    public static final DeferredHolder<SoundEvent, SoundEvent> HAIL = register("storm.hail");
    public static final DeferredHolder<SoundEvent, SoundEvent> DEBRIS_IMPACT = register("debris.impact");
    public static final DeferredHolder<SoundEvent, SoundEvent> SIREN_WAIL = register("siren.wail");
    public static final DeferredHolder<SoundEvent, SoundEvent> EARTHQUAKE_RUMBLE = register("earthquake.rumble");
    public static final DeferredHolder<SoundEvent, SoundEvent> TSUNAMI_ROAR = register("tsunami.roar");

    private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(Storms.MODID, name)));
    }

    private ModSounds() {
    }
}

package dev.storms;

import com.mojang.logging.LogUtils;
import dev.storms.entity.ChargedEnderMan;
import dev.storms.network.StormNetwork;
import dev.storms.registry.ModAttachments;
import dev.storms.registry.ModAttributes;
import dev.storms.registry.ModBlocks;
import dev.storms.registry.ModCreativeTabs;
import dev.storms.registry.ModEntities;
import dev.storms.registry.ModItems;
import dev.storms.registry.ModMenus;
import dev.storms.registry.ModParticles;
import dev.storms.registry.ModSounds;
import dev.storms.server.Remnants;
import dev.storms.server.ServerEvents;
import dev.storms.server.StormSleep;
import dev.storms.server.TornadoDrops;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import org.slf4j.Logger;

/**
 * Storms: realistic supercell thunderstorms and tornadoes.
 */
@Mod(Storms.MODID)
public final class Storms {
    public static final String MODID = "storms";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Storms(IEventBus modBus, ModContainer container) {
        ModBlocks.BLOCKS.register(modBus);
        ModItems.ITEMS.register(modBus);
        ModAttachments.ATTACHMENTS.register(modBus);
        ModCreativeTabs.TABS.register(modBus);
        ModMenus.MENUS.register(modBus);
        ModEntities.ENTITIES.register(modBus);
        ModSounds.SOUNDS.register(modBus);
        ModParticles.PARTICLES.register(modBus);
        ModAttributes.ATTRIBUTES.register(modBus);
        modBus.addListener(StormNetwork::register);
        modBus.addListener(Storms::onEntityAttributes);
        modBus.addListener(ModAttributes::onModifyAttributes);
        modBus.addListener(Storms::onSpawnPlacements);
        container.registerConfig(ModConfig.Type.SERVER, StormsConfig.SERVER_SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, StormsConfig.CLIENT_SPEC);
        ServerEvents.register(NeoForge.EVENT_BUS);
        StormSleep.register(NeoForge.EVENT_BUS);
        Remnants.register(NeoForge.EVENT_BUS);
        TornadoDrops.register(NeoForge.EVENT_BUS);
    }

    private static void onEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(ModEntities.CHARGED_ENDERMAN.get(), ChargedEnderMan.createAttributes().build());
    }

    private static void onSpawnPlacements(RegisterSpawnPlacementsEvent event) {
        event.register(ModEntities.CHARGED_ENDERMAN.get(), SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            ChargedEnderMan::checkSpawnRules, RegisterSpawnPlacementsEvent.Operation.REPLACE);
    }
}

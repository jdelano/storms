package dev.storms;

import com.mojang.logging.LogUtils;
import dev.storms.network.StormNetwork;
import dev.storms.registry.ModAttachments;
import dev.storms.registry.ModBlocks;
import dev.storms.registry.ModCreativeTabs;
import dev.storms.registry.ModEntities;
import dev.storms.registry.ModItems;
import dev.storms.registry.ModParticles;
import dev.storms.registry.ModSounds;
import dev.storms.server.Remnants;
import dev.storms.server.ServerEvents;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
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
        ModEntities.ENTITIES.register(modBus);
        ModSounds.SOUNDS.register(modBus);
        ModParticles.PARTICLES.register(modBus);
        modBus.addListener(StormNetwork::register);
        container.registerConfig(ModConfig.Type.SERVER, StormsConfig.SERVER_SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, StormsConfig.CLIENT_SPEC);
        ServerEvents.register(NeoForge.EVENT_BUS);
        Remnants.register(NeoForge.EVENT_BUS);
    }
}

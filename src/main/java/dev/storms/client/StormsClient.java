package dev.storms.client;

import dev.storms.Storms;
import dev.storms.client.particle.StormParticle;
import dev.storms.client.particle.StormParticleGroup;
import dev.storms.client.particle.StormSprites;
import dev.storms.client.render.DebrisBlockRenderer;
import dev.storms.client.render.StormRenderPipelines;
import dev.storms.network.StormSyncPayload;
import dev.storms.registry.ModEntities;
import dev.storms.server.EntityWindPhysics;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterParticleGroupsEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Client-only half of the mod: storm visuals, sound, local weather and the player's wind physics. */
@Mod(value = Storms.MODID, dist = Dist.CLIENT)
public final class StormsClient {
    public StormsClient(IEventBus modBus, ModContainer container) {
        modBus.addListener(StormsClient::onRegisterPayloadHandlers);
        modBus.addListener(StormSprites::registerProviders);
        modBus.addListener(StormsClient::onRegisterParticleGroups);
        modBus.addListener(StormRenderPipelines::register);
        modBus.addListener(StormsClient::onRegisterRenderers);
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);

        IEventBus game = NeoForge.EVENT_BUS;
        game.addListener(StormsClient::onClientTick);
        game.addListener(StormsClient::onEntityTick);
        game.addListener(StormsClient::onLoggingOut);
        game.addListener(LocalWeather::onRenderFog);
        game.addListener(LocalWeather::onFogColor);
        game.addListener(LocalWeather::onCameraAngles);
        game.addListener(LocalWeather::onExtractLevel);
    }

    private static void onRegisterPayloadHandlers(RegisterClientPayloadHandlersEvent event) {
        event.register(StormSyncPayload.TYPE, (payload, context) -> ClientStormManager.onSync(payload));
    }

    private static void onRegisterParticleGroups(RegisterParticleGroupsEvent event) {
        event.register(StormParticle.GROUP, StormParticleGroup::new);
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.DEBRIS.get(), DebrisBlockRenderer::new);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (!mc.isPaused()) {
            ClientStormManager.tick();
        }
        LocalWeather.tick(mc);
        StormEffects.tick(mc);
        StormSounds.tick(mc);
    }

    /** The local player and items are moved by this client, so it applies the wind to them. */
    private static void onEntityTick(EntityTickEvent.Pre event) {
        Entity entity = event.getEntity();
        if (!entity.level().isClientSide() || ClientStormManager.storms().isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (entity == mc.player || entity instanceof ItemEntity) {
            EntityWindPhysics.apply(entity, ClientStormManager.storms(), entity.level().getGameTime());
        }
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientStormManager.clear();
        StormEffects.reset();
        StormSounds.stopAll();
    }
}

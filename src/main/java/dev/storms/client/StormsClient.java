package dev.storms.client;

import dev.storms.Storms;
import dev.storms.client.particle.StormParticle;
import dev.storms.client.particle.StormParticleGroup;
import dev.storms.client.particle.StormSprites;
import dev.storms.client.render.ChargedEndermanRenderer;
import dev.storms.client.render.DebrisBlockRenderer;
import dev.storms.client.screen.WeatherControllerScreen;
import dev.storms.client.render.StormRenderPipelines;
import dev.storms.network.QuakeSyncPayload;
import dev.storms.network.StormSyncPayload;
import dev.storms.registry.ModEntities;
import dev.storms.registry.ModItems;
import dev.storms.registry.ModMenus;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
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
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Client-only half of the mod: storm visuals, sound, local weather and the player's wind physics. */
@Mod(value = Storms.MODID, dist = Dist.CLIENT)
public final class StormsClient {
    public StormsClient(IEventBus modBus, ModContainer container) {
        modBus.addListener(StormsClient::onRegisterPayloadHandlers);
        modBus.addListener(StormSprites::registerProviders);
        modBus.addListener(StormsClient::onRegisterParticleGroups);
        modBus.addListener(StormRenderPipelines::register);
        modBus.addListener((net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) -> dev.storms.client.render.ShaderCompat.init());
        modBus.addListener(StormsClient::onRegisterRenderers);
        modBus.addListener(StormsClient::onRegisterLayers);
        modBus.addListener(StormsClient::onRegisterScreens);
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) -> event.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.CAMERA_OVERLAYS,
            net.minecraft.resources.Identifier.fromNamespaceAndPath(Storms.MODID, "raindrops"), ScreenRain::render));
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) -> event.registerAbove(
            net.neoforged.neoforge.client.gui.VanillaGuiLayers.CAMERA_OVERLAYS,
            net.minecraft.resources.Identifier.fromNamespaceAndPath(Storms.MODID, "impact_flash"), (graphics, delta) -> {
                double f = ClientHazards.flash();
                if (f > 0.01) {
                    int a = (int) Math.round(Math.min(1.0, f) * 235.0);
                    graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), (a << 24) | 0xFFF6E8);
                }
            }));
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);

        IEventBus game = NeoForge.EVENT_BUS;
        game.addListener(StormsClient::onClientTick);
        game.addListener(StormsClient::onEntityTick);
        game.addListener(StormsClient::onLoggingOut);
        game.addListener(LocalWeather::onRenderFog);
        game.addListener(LocalWeather::onFogColor);
        game.addListener(LocalWeather::onCameraAngles);
        game.addListener(LocalWeather::onExtractLevel);
        game.addListener(dev.storms.client.render.StormMeshes::onAfterTranslucentBlocks);
        game.addListener(dev.storms.client.render.StormMeshes::onAfterWeather);
        game.addListener(dev.storms.client.render.StormMeshes::onAfterLevel);
        game.addListener(StormsClient::onItemTooltip);
    }

    /** Explains where each storm remnant comes from, and what the weather controller does. */
    private static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        String key;
        if (stack.is(ModItems.TWISTED_LOG.get())) {
            key = "twisted_log";
        } else if (stack.is(ModItems.CHARRED_LOG.get())) {
            key = "charred_log";
        } else if (stack.is(ModItems.VOLCANIC_ASH.get())) {
            key = "volcanic_ash";
        } else if (stack.is(ModItems.METEORITE.get())) {
            key = "meteorite";
        } else if (stack.is(ModItems.TWISTED_TIMBER.get())) {
            key = "twisted_timber";
        } else if (stack.is(ModItems.TWISTED_PLANKS.get())) {
            key = "twisted_planks";
        } else if (stack.is(ModItems.SHAKEN_SAND.get()) || stack.is(ModItems.SHAKEN_RED_SAND.get())) {
            key = "shaken_sand";
        } else if (stack.is(ModItems.HAILSTONE.get())) {
            key = "hailstone";
        } else if (stack.is(ModItems.BOTTLED_RAIN.get())) {
            key = "bottled_rain";
        } else if (stack.is(ModItems.LIGHTNING_IN_A_BOTTLE.get())) {
            key = "lightning_in_a_bottle";
        } else if (stack.is(ModItems.CHARGED_ENDER_PEARL.get())) {
            key = "charged_ender_pearl";
        } else if (stack.is(ModItems.STORM_CORE.get())) {
            key = "storm_core";
        } else if (stack.is(ModItems.WEATHER_CONTROLLER.get())) {
            key = "weather_controller";
        } else if (stack.is(ModItems.WEATHER_RADAR.get())) {
            key = "weather_radar";
        } else if (stack.is(ModItems.TORNADO_SIREN.get())) {
            key = "tornado_siren";
        } else {
            return;
        }
        List<Component> tooltip = event.getToolTip();
        int at = Math.min(1, tooltip.size());
        tooltip.add(at, Component.translatable("tooltip.storms." + key).withStyle(ChatFormatting.GRAY));
        if (stack.is(ModItems.WEATHER_CONTROLLER.get())) {
            tooltip.add(at + 1, Component.translatable("tooltip.storms.weather_controller.use").withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private static void onRegisterPayloadHandlers(RegisterClientPayloadHandlersEvent event) {
        event.register(StormSyncPayload.TYPE, (payload, context) -> ClientStormManager.onSync(payload));
        event.register(QuakeSyncPayload.TYPE, (payload, context) -> ClientQuakes.onSync(payload));
        event.register(dev.storms.network.FireSyncPayload.TYPE, (payload, context) -> ClientFires.apply(payload));
        event.register(dev.storms.network.VolcanoSyncPayload.TYPE, (payload, context) -> ClientVolcanoes.apply(payload));
        event.register(dev.storms.network.HazardSyncPayload.TYPE, (payload, context) -> ClientHazards.apply(payload));
        event.register(dev.storms.network.LeakPayload.TYPE, (payload, context) -> ClientLeaks.apply(payload));
        event.register(dev.storms.network.CoastBedPayload.TYPE, (payload, context) -> context.enqueueWork(() -> ClientCoast.onBed(payload)));
    }

    private static void onRegisterParticleGroups(RegisterParticleGroupsEvent event) {
        event.register(StormParticle.GROUP, StormParticleGroup::new);
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.DEBRIS.get(), DebrisBlockRenderer::new);
        event.registerEntityRenderer(ModEntities.CHARGED_ENDERMAN.get(), ChargedEndermanRenderer::new);
        event.registerEntityRenderer(net.minecraft.world.entity.EntityType.LIGHTNING_BOLT, dev.storms.client.render.StormLightningRenderer::new);
    }

    private static void onRegisterLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(ChargedEndermanRenderer.AURA, ChargedEndermanRenderer::createAuraLayer);
    }

    private static void onRegisterScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenus.WEATHER_CONTROLLER.get(), WeatherControllerScreen::new);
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
        ClientQuakes.tick(mc);
        ClientCoast.tick(mc);
        ClientFires.tick(mc);
        ClientVolcanoes.tick(mc);
        ClientHazards.tick(mc);
        dev.storms.client.render.LightningFlashes.tick(mc);
        dev.storms.client.render.StormMeshes.tick(mc);
        ScreenRain.tick(mc);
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
        ClientQuakes.clear();
        ClientCoast.clear();
        ClientLeaks.clear();
        ClientFires.clear();
        ClientVolcanoes.clear();
        ClientHazards.clear();
        StormEffects.reset();
        StormSounds.stopAll();
        dev.storms.client.render.LightningFlashes.clear();
        ScreenRain.clear();
    }
}

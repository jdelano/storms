package dev.storms.client;

import dev.storms.client.screen.WeatherRadarScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Client-only actions that common code (blocks, items) asks for. Common code calls these only
 * on the client, so a dedicated server never loads this class or the screens it opens.
 */
public final class ClientHooks {
    private ClientHooks() {
    }

    public static void openRadar(BlockPos pos) {
        Minecraft.getInstance().setScreen(new WeatherRadarScreen(pos));
    }
}

package dev.storms.mixin.client;

import dev.storms.client.LocalWeather;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Draws rain column by column according to weather controllers: none over a chunk held clear, and
 * over a rained-on chunk in an otherwise dry world, none outside it. Snow falls over a chunk held
 * in a snowstorm and under a blizzard, whatever the biome.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
    @Inject(method = "getPrecipitationAt", at = @At("HEAD"), cancellable = true)
    private void storms$controlledColumns(Level level, BlockPos pos, CallbackInfoReturnable<Biome.Precipitation> cir) {
        Biome.Precipitation precipitation = LocalWeather.columnPrecipitation(level, pos);
        if (precipitation != null) {
            cir.setReturnValue(precipitation);
        }
    }
}

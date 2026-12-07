package dev.storms.mixin;

import dev.storms.weather.LocalPrecipitation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets weather controllers and storms decide whether it rains on a block. */
@Mixin(Level.class)
public abstract class LevelMixin {
    @Inject(method = "precipitationAt", at = @At("HEAD"), cancellable = true)
    private void storms$localPrecipitation(BlockPos pos, CallbackInfoReturnable<Biome.Precipitation> cir) {
        Biome.Precipitation precipitation = LocalPrecipitation.override((Level) (Object) this, pos);
        if (precipitation != null) {
            cir.setReturnValue(precipitation);
        }
    }
}

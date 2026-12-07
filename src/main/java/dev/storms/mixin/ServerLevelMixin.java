package dev.storms.mixin;

import dev.storms.weather.LocalPrecipitation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Lets snow pile up and cauldrons fill where it is raining locally, not only in world-wide rain. */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @Redirect(method = "tickPrecipitation", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;isRaining()Z"))
    private boolean storms$isPrecipitatingHere(ServerLevel level, BlockPos pos) {
        return LocalPrecipitation.isPrecipitating(level, pos);
    }
}

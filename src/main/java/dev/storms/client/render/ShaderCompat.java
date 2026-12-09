package dev.storms.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.logging.LogUtils;
import dev.storms.StormsConfig;
import java.lang.reflect.Method;
import net.neoforged.fml.ModList;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Storms with shader packs, through Iris.
 *
 * <p>A shader pack draws the world with its own programs, and Iris only knows which program to
 * draw a pipeline with for the game's own pipelines. Left to itself it draws the storm pipeline
 * wrongly, so clouds and funnels all but vanish. This tells Iris to draw it the way it draws
 * translucent particles, which is what storm sprites are. Iris is reached by reflection, so it
 * stays an optional dependency.
 *
 * <p>A shader pack's particle program does far more work for each pixel than the game's own, and
 * storms are hundreds of large overlapping sprites, so with a pack on they are drawn with fewer,
 * more opaque sprites ({@link #detailScale()}).
 */
public final class ShaderCompat {
    private static final Logger LOG = LogUtils.getLogger();
    private static @Nullable Object iris;
    private static @Nullable Method shaderPackInUse;
    private static boolean preview;

    private ShaderCompat() {
    }

    /** Hooks the storm pipeline into Iris, if Iris is installed. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void init() {
        if (!ModList.get().isLoaded("iris")) {
            return;
        }
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Class<? extends Enum> program = (Class<? extends Enum>) Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Object instance = api.getMethod("getInstance").invoke(null);
            api.getMethod("assignPipeline", RenderPipeline.class, program)
                .invoke(instance, StormRenderPipelines.STORM_CLOUD, Enum.valueOf(program, "PARTICLES_TRANSLUCENT"));
            shaderPackInUse = api.getMethod("isShaderPackInUse");
            iris = instance;
            LOG.info("Storm clouds and funnels will be drawn by shader packs as translucent particles");
        } catch (ReflectiveOperationException | LinkageError | IllegalArgumentException e) {
            LOG.warn("Couldn't hook storm rendering into Iris: storms may not show with a shader pack", e);
        }
    }

    /** Share of the usual number of storm sprites to draw: less than 1 with a shader pack on. */
    public static double detailScale() {
        return preview || shaderPackInUse() ? StormsConfig.CLIENT.shaderPackDetail.get() : 1.0;
    }

    /** For tests: draws storms with the detail used for shader packs, without one. */
    public static void previewShaderPackDetail(boolean on) {
        preview = on;
    }

    /** Whether a shader pack is drawing the world now. */
    public static boolean shaderPackInUse() {
        Object instance = iris;
        Method method = shaderPackInUse;
        if (instance == null || method == null) {
            return false;
        }
        try {
            return (Boolean) method.invoke(instance);
        } catch (ReflectiveOperationException | ClassCastException e) {
            return false;
        }
    }
}

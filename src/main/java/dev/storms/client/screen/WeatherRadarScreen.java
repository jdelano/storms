package dev.storms.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import dev.storms.StormsConfig;
import dev.storms.block.WeatherRadarBlock;
import dev.storms.client.ClientStormManager;
import dev.storms.client.LocalWeather;
import dev.storms.physics.EnhancedFujita;
import dev.storms.server.StormManager;
import dev.storms.sim.Radar;
import dev.storms.sim.StormPhase;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoOutlook;
import dev.storms.sim.TornadoState;
import dev.storms.weather.ChunkWeather;
import dev.storms.weather.WeatherMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;
import net.minecraft.world.level.biome.Biome;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import org.lwjgl.system.MemoryUtil;

/**
 * The weather radar's screen: a radar scope centred on the radar, with the storms painted the
 * way a weather service shows them, and a side panel that sums up each storm.
 *
 * <p>The scope shows either rain (reflectivity) or wind (Doppler velocity). Like a real radar's
 * display it is refreshed by the beam as it sweeps round, so what lies just behind the beam is
 * the newest. Storm tracks, hail cores and tornadoes are marked on top, live.
 */
public class WeatherRadarScreen extends Screen {
    private static final int WIDTH = 392;
    private static final int HEIGHT = 238;
    /** The scope's diameter on screen, in GUI pixels. */
    private static final int SCOPE = 212;
    private static final int SCOPE_X = 8;
    private static final int SCOPE_Y = 19;
    /** The scope is drawn into a texture at twice the GUI resolution, so lines stay fine. */
    private static final int TEX = SCOPE * 2;
    /** Radar data is kept per cell, one GUI pixel across. */
    private static final int GRID = SCOPE;
    private static final int SIDE_X = SCOPE_X + SCOPE + 8;
    private static final int SIDE_W = WIDTH - SIDE_X - 8;
    private static final int CHIP_H = 15;
    private static final int[] RANGES = {256, 512, 1024};
    private static final double SWEEP_SECONDS = 4.0;
    private static final double TRAIL = Math.toRadians(60.0);
    private static final double TWO_PI = Math.PI * 2.0;
    private static final double MS_TO_MPH = 2.23694;

    private static final int LABEL = 0xFF404040;
    private static final int FAINT = 0xFF5E5E5E;
    private static final int GOLD = 0xFFFFC000;
    private static final int SCOPE_BG = 0xFF07140E;
    private static final int RING = 0xFF2E6B4A;
    private static final int GLOW = 0xFF46FF96;
    private static final int TORNADO_RED = 0xFFFF1E1E;
    private static final int HAIL_GREEN = 0xFF3CFF3C;

    /** Remembered while the game runs, so the radar opens the way it was left. */
    private static int rangeIndex = 1;
    private static boolean windMode;

    // Geometry shared by every radar screen: each texel's bearing and distance from the centre,
    // and the scope's cells in order of bearing, so the beam can refresh exactly what it sweeps.
    private static final float[] TEX_ANGLE = new float[TEX * TEX];
    private static final float[] TEX_RADIUS = new float[TEX * TEX];
    private static final byte[] TEX_GRID = new byte[TEX * TEX];
    private static final int[] CELL_ORDER;
    private static final float[] CELL_ANGLE;

    static {
        double half = TEX / 2.0;
        for (int y = 0; y < TEX; y++) {
            for (int x = 0; x < TEX; x++) {
                double dx = x + 0.5 - half;
                double dy = y + 0.5 - half;
                int i = y * TEX + x;
                TEX_ANGLE[i] = (float) bearing(dx, dy);
                double r = Math.sqrt(dx * dx + dy * dy);
                TEX_RADIUS[i] = (float) (r / half);
                // Range rings every quarter of the range, and a faint north-south and east-west cross.
                double ring = r / (half / 4.0);
                boolean onRing = Math.abs(ring - Math.round(ring)) * (half / 4.0) < 0.75 && Math.round(ring) >= 1;
                TEX_GRID[i] = (byte) (onRing ? 1 : (Math.abs(dx) < 0.6 || Math.abs(dy) < 0.6) ? 2 : 0);
            }
        }
        List<int[]> cells = new ArrayList<>();
        double ch = GRID / 2.0;
        for (int y = 0; y < GRID; y++) {
            for (int x = 0; x < GRID; x++) {
                double dx = x + 0.5 - ch;
                double dy = y + 0.5 - ch;
                if (dx * dx + dy * dy <= ch * ch) {
                    cells.add(new int[]{y * GRID + x, Float.floatToIntBits((float) bearing(dx, dy))});
                }
            }
        }
        cells.sort(Comparator.comparingDouble(c -> Float.intBitsToFloat(c[1])));
        CELL_ORDER = new int[cells.size()];
        CELL_ANGLE = new float[cells.size()];
        for (int i = 0; i < cells.size(); i++) {
            CELL_ORDER[i] = cells.get(i)[0];
            CELL_ANGLE[i] = Float.intBitsToFloat(cells.get(i)[1]);
        }
    }

    private final BlockPos pos;
    private final double rx;
    private final double rz;
    private final Radar radar = new Radar();
    private final int[] cellColor = new int[GRID * GRID];
    private final float[] cellDbz = new float[GRID * GRID];
    private final float[] cellWind = new float[GRID * GRID];
    /** Whether each cell's echo is mostly snow, drawn in the snow colours. */
    private final boolean[] cellSnow = new boolean[GRID * GRID];
    private final boolean[] cellDust = new boolean[GRID * GRID];
    private final int[] frame = new int[TEX * TEX];
    private final double[] approach = new double[2];
    private final double[] point = new double[2];
    private final List<Label> labels = new ArrayList<>();
    private DynamicTexture texture;
    private double lastBeam = -1.0;
    private int leftPos;
    private int topPos;
    private int ticks;

    public WeatherRadarScreen(BlockPos pos) {
        super(Component.translatable("block.storms.weather_radar"));
        this.pos = pos;
        this.rx = pos.getX() + 0.5;
        this.rz = pos.getZ() + 0.5;
    }

    /** Bearing of a screen offset, clockwise from north (up), in [0, 2π). */
    private static double bearing(double dx, double dy) {
        double a = Math.atan2(dx, -dy);
        return a < 0 ? a + TWO_PI : a;
    }

    @Override
    protected void init() {
        leftPos = (width - WIDTH) / 2;
        topPos = (height - HEIGHT) / 2;
        if (texture == null) {
            texture = new DynamicTexture(() -> "storms weather radar", TEX, TEX, true);
        }
        lastBeam = -1.0;
    }

    @Override
    public void removed() {
        if (texture != null) {
            texture.close();
            texture = null;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private double range() {
        return RANGES[rangeIndex];
    }

    /** Ring around a storm under a tornado watch. */
    private static final int WATCH_YELLOW = 0xFFFFD020;

    private static int warningRange() {
        try {
            return StormsConfig.SERVER.radarWarningRange.get();
        } catch (IllegalStateException notLoaded) {
            return 320;
        }
    }

    @Override
    public void tick() {
        ticks++;
        if (minecraft.player == null || minecraft.level == null
            || minecraft.player.distanceToSqr(rx, pos.getY() + 0.5, rz) > 64.0
            || !(minecraft.level.getBlockState(pos).getBlock() instanceof WeatherRadarBlock)) {
            onClose();
            return;
        }
        if (warningTornado() != null && ticks % 40 == 1) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BIT.value(), 2.0F, 0.6F));
        }
    }

    /** The tornado close enough for a warning, if any. */
    private TornadoState warningTornado() {
        TornadoState t = Radar.nearestTornado(ClientStormManager.storms(), rx, rz);
        if (t == null || Radar.warningSignal(Math.hypot(t.x - rx, t.z - rz), warningRange()) == 0) {
            return null;
        }
        return t;
    }

    // ---- Radar data -----------------------------------------------------------------------

    /** Brings the cells the beam swept since the last frame up to date. */
    private void sweep(double beam) {
        if (lastBeam < 0.0) {
            for (int cell : CELL_ORDER) {
                measure(cell);
            }
        } else if (beam >= lastBeam) {
            measureBetween(lastBeam, beam);
        } else {
            measureBetween(lastBeam, TWO_PI);
            measureBetween(0.0, beam);
        }
        lastBeam = beam;
    }

    private void measureBetween(double from, double to) {
        int i = lowerBound(from);
        int end = lowerBound(to);
        for (; i < end; i++) {
            measure(CELL_ORDER[i]);
        }
    }

    private static int lowerBound(double angle) {
        int lo = 0;
        int hi = CELL_ANGLE.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (CELL_ANGLE[mid] < angle) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    private double cellX(int cell) {
        return rx + ((cell % GRID + 0.5) / GRID * 2.0 - 1.0) * range();
    }

    private double cellZ(int cell) {
        return rz + ((cell / GRID + 0.5) / GRID * 2.0 - 1.0) * range();
    }

    private void measure(int cell) {
        ClientLevel level = minecraft.level;
        double x = cellX(cell);
        double z = cellZ(cell);
        Collection<StormState> storms = ClientStormManager.storms();
        // The world's ordinary weather; storms are measured on their own.
        double rain = LocalWeather.worldRain(level);
        double thunder = LocalWeather.worldThunder(level);
        boolean snow = false;
        BlockPos at = BlockPos.containing(x, level.getSeaLevel(), z);
        if (level.hasChunk(at.getX() >> 4, at.getZ() >> 4)) {
            // Where the game knows the ground, it knows the climate and any weather controller.
            ChunkWeather controlled = ChunkWeather.at(level, at.getX(), at.getZ());
            if (controlled != null) {
                rain = controlled.mode() == WeatherMode.CLEAR ? 0.0 : 1.0;
                thunder = controlled.mode() == WeatherMode.THUNDER ? 1.0 : 0.0;
                snow = controlled.mode() == WeatherMode.SNOW;
            } else if (rain > 0.0) {
                Biome.Precipitation falls = level.getBiome(at).value().getPrecipitationAt(at, level.getSeaLevel());
                if (falls == Biome.Precipitation.NONE) {
                    rain = 0.0;
                }
                snow = falls == Biome.Precipitation.SNOW;
            }
        }
        double dbz = radar.reflectivity(storms, x, z, rain, thunder, snow, level.getGameTime() / 20.0);
        if (!(dbz >= Radar.MIN_DBZ)) {
            cellDbz[cell] = Float.NaN;
            cellWind[cell] = Float.NaN;
            cellColor[cell] = 0;
            cellSnow[cell] = false;
            cellDust[cell] = false;
            return;
        }
        cellDbz[cell] = (float) dbz;
        cellSnow[cell] = radar.snowShare() > 0.5;
        cellDust[cell] = radar.dustShare() > 0.5;
        if (windMode) {
            double v = radar.radialVelocity(storms, rx, rz, x, z);
            cellWind[cell] = (float) v;
            cellColor[cell] = Radar.velocityColor(v);
        } else {
            cellWind[cell] = Float.NaN;
            cellColor[cell] = cellDust[cell] ? Radar.dustColor(dbz) : cellSnow[cell] ? Radar.snowColor(dbz) : Radar.reflectivityColor(dbz);
        }
    }

    // ---- Drawing the scope ----------------------------------------------------------------

    /** Paints the scope into {@link #frame}: echoes, rings, the beam and its afterglow. */
    private void compose(double beam) {
        int half = TEX / 2;
        for (int i = 0; i < frame.length; i++) {
            float r = TEX_RADIUS[i];
            if (r > 1.0F) {
                frame[i] = 0;
                continue;
            }
            int x = i % TEX;
            int y = i / TEX;
            int c = cellColor[(y >> 1) * GRID + (x >> 1)];
            int argb = c != 0 ? c : SCOPE_BG;
            byte grid = TEX_GRID[i];
            if (grid == 1 || r > 1.0F - 1.5F / half) {
                argb = ARGB.srgbLerp(c != 0 ? 0.45F : 1.0F, argb, RING);
            } else if (grid == 2) {
                argb = ARGB.srgbLerp(c != 0 ? 0.2F : 0.5F, argb, RING);
            }
            double behind = beam - TEX_ANGLE[i];
            if (behind < 0.0) {
                behind += TWO_PI;
            }
            double px = r * half;
            if (Math.min(behind, TWO_PI - behind) * px < 0.9) {
                argb = ARGB.srgbLerp(0.85F, argb, GLOW);
            } else if (behind < TRAIL) {
                double f = 1.0 - behind / TRAIL;
                argb = ARGB.srgbLerp((float) (0.3 * f * f), argb, GLOW);
            }
            frame[i] = ARGB.toABGR(argb);
        }
    }

    private int texX(double x) {
        return (int) Math.floor(TEX / 2.0 + (x - rx) / range() * (TEX / 2.0));
    }

    private int texY(double z) {
        return (int) Math.floor(TEX / 2.0 + (z - rz) / range() * (TEX / 2.0));
    }

    private void plot(int x, int y, int argb) {
        if (x < 0 || y < 0 || x >= TEX || y >= TEX) {
            return;
        }
        int i = y * TEX + x;
        if (TEX_RADIUS[i] > 1.0F) {
            return;
        }
        frame[i] = ARGB.toABGR(argb);
    }

    private void disc(double cx, double cy, double radius, int argb) {
        int r = (int) Math.ceil(radius);
        for (int y = -r; y <= r; y++) {
            for (int x = -r; x <= r; x++) {
                if (x * x + y * y <= radius * radius) {
                    plot((int) cx + x, (int) cy + y, argb);
                }
            }
        }
    }

    private void line(double x0, double y0, double x1, double y1, double thickness, int argb) {
        double len = Math.hypot(x1 - x0, y1 - y0);
        int steps = Math.max(1, (int) Math.ceil(len * 2.0));
        if (steps > TEX * 8) {
            return;
        }
        for (int s = 0; s <= steps; s++) {
            double t = (double) s / steps;
            disc(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, thickness / 2.0, argb);
        }
    }

    private void circle(double cx, double cy, double radius, int argb) {
        int steps = Math.max(12, (int) (radius * 7));
        for (int s = 0; s < steps; s++) {
            double a = s * TWO_PI / steps;
            plot((int) Math.round(cx + Math.cos(a) * radius), (int) Math.round(cy + Math.sin(a) * radius), argb);
        }
    }

    /** The red, point-down triangle meteorologists use for a tornado. */
    private void tornadoMark(double cx, double cy, double size) {
        for (int y = (int) (-size * 0.7); y <= (int) size; y++) {
            double halfWidth = size * (1.0 - (y + size * 0.7) / (size * 1.7));
            for (int x = (int) -Math.ceil(halfWidth); x <= (int) Math.ceil(halfWidth); x++) {
                double edge = halfWidth - Math.abs(x);
                plot((int) cx + x, (int) cy + y, edge < 1.2 || y <= (int) (-size * 0.7) + 1 ? 0xFFFFFFFF : TORNADO_RED);
            }
        }
    }

    /** Storm tracks, hail cores, tornadoes and warnings, drawn live over the radar picture. */
    private void drawMarks() {
        labels.clear();
        double scale = (TEX / 2.0) / range();
        for (StormState s : sortedStorms()) {
            double sx = texX(s.x);
            double sy = texY(s.z);
            if (Math.hypot(sx - TEX / 2.0, sy - TEX / 2.0) > TEX / 2.0 + s.radius * scale) {
                continue;
            }
            // Where the storm will be in 15, 30, 45 and 60 seconds.
            double ex = texX(s.x + s.vx * 60.0);
            double ey = texY(s.z + s.vz * 60.0);
            line(sx, sy, ex, ey, 1.6, 0xFFE8E8E8);
            for (int k = 1; k <= 4; k++) {
                disc(texX(s.x + s.vx * 15.0 * k), texY(s.z + s.vz * 15.0 * k), 2.2, 0xFFE8E8E8);
            }
            TornadoState t = s.tornado;
            // A tornado's mark stands in for its storm's when the two would overlap.
            boolean marked = t != null && Math.hypot(texX(t.x) - sx, texY(t.z) - sy) < 16.0;
            if (!marked) {
                // A storm under a tornado watch is ringed in yellow.
                circle(sx, sy, 6.0, TornadoOutlook.watched(s) ? WATCH_YELLOW : 0xFFFFFFFF);
                circle(sx, sy, 7.0, 0xFF000000);
            }
            String id = String.valueOf(s.id);
            labels.add(marked ? new Label(sx - 14 - font.width(id) * 2, sy - 18, id, 0xFFFFFFFF) : new Label(sx + 9, sy - 9, id, 0xFFFFFFFF));

            if (hailCore(s) > 0.3) {
                int hx = texX(point[0]);
                int hy = texY(point[1]);
                for (int d = 0; d <= 5; d++) {
                    plot(hx - 5 + d, hy - d, HAIL_GREEN);
                    plot(hx + 5 - d, hy - d, HAIL_GREEN);
                    plot(hx - 5 + d, hy + d, HAIL_GREEN);
                    plot(hx + 5 - d, hy + d, HAIL_GREEN);
                }
            }

            if (t != null) {
                drawWarningBox(t, scale);
                double tx = texX(t.x);
                double ty = texY(t.z);
                tornadoMark(tx, ty, 9.0);
                EnhancedFujita rating = t.rating();
                labels.add(new Label(tx + 11, ty + 2, rating == null ? "?" : rating.name(), 0xFFFF6060));
            }
        }
        // This radar, at the centre.
        line(TEX / 2.0 - 6, TEX / 2.0, TEX / 2.0 + 6, TEX / 2.0, 3.0, 0xFF000000);
        line(TEX / 2.0, TEX / 2.0 - 6, TEX / 2.0, TEX / 2.0 + 6, 3.0, 0xFF000000);
        line(TEX / 2.0 - 5, TEX / 2.0, TEX / 2.0 + 5, TEX / 2.0, 1.2, 0xFFFFFFFF);
        line(TEX / 2.0, TEX / 2.0 - 5, TEX / 2.0, TEX / 2.0 + 5, 1.2, 0xFFFFFFFF);
    }

    /**
     * A tornado warning's outline, as the weather service draws it: a box from the tornado out
     * along its path for the next minute and a half, widening for the uncertainty in its track.
     */
    private void drawWarningBox(TornadoState t, double scale) {
        double speed = t.translationSpeed();
        double fx = speed > 0.1 ? t.vx / speed : 0.0;
        double fz = speed > 0.1 ? t.vz / speed : -1.0;
        double near = Math.max(40.0, t.coreRadius * 4.0);
        double far = near * 2.4;
        double length = Math.max(120.0, speed * 90.0);
        double bx = t.x - fx * near * 0.6;
        double bz = t.z - fz * near * 0.6;
        double[][] corners = {
            {bx + fz * near, bz - fx * near},
            {bx + fx * length + fz * far, bz + fz * length - fx * far},
            {bx + fx * length - fz * far, bz + fz * length + fx * far},
            {bx - fz * near, bz + fx * near},
        };
        for (int k = 0; k < 4; k++) {
            double[] a = corners[k];
            double[] b = corners[(k + 1) % 4];
            line(texX(a[0]), texY(a[1]), texX(b[0]), texY(b[1]), 2.0, 0xFFFF3030);
        }
    }

    /** The hail at a storm's hail core; leaves the core's position in {@link #point}. */
    private double hailCore(StormState s) {
        double sc = s.radius / 220.0;
        s.stormPoint(48.0 * sc, 30.0 * sc, point);
        return s.hailAt(point[0], point[1]);
    }

    private List<StormState> sortedStorms() {
        List<StormState> list = new ArrayList<>(ClientStormManager.storms());
        list.sort(Comparator.comparingDouble(s -> Math.hypot(s.x - rx, s.z - rz)));
        return list;
    }

    private void upload() {
        NativeImage pixels = texture.getPixels();
        MemoryUtil.memIntBuffer(pixels.getPointer(), TEX * TEX).put(frame);
        texture.upload();
    }

    // ---- Screen ---------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractBackground(graphics, mouseX, mouseY, a);
        panel(graphics, leftPos, topPos, WIDTH, HEIGHT);
        int x = leftPos + SCOPE_X;
        int y = topPos + SCOPE_Y;
        graphics.fill(x - 1, y - 1, x + SCOPE + 1, y + SCOPE + 1, 0xFF373737);
        graphics.fill(x, y, x + SCOPE, y + SCOPE, 0xFF1B1B1B);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);
        if (texture == null || minecraft.level == null) {
            return;
        }
        double beam = (Util.getMillis() / 1000.0 / SWEEP_SECONDS) % 1.0 * TWO_PI;
        sweep(beam);
        compose(beam);
        drawMarks();
        upload();
        int sx = leftPos + SCOPE_X;
        int sy = topPos + SCOPE_Y;
        graphics.blit(texture.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
            sx, sy, sx + SCOPE, sy + SCOPE, 0.0F, 1.0F, 0.0F, 1.0F);
        scopeLabels(graphics, sx, sy);
        header(graphics);
        controls(graphics, mouseX, mouseY);
        stormList(graphics);
        legend(graphics);
        hoverInfo(graphics, mouseX, mouseY);
    }

    private void scopeLabels(GuiGraphicsExtractor graphics, int sx, int sy) {
        int c = SCOPE / 2;
        graphics.centeredText(font, "N", sx + c, sy + 3, 0xFFB8F0D0);
        graphics.centeredText(font, "S", sx + c, sy + SCOPE - 11, 0xFFB8F0D0);
        graphics.text(font, "W", sx + 3, sy + c - 4, 0xFFB8F0D0, true);
        graphics.text(font, "E", sx + SCOPE - 9, sy + c - 4, 0xFFB8F0D0, true);
        for (int k = 1; k <= 3; k++) {
            int ring = (int) (range() * k / 4);
            double d = c * k / 4.0 * Math.sqrt(0.5);
            graphics.text(font, String.valueOf(ring), sx + c + (int) d + 2, sy + c - (int) d - 9, 0xFF6FB892, true);
        }
        for (Label label : labels) {
            int lx = sx + (int) (label.x / 2.0);
            int ly = sy + (int) (label.y / 2.0);
            // Only labels that fit inside the round scope.
            int w = font.width(label.text);
            double ex = Math.max(Math.abs(lx - sx - c), Math.abs(lx + w - sx - c));
            double ey = Math.max(Math.abs(ly - sy - c), Math.abs(ly + 8 - sy - c));
            if (ex * ex + ey * ey < (c - 2) * (c - 2)) {
                graphics.text(font, label.text, lx, ly, label.color, true);
            }
        }
    }

    private void header(GuiGraphicsExtractor graphics) {
        int x = leftPos;
        int y = topPos;
        TornadoState t = warningTornado();
        if (t != null) {
            boolean flash = (ticks / 10) % 2 == 0;
            graphics.fill(x + 3, y + 3, x + WIDTH - 3, y + 16, flash ? 0xFFC81414 : 0xFF8C0C0C);
            EnhancedFujita rating = t.rating();
            Component text = Component.translatable("gui.storms.radar.warning", rating == null ? "" : rating.name() + " ",
                (int) Math.hypot(t.x - rx, t.z - rz), Component.translatable("storms.compass." + StormManager.compass(t.x - rx, t.z - rz)))
                .withStyle(ChatFormatting.BOLD);
            graphics.centeredText(font, text, x + WIDTH / 2, y + 6, 0xFFFFFFFF);
            return;
        }
        TornadoOutlook.Outlook watch = TornadoOutlook.at(ClientStormManager.storms(), rx, rz);
        if (watch.alert() == TornadoOutlook.Alert.WATCH && watch.storm() != null) {
            StormState s = watch.storm();
            graphics.fill(x + 3, y + 3, x + WIDTH - 3, y + 16, 0xFFE0B000);
            Component text = Component.translatable("gui.storms.radar.watch", s.id, (int) watch.distance(),
                Component.translatable("storms.compass." + StormManager.compass(s.x - rx, s.z - rz))).withStyle(ChatFormatting.BOLD);
            graphics.centeredText(font, text, x + WIDTH / 2, y + 6, 0xFF201800);
            return;
        }
        graphics.text(font, title, x + 8, y + 6, LABEL, false);
        Component where = Component.translatable("gui.storms.radar.position", pos.getX(), pos.getZ());
        graphics.text(font, where, x + WIDTH - 8 - font.width(where), y + 6, FAINT, false);
    }

    // Mode and range chips.

    private int modeChipX(int i) {
        return leftPos + SIDE_X + i * (SIDE_W / 2 + 1);
    }

    private int rangeChipX(int i) {
        return leftPos + SIDE_X + i * (SIDE_W / 3 + 1);
    }

    private int modeChipY() {
        return topPos + SCOPE_Y;
    }

    private int rangeChipY() {
        return topPos + SCOPE_Y + CHIP_H + 4;
    }

    private int hoveredMode(double mx, double my) {
        for (int i = 0; i < 2; i++) {
            if (mx >= modeChipX(i) && mx < modeChipX(i) + SIDE_W / 2 - 1 && my >= modeChipY() && my < modeChipY() + CHIP_H) {
                return i;
            }
        }
        return -1;
    }

    private int hoveredRange(double mx, double my) {
        for (int i = 0; i < RANGES.length; i++) {
            if (mx >= rangeChipX(i) && mx < rangeChipX(i) + SIDE_W / 3 - 1 && my >= rangeChipY() && my < rangeChipY() + CHIP_H) {
                return i;
            }
        }
        return -1;
    }

    private void controls(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int hovered = hoveredMode(mouseX, mouseY);
        String[] modes = {"gui.storms.radar.rain", "gui.storms.radar.wind"};
        for (int i = 0; i < 2; i++) {
            boolean selected = (i == 1) == windMode;
            chip(graphics, modeChipX(i), modeChipY(), SIDE_W / 2 - 1, Component.translatable(modes[i]), selected, i == hovered);
        }
        int hoveredRange = hoveredRange(mouseX, mouseY);
        for (int i = 0; i < RANGES.length; i++) {
            chip(graphics, rangeChipX(i), rangeChipY(), SIDE_W / 3 - 1, Component.translatable("gui.storms.radar.range", RANGES[i]),
                i == rangeIndex, i == hoveredRange);
        }
        if ((hovered >= 0 && (hovered == 1) != windMode) || (hoveredRange >= 0 && hoveredRange != rangeIndex)) {
            graphics.requestCursor(CursorTypes.POINTING_HAND);
        }
    }

    private void chip(GuiGraphicsExtractor graphics, int x, int y, int w, Component text, boolean selected, boolean hovered) {
        inset(graphics, x, y, w, CHIP_H, selected ? 0xFF2F6B4C : hovered ? 0xFFA6A6A6 : 0xFF8B8B8B);
        if (selected) {
            graphics.outline(x - 1, y - 1, w + 2, CHIP_H + 2, GOLD);
        }
        graphics.centeredText(font, text, x + w / 2, y + 4, 0xFFFFFFFF);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int mode = hoveredMode(event.x(), event.y());
        if (mode >= 0) {
            if ((mode == 1) != windMode) {
                windMode = mode == 1;
                lastBeam = -1.0;
                click();
            }
            return true;
        }
        int range = hoveredRange(event.x(), event.y());
        if (range >= 0) {
            if (range != rangeIndex) {
                rangeIndex = range;
                lastBeam = -1.0;
                click();
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    /** Sets the view, for the in-game test. */
    public void setView(boolean wind, int range) {
        windMode = wind;
        rangeIndex = Math.max(0, Math.min(RANGES.length - 1, range));
        lastBeam = -1.0;
    }

    // Side panel.

    private void stormList(GuiGraphicsExtractor graphics) {
        int x = leftPos + SIDE_X;
        int y = rangeChipY() + CHIP_H + 7;
        int bottom = topPos + HEIGHT - 44;
        List<StormState> storms = sortedStorms();
        if (storms.isEmpty()) {
            graphics.text(font, Component.translatable("gui.storms.radar.no_storms"), x, y, LABEL, false);
            boolean raining = LocalWeather.worldRain(minecraft.level) > 0.2F;
            Component detail = Component.translatable(raining ? "gui.storms.radar.no_storms.rain" : "gui.storms.radar.no_storms.clear");
            graphics.textWithWordWrap(font, detail, x, y + 11, SIDE_W, FAINT, false);
        }
        int shown = 0;
        for (StormState s : storms) {
            if (y + 40 > bottom) {
                graphics.text(font, Component.translatable("gui.storms.radar.more", storms.size() - shown), x, y, FAINT, false);
                break;
            }
            y = describe(graphics, s, x, y) + 5;
            shown++;
        }
        if (windMode) {
            // A tip for reading the wind, just above the legend, if the storm list leaves room.
            Component hint = Component.translatable("gui.storms.radar.wind.hint");
            int top = bottom + 2 - font.split(hint, SIDE_W).size() * font.lineHeight;
            if (y <= top) {
                graphics.textWithWordWrap(font, hint, x, top, SIDE_W, FAINT, false);
            }
        }
    }

    /** Four lines about one storm: where it is, where it's going, when it's nearest, and its danger. */
    private int describe(GuiGraphicsExtractor graphics, StormState s, int x, int y) {
        double d = Math.hypot(s.x - rx, s.z - rz);
        String where = StormManager.compass(s.x - rx, s.z - rz).toUpperCase(Locale.ROOT);
        String title = switch (s.kind) {
            case BLIZZARD -> "gui.storms.radar.blizzard";
            case RAINSTORM -> s.thundery() ? "gui.storms.radar.thunderstorm" : "gui.storms.radar.rainstorm";
            case SANDSTORM -> "gui.storms.radar.sandstorm";
            case HURRICANE -> s.category() > 0 ? "gui.storms.radar.hurricane" : "gui.storms.radar.tropical_storm";
            case SUPERCELL -> "gui.storms.radar.storm";
        };
        graphics.text(font, Component.translatable(title, s.id, (int) d, where), x, y, LABEL, false);
        y += 10;
        String heading = StormManager.compass(s.vx, s.vz).toUpperCase(Locale.ROOT);
        graphics.text(font, Component.translatable("gui.storms.radar.moving", heading, String.format("%.0f", s.speed())), x + 4, y, FAINT, false);
        y += 10;
        Radar.closestApproach(s, rx, rz, approach);
        Component when;
        if (approach[0] < 1.0) {
            when = Component.translatable("gui.storms.radar.away");
        } else {
            int secs = (int) approach[0];
            when = Component.translatable("gui.storms.radar.nearest", (int) approach[1], secs / 60, String.format("%02d", secs % 60));
        }
        graphics.text(font, when, x + 4, y, FAINT, false);
        y += 10;
        TornadoState t = s.tornado;
        Component danger;
        int color;
        if (s.isHurricane()) {
            int mph = (int) Math.round(s.hurricaneWind() * MS_TO_MPH);
            int category = s.category();
            danger = category > 0 ? Component.translatable("gui.storms.radar.danger.hurricane", category, mph)
                : Component.translatable("gui.storms.radar.danger.tropical_storm", mph);
            color = category >= 3 ? 0xFFC01818 : category > 0 ? 0xFFD06A10 : 0xFF2F5E9E;
        } else if (s.isBlizzard() || s.isSandstorm()) {
            danger = Component.translatable(s.phase == StormPhase.DEVELOPING ? "gui.storms.radar.danger.growing"
                : s.phase == StormPhase.DISSIPATING ? "gui.storms.radar.danger.fading"
                : s.isBlizzard() ? "gui.storms.radar.danger.snow" : "gui.storms.radar.danger.dust");
            color = s.phase != StormPhase.MATURE ? FAINT : s.isBlizzard() ? 0xFF2A63C6 : 0xFFA86A2C;
        } else if (t != null) {
            EnhancedFujita rating = t.rating();
            danger = rating == null
                ? Component.translatable("gui.storms.radar.danger.funnel")
                : Component.translatable("gui.storms.radar.danger.tornado", rating.name(), (int) Math.round(t.peakGroundWind() * MS_TO_MPH));
            color = 0xFFC01818;
        } else if (TornadoOutlook.watched(s)) {
            danger = Component.translatable("gui.storms.radar.danger.watch");
            color = 0xFFB07800;
        } else if (hailCore(s) > 0.3) {
            danger = Component.translatable("gui.storms.radar.danger.hail");
            color = 0xFF1C7A1C;
        } else if (s.phase == StormPhase.DEVELOPING) {
            danger = Component.translatable("gui.storms.radar.danger.growing");
            color = FAINT;
        } else if (s.phase == StormPhase.DISSIPATING) {
            danger = Component.translatable("gui.storms.radar.danger.fading");
            color = FAINT;
        } else if (s.isRainstorm() && s.thundery()) {
            danger = Component.translatable("gui.storms.radar.danger.thunder");
            color = 0xFF2F5E9E;
        } else {
            danger = Component.translatable("gui.storms.radar.danger.rain");
            color = 0xFF2F5E9E;
        }
        graphics.text(font, danger, x + 4, y, color, false);
        return y + 10;
    }

    private void legend(GuiGraphicsExtractor graphics) {
        boolean anySnow = false;
        boolean anyDust = false;
        for (int i = 0; i < cellSnow.length; i++) {
            anySnow |= cellSnow[i];
            anyDust |= cellDust[i];
        }
        int x = leftPos + SIDE_X;
        int y = topPos + HEIGHT - 39;
        if (windMode) {
            graphics.text(font, Component.translatable("gui.storms.radar.legend.wind"), x, y, LABEL, false);
            int n = Radar.VELOCITY_STEPS.length;
            int w = SIDE_W / (2 * n - 1);
            for (int i = 0; i < 2 * n - 1; i++) {
                int step = i < n ? n - 1 - i : i - n + 1;
                double v = (i < n - 1 ? -1 : 1) * (Radar.VELOCITY_STEPS[step] + 0.5);
                graphics.fill(x + i * w, y + 11, x + (i + 1) * w, y + 20, Radar.velocityColor(i == n - 1 ? 0.0 : v));
            }
            graphics.text(font, Component.translatable("gui.storms.radar.legend.toward"), x, y + 23, FAINT, false);
            Component away = Component.translatable("gui.storms.radar.legend.away");
            graphics.text(font, away, x + w * (2 * n - 1) - font.width(away), y + 23, FAINT, false);
        } else {
            int n = Radar.reflectivitySteps();
            int w = SIDE_W / n;
            if (anySnow || anyDust) {
                // Snow and dust have scales of their own, drawn under the rain's: the same dBZ, in
                // blues for snow and browns for dust.
                String key = anySnow ? "gui.storms.radar.legend.rain_snow" : "gui.storms.radar.legend.rain_dust";
                graphics.text(font, Component.translatable(key), x, y, LABEL, false);
                for (int i = 0; i < n; i++) {
                    graphics.fill(x + i * w, y + 11, x + (i + 1) * w, y + 15, Radar.reflectivityColor(Radar.reflectivityStep(i)));
                }
                int steps = anySnow ? Radar.snowSteps() : Radar.dustSteps();
                for (int i = 0; i < steps; i++) {
                    double dbz = Radar.reflectivityStep(i);
                    graphics.fill(x + i * w, y + 16, x + (i + 1) * w, y + 20, anySnow ? Radar.snowColor(dbz) : Radar.dustColor(dbz));
                }
            } else {
                graphics.text(font, Component.translatable("gui.storms.radar.legend.rain"), x, y, LABEL, false);
                for (int i = 0; i < n; i++) {
                    graphics.fill(x + i * w, y + 11, x + (i + 1) * w, y + 20, Radar.reflectivityColor(Radar.reflectivityStep(i)));
                }
            }
            graphics.text(font, Component.translatable("gui.storms.radar.legend.light"), x, y + 23, FAINT, false);
            Component heavy = Component.translatable("gui.storms.radar.legend.heavy");
            graphics.text(font, heavy, x + w * 8 - font.width(heavy) / 2, y + 23, FAINT, false);
            Component hail = Component.translatable("gui.storms.radar.legend.hail");
            graphics.text(font, hail, x + w * n - font.width(hail), y + 23, FAINT, false);
        }
    }

    /** What's under the mouse on the scope: how far, which way, and what the radar sees there. */
    private void hoverInfo(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int sx = leftPos + SCOPE_X;
        int sy = topPos + SCOPE_Y;
        double gx = mouseX - sx - SCOPE / 2.0;
        double gy = mouseY - sy - SCOPE / 2.0;
        if (gx * gx + gy * gy > (SCOPE / 2.0) * (SCOPE / 2.0)) {
            return;
        }
        int cell = Math.min(GRID - 1, Math.max(0, (int) (mouseY - sy))) * GRID + Math.min(GRID - 1, Math.max(0, (int) (mouseX - sx)));
        double x = cellX(cell);
        double z = cellZ(cell);
        int d = (int) Math.hypot(x - rx, z - rz);
        List<Component> lines = new ArrayList<>();
        lines.add(d < 4 ? Component.translatable("gui.storms.radar.here")
            : Component.translatable("gui.storms.radar.at", d, Component.translatable("storms.compass." + StormManager.compass(x - rx, z - rz))));
        float dbz = cellDbz[cell];
        if (Float.isNaN(dbz)) {
            lines.add(Component.translatable("gui.storms.radar.echo.none").withStyle(ChatFormatting.GRAY));
        } else if (windMode && !Float.isNaN(cellWind[cell])) {
            float v = cellWind[cell];
            String key = Math.abs(v) < 3 ? "gui.storms.radar.echo.calm" : v < 0 ? "gui.storms.radar.echo.toward" : "gui.storms.radar.echo.away";
            lines.add(Component.translatable(key, (int) Math.round(Math.abs(v) * MS_TO_MPH)).withStyle(ChatFormatting.GRAY));
        } else if (cellDust[cell]) {
            int level = Math.min(2, Math.max(0, (int) ((dbz - 10.0F) / 6.0F)));
            lines.add(Component.translatable("gui.storms.radar.echo.dust." + level, (int) dbz).withStyle(ChatFormatting.GRAY));
        } else if (cellSnow[cell]) {
            int level = Math.min(3, Math.max(0, (int) ((dbz - 10.0F) / 7.5F)));
            lines.add(Component.translatable("gui.storms.radar.echo.snow." + level, (int) dbz).withStyle(ChatFormatting.GRAY));
        } else {
            int level = Math.min(7, Math.max(0, (int) ((dbz - 10.0F) / 10.0F)));
            lines.add(Component.translatable("gui.storms.radar.echo." + level, (int) dbz).withStyle(ChatFormatting.GRAY));
        }
        graphics.setTooltipForNextFrame(font, lines, Optional.empty(), mouseX, mouseY);
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (minecraft.options.keyInventory.matches(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    /** A raised panel in the style of the game's own containers. */
    private static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x + 1, y, x + w - 1, y + h, 0xFF000000);
        g.fill(x, y + 1, x + w, y + h - 1, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFFC6C6C6);
        g.fill(x + 1, y + 1, x + w - 3, y + 3, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + 3, y + h - 3, 0xFFFFFFFF);
        g.fill(x + 3, y + h - 3, x + w - 1, y + h - 1, 0xFF555555);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 1, 0xFF555555);
    }

    /** A sunken box, like an inventory slot. */
    private static void inset(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill) {
        g.fill(x, y, x + w, y + h, 0xFF373737);
        g.fill(x + 1, y + 1, x + w, y + h, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    /** Text placed next to a mark on the scope, in texels. */
    private record Label(double x, double y, String text, int color) {
    }
}

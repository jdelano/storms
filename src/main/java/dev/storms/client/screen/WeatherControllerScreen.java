package dev.storms.client.screen;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import dev.storms.Storms;
import dev.storms.StormsConfig;
import dev.storms.block.WeatherControllerBlock;
import dev.storms.menu.WeatherControllerMenu;
import dev.storms.physics.EnhancedFujita;
import dev.storms.registry.ModItems;
import dev.storms.server.StormManager;
import dev.storms.sim.Earthquake;
import dev.storms.sim.StormState;
import dev.storms.sim.Tsunami;
import dev.storms.weather.CalledStorm;
import dev.storms.weather.WeatherMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.util.Util;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The weather controller's screen. The five weather settings are big cards to click; the one in
 * use is outlined in gold. Below them, a row of tiles picks something to call up: a tornado, the
 * other storms, an earthquake or a tsunami. Those that can't happen where the controller stands
 * (a blizzard in a desert, a hurricane far from the sea) are greyed out, and hovering one says
 * why. A row of chips under the tiles picks the strength, and the button under that calls it.
 * Calling takes two clicks, so it can't happen by accident.
 */
public class WeatherControllerScreen extends AbstractContainerScreen<WeatherControllerMenu> {
    private static final int CARD_W = 42;
    private static final int CARD_H = 56;
    private static final int CARD_GAP = 4;
    private static final int CARD_X = 8;
    private static final int CARD_Y = 20;
    /** Wide enough for a card per weather, with the same margin on each side. */
    public static final int WIDTH = 2 * CARD_X + WeatherMode.values().length * (CARD_W + CARD_GAP) - CARD_GAP;
    public static final int HEIGHT = 208;
    private static final int INNER = WIDTH - 2 * CARD_X;
    private static final int TEXT_Y = 84;
    private static final int TILE = 24;
    private static final int TILE_GAP = 4;
    private static final int TILE_COUNT = CalledStorm.values().length;
    /** The storm tiles, centred under the cards. */
    private static final int TILE_X = CARD_X + (INNER - TILE_COUNT * TILE - (TILE_COUNT - 1) * TILE_GAP) / 2;
    private static final int TILE_Y = 130;
    private static final int CHIP_GAP = 2;
    private static final int CHIP_H = 16;
    private static final int CHIP_Y = 158;
    private static final int BUTTON_Y = 180;
    /** How long the call button waits for the second, confirming click. */
    private static final int CONFIRM_TICKS = 100;
    private static final int LABEL = 0xFF404040;
    private static final int FAINT = 0xFF707070;
    private static final int GOLD = 0xFFFFC832;
    private static final int GREY = 0xFF7A7A7A;
    /** Chip colours, rising from cool to hot the way storm-damage maps colour EF ratings. */
    private static final int[] SCALE = {0xFF3C8FC8, 0xFF3B9B45, 0xFFC09A10, 0xFFD86A12, 0xFFC42A20, 0xFF8E2AA6};
    /** The one chip of a storm with no strength to pick. */
    private static final int PLAIN = 0xFF56708C;
    private static final double MS_TO_MPH = 2.23694;
    /** Where a called hurricane forms, blocks out to sea (as in {@link WeatherControllerBlock#call}). */
    private static final int HURRICANE_DISTANCE = 520;
    /**
     * Where the other storms form, blocks upwind, and the heading they move on (radians,
     * atan2(z, x)), by kind (as in {@link WeatherControllerBlock#call}).
     */
    private static final int[] STORM_DISTANCE = {0, 320, 180, 220, 420};
    private static final double[] STORM_HEADING = {0.0, -Math.PI / 4.0, -Math.PI / 6.0, Math.PI / 8.0, -Math.PI / 4.0};

    private static final Identifier[] ICONS = new Identifier[WeatherMode.values().length];

    static {
        for (WeatherMode mode : WeatherMode.values()) {
            ICONS[mode.ordinal()] = Identifier.fromNamespaceAndPath(Storms.MODID,
                "textures/block/weather_controller_side_" + mode.getSerializedName() + ".png");
        }
    }

    /** What was picked last, kept while the game runs so it is still picked next time. */
    private static CalledStorm kind = CalledStorm.TORNADO;
    /** The strength picked for each kind: EF2, category 3, magnitude 7, an 8-block tsunami. */
    private static final int[] strengths = {2, 0, 0, 0, 0, 2, 2, 2};

    private final ItemStack[] tileIcons = new ItemStack[TILE_COUNT];
    private Button callButton;
    private int confirmTicks;
    /** Whether the server's survey of the place has arrived and the pick has been checked against it. */
    private boolean checked;

    public WeatherControllerScreen(WeatherControllerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, WIDTH, HEIGHT);
        this.titleLabelX = 8;
        this.titleLabelY = 7;
    }

    @Override
    protected void init() {
        super.init();
        tileIcons[CalledStorm.TORNADO.ordinal()] = new ItemStack(ModItems.TWISTED_LOG.get());
        tileIcons[CalledStorm.SUPERCELL.ordinal()] = new ItemStack(ModItems.LIGHTNING_IN_A_BOTTLE.get());
        tileIcons[CalledStorm.RAINSTORM.ordinal()] = new ItemStack(ModItems.BOTTLED_RAIN.get());
        tileIcons[CalledStorm.BLIZZARD.ordinal()] = new ItemStack(Items.SNOWBALL);
        tileIcons[CalledStorm.SANDSTORM.ordinal()] = new ItemStack(Items.SAND);
        tileIcons[CalledStorm.HURRICANE.ordinal()] = new ItemStack(Items.NAUTILUS_SHELL);
        tileIcons[CalledStorm.EARTHQUAKE.ordinal()] = new ItemStack(Items.CRACKED_STONE_BRICKS);
        tileIcons[CalledStorm.TSUNAMI.ordinal()] = new ItemStack(Items.WATER_BUCKET);
        callButton = addRenderableWidget(Button.builder(Component.empty(), b -> onCallPressed())
            .bounds(leftPos + 8, topPos + BUTTON_Y, WIDTH - 16, 20)
            .build());
        updateCallButton();
    }

    // ------------------------------------------------------------------------------------------
    // What can be called

    /** The strongest tornado rating the server lets a controller call. */
    private static int maxEF() {
        try {
            return StormsConfig.SERVER.controllerMaxEF.get();
        } catch (IllegalStateException notLoaded) {
            return EnhancedFujita.EF5.ordinal();
        }
    }

    private static double maxMagnitude() {
        try {
            return StormsConfig.SERVER.controllerMaxMagnitude.get();
        } catch (IllegalStateException notLoaded) {
            return Earthquake.MAX_MAGNITUDE;
        }
    }

    private static int touchdownDistance(EnhancedFujita rating) {
        double size;
        try {
            size = StormsConfig.SERVER.sizeMultiplier.get();
        } catch (IllegalStateException notLoaded) {
            size = 1.0;
        }
        return (int) WeatherControllerBlock.touchdownDistance(rating, size);
    }

    /** Whether a kind can be called here: the dimension has weather, the place suits it and the server allows it. */
    private boolean usable(CalledStorm k) {
        return menu.hasStorms() && menu.suits(k) && menu.allowed(k);
    }

    /** Whether the server lets a controller call this strength (strong tornadoes and earthquakes can be capped). */
    private static boolean strengthAllowed(CalledStorm k, int strength) {
        return switch (k) {
            case TORNADO -> strength <= maxEF();
            case EARTHQUAKE -> CalledStorm.MAGNITUDES[strength] <= maxMagnitude() + 1e-6;
            default -> true;
        };
    }

    /** The strongest strength of this kind the server allows (the weakest, if it allows none). */
    private static int strongestAllowed(CalledStorm k) {
        for (int i = k.strengths() - 1; i > 0; i--) {
            if (strengthAllowed(k, i)) {
                return i;
            }
        }
        return 0;
    }

    /** Once the server's survey arrives: if what was picked last time can't be called here, picks something that can. */
    private void checkPick() {
        if (checked || !menu.surveyed()) {
            return;
        }
        checked = true;
        if (!usable(kind)) {
            for (CalledStorm k : CalledStorm.values()) {
                if (usable(k)) {
                    kind = k;
                    break;
                }
            }
        }
        for (CalledStorm k : CalledStorm.values()) {
            if (!strengthAllowed(k, strengths[k.ordinal()])) {
                strengths[k.ordinal()] = strongestAllowed(k);
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Words

    private static Component name(CalledStorm k) {
        return Component.translatable("storms.called." + k.id());
    }

    /** What a chip says: EF2, Cat 3, M7, 8 m. */
    private static String chipLabel(CalledStorm k, int strength) {
        return switch (k) {
            case TORNADO -> EnhancedFujita.values()[strength].name();
            case HURRICANE -> "Cat " + (strength + 1);
            case EARTHQUAKE -> "M" + (int) CalledStorm.MAGNITUDES[strength];
            case TSUNAMI -> CalledStorm.TSUNAMI_HEIGHTS[strength] + " m";
            default -> Component.translatable("storms.called." + k.id()).getString();
        };
    }

    /** The strength as the button names it: EF2, 3, 7.0, 8. */
    private static String strengthName(CalledStorm k, int strength) {
        return switch (k) {
            case TORNADO -> EnhancedFujita.values()[strength].name();
            case HURRICANE -> Integer.toString(strength + 1);
            case EARTHQUAKE -> String.format(Locale.ROOT, "%.1f", CalledStorm.MAGNITUDES[strength]);
            case TSUNAMI -> Integer.toString(CalledStorm.TSUNAMI_HEIGHTS[strength]);
            default -> "";
        };
    }

    private static Component compass(double bearing) {
        return Component.translatable("storms.compass." + StormManager.compass(Math.cos(bearing), Math.sin(bearing)));
    }

    /** The biome the controller stands in, by name. */
    private Component biome() {
        return minecraft.level.getBiome(menu.pos()).unwrapKey()
            .<Component>map(key -> Component.translatable(Util.makeDescriptionId("biome", key.identifier())))
            .orElse(Component.literal("?"));
    }

    /** Why a kind can't be called here, or null if it can. */
    private Component whyNot(CalledStorm k) {
        if (!menu.surveyed()) {
            return null;
        }
        if (!menu.hasStorms()) {
            return Component.translatable("gui.storms.controller.storm.no_weather");
        }
        if (!menu.suits(k)) {
            return Component.translatable("gui.storms.controller.storm." + k.id() + ".unsuitable", biome());
        }
        if (!menu.allowed(k)) {
            return Component.translatable("gui.storms.controller.storm.disabled");
        }
        return null;
    }

    /** What a kind is, as its tile describes it. */
    private Component describe(CalledStorm k) {
        return switch (k) {
            case HURRICANE -> Component.translatable("gui.storms.controller.storm.hurricane",
                Double.isNaN(menu.seaBearing()) ? Component.translatable("gui.storms.controller.storm.sea") : compass(menu.seaBearing()));
            case TSUNAMI -> Component.translatable("gui.storms.controller.storm.tsunami",
                Double.isNaN(menu.openSeaBearing()) ? Component.translatable("gui.storms.controller.storm.sea") : compass(menu.openSeaBearing()));
            default -> Component.translatable("gui.storms.controller.storm." + k.id());
        };
    }

    // ------------------------------------------------------------------------------------------
    // The call button

    private void onCallPressed() {
        if (confirmTicks > 0) {
            press(WeatherControllerMenu.button(kind, strengths[kind.ordinal()]));
            confirmTicks = 0;
        } else {
            confirmTicks = CONFIRM_TICKS;
        }
        updateCallButton();
    }

    private void updateCallButton() {
        int strength = strengths[kind.ordinal()];
        boolean usable = usable(kind) && strengthAllowed(kind, strength);
        callButton.active = usable;
        if (!usable) {
            Component why = !menu.surveyed() ? Component.literal("...")
                : !menu.hasStorms() ? Component.translatable("gui.storms.controller.call.no_weather")
                : !menu.allowed(kind) ? Component.translatable("gui.storms.controller.call.off")
                : Component.translatable("gui.storms.controller.call.not_here");
            callButton.setMessage(why);
            callButton.setTooltip(null);
            return;
        }
        if (confirmTicks > 0) {
            callButton.setMessage(Component.translatable("gui.storms.controller.call.confirm").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        } else {
            callButton.setMessage(Component.translatable("gui.storms.controller.call." + kind.id(), strengthName(kind, strength)));
        }
        callButton.setTooltip(Tooltip.create(callTooltip(kind, strength)));
    }

    /** Where what the button calls will come from. */
    private Component callTooltip(CalledStorm k, int strength) {
        return switch (k) {
            case TORNADO -> Component.translatable("gui.storms.controller.call.tornado.tooltip",
                touchdownDistance(EnhancedFujita.values()[strength]));
            case HURRICANE -> Component.translatable("gui.storms.controller.call.hurricane.tooltip", HURRICANE_DISTANCE,
                compass(menu.seaBearing()));
            case EARTHQUAKE -> Component.translatable("gui.storms.controller.call.earthquake.tooltip",
                (int) Math.round(30.0 + 3.0 * new Earthquake(0, 0, 0, 0, CalledStorm.MAGNITUDES[strength], 0).maxHalfWidth()));
            case TSUNAMI -> Component.translatable("gui.storms.controller.call.tsunami.tooltip", (int) Tsunami.REFERENCE_DISTANCE,
                compass(menu.openSeaBearing()));
            default -> Component.translatable("gui.storms.controller.call.storm.tooltip", name(k), STORM_DISTANCE[k.ordinal()],
                compass(STORM_HEADING[k.ordinal()] + Math.PI));
        };
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        checkPick();
        if (confirmTicks > 0) {
            confirmTicks--;
        }
        updateCallButton();
    }

    /** Presses a menu button here and on the server, the way the enchanting table does. */
    private void press(int id) {
        if (menu.clickMenuButton(minecraft.player, id)) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Layout

    /** The call button, for {@link #controlCenter}. */
    public static final int CALL_BUTTON = -1;
    /** The first storm tile, for {@link #controlCenter}: tile {@code TILES + kind.ordinal()}. */
    public static final int TILES = 100;
    /** The first strength chip, for {@link #controlCenter}: chip {@code CHIPS + strength} of the picked kind. */
    public static final int CHIPS = 200;

    /**
     * The middle of a control, relative to the screen's top left corner: a weather card (its
     * mode's ordinal), a storm tile ({@link #TILES} plus the kind's ordinal), a strength chip of the
     * kind picked ({@link #CHIPS} plus the strength) or the call button ({@link #CALL_BUTTON}).
     */
    public static int[] controlCenter(int control) {
        if (control < 0) {
            return new int[]{WIDTH / 2, BUTTON_Y + 10};
        }
        if (control >= CHIPS) {
            int i = control - CHIPS;
            int w = chipWidth(kind);
            return new int[]{CARD_X + i * (w + CHIP_GAP) + w / 2, CHIP_Y + CHIP_H / 2};
        }
        if (control >= TILES) {
            return new int[]{tileX(control - TILES) + TILE / 2, TILE_Y + TILE / 2};
        }
        return new int[]{CARD_X + control * (CARD_W + CARD_GAP) + CARD_W / 2, CARD_Y + CARD_H / 2};
    }

    /** The kind picked on the screen, for the autotest. */
    public static void pick(CalledStorm k, int strength) {
        kind = k;
        strengths[k.ordinal()] = strength;
    }

    private static int tileX(int i) {
        return TILE_X + i * (TILE + TILE_GAP);
    }

    /** The chips span the same width as the cards. */
    private static int chipWidth(CalledStorm k) {
        int n = k.strengths();
        return (INNER - (n - 1) * CHIP_GAP) / n;
    }

    private int cardX(int i) {
        return leftPos + CARD_X + i * (CARD_W + CARD_GAP);
    }

    private int chipX(int i) {
        return leftPos + CARD_X + i * (chipWidth(kind) + CHIP_GAP);
    }

    private int hoveredCard(double mouseX, double mouseY) {
        for (int i = 0; i < ICONS.length; i++) {
            int x = cardX(i);
            int y = topPos + CARD_Y;
            if (mouseX >= x && mouseX < x + CARD_W && mouseY >= y && mouseY < y + CARD_H) {
                return i;
            }
        }
        return -1;
    }

    private CalledStorm hoveredTile(double mouseX, double mouseY) {
        int y = topPos + TILE_Y;
        if (mouseY < y || mouseY >= y + TILE) {
            return null;
        }
        for (CalledStorm k : CalledStorm.values()) {
            int x = leftPos + tileX(k.ordinal());
            if (mouseX >= x && mouseX < x + TILE) {
                return k;
            }
        }
        return null;
    }

    private int hoveredChip(double mouseX, double mouseY) {
        int y = topPos + CHIP_Y;
        if (mouseY < y || mouseY >= y + CHIP_H) {
            return -1;
        }
        int w = chipWidth(kind);
        for (int i = 0; i < kind.strengths(); i++) {
            int x = chipX(i);
            if (mouseX >= x && mouseX < x + w) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------------------------------
    // Clicks

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int card = hoveredCard(event.x(), event.y());
        if (card >= 0) {
            if (card != menu.mode().ordinal()) {
                press(card);
                click();
            }
            return true;
        }
        CalledStorm tile = hoveredTile(event.x(), event.y());
        if (tile != null) {
            if (tile != kind && usable(tile)) {
                kind = tile;
                // Something new to call needs its own confirmation.
                confirmTicks = 0;
                updateCallButton();
                click();
            }
            return true;
        }
        int chip = hoveredChip(event.x(), event.y());
        if (chip >= 0) {
            if (usable(kind) && strengthAllowed(kind, chip) && chip != strengths[kind.ordinal()]) {
                strengths[kind.ordinal()] = chip;
                confirmTicks = 0;
                updateCallButton();
                click();
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    // ------------------------------------------------------------------------------------------
    // Drawing

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractBackground(graphics, mouseX, mouseY, a);
        panel(graphics, leftPos, topPos, WIDTH, HEIGHT);
        int selected = menu.mode().ordinal();
        int hovered = hoveredCard(mouseX, mouseY);
        for (int i = 0; i < ICONS.length; i++) {
            int x = cardX(i);
            int y = topPos + CARD_Y;
            inset(graphics, x, y, CARD_W, CARD_H, i == hovered ? 0xFFA6A6A6 : 0xFF8B8B8B);
            if (i == selected) {
                gold(graphics, x, y, CARD_W, CARD_H);
            }
            graphics.blit(RenderPipelines.GUI_TEXTURED, ICONS[i], x + (CARD_W - 32) / 2, y + 4, 0.0F, 0.0F, 32, 32, 16, 16, 16, 16);
            if (i == hovered && i != selected) {
                graphics.requestCursor(CursorTypes.POINTING_HAND);
            }
        }

        // The storm tiles: what can be called here in plain colour, the rest greyed out.
        CalledStorm hoveredTile = hoveredTile(mouseX, mouseY);
        for (CalledStorm k : CalledStorm.values()) {
            int x = leftPos + tileX(k.ordinal());
            int y = topPos + TILE_Y;
            boolean usable = usable(k);
            inset(graphics, x, y, TILE, TILE, !usable ? 0xFF5C5C5C : k == hoveredTile ? 0xFFA6A6A6 : 0xFF8B8B8B);
            if (usable && k == kind) {
                gold(graphics, x, y, TILE, TILE);
            }
            if (tileIcons[k.ordinal()] != null) {
                graphics.item(tileIcons[k.ordinal()], x + (TILE - 16) / 2, y + (TILE - 16) / 2);
            }
            if (usable && k == hoveredTile && k != kind) {
                graphics.requestCursor(CursorTypes.POINTING_HAND);
            }
        }
        // Grey veils over the icons of what can't be called, drawn above the items.
        graphics.nextStratum();
        for (CalledStorm k : CalledStorm.values()) {
            if (!usable(k)) {
                int x = leftPos + tileX(k.ordinal());
                graphics.fill(x + 1, topPos + TILE_Y + 1, x + TILE - 1, topPos + TILE_Y + TILE - 1, 0xC0505050);
            }
        }

        // The strength chips of the kind picked.
        boolean usable = usable(kind);
        int hoveredChip = hoveredChip(mouseX, mouseY);
        int w = chipWidth(kind);
        int n = kind.strengths();
        for (int i = 0; i < n; i++) {
            int x = chipX(i);
            int y = topPos + CHIP_Y;
            boolean allowed = usable && strengthAllowed(kind, i);
            int color = n == 1 ? PLAIN : SCALE[SCALE.length - n + i];
            color = !allowed ? GREY : i == hoveredChip ? lighten(color) : color;
            inset(graphics, x, y, w, CHIP_H, color);
            if (allowed && i == strengths[kind.ordinal()]) {
                gold(graphics, x, y, w, CHIP_H);
            }
            if (allowed && i == hoveredChip && i != strengths[kind.ordinal()]) {
                graphics.requestCursor(CursorTypes.POINTING_HAND);
            }
        }
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        graphics.text(font, title, titleLabelX, titleLabelY, LABEL, false);
        Component chunk = Component.translatable("gui.storms.controller.chunk", menu.pos().getX() >> 4, menu.pos().getZ() >> 4);
        graphics.text(font, chunk, WIDTH - 8 - font.width(chunk), titleLabelY, FAINT, false);

        WeatherMode[] modes = WeatherMode.values();
        for (int i = 0; i < modes.length; i++) {
            Component label = Component.translatable("gui.storms.controller.short." + modes[i].getSerializedName());
            int center = CARD_X + i * (CARD_W + CARD_GAP) + CARD_W / 2;
            graphics.text(font, label, center - font.width(label) / 2, CARD_Y + CARD_H - 13, 0xFFFFFFFF, true);
        }

        boolean usable = usable(kind);
        int w = chipWidth(kind);
        for (int i = 0; i < kind.strengths(); i++) {
            boolean allowed = usable && strengthAllowed(kind, i);
            String label = chipLabel(kind, i);
            int center = CARD_X + i * (w + CHIP_GAP) + w / 2;
            graphics.text(font, Component.literal(label), center - font.width(label) / 2, CHIP_Y + 4,
                allowed ? 0xFFFFFFFF : 0xFFB8B8B8, allowed);
        }

        // Describe what's under the mouse: a strength, a storm, a weather card, or else the weather in use.
        int chip = hoveredChip(mouseX, mouseY);
        if (chip >= 0) {
            describeStrength(graphics, kind, chip);
            return;
        }
        CalledStorm tile = hoveredTile(mouseX, mouseY);
        if (tile != null) {
            Component why = whyNot(tile);
            graphics.text(font, name(tile), 8, TEXT_Y, LABEL, false);
            description(graphics, why != null ? why : describe(tile), why != null ? 0xFF8A3A2A : FAINT);
            return;
        }
        int hovered = hoveredCard(mouseX, mouseY);
        WeatherMode shown = hovered >= 0 ? modes[hovered] : menu.mode();
        Component heading = hovered >= 0 && hovered != menu.mode().ordinal()
            ? Component.translatable("gui.storms.controller.switch_to", Component.translatable("storms.controller.mode." + shown.getSerializedName()))
            : Component.translatable("gui.storms.controller.now", Component.translatable("storms.controller.mode." + shown.getSerializedName()));
        graphics.text(font, heading, 8, TEXT_Y, LABEL, false);
        description(graphics, Component.translatable("storms.controller.desc." + shown.getSerializedName()), FAINT);
    }

    /** Lines of description that fit between the heading and the storm tiles. */
    public static final int DESCRIPTION_LINES = (TILE_Y - (TEXT_Y + 12)) / 9;
    /** How wide a line of description can be. */
    public static final int DESCRIPTION_WIDTH = INNER;

    /**
     * Draws a description word-wrapped under the heading. If it would run into the storm tiles
     * below (with a long biome name, say, or in a wordier language), it's cut short with "...".
     */
    private void description(GuiGraphicsExtractor graphics, Component text, int color) {
        List<FormattedCharSequence> lines = font.split(text, INNER);
        int y = TEXT_Y + 12;
        for (int i = 0; i < lines.size() && i < DESCRIPTION_LINES; i++) {
            if (i == DESCRIPTION_LINES - 1 && lines.size() > DESCRIPTION_LINES) {
                StringBuilder last = new StringBuilder();
                lines.get(i).accept((index, style, codePoint) -> {
                    last.appendCodePoint(codePoint);
                    return true;
                });
                String cut = font.plainSubstrByWidth(last.toString().stripTrailing(), INNER - font.width("...")).stripTrailing();
                graphics.text(font, cut + "...", 8, y, color, false);
            } else {
                graphics.text(font, lines.get(i), 8, y, color, false);
            }
            y += 9;
        }
    }

    /** What one strength of a kind means: wind speeds and damage, shaking, height and reach. */
    private void describeStrength(GuiGraphicsExtractor graphics, CalledStorm k, int strength) {
        Component heading;
        MutableComponent detail;
        switch (k) {
            case TORNADO -> {
                EnhancedFujita rating = EnhancedFujita.values()[strength];
                int low = (int) Math.round(rating.minWind() * MS_TO_MPH);
                heading = rating == EnhancedFujita.EF5
                    ? Component.translatable("gui.storms.controller.ef.heading.top", rating.name(), low)
                    : Component.translatable("gui.storms.controller.ef.heading", rating.name(), low,
                        (int) Math.round(rating.maxWind() * MS_TO_MPH) - 1);
                detail = Component.translatable("storms.ef.desc." + rating.ordinal()).append(" ").append(strengthAllowed(k, strength)
                    ? Component.translatable("gui.storms.controller.ef.distance", touchdownDistance(rating))
                    : Component.translatable("gui.storms.controller.ef.limited", EnhancedFujita.values()[maxEF()].name()));
            }
            case HURRICANE -> {
                int category = strength + 1;
                double[] winds = StormState.categoryWinds(category);
                int low = (int) Math.round(winds[0] * MS_TO_MPH);
                heading = category == 5
                    ? Component.translatable("gui.storms.controller.cat.heading.top", category, low)
                    : Component.translatable("gui.storms.controller.cat.heading", category, low,
                        (int) Math.round(StormState.categoryWinds(category + 1)[0] * MS_TO_MPH) - 1);
                detail = Component.translatable("storms.hurricane.desc." + category);
            }
            case EARTHQUAKE -> {
                double magnitude = CalledStorm.MAGNITUDES[strength];
                heading = Component.translatable("gui.storms.controller.quake.heading", (int) magnitude,
                    Component.translatable("storms.quake.mmi." + Earthquake.roman(Earthquake.faultIntensity(magnitude))));
                detail = Component.translatable("storms.quake.desc." + (int) magnitude).append(" ").append(strengthAllowed(k, strength)
                    ? Component.translatable("gui.storms.controller.quake.length", roughly(Earthquake.faultLength(magnitude)))
                    : Component.translatable("gui.storms.controller.quake.limited", String.format(Locale.ROOT, "%.1f", maxMagnitude())));
            }
            case TSUNAMI -> {
                int height = CalledStorm.TSUNAMI_HEIGHTS[strength];
                heading = Component.translatable("gui.storms.controller.tsunami.heading", height);
                detail = Component.translatable("storms.tsunami.desc." + strength).append(" ")
                    .append(Component.translatable("gui.storms.controller.tsunami.reach", (int) Math.round(height / Tsunami.INLAND_LOSS)));
            }
            default -> {
                heading = name(k);
                detail = describe(k).copy();
            }
        }
        graphics.text(font, heading, 8, TEXT_Y, LABEL, false);
        description(graphics, detail, FAINT);
    }

    /** A storm tile's name, and why it is greyed out if it is. */
    @Override
    protected void extractTooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        super.extractTooltip(graphics, mouseX, mouseY);
        CalledStorm tile = hoveredTile(mouseX, mouseY);
        if (tile == null) {
            return;
        }
        List<Component> lines = new ArrayList<>();
        lines.add(name(tile));
        Component why = whyNot(tile);
        if (why != null) {
            for (var line : font.getSplitter().splitLines(why, 180, net.minecraft.network.chat.Style.EMPTY)) {
                lines.add(Component.literal(line.getString()).withStyle(ChatFormatting.GRAY));
            }
        }
        graphics.setTooltipForNextFrame(font, lines, Optional.empty(), mouseX, mouseY);
    }

    /** A length to two significant figures: 2500 rather than 2512. */
    private static int roughly(double blocks) {
        double unit = Math.pow(10.0, Math.max(0, (int) Math.floor(Math.log10(Math.max(blocks, 1.0))) - 1));
        return (int) (Math.round(blocks / unit) * unit);
    }

    private static int lighten(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        r += (255 - r) / 4;
        g += (255 - g) / 4;
        b += (255 - b) / 4;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** The gold frame around whatever is selected. */
    private static void gold(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.outline(x - 2, y - 2, w + 4, h + 4, GOLD);
        g.outline(x - 1, y - 1, w + 2, h + 2, GOLD);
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
}

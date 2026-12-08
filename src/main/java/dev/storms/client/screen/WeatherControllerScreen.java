package dev.storms.client.screen;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import dev.storms.Storms;
import dev.storms.StormsConfig;
import dev.storms.block.WeatherControllerBlock;
import dev.storms.menu.WeatherControllerMenu;
import dev.storms.physics.EnhancedFujita;
import dev.storms.weather.WeatherMode;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;

/**
 * The weather controller's screen. The four weather settings are big cards to click; the one in
 * use is outlined in gold. Below them, a row of chips picks a tornado's strength, EF0 to EF5, and
 * the button under that calls one. Calling takes two clicks, so it can't happen by accident.
 */
public class WeatherControllerScreen extends AbstractContainerScreen<WeatherControllerMenu> {
    private static final int CARD_W = 42;
    private static final int CARD_H = 56;
    private static final int CARD_GAP = 4;
    private static final int CARD_X = 8;
    private static final int CARD_Y = 20;
    /** Wide enough for a card per weather, with the same margin on each side. */
    public static final int WIDTH = 2 * CARD_X + WeatherMode.values().length * (CARD_W + CARD_GAP) - CARD_GAP;
    public static final int HEIGHT = 178;
    private static final int TEXT_Y = 84;
    private static final int CHIP_GAP = 2;
    /** The EF chips span the same width as the cards. */
    private static final int CHIP_W = (WIDTH - 2 * CARD_X - (EnhancedFujita.values().length - 1) * CHIP_GAP) / EnhancedFujita.values().length;
    private static final int CHIP_H = 16;
    private static final int CHIP_Y = 128;
    private static final int BUTTON_Y = 150;
    /** How long the tornado button waits for the second, confirming click. */
    private static final int CONFIRM_TICKS = 100;
    private static final int LABEL = 0xFF404040;
    private static final int FAINT = 0xFF707070;
    private static final int GOLD = 0xFFFFC832;
    /** Chip colours, rising from cool to hot the way storm-damage maps colour EF ratings. */
    private static final int[] EF_COLORS = {0xFF3C8FC8, 0xFF3B9B45, 0xFFC09A10, 0xFFD86A12, 0xFFC42A20, 0xFF8E2AA6};
    private static final double MS_TO_MPH = 2.23694;

    private static final Identifier[] ICONS = new Identifier[WeatherMode.values().length];

    static {
        for (WeatherMode mode : WeatherMode.values()) {
            ICONS[mode.ordinal()] = Identifier.fromNamespaceAndPath(Storms.MODID,
                "textures/block/weather_controller_side_" + mode.getSerializedName() + ".png");
        }
    }

    /** The strength picked last, kept while the game runs so it is still picked next time. */
    private static EnhancedFujita chosen = EnhancedFujita.EF2;

    private Button tornadoButton;
    private int confirmTicks;

    public WeatherControllerScreen(WeatherControllerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, WIDTH, HEIGHT);
        this.titleLabelX = 8;
        this.titleLabelY = 7;
    }

    @Override
    protected void init() {
        super.init();
        if (chosen.ordinal() > maxAllowed()) {
            chosen = EnhancedFujita.values()[maxAllowed()];
        }
        tornadoButton = addRenderableWidget(Button.builder(Component.empty(), b -> onTornadoPressed())
            .bounds(leftPos + 8, topPos + BUTTON_Y, WIDTH - 16, 20)
            .build());
        updateTornadoButton();
    }

    private static boolean tornadoesAllowed() {
        try {
            return StormsConfig.SERVER.controllerTornadoes.get();
        } catch (IllegalStateException notLoaded) {
            return true;
        }
    }

    /** The strongest rating the server lets a controller call. */
    private static int maxAllowed() {
        try {
            return StormsConfig.SERVER.controllerMaxEF.get();
        } catch (IllegalStateException notLoaded) {
            return EnhancedFujita.EF5.ordinal();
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

    private void onTornadoPressed() {
        if (confirmTicks > 0) {
            press(WeatherControllerMenu.CALL_TORNADO + chosen.ordinal());
            confirmTicks = 0;
        } else {
            confirmTicks = CONFIRM_TICKS;
        }
        updateTornadoButton();
    }

    private void updateTornadoButton() {
        boolean allowed = tornadoesAllowed();
        tornadoButton.active = allowed;
        if (!allowed) {
            tornadoButton.setMessage(Component.translatable("storms.controller.tornado.disabled"));
        } else if (confirmTicks > 0) {
            tornadoButton.setMessage(Component.translatable("gui.storms.controller.tornado.confirm", chosen.name())
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        } else {
            tornadoButton.setMessage(Component.translatable("gui.storms.controller.tornado", chosen.name()));
        }
        tornadoButton.setTooltip(allowed
            ? Tooltip.create(Component.translatable("gui.storms.controller.tornado.tooltip", touchdownDistance(chosen)))
            : null);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (confirmTicks > 0 && --confirmTicks == 0) {
            updateTornadoButton();
        }
    }

    /** Presses a menu button here and on the server, the way the enchanting table does. */
    private void press(int id) {
        if (menu.clickMenuButton(minecraft.player, id)) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    /**
     * The middle of a control, relative to the screen's top left corner: a weather card (its
     * mode's ordinal), an EF chip ({@code CALL_TORNADO + rating}) or, for -1, the tornado button.
     */
    public static int[] controlCenter(int control) {
        if (control < 0) {
            return new int[]{WIDTH / 2, BUTTON_Y + 10};
        }
        if (control >= WeatherControllerMenu.CALL_TORNADO) {
            int i = control - WeatherControllerMenu.CALL_TORNADO;
            return new int[]{CARD_X + i * (CHIP_W + CHIP_GAP) + CHIP_W / 2, CHIP_Y + CHIP_H / 2};
        }
        return new int[]{CARD_X + control * (CARD_W + CARD_GAP) + CARD_W / 2, CARD_Y + CARD_H / 2};
    }

    private int cardX(int i) {
        return leftPos + CARD_X + i * (CARD_W + CARD_GAP);
    }

    private int chipX(int i) {
        return leftPos + CARD_X + i * (CHIP_W + CHIP_GAP);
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

    private int hoveredChip(double mouseX, double mouseY) {
        if (!tornadoesAllowed()) {
            return -1;
        }
        for (int i = 0; i < EF_COLORS.length; i++) {
            int x = chipX(i);
            int y = topPos + CHIP_Y;
            if (mouseX >= x && mouseX < x + CHIP_W && mouseY >= y && mouseY < y + CHIP_H) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int card = hoveredCard(event.x(), event.y());
        if (card >= 0) {
            if (card != menu.mode().ordinal()) {
                press(card);
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            }
            return true;
        }
        int chip = hoveredChip(event.x(), event.y());
        if (chip >= 0) {
            if (chip <= maxAllowed() && chip != chosen.ordinal()) {
                chosen = EnhancedFujita.values()[chip];
                // A new strength needs its own confirmation.
                confirmTicks = 0;
                updateTornadoButton();
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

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

        boolean allowed = tornadoesAllowed();
        int hoveredChip = hoveredChip(mouseX, mouseY);
        for (int i = 0; i < EF_COLORS.length; i++) {
            int x = chipX(i);
            int y = topPos + CHIP_Y;
            boolean usable = allowed && i <= maxAllowed();
            int color = !usable ? 0xFF7A7A7A : i == hoveredChip ? lighten(EF_COLORS[i]) : EF_COLORS[i];
            inset(graphics, x, y, CHIP_W, CHIP_H, color);
            if (usable && i == chosen.ordinal()) {
                gold(graphics, x, y, CHIP_W, CHIP_H);
            }
            if (usable && i == hoveredChip && i != chosen.ordinal()) {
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

        boolean allowed = tornadoesAllowed();
        EnhancedFujita[] ratings = EnhancedFujita.values();
        for (int i = 0; i < ratings.length; i++) {
            boolean usable = allowed && i <= maxAllowed();
            String label = ratings[i].name();
            int center = CARD_X + i * (CHIP_W + CHIP_GAP) + CHIP_W / 2;
            graphics.text(font, Component.literal(label), center - font.width(label) / 2, CHIP_Y + 4,
                usable ? 0xFFFFFFFF : 0xFFB8B8B8, usable);
        }

        // Describe what's under the mouse: a weather card, a tornado strength, or else the weather in use.
        int chip = hoveredChip(mouseX, mouseY);
        if (chip >= 0) {
            describeRating(graphics, ratings[chip], chip <= maxAllowed());
            return;
        }
        int hovered = hoveredCard(mouseX, mouseY);
        WeatherMode shown = hovered >= 0 ? modes[hovered] : menu.mode();
        Component heading = hovered >= 0 && hovered != menu.mode().ordinal()
            ? Component.translatable("gui.storms.controller.switch_to", Component.translatable("storms.controller.mode." + shown.getSerializedName()))
            : Component.translatable("gui.storms.controller.now", Component.translatable("storms.controller.mode." + shown.getSerializedName()));
        graphics.text(font, heading, 8, TEXT_Y, LABEL, false);
        graphics.textWithWordWrap(font, Component.translatable("storms.controller.desc." + shown.getSerializedName()),
            8, TEXT_Y + 12, WIDTH - 16, FAINT, false);
    }

    /** Wind speeds, damage and touchdown distance of one tornado strength. */
    private void describeRating(GuiGraphicsExtractor graphics, EnhancedFujita rating, boolean usable) {
        int low = (int) Math.round(rating.minWind() * MS_TO_MPH);
        Component heading = rating == EnhancedFujita.EF5
            ? Component.translatable("gui.storms.controller.ef.heading.top", rating.name(), low)
            : Component.translatable("gui.storms.controller.ef.heading", rating.name(), low,
                (int) Math.round(rating.maxWind() * MS_TO_MPH) - 1);
        graphics.text(font, heading, 8, TEXT_Y, LABEL, false);
        Component detail = Component.translatable("storms.ef.desc." + rating.ordinal()).append(" ").append(usable
            ? Component.translatable("gui.storms.controller.ef.distance", touchdownDistance(rating))
            : Component.translatable("gui.storms.controller.ef.limited", EnhancedFujita.values()[maxAllowed()].name()));
        graphics.textWithWordWrap(font, detail, 8, TEXT_Y + 12, WIDTH - 16, FAINT, false);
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

package dev.storms.client.screen;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import dev.storms.Storms;
import dev.storms.StormsConfig;
import dev.storms.menu.WeatherControllerMenu;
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
 * use is outlined in gold. Calling a tornado takes two clicks on its button, so it can't happen by
 * accident.
 */
public class WeatherControllerScreen extends AbstractContainerScreen<WeatherControllerMenu> {
    private static final int WIDTH = 210;
    private static final int HEIGHT = 158;
    private static final int CARD_W = 46;
    private static final int CARD_H = 56;
    private static final int CARD_GAP = 4;
    private static final int CARD_X = 8;
    private static final int CARD_Y = 20;
    private static final int TEXT_Y = 84;
    /** How long the tornado button waits for the second, confirming click. */
    private static final int CONFIRM_TICKS = 100;
    private static final int LABEL = 0xFF404040;
    private static final int FAINT = 0xFF707070;
    private static final int GOLD = 0xFFFFC832;

    private static final Identifier[] ICONS = new Identifier[WeatherMode.values().length];

    static {
        for (WeatherMode mode : WeatherMode.values()) {
            ICONS[mode.ordinal()] = Identifier.fromNamespaceAndPath(Storms.MODID,
                "textures/block/weather_controller_side_" + mode.getSerializedName() + ".png");
        }
    }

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
        tornadoButton = addRenderableWidget(Button.builder(Component.empty(), b -> onTornadoPressed())
            .bounds(leftPos + 8, topPos + HEIGHT - 28, WIDTH - 16, 20)
            .tooltip(Tooltip.create(Component.translatable("gui.storms.controller.tornado.tooltip")))
            .build());
        updateTornadoButton();
    }

    private void onTornadoPressed() {
        if (confirmTicks > 0) {
            press(WeatherControllerMenu.CALL_TORNADO);
            confirmTicks = 0;
        } else {
            confirmTicks = CONFIRM_TICKS;
        }
        updateTornadoButton();
    }

    private void updateTornadoButton() {
        boolean allowed;
        try {
            allowed = StormsConfig.SERVER.controllerTornadoes.get();
        } catch (IllegalStateException notLoaded) {
            allowed = true;
        }
        tornadoButton.active = allowed;
        if (!allowed) {
            tornadoButton.setMessage(Component.translatable("storms.controller.tornado.disabled"));
        } else if (confirmTicks > 0) {
            tornadoButton.setMessage(Component.translatable("gui.storms.controller.tornado.confirm").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        } else {
            tornadoButton.setMessage(Component.translatable("gui.storms.controller.tornado"));
        }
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

    private int cardX(int i) {
        return leftPos + CARD_X + i * (CARD_W + CARD_GAP);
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
                graphics.outline(x - 2, y - 2, CARD_W + 4, CARD_H + 4, GOLD);
                graphics.outline(x - 1, y - 1, CARD_W + 2, CARD_H + 2, GOLD);
            }
            graphics.blit(RenderPipelines.GUI_TEXTURED, ICONS[i], x + (CARD_W - 32) / 2, y + 4, 0.0F, 0.0F, 32, 32, 16, 16, 16, 16);
            if (i == hovered && i != selected) {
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

        // Describe the card under the mouse, or else the weather in use.
        int hovered = hoveredCard(mouseX, mouseY);
        WeatherMode shown = hovered >= 0 ? modes[hovered] : menu.mode();
        Component heading = hovered >= 0 && hovered != menu.mode().ordinal()
            ? Component.translatable("gui.storms.controller.switch_to", Component.translatable("storms.controller.mode." + shown.getSerializedName()))
            : Component.translatable("gui.storms.controller.now", Component.translatable("storms.controller.mode." + shown.getSerializedName()));
        graphics.text(font, heading, 8, TEXT_Y, LABEL, false);
        graphics.textWithWordWrap(font, Component.translatable("storms.controller.desc." + shown.getSerializedName()),
            8, TEXT_Y + 12, WIDTH - 16, FAINT, false);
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

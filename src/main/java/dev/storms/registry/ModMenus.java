package dev.storms.registry;

import dev.storms.Storms;
import dev.storms.menu.WeatherControllerMenu;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModMenus {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Storms.MODID);

    public static final Supplier<MenuType<WeatherControllerMenu>> WEATHER_CONTROLLER = MENUS.register("weather_controller",
        () -> IMenuTypeExtension.create(WeatherControllerMenu::new));

    private ModMenus() {
    }
}

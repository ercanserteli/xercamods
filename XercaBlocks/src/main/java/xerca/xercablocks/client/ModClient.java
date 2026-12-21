package xerca.xercablocks.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import xerca.xercablocks.Mod;
import xerca.xercablocks.menu.Menus;

@Environment(EnvType.CLIENT)
public final class ModClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        CarvedCrimsonModels.register();
        Registry.register(BuiltInClientRegistries.ITEM_MODEL_TYPE, Mod.id("translucent_model"), TranslucentModelWrapper.Unbaked.MAP_CODEC);
        WritableRegistry<MenuScreens.ScreenConstructor<?, ?>> screens = (WritableRegistry<MenuScreens.ScreenConstructor<?, ?>>) BuiltInClientRegistries.MENU_SCREEN;
        MenuScreens.register(screens, Menus.CARVING_STATION, StonecutterScreen::new);
        MenuScreens.register(screens, Menus.BOOKCASE, BookcaseScreen::new);
    }
}

package xerca.xercapaint.common.item;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.XercaPaint;
import xerca.xercapaint.common.item.crafting.RecipeCanvasCloning;
import xerca.xercapaint.common.item.crafting.RecipeFillPalette;
import xerca.xercapaint.common.item.crafting.RecipeTaglessShaped;

import java.util.Arrays;

public final class Items {
    private Items() {
    }

    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, XercaPaint.MODID);

    public static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS = DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, XercaPaint.MODID);

    public static final RegistryObject<ItemPalette> ITEM_PALETTE = ITEMS.register("item_palette", ItemPalette::new);
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS = ITEMS.register("item_canvas", () -> new ItemCanvas(CanvasType.SMALL));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_2X2 = ITEMS.register("item_canvas_large", () -> new ItemCanvas(CanvasType.SIZE_2X2));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_2X1 = ITEMS.register("item_canvas_long", () -> new ItemCanvas(CanvasType.SIZE_2X1));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_1X2 = ITEMS.register("item_canvas_tall", () -> new ItemCanvas(CanvasType.SIZE_1X2));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_3X2 = ITEMS.register("item_canvas_3x2", () -> new ItemCanvas(CanvasType.SIZE_3X2));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_2X3 = ITEMS.register("item_canvas_2x3", () -> new ItemCanvas(CanvasType.SIZE_2X3));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_3X3 = ITEMS.register("item_canvas_3x3", () -> new ItemCanvas(CanvasType.SIZE_3X3));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_4X2 = ITEMS.register("item_canvas_4x2", () -> new ItemCanvas(CanvasType.SIZE_4X2));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_2X4 = ITEMS.register("item_canvas_2x4", () -> new ItemCanvas(CanvasType.SIZE_2X4));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_4X3 = ITEMS.register("item_canvas_4x3", () -> new ItemCanvas(CanvasType.SIZE_4X3));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_3X4 = ITEMS.register("item_canvas_3x4", () -> new ItemCanvas(CanvasType.SIZE_3X4));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_4X4 = ITEMS.register("item_canvas_4x4", () -> new ItemCanvas(CanvasType.SIZE_4X4));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS = ITEMS.register("item_canvas_glass", () -> new ItemCanvas(CanvasType.SMALL, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_2X2 = ITEMS.register("item_canvas_glass_large", () -> new ItemCanvas(CanvasType.SIZE_2X2, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_2X1 = ITEMS.register("item_canvas_glass_long", () -> new ItemCanvas(CanvasType.SIZE_2X1, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_1X2 = ITEMS.register("item_canvas_glass_tall", () -> new ItemCanvas(CanvasType.SIZE_1X2, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_3X2 = ITEMS.register("item_canvas_glass_3x2", () -> new ItemCanvas(CanvasType.SIZE_3X2, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_2X3 = ITEMS.register("item_canvas_glass_2x3", () -> new ItemCanvas(CanvasType.SIZE_2X3, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_3X3 = ITEMS.register("item_canvas_glass_3x3", () -> new ItemCanvas(CanvasType.SIZE_3X3, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_4X2 = ITEMS.register("item_canvas_glass_4x2", () -> new ItemCanvas(CanvasType.SIZE_4X2, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_2X4 = ITEMS.register("item_canvas_glass_2x4", () -> new ItemCanvas(CanvasType.SIZE_2X4, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_4X3 = ITEMS.register("item_canvas_glass_4x3", () -> new ItemCanvas(CanvasType.SIZE_4X3, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_3X4 = ITEMS.register("item_canvas_glass_3x4", () -> new ItemCanvas(CanvasType.SIZE_3X4, true));
    public static final RegistryObject<ItemCanvas> ITEM_CANVAS_GLASS_4X4 = ITEMS.register("item_canvas_glass_4x4", () -> new ItemCanvas(CanvasType.SIZE_4X4, true));
    public static final RegistryObject<ItemEasel> ITEM_EASEL = ITEMS.register("item_easel", () -> new ItemEasel(new Item.Properties().stacksTo(1)));

    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, XercaPaint.MODID);
    public static final RegistryObject<CreativeModeTab> PAINT_TAB = TABS.register("paint_tab", () ->
            CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + XercaPaint.MODID + ".paint_tab"))
                    .icon(() -> ITEM_PALETTE.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        ItemStack fullPalette = new ItemStack(ITEM_PALETTE.get());
                        byte[] basicColors = new byte[ItemPalette.BASIC_COLOR_COUNT];
                        Arrays.fill(basicColors, (byte) 1);
                        fullPalette.getOrCreateTag().putByteArray(ItemPalette.TAG_BASIC_COLORS, basicColors);

                        output.accept(ITEM_PALETTE.get());
                        output.accept(fullPalette);
                        output.accept(ITEM_CANVAS.get());
                        output.accept(ITEM_CANVAS_2X1.get());
                        output.accept(ITEM_CANVAS_1X2.get());
                        output.accept(ITEM_CANVAS_2X2.get());
                        output.accept(ITEM_CANVAS_3X2.get());
                        output.accept(ITEM_CANVAS_2X3.get());
                        output.accept(ITEM_CANVAS_3X3.get());
                        output.accept(ITEM_CANVAS_4X2.get());
                        output.accept(ITEM_CANVAS_2X4.get());
                        output.accept(ITEM_CANVAS_4X3.get());
                        output.accept(ITEM_CANVAS_3X4.get());
                        output.accept(ITEM_CANVAS_4X4.get());
                        output.accept(ITEM_CANVAS_GLASS.get());
                        output.accept(ITEM_CANVAS_GLASS_2X1.get());
                        output.accept(ITEM_CANVAS_GLASS_1X2.get());
                        output.accept(ITEM_CANVAS_GLASS_2X2.get());
                        output.accept(ITEM_CANVAS_GLASS_3X2.get());
                        output.accept(ITEM_CANVAS_GLASS_2X3.get());
                        output.accept(ITEM_CANVAS_GLASS_3X3.get());
                        output.accept(ITEM_CANVAS_GLASS_4X2.get());
                        output.accept(ITEM_CANVAS_GLASS_2X4.get());
                        output.accept(ITEM_CANVAS_GLASS_4X3.get());
                        output.accept(ITEM_CANVAS_GLASS_3X4.get());
                        output.accept(ITEM_CANVAS_GLASS_4X4.get());
                        output.accept(ITEM_EASEL.get());
                    })
                    .build()
    );

    public static final RegistryObject<RecipeSerializer<RecipeFillPalette>> CRAFTING_SPECIAL_PALETTE_FILLING = RECIPE_SERIALIZERS.register(
            "crafting_special_palette_filling", () -> new SimpleCraftingRecipeSerializer<>(RecipeFillPalette::new));
    public static final RegistryObject<RecipeSerializer<RecipeCanvasCloning>> CRAFTING_SPECIAL_CANVAS_CLONING = RECIPE_SERIALIZERS.register(
            "crafting_special_canvas_cloning", () -> new SimpleCraftingRecipeSerializer<>(RecipeCanvasCloning::new));
    public static final RegistryObject<RecipeSerializer<RecipeTaglessShaped>> CRAFTING_TAGLESS_SHAPED = RECIPE_SERIALIZERS.register(
            "crafting_tagless_shaped", RecipeTaglessShaped.TaglessSerializer::new);
}

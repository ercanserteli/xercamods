package xerca.xercapaint.item;

import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.Mod;
import xerca.xercapaint.item.crafting.RecipeCanvasCloning;
import xerca.xercapaint.item.crafting.RecipeFillPalette;
import xerca.xercapaint.item.crafting.RecipeTaglessShaped;

import java.util.Arrays;

public final class Items {
    private Items() {
    }

    public static final ItemPalette ITEM_PALETTE = new ItemPalette();
    public static final ItemCanvas ITEM_CANVAS = new ItemCanvas(CanvasType.SMALL);
    public static final ItemCanvas ITEM_CANVAS_2X2 = new ItemCanvas(CanvasType.SIZE_2X2);
    public static final ItemCanvas ITEM_CANVAS_2X1 = new ItemCanvas(CanvasType.SIZE_2X1);
    public static final ItemCanvas ITEM_CANVAS_1X2 = new ItemCanvas(CanvasType.SIZE_1X2);
    public static final ItemCanvas ITEM_CANVAS_3X2 = new ItemCanvas(CanvasType.SIZE_3X2);
    public static final ItemCanvas ITEM_CANVAS_2X3 = new ItemCanvas(CanvasType.SIZE_2X3);
    public static final ItemCanvas ITEM_CANVAS_3X3 = new ItemCanvas(CanvasType.SIZE_3X3);
    public static final ItemCanvas ITEM_CANVAS_4X2 = new ItemCanvas(CanvasType.SIZE_4X2);
    public static final ItemCanvas ITEM_CANVAS_2X4 = new ItemCanvas(CanvasType.SIZE_2X4);
    public static final ItemCanvas ITEM_CANVAS_4X3 = new ItemCanvas(CanvasType.SIZE_4X3);
    public static final ItemCanvas ITEM_CANVAS_3X4 = new ItemCanvas(CanvasType.SIZE_3X4);
    public static final ItemCanvas ITEM_CANVAS_4X4 = new ItemCanvas(CanvasType.SIZE_4X4);
    public static final ItemCanvas ITEM_CANVAS_GLASS = new ItemCanvas(CanvasType.SMALL, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_2X2 = new ItemCanvas(CanvasType.SIZE_2X2, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_2X1 = new ItemCanvas(CanvasType.SIZE_2X1, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_1X2 = new ItemCanvas(CanvasType.SIZE_1X2, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_3X2 = new ItemCanvas(CanvasType.SIZE_3X2, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_2X3 = new ItemCanvas(CanvasType.SIZE_2X3, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_3X3 = new ItemCanvas(CanvasType.SIZE_3X3, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_4X2 = new ItemCanvas(CanvasType.SIZE_4X2, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_2X4 = new ItemCanvas(CanvasType.SIZE_2X4, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_4X3 = new ItemCanvas(CanvasType.SIZE_4X3, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_3X4 = new ItemCanvas(CanvasType.SIZE_3X4, true);
    public static final ItemCanvas ITEM_CANVAS_GLASS_4X4 = new ItemCanvas(CanvasType.SIZE_4X4, true);
    public static final ItemEasel ITEM_EASEL = new ItemEasel(new Item.Properties().stacksTo(1));

    public static final RecipeSerializer<RecipeFillPalette> CRAFTING_SPECIAL_PALETTE_FILLING = new SimpleCraftingRecipeSerializer<>(RecipeFillPalette::new);
    public static final RecipeSerializer<RecipeCanvasCloning> CRAFTING_SPECIAL_CANVAS_CLONING = new SimpleCraftingRecipeSerializer<>(RecipeCanvasCloning::new);
    public static final RecipeSerializer<RecipeTaglessShaped> CRAFTING_TAGLESS_SHAPED = new RecipeTaglessShaped.TaglessSerializer();

    public static final CreativeModeTab PAINT_TAB = FabricItemGroup.builder()
            .icon(() -> new ItemStack(ITEM_PALETTE))
            .displayItems((params, output) -> {
                ItemStack fullPalette = new ItemStack(ITEM_PALETTE);
                byte[] basicColors = new byte[16];
                Arrays.fill(basicColors, (byte) 1);
                fullPalette.getOrCreateTag().putByteArray(ItemPalette.TAG_BASIC_COLORS, basicColors);

                output.accept(ITEM_PALETTE);
                output.accept(fullPalette);
                output.accept(ITEM_CANVAS);
                output.accept(ITEM_CANVAS_2X1);
                output.accept(ITEM_CANVAS_1X2);
                output.accept(ITEM_CANVAS_2X2);
                output.accept(ITEM_CANVAS_3X2);
                output.accept(ITEM_CANVAS_2X3);
                output.accept(ITEM_CANVAS_3X3);
                output.accept(ITEM_CANVAS_4X2);
                output.accept(ITEM_CANVAS_2X4);
                output.accept(ITEM_CANVAS_4X3);
                output.accept(ITEM_CANVAS_3X4);
                output.accept(ITEM_CANVAS_4X4);
                output.accept(ITEM_CANVAS_GLASS);
                output.accept(ITEM_CANVAS_GLASS_2X1);
                output.accept(ITEM_CANVAS_GLASS_1X2);
                output.accept(ITEM_CANVAS_GLASS_2X2);
                output.accept(ITEM_CANVAS_GLASS_3X2);
                output.accept(ITEM_CANVAS_GLASS_2X3);
                output.accept(ITEM_CANVAS_GLASS_3X3);
                output.accept(ITEM_CANVAS_GLASS_4X2);
                output.accept(ITEM_CANVAS_GLASS_2X4);
                output.accept(ITEM_CANVAS_GLASS_4X3);
                output.accept(ITEM_CANVAS_GLASS_3X4);
                output.accept(ITEM_CANVAS_GLASS_4X4);
                output.accept(ITEM_EASEL);
            })
            .title(Component.translatable("itemGroup.xercapaint.paint_tab"))
            .build();

    public static void registerRecipes() {
        registerRecipeSerializer("crafting_special_palette_filling", CRAFTING_SPECIAL_PALETTE_FILLING);
        registerRecipeSerializer("crafting_special_canvas_cloning", CRAFTING_SPECIAL_CANVAS_CLONING);
        registerRecipeSerializer("crafting_tagless_shaped", CRAFTING_TAGLESS_SHAPED);
    }

    public static void registerItems() {
        registerItem("item_palette", ITEM_PALETTE);
        registerItem("item_canvas", ITEM_CANVAS);
        registerItem("item_canvas_large", ITEM_CANVAS_2X2);
        registerItem("item_canvas_long", ITEM_CANVAS_2X1);
        registerItem("item_canvas_tall", ITEM_CANVAS_1X2);
        registerItem("item_canvas_3x2", ITEM_CANVAS_3X2);
        registerItem("item_canvas_2x3", ITEM_CANVAS_2X3);
        registerItem("item_canvas_3x3", ITEM_CANVAS_3X3);
        registerItem("item_canvas_4x2", ITEM_CANVAS_4X2);
        registerItem("item_canvas_2x4", ITEM_CANVAS_2X4);
        registerItem("item_canvas_4x3", ITEM_CANVAS_4X3);
        registerItem("item_canvas_3x4", ITEM_CANVAS_3X4);
        registerItem("item_canvas_4x4", ITEM_CANVAS_4X4);
        registerItem("item_canvas_glass", ITEM_CANVAS_GLASS);
        registerItem("item_canvas_glass_large", ITEM_CANVAS_GLASS_2X2);
        registerItem("item_canvas_glass_long", ITEM_CANVAS_GLASS_2X1);
        registerItem("item_canvas_glass_tall", ITEM_CANVAS_GLASS_1X2);
        registerItem("item_canvas_glass_3x2", ITEM_CANVAS_GLASS_3X2);
        registerItem("item_canvas_glass_2x3", ITEM_CANVAS_GLASS_2X3);
        registerItem("item_canvas_glass_3x3", ITEM_CANVAS_GLASS_3X3);
        registerItem("item_canvas_glass_4x2", ITEM_CANVAS_GLASS_4X2);
        registerItem("item_canvas_glass_2x4", ITEM_CANVAS_GLASS_2X4);
        registerItem("item_canvas_glass_4x3", ITEM_CANVAS_GLASS_4X3);
        registerItem("item_canvas_glass_3x4", ITEM_CANVAS_GLASS_3X4);
        registerItem("item_canvas_glass_4x4", ITEM_CANVAS_GLASS_4X4);
        registerItem("item_easel", ITEM_EASEL);

        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Mod.id("paint_tab"), PAINT_TAB);
    }

    private static void registerItem(String name, Item item) {
        Registry.register(BuiltInRegistries.ITEM, Mod.id(name), item);
    }

    private static void registerRecipeSerializer(String name, RecipeSerializer<?> recipeSerializer) {
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, Mod.id(name), recipeSerializer);
    }
}

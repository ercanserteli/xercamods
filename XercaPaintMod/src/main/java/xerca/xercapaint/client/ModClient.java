package xerca.xercapaint.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.item.ClampedItemPropertyFunction;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.jspecify.annotations.Nullable;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.Mod;
import xerca.xercapaint.entity.Entities;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.entity.EntityEasel;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.ItemPalette;
import xerca.xercapaint.item.Items;
import java.util.Arrays;
import java.util.stream.Stream;

@EventBusSubscriber(modid = Mod.MOD_ID, value = Dist.CLIENT)
public final class ModClient {
    public static final ModelLayerLocation EASEL_MAIN_LAYER = new ModelLayerLocation(Mod.id("easel"), "main");
    public static final ModelLayerLocation EASEL_CANVAS_LAYER = new ModelLayerLocation(Mod.id("easel"), "canvas");
    private static final String ITEM_CANVAS_TRANSLATION_KEY = "item.xercapaint.item_canvas";
    private static final String DRAWN_PREDICATE_ID = "drawn";
    private static @Nullable CanvasItemRenderer canvasItemRenderer;

    private ModClient() {
    }

    public static void showCanvasGui(EntityEasel easel, ItemStack palette) {
        showCanvasGui(easel, palette, Minecraft.getInstance());
    }

    public static void showCanvasGui(EntityEasel easel, ItemStack paletteStack, Minecraft minecraft) {
        ItemStack canvasStack = easel.getItem();
        ItemCanvas canvasItem = (ItemCanvas) canvasStack.getItem();
        if ((canvasStack.getOrDefault(Items.CANVAS_GENERATION, 0) > 0) || paletteStack.isEmpty()) {
            minecraft.setScreen(new GuiCanvasView(canvasStack,
                    Component.translatable(ITEM_CANVAS_TRANSLATION_KEY),
                    canvasItem.getCanvasType(), canvasItem.isGlass(), easel));
        } else {
            if (minecraft.player == null) {
                return;
            }
            minecraft.setScreen(new GuiCanvasEdit(minecraft.player, canvasStack, paletteStack,
                    Component.translatable(ITEM_CANVAS_TRANSLATION_KEY),
                    canvasItem.getCanvasType(), canvasItem.isGlass(), easel));
        }
    }

    /**
     * Whether the open screen is the editor of this canvas holder, or the controls screen over that editor
     */
    public static boolean isEditing(Entity holder) {
        Screen screen = Minecraft.getInstance().screen;
        if (screen instanceof PaintControlsScreen controls) {
            screen = controls.parent;
        }
        return screen instanceof GuiCanvasEdit editor && editor.isEditing(holder);
    }

    public static void showCanvasGui(EntityCanvas canvas, ItemStack paletteStack) {
        Minecraft minecraft = Minecraft.getInstance();
        ItemStack canvasStack = canvas.getItem();
        if (paletteStack.isEmpty()) {
            minecraft.setScreen(new GuiCanvasView(canvasStack, Component.translatable(ITEM_CANVAS_TRANSLATION_KEY),
                    canvas.getCanvasType(), canvas.isGlass(), canvas));
            return;
        }
        if (minecraft.player == null || !canvasStack.has(Items.CANVAS_PIXELS)) {
            Mod.LOGGER.error("Could not find the picture of canvas {} to edit", canvas.getCanvasID());
            return;
        }
        minecraft.setScreen(new GuiCanvasEdit(minecraft.player, canvasStack, paletteStack,
                Component.translatable(ITEM_CANVAS_TRANSLATION_KEY), canvas.getCanvasType(), canvas.isGlass(), canvas));
    }

    public static void showCanvasGui(Player player) {
        final ItemStack heldItem = player.getMainHandItem();
        final ItemStack offhandItem = player.getOffhandItem();
        final Minecraft minecraft = Minecraft.getInstance();

        if (heldItem.isEmpty() || (minecraft.player != null && !minecraft.player.getGameProfile().getId().equals(player.getGameProfile().getId()))) {
            return;
        }

        if (heldItem.getItem() instanceof ItemCanvas itemCanvas) {
            if (offhandItem.isEmpty() || !(offhandItem.getItem() instanceof ItemPalette) || (heldItem.getOrDefault(Items.CANVAS_GENERATION, 0) > 0)) {
                minecraft.setScreen(new GuiCanvasView(heldItem, Component.translatable(ITEM_CANVAS_TRANSLATION_KEY), itemCanvas.getCanvasType(), itemCanvas.isGlass(), null));
            } else {
                minecraft.setScreen(new GuiCanvasEdit(minecraft.player, heldItem, offhandItem, Component.translatable(ITEM_CANVAS_TRANSLATION_KEY), itemCanvas.getCanvasType(), itemCanvas.isGlass(), null));
            }
        } else if (heldItem.getItem() instanceof ItemPalette) {
            if (offhandItem.isEmpty() || !(offhandItem.getItem() instanceof ItemCanvas offhandCanvas)) {
                minecraft.setScreen(new GuiPalette(heldItem, Component.translatable("item.xercapaint.item_palette")));
            } else {
                if (offhandItem.getOrDefault(Items.CANVAS_GENERATION, 0) > 0) {
                    minecraft.setScreen(new GuiCanvasView(offhandItem, Component.translatable(ITEM_CANVAS_TRANSLATION_KEY), offhandCanvas.getCanvasType(), offhandCanvas.isGlass(), null));
                } else {
                    minecraft.setScreen(new GuiCanvasEdit(minecraft.player, offhandItem, heldItem, Component.translatable(ITEM_CANVAS_TRANSLATION_KEY), offhandCanvas.getCanvasType(), offhandCanvas.isGlass(), null));
                }
            }
        }
    }

    static CanvasItemRenderer requireCanvasItemRenderer() {
        if (canvasItemRenderer == null) {
            throw new IllegalStateException("Canvas item renderer not initialized");
        }
        return canvasItemRenderer;
    }

    @SubscribeEvent
    static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Entities.EASEL, new RenderEntityEasel.RenderEntityEaselFactory());
        event.registerEntityRenderer(Entities.CANVAS, new RenderEntityCanvas.RenderEntityCanvasFactory());
    }

    @SubscribeEvent
    static void onRegisterLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(EASEL_MAIN_LAYER, EaselModel::createBodyLayer);
        event.registerLayerDefinition(EASEL_CANVAS_LAYER, EaselModel::createBodyLayer);
    }

    @SubscribeEvent
    static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        canvasItemRenderer = new CanvasItemRenderer(minecraft.getBlockEntityRenderDispatcher(), minecraft.getEntityModels());
        IClientItemExtensions ext = new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return canvasItemRenderer;
            }
        };
        event.registerItem(ext, Arrays.stream(CanvasType.values())
                .flatMap(canvasType -> Stream.of(ItemCanvas.canvasItemFor(canvasType, false), ItemCanvas.canvasItemFor(canvasType, true)))
                .toArray(Item[]::new));
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ClampedItemPropertyFunction drawn = (itemStack, level, livingEntity, i) -> {
                if (itemStack.get(Items.CANVAS_PIXELS) == null) {
                    return 0.0f;
                } else {
                    return 1.0F;
                }
            };
            ClampedItemPropertyFunction colors = (stack, worldIn, entityIn, i) ->
                    ItemPalette.basicColorCount(stack) / 16.0F;
            for (CanvasType canvasType : CanvasType.values()) {
                ItemProperties.register(ItemCanvas.canvasItemFor(canvasType, false), Mod.id(DRAWN_PREDICATE_ID), drawn);
                ItemProperties.register(ItemCanvas.canvasItemFor(canvasType, true), Mod.id(DRAWN_PREDICATE_ID), drawn);
            }
            ItemProperties.register(Items.ITEM_PALETTE, Mod.id("colors"), colors);
        });
    }
}

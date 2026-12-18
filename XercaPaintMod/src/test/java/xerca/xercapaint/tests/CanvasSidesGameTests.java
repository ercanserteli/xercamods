package xerca.xercapaint.tests;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import xerca.xercapaint.common.CanvasSides;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.PaletteUtil;
import xerca.xercapaint.common.entity.Entities;
import xerca.xercapaint.common.entity.EntityCanvas;
import xerca.xercapaint.common.item.ItemCanvas;
import xerca.xercapaint.common.item.Items;
import xerca.xercapaint.common.item.crafting.RecipeCanvasCloning;
import xerca.xercapaint.common.packets.CanvasUpdatePacket;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static xerca.xercapaint.common.XercaPaint.MODID;

@GameTestHolder(MODID)
public class CanvasSidesGameTests {
    private static final String BASIC_TEMPLATE = "basic_test";
    private static final String SIDES_BATCH = "canvas_sides";

    private static final RecipeCanvasCloning CLONING_RECIPE = new RecipeCanvasCloning(new ResourceLocation(MODID, "test_canvas_cloning"), CraftingBookCategory.MISC);

    private static TestCraftingInput createGrid(int width, int height, ItemStack... input) {
        List<ItemStack> stacks = new ArrayList<>(Collections.nCopies(width * height, ItemStack.EMPTY));
        for (int i = 0; i < input.length && i < stacks.size(); i++) {
            stacks.set(i, input[i]);
        }
        return TestCraftingInput.of(width, height, stacks);
    }

    private static int[] sampleSidePixels(CanvasType type) {
        int[] sides = CanvasSides.defaultPixels(type, false);
        for (int i = 0; i < sides.length; i++) {
            // Deterministic, distinct-looking colors per side pixel
            sides[i] = 0xFF000000 | (i * 7 + 13) % 0xFFFFFF;
        }
        return sides;
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = SIDES_BATCH)
    public static void sidesLayoutMatchesDimensions(GameTestHelper helper) {
        for (CanvasType type : CanvasType.values()) {
            int width = CanvasType.getWidth(type);
            int height = CanvasType.getHeight(type);
            helper.assertTrue(CanvasSides.count(type) == 2 * width + 2 * height,
                    "Side pixel count must cover all four edges for " + type);
            helper.assertTrue(CanvasSides.topOffset() == 0, "Top offset must be 0");
            helper.assertTrue(CanvasSides.bottomOffset(type) == width, "Bottom offset must follow the top row");
            helper.assertTrue(CanvasSides.leftOffset(type) == 2 * width, "Left offset must follow both rows");
            helper.assertTrue(CanvasSides.rightOffset(type) == 2 * width + height, "Right offset must follow the left column");
            helper.assertTrue(CanvasSides.defaultPixels(type, false).length == CanvasSides.count(type),
                    "Default side pixels must be fully populated");
            helper.assertTrue(CanvasSides.defaultPixels(type, false)[0] == CanvasSides.DEFAULT_COLOR,
                    "Default paper side pixels must be white");
            helper.assertTrue(CanvasSides.defaultPixels(type, true)[0] == 0,
                    "Default glass side pixels must be transparent");
        }
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = SIDES_BATCH)
    public static void canvasUpdatePacketRoundTripsSides(GameTestHelper helper) {
        CanvasType type = CanvasType.SIZE_2X2;
        int area = CanvasType.getWidth(type) * CanvasType.getHeight(type);
        int[] pixels = new int[area];
        Arrays.fill(pixels, 0xFF112233);
        int[] sidePixels = sampleSidePixels(type);

        PaletteUtil.CustomColor[] palette = new PaletteUtil.CustomColor[12];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = new PaletteUtil.CustomColor();
        }

        CanvasUpdatePacket original = new CanvasUpdatePacket(pixels, false, "", "canvas-sides", 3, -1, palette, type, true, sidePixels);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CanvasUpdatePacket.encode(original, buf);
        CanvasUpdatePacket decoded = CanvasUpdatePacket.decode(buf);

        helper.assertTrue(decoded != null && decoded.isMessageValid(), "Packet must decode");
        helper.assertTrue(decoded.isSidesActive(), "sidesActive must survive packet round-trip");
        helper.assertTrue(Arrays.equals(decoded.getSidePixels(), sidePixels), "Side pixels must survive packet round-trip");
        helper.assertTrue(Arrays.equals(decoded.getPixels(), pixels), "Front pixels must survive packet round-trip");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = SIDES_BATCH)
    public static void cloningCopiesSidePixels(GameTestHelper helper) {
        ItemStack original = new ItemStack(Items.ITEM_CANVAS.get());
        ItemCanvas itemCanvas = (ItemCanvas) original.getItem();
        CanvasType type = itemCanvas.getCanvasType();
        int pixelCount = itemCanvas.getWidth() * itemCanvas.getHeight();
        CompoundTag originalTag = original.getOrCreateTag();
        originalTag.putString(ItemCanvas.TAG_CANVAS_ID, "sides_clone");
        originalTag.putInt(ItemCanvas.TAG_VERSION, 1);
        originalTag.putIntArray(ItemCanvas.TAG_PIXELS, new int[pixelCount]);
        originalTag.putInt(ItemCanvas.TAG_GENERATION, 1);
        originalTag.putBoolean(ItemCanvas.TAG_SIDES_ACTIVE, true);
        int[] sideList = sampleSidePixels(type);
        originalTag.putIntArray(ItemCanvas.TAG_SIDE_PIXELS, sideList);

        ItemStack result = CLONING_RECIPE.assemble(createGrid(2, 2, original, new ItemStack(Items.ITEM_CANVAS.get())),
                helper.getLevel().registryAccess());

        helper.assertTrue(!result.isEmpty(), "Expected a clone result");
        helper.assertTrue(result.getOrCreateTag().getBoolean(ItemCanvas.TAG_SIDES_ACTIVE), "Clone must copy sidesActive");
        helper.assertTrue(java.util.Arrays.equals(sideList, result.getOrCreateTag().getIntArray(ItemCanvas.TAG_SIDE_PIXELS)), "Clone must copy side pixels");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = BASIC_TEMPLATE, batch = SIDES_BATCH)
    public static void glassFlagSurvivesEntityNbtRoundTrip(GameTestHelper helper) {
        ItemStack glassStack = new ItemStack(Items.ITEM_CANVAS_GLASS.get());
        ItemCanvas itemCanvas = (ItemCanvas) glassStack.getItem();
        helper.assertTrue(itemCanvas.isGlass(), "ITEM_CANVAS_GLASS must report glass");
        int area = itemCanvas.getWidth() * itemCanvas.getHeight();
        CompoundTag glassTag = glassStack.getOrCreateTag();
        glassTag.putString(ItemCanvas.TAG_CANVAS_ID, "glass_entity");
        glassTag.putInt(ItemCanvas.TAG_VERSION, 1);
        glassTag.putIntArray(ItemCanvas.TAG_PIXELS, new int[area]);

        BlockPos pos = helper.absolutePos(new BlockPos(1, 2, 1));
        EntityCanvas canvas = new EntityCanvas(helper.getLevel(), glassTag, pos, Direction.NORTH, CanvasType.SMALL, itemCanvas.isGlass(), 0);
        helper.assertTrue(canvas.isGlass(), "Placed glass canvas entity must be glass");

        CompoundTag tag = new CompoundTag();
        canvas.addAdditionalSaveData(tag);
        helper.assertTrue(tag.getBoolean("glass"), "NBT must record the glass flag");

        EntityCanvas reloaded = new EntityCanvas(Entities.CANVAS.get(), helper.getLevel());
        reloaded.readAdditionalSaveData(tag);
        helper.assertTrue(reloaded.isGlass(), "Glass flag must survive an NBT round-trip");
        helper.succeed();
    }
}

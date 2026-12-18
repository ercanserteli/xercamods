package xerca.xercapaint.tests;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraft.nbt.CompoundTag;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import xerca.xercapaint.common.CanvasSides;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.entity.Entities;
import xerca.xercapaint.common.entity.EntityCanvas;
import xerca.xercapaint.common.item.ItemCanvas;
import xerca.xercapaint.common.packets.PictureSendPacket;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static xerca.xercapaint.common.XercaPaint.MODID;

/**
 * Covers every canvas size: its items, stable type code, wall placement, drop and picture packet.
 */
@SuppressWarnings("unused")
@GameTestHolder(MODID)
public class CanvasSizeGameTests {
    private static final String EMPTY_TEMPLATE = "empty";
    private static final double EPSILON = 1.0E-6;
    private static final int WALL_Z = 5;
    private static final BlockPos CANVAS_POS = new BlockPos(3, 3, WALL_Z - 1);

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "canvas_size")
    public static void everyCanvasSizeHasItsOwnPaperAndGlassItem(GameTestHelper helper) {
        Set<Item> items = new HashSet<>();
        for (CanvasType type : CanvasType.values()) {
            helper.assertTrue(CanvasType.fromByte(type.toByte()) == type, "Type code must round-trip for " + type);
            for (boolean glass : new boolean[]{false, true}) {
                Item item = ItemCanvas.canvasItemFor(type, glass);
                helper.assertTrue(item instanceof ItemCanvas canvas && canvas.getCanvasType() == type && canvas.isGlass() == glass,
                        "Expected " + item + " to be a " + (glass ? "glass " : "") + type + " canvas");
                helper.assertTrue(items.add(item), "Expected " + item + " to belong to one size only");
                String path = BuiltInRegistries.ITEM.getKey(item).getPath();
                String dims = CanvasType.getWidth(type) / 16 + "x" + CanvasType.getHeight(type) / 16;
                boolean namedAfterSize = type == CanvasType.SMALL || type == CanvasType.SIZE_2X2 || type == CanvasType.SIZE_2X1
                        || type == CanvasType.SIZE_1X2 || path.endsWith("_" + dims);
                helper.assertTrue(namedAfterSize, "Expected " + path + " to be named after its size " + dims);
            }
        }
        // Old saves and export files store the original four types under these codes
        helper.assertTrue(CanvasType.fromByte((byte) 0) == CanvasType.SMALL && CanvasType.fromByte((byte) 1) == CanvasType.SIZE_2X2
                        && CanvasType.fromByte((byte) 2) == CanvasType.SIZE_2X1 && CanvasType.fromByte((byte) 3) == CanvasType.SIZE_1X2,
                "The original canvas type codes must not change");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "canvas_size")
    public static void everyCanvasSizeHangsOnAWallAndDropsItself(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TestAreas.clearEntities(helper, 8);
        for (int x = 0; x < 8; x++) {
            for (int y = 1; y < 8; y++) {
                helper.setBlock(new BlockPos(x, y, WALL_Z), Blocks.STONE);
            }
        }

        for (CanvasType type : CanvasType.values()) {
            ItemCanvas item = (ItemCanvas) ItemCanvas.canvasItemFor(type, false);
            CompoundTag canvasTag = new CompoundTag();
            canvasTag.putString(ItemCanvas.TAG_CANVAS_ID, "size_test_" + type.toByte());
            canvasTag.putInt(ItemCanvas.TAG_VERSION, 1);
            int[] pixels = new int[item.getWidth() * item.getHeight()];
            Arrays.fill(pixels, 0xFF336699);
            canvasTag.putIntArray(ItemCanvas.TAG_PIXELS, pixels);
            EntityCanvas canvas = new EntityCanvas(level, canvasTag, helper.absolutePos(CANVAS_POS), Direction.NORTH, type, false, 0);

            AABB box = canvas.getBoundingBox();
            helper.assertTrue(Math.abs(box.getXsize() - item.getWidth() / 16.0) < EPSILON
                    && Math.abs(box.getYsize() - item.getHeight() / 16.0) < EPSILON, "Expected the bounding box of " + type + " to match its size");
            helper.assertTrue(canvas.survives(), "Expected " + type + " to hang on a full wall");

            BlockPos farCorner = BlockPos.containing(box.maxX - 0.5, box.maxY - 0.5, helper.absolutePos(CANVAS_POS).getZ() + 1);
            level.setBlockAndUpdate(farCorner, Blocks.AIR.defaultBlockState());
            helper.assertTrue(!canvas.survives(), "Expected " + type + " to need the wall behind its far corner");
            level.setBlockAndUpdate(farCorner, Blocks.STONE.defaultBlockState());

            CompoundTag output = new CompoundTag();
            canvas.addAdditionalSaveData(output);
            CompoundTag tag = output;
            EntityCanvas reloaded = new EntityCanvas(Entities.CANVAS.get(), level);
            reloaded.readAdditionalSaveData(tag);
            helper.assertTrue(reloaded.getCanvasType() == type, "Expected the type of " + type + " to survive a save round-trip");

            canvas.dropItem(null);
            AABB search = box.inflate(3.0);
            helper.assertTrue(!level.getEntitiesOfClass(ItemEntity.class, search, drop -> drop.getItem().is(item)).isEmpty(),
                    "Expected a broken " + type + " canvas to drop " + item);
            level.getEntitiesOfClass(ItemEntity.class, search, drop -> true).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "canvas_size")
    public static void everyCanvasSizeFitsThroughThePicturePacket(GameTestHelper helper) {
        for (CanvasType type : CanvasType.values()) {
            int[] pixels = new int[CanvasType.getWidth(type) * CanvasType.getHeight(type)];
            Arrays.setAll(pixels, i -> 0xFF000000 | i);
            int[] sidePixels = new int[CanvasSides.count(type)];
            Arrays.setAll(sidePixels, i -> 0xFF800000 | i);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            PictureSendPacket.encode(new PictureSendPacket("size_packet_" + type.toByte(), 2, pixels, true, sidePixels), buf);
            try {
                PictureSendPacket decoded = PictureSendPacket.decode(buf);
                helper.assertTrue(decoded != null && Arrays.equals(decoded.getPixels(), pixels) && Arrays.equals(decoded.getSidePixels(), sidePixels),
                        "Expected the picture of " + type + " to arrive whole");
            } finally {
                buf.release();
            }
        }
        helper.succeed();
    }
}

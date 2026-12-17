package xerca.xercapaint.tests;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import xerca.xercapaint.CanvasSides;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.entity.Entities;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.Items;
import xerca.xercapaint.packets.PictureSendPacket;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Covers every canvas size: its items, stable type code, wall placement, drop and picture packet.
 */
@SuppressWarnings("unused")
public class CanvasSizeGameTests {
    private static final double EPSILON = 1.0E-6;
    private static final int WALL_Z = 5;
    private static final BlockPos CANVAS_POS = new BlockPos(3, 3, WALL_Z - 1);

    @GameTest
    public void everyCanvasSizeHasItsOwnPaperAndGlassItem(GameTestHelper helper) {
        Set<Item> items = new HashSet<>();
        for (CanvasType type : CanvasType.values()) {
            TestAsserts.assertTrue(helper, CanvasType.fromByte(type.toByte()) == type, "Type code must round-trip for " + type);
            for (boolean glass : new boolean[]{false, true}) {
                Item item = ItemCanvas.canvasItemFor(type, glass);
                TestAsserts.assertTrue(helper, item instanceof ItemCanvas canvas && canvas.getCanvasType() == type && canvas.isGlass() == glass,
                        "Expected " + item + " to be a " + (glass ? "glass " : "") + type + " canvas");
                TestAsserts.assertTrue(helper, items.add(item), "Expected " + item + " to belong to one size only");
                String path = BuiltInRegistries.ITEM.getKey(item).getPath();
                String dims = CanvasType.getWidth(type) / 16 + "x" + CanvasType.getHeight(type) / 16;
                boolean namedAfterSize = type == CanvasType.SMALL || type == CanvasType.SIZE_2X2 || type == CanvasType.SIZE_2X1
                        || type == CanvasType.SIZE_1X2 || path.endsWith("_" + dims);
                TestAsserts.assertTrue(helper, namedAfterSize, "Expected " + path + " to be named after its size " + dims);
            }
        }
        // Old saves and export files store the original four types under these codes
        TestAsserts.assertTrue(helper, CanvasType.fromByte((byte) 0) == CanvasType.SMALL && CanvasType.fromByte((byte) 1) == CanvasType.SIZE_2X2
                        && CanvasType.fromByte((byte) 2) == CanvasType.SIZE_2X1 && CanvasType.fromByte((byte) 3) == CanvasType.SIZE_1X2,
                "The original canvas type codes must not change");
        helper.succeed();
    }

    @GameTest
    public void everyCanvasSizeHangsOnAWallAndDropsItself(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x < 8; x++) {
            for (int y = 1; y < 8; y++) {
                helper.setBlock(new BlockPos(x, y, WALL_Z), Blocks.STONE);
            }
        }

        for (CanvasType type : CanvasType.values()) {
            ItemCanvas item = (ItemCanvas) ItemCanvas.canvasItemFor(type, false);
            ItemStack stack = new ItemStack(item);
            stack.set(Items.CANVAS_ID, "size_test_" + type.toByte());
            stack.set(Items.CANVAS_VERSION, 1);
            stack.set(Items.CANVAS_PIXELS, Collections.nCopies(item.getWidth() * item.getHeight(), 0xFF336699));
            EntityCanvas canvas = new EntityCanvas(level, stack, helper.absolutePos(CANVAS_POS), Direction.NORTH, type, 0);

            AABB box = canvas.getBoundingBox();
            TestAsserts.assertTrue(helper, Math.abs(box.getXsize() - item.getWidth() / 16.0) < EPSILON
                    && Math.abs(box.getYsize() - item.getHeight() / 16.0) < EPSILON, "Expected the bounding box of " + type + " to match its size");
            TestAsserts.assertTrue(helper, canvas.survives(), "Expected " + type + " to hang on a full wall");

            BlockPos farCorner = BlockPos.containing(box.maxX - 0.5, box.maxY - 0.5, helper.absolutePos(CANVAS_POS).getZ() + 1);
            level.setBlockAndUpdate(farCorner, Blocks.AIR.defaultBlockState());
            TestAsserts.assertTrue(helper, !canvas.survives(), "Expected " + type + " to need the wall behind its far corner");
            level.setBlockAndUpdate(farCorner, Blocks.STONE.defaultBlockState());

            TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            canvas.addAdditionalSaveData(output);
            CompoundTag tag = output.buildResult();
            EntityCanvas reloaded = new EntityCanvas(Entities.CANVAS, level);
            reloaded.readAdditionalSaveData(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
            TestAsserts.assertTrue(helper, reloaded.getCanvasType() == type, "Expected the type of " + type + " to survive a save round-trip");

            canvas.dropItem(level, null);
            AABB search = box.inflate(3.0);
            TestAsserts.assertTrue(helper, !level.getEntitiesOfClass(ItemEntity.class, search, drop -> drop.getItem().is(item)).isEmpty(),
                    "Expected a broken " + type + " canvas to drop " + item);
            level.getEntitiesOfClass(ItemEntity.class, search, drop -> true).forEach(ItemEntity::discard);
        }
        helper.succeed();
    }

    @GameTest
    public void everyCanvasSizeFitsThroughThePicturePacket(GameTestHelper helper) {
        for (CanvasType type : CanvasType.values()) {
            int[] pixels = new int[CanvasType.getWidth(type) * CanvasType.getHeight(type)];
            Arrays.setAll(pixels, i -> 0xFF000000 | i);
            int[] sidePixels = new int[CanvasSides.count(type)];
            Arrays.setAll(sidePixels, i -> 0xFF800000 | i);
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            try {
                PictureSendPacket.PACKET_CODEC.encode(buf, new PictureSendPacket("size_packet_" + type.toByte(), 2, pixels, true, sidePixels));
                PictureSendPacket decoded = PictureSendPacket.PACKET_CODEC.decode(buf);
                TestAsserts.assertTrue(helper, Arrays.equals(decoded.pixels(), pixels) && Arrays.equals(decoded.sidePixels(), sidePixels),
                        "Expected the picture of " + type + " to arrive whole");
            } finally {
                buf.release();
            }
        }
        helper.succeed();
    }
}

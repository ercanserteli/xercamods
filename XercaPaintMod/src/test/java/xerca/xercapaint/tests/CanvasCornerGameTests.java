package xerca.xercapaint.tests;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.entity.decoration.PaintingVariants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.Items;

import java.util.Collections;
import java.util.List;

/**
 * Canvases may overlap by one pixel along their edges to meet at inner corners, while deeper overlaps still block them.
 */
@GameTestHolder("xercapaint")
@PrefixGameTestTemplate(false)
@SuppressWarnings("unused")
public class CanvasCornerGameTests {
    private static final BlockPos CORNER = new BlockPos(1, 2, 1);

    @GameTest(template = "empty", batch = "canvas_corner")
    public static void canvasesOfEverySizeMeetAtAnInnerCorner(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        buildCorner(helper);
        BlockPos corner = helper.absolutePos(CORNER);

        for (CanvasType type : CanvasType.values()) {
            EntityCanvas west = placeAtCorner(level, corner, Direction.EAST, type);
            EntityCanvas north = placeAtCorner(level, corner, Direction.SOUTH, type);
            EntityCanvas floor = placeAtCorner(level, corner, Direction.UP, CanvasType.SMALL);
            helper.assertTrue(west.getBoundingBox().intersects(north.getBoundingBox())
                            && floor.getBoundingBox().intersects(west.getBoundingBox()) && floor.getBoundingBox().intersects(north.getBoundingBox()),
                    "Expected the " + type + " canvases to overlap at the corner");
            for (EntityCanvas canvas : List.of(west, north, floor)) {
                helper.assertTrue(canvas.survives(),
                        "Expected the " + canvas.getDirection() + " canvas to share the inner corner with " + type + " canvases");
            }
            west.discard();
            north.discard();
            floor.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "canvas_corner")
    public static void canvasesStillBlockDeeperOverlaps(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        buildCorner(helper);
        BlockPos corner = helper.absolutePos(CORNER);

        EntityCanvas small = placeAtCorner(level, corner, Direction.EAST, CanvasType.SMALL);
        EntityCanvas overlapping = new EntityCanvas(level, canvasStack(CanvasType.SIZE_2X2), corner.south(), Direction.EAST, CanvasType.SIZE_2X2, 0);
        helper.assertTrue(overlapping.getBoundingBox().intersects(small.getBoundingBox()), "Expected the 2x2 canvas to cover the small one");
        helper.assertTrue(!overlapping.survives(), "Expected a canvas on the same wall to block an overlapping one");
        small.discard();
        helper.assertTrue(overlapping.survives(), "Expected the 2x2 canvas to fit once the small one is gone");

        // Spawned without the survival check, a canvas sticking out of the middle of another one
        EntityCanvas wide = placeAtCorner(level, corner, Direction.SOUTH, CanvasType.SIZE_2X1);
        EntityCanvas crossing = new EntityCanvas(level, canvasStack(CanvasType.SMALL), corner.east(), Direction.EAST, CanvasType.SMALL, 0);
        level.addFreshEntity(crossing);
        AABB inside = wide.getBoundingBox().deflate(1.0D / 16.0D, 1.0D / 16.0D, 0.0D);
        helper.assertTrue(crossing.getBoundingBox().intersects(inside), "Expected the crossing canvas to cut through the wide one");
        helper.assertTrue(!wide.survives(), "Expected a canvas crossing the inside of another one to block it");
        crossing.discard();
        helper.assertTrue(wide.survives(), "Expected the wide canvas to fit once the crossing one is gone");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "canvas_corner")
    public static void vanillaPaintingsKeepTheirRimAtAnInnerCorner(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        buildCorner(helper);
        BlockPos corner = helper.absolutePos(CORNER);
        Painting painting = new Painting(level, corner, Direction.EAST, level.registryAccess().registryOrThrow(Registries.PAINTING_VARIANT).getHolderOrThrow(PaintingVariants.KEBAB));
        level.addFreshEntity(painting);

        EntityCanvas canvas = new EntityCanvas(level, canvasStack(CanvasType.SMALL), corner, Direction.SOUTH, CanvasType.SMALL, 0);
        helper.assertTrue(canvas.getBoundingBox().intersects(painting.getBoundingBox()), "Expected the canvas to overlap the painting at the corner");
        // The painting checks its whole box against every hanging entity, so it would pop off beside the canvas
        helper.assertTrue(!canvas.survives(), "Expected a vanilla painting at the corner to block the canvas");
        painting.discard();
        helper.assertTrue(canvas.survives(), "Expected the canvas to fit once the painting is gone");
        helper.succeed();
    }

    /**
     * A floor with a wall on its west and north sides, meeting around {@link #CORNER}
     */
    private static void buildCorner(GameTestHelper helper) {
        for (int a = 1; a < 7; a++) {
            for (int b = 1; b < 7; b++) {
                helper.setBlock(new BlockPos(a, 1, b), Blocks.STONE);
                helper.setBlock(new BlockPos(0, b + 1, a), Blocks.STONE);
                helper.setBlock(new BlockPos(a, b + 1, 0), Blocks.STONE);
            }
        }
    }

    /**
     * Adds a canvas whose box starts at the corner block on each axis along its wall
     */
    private static EntityCanvas placeAtCorner(ServerLevel level, BlockPos corner, Direction facing, CanvasType type) {
        ItemStack stack = canvasStack(type);
        AABB box = new EntityCanvas(level, stack, corner, facing, type, 0).getBoundingBox();
        BlockPos pos = corner.offset((int) Math.round(corner.getX() - box.minX), (int) Math.round(corner.getY() - box.minY),
                (int) Math.round(corner.getZ() - box.minZ));
        EntityCanvas canvas = new EntityCanvas(level, stack, pos, facing, type, 0);
        level.addFreshEntity(canvas);
        return canvas;
    }

    private static ItemStack canvasStack(CanvasType type) {
        ItemStack stack = new ItemStack(ItemCanvas.canvasItemFor(type, false));
        stack.set(Items.CANVAS_ID, "corner_test_" + type.toByte());
        stack.set(Items.CANVAS_VERSION, 1);
        stack.set(Items.CANVAS_PIXELS, Collections.nCopies(CanvasType.getWidth(type) * CanvasType.getHeight(type), 0xFF336699));
        return stack;
    }
}

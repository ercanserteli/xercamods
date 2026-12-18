package xerca.xercapaint.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotComparisonOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import xerca.xercapaint.CanvasSides;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.Items;
import xerca.xercapaint.tests.SsimComparisonAlgorithm;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Client render gametest for canvases overlapping by a pixel at an inner corner, whose shared edges must not z-fight up close or far away.
 */
@SuppressWarnings("unused")
public final class CanvasCornerRenderClientTest implements FabricClientGameTest {
    private static final double EQUALS_THRESHOLD = 0.99;
    private static final int CHANNEL_DIFF = 48;
    private static final int MIN_DIFFERING_PIXELS = 3000;
    private static final String GOLDEN = "canvas_corner";
    private static final double EYE_HEIGHT = 1.62;
    private static final double PIXEL = 1.0 / 16.0;
    private static final BlockPos CORNER = new BlockPos(0, 100, 0);
    /**
     * Half the side of the screen square that must show the overlapping edges when seen from {@link #NEAR_EYE_DISTANCE}
     */
    private static final int SAMPLE_RADIUS = 4;
    private static final double NEAR_EYE_DISTANCE = 0.6;
    /**
     * Half the side of the screen square searched for z-fighting speckles, which covers the overlap and its surroundings
     */
    private static final int SPECKLE_RADIUS = 40;
    /**
     * A pixel center may land on the sub-pixel step between the two recessed edges, z-fighting leaves several
     */
    private static final int MAX_SPECKLES = 1;
    private static final int WEST_SIDE = 0xFFE01818;
    private static final int NORTH_SIDE = 0xFF2040E0;
    private static final int FLOOR_SIDE = 0xFF18C018;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();
        boolean goldenExisted = goldenFile().isFile();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);
            TestServerContext server = singleplayer.getServer();
            server.runCommand("gamemode spectator @a");
            server.runCommand("effect give @a minecraft:night_vision infinite 1 true");
            server.runCommand("gamerule minecraft:advance_time false");
            server.runCommand("time set 6000");
            server.runCommand("weather clear 1000000");
            server.runCommand("fill -1 99 -1 6 99 6 minecraft:stone");
            server.runCommand("fill -1 100 -1 -1 104 6 minecraft:stone");
            server.runCommand("fill 0 100 -1 6 104 -1 minecraft:stone");
            context.runOnClient(client -> {
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
            });

            Vec3 corner = Vec3.atLowerCornerWithOffset(CORNER, PIXEL / 2, 0, PIXEL / 2);
            for (boolean glass : new boolean[]{false, true}) {
                removeCanvases(singleplayer);
                spawnCorner(singleplayer, glass);
                for (int distance : new int[]{1, 8}) {
                    String label = (glass ? "glass" : "paper") + "_x" + distance;
                    // Top edges of the two wall canvases
                    assertSingleEdgeColor(context, singleplayer, label + "_walls_top", corner.add(0, 1, 0),
                            new Vec3(0.3, 0.35, 0.35).scale(distance), WEST_SIDE, NORTH_SIDE);
                    // East ends of the floor canvas and the north wall canvas
                    assertSingleEdgeColor(context, singleplayer, label + "_floor_north_end", corner.add(1 - PIXEL / 2, PIXEL / 2, 0),
                            new Vec3(0.4, 0.3, 0.4).scale(distance), FLOOR_SIDE, NORTH_SIDE);
                    // South ends of the floor canvas and the west wall canvas
                    assertSingleEdgeColor(context, singleplayer, label + "_floor_west_end", corner.add(0, PIXEL / 2, 1 - PIXEL / 2),
                            new Vec3(0.4, 0.3, 0.4).scale(distance), FLOOR_SIDE, WEST_SIDE);
                }
            }

            removeCanvases(singleplayer);
            spawnCorner(singleplayer, false);
            lookAt(server, new Vec3(2.2, 101.6, 2.4), new Vec3(0.3, 100.35, 0.3));
            settle(context, singleplayer);
            context.assertScreenshotEquals(TestScreenshotComparisonOptions.of(GOLDEN)
                    .withAlgorithm(SsimComparisonAlgorithm.withThreshold(EQUALS_THRESHOLD))
                    .save());
            removeCanvases(singleplayer);
            settle(context, singleplayer);
            if (goldenExisted) {
                assertDiffersFromGolden(context);
            }
        }
    }

    private static void spawnCorner(TestSingleplayerContext singleplayer, boolean glass) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = server.overworld();
            level.addFreshEntity(new EntityCanvas(level, canvas("corner_west", glass, 0xFFF0E0A0, WEST_SIDE), CORNER, Direction.EAST, CanvasType.SMALL, 0));
            level.addFreshEntity(new EntityCanvas(level, canvas("corner_north", glass, 0xFFA0E0F0, NORTH_SIDE), CORNER, Direction.SOUTH, CanvasType.SMALL, 0));
            level.addFreshEntity(new EntityCanvas(level, canvas("corner_floor", glass, 0xFFD0D0D0, FLOOR_SIDE), CORNER, Direction.UP, CanvasType.SMALL, 0));
        });
    }

    private static void removeCanvases(TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> server.overworld()
                .getEntitiesOfClass(EntityCanvas.class, new AABB(CORNER).inflate(4.0)).forEach(EntityCanvas::discard));
    }

    /**
     * An opaque canvas painted in one front color with every side pixel in one edge color
     */
    private static ItemStack canvas(String id, boolean glass, int front, int side) {
        CanvasType type = CanvasType.SMALL;
        int[] sides = new int[CanvasSides.count(type)];
        Arrays.fill(sides, side);
        ItemStack stack = new ItemStack(ItemCanvas.canvasItemFor(type, glass));
        stack.set(Items.CANVAS_ID, id + (glass ? "_glass" : ""));
        stack.set(Items.CANVAS_VERSION, 1);
        int[] pixels = new int[CanvasType.getWidth(type) * CanvasType.getHeight(type)];
        Arrays.fill(pixels, front);
        stack.set(Items.CANVAS_PIXELS, Arrays.stream(pixels).boxed().toList());
        stack.set(Items.CANVAS_SIDES_ACTIVE, true);
        stack.set(Items.CANVAS_SIDE_PIXELS, Arrays.stream(sides).boxed().toList());
        return stack;
    }

    /**
     * Puts the camera at eye looking at target; tp's own facing aims from the feet instead
     */
    private static void lookAt(TestServerContext server, Vec3 eye, Vec3 target) {
        Vec3 d = target.subtract(eye);
        double yaw = Math.toDegrees(Math.atan2(-d.x, d.z));
        double pitch = -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance()));
        server.runCommand("tp @p " + eye.x + " " + (eye.y - EYE_HEIGHT) + " " + eye.z + " " + yaw + " " + pitch);
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.waitTicks(40);
        singleplayer.getClientLevel().waitForChunksRender();
        context.runOnClient(client -> client.gui.toastManager().clear());
    }

    /**
     * Looks straight at an overlap square, which then sits at the screen center, and fails if z-fighting speckles the area around it
     */
    private static void assertSingleEdgeColor(ClientGameTestContext context, TestSingleplayerContext singleplayer, String name,
                                              Vec3 target, Vec3 eyeOffset, int sideA, int sideB) {
        lookAt(singleplayer.getServer(), target.add(eyeOffset), target);
        settle(context, singleplayer);
        Path shot = context.takeScreenshot("canvas_corner_" + name);
        try {
            BufferedImage frame = ImageIO.read(shot.toFile());
            int cx = frame.getWidth() / 2;
            int cy = frame.getHeight() / 2;
            int sampleRadius = (int) (SAMPLE_RADIUS * NEAR_EYE_DISTANCE / eyeOffset.length());
            int coloredA = 0;
            int coloredB = 0;
            for (int y = cy - sampleRadius; y <= cy + sampleRadius; y++) {
                for (int x = cx - sampleRadius; x <= cx + sampleRadius; x++) {
                    int channel = dominantChannel(frame.getRGB(x, y));
                    if (channel == dominantChannel(sideA)) {
                        coloredA++;
                    } else if (channel == dominantChannel(sideB)) {
                        coloredB++;
                    }
                }
            }
            int sampled = (2 * sampleRadius + 1) * (2 * sampleRadius + 1);
            PaintClientTests.check(Math.max(coloredA, coloredB) > sampled * 9 / 10, "Expected the " + name + " overlap to show one canvas edge, but "
                    + sampled + " sampled pixels hold " + coloredA + " of one edge color and " + coloredB + " of the other");

            int speckles = 0;
            for (int y = cy - SPECKLE_RADIUS; y <= cy + SPECKLE_RADIUS; y++) {
                for (int x = cx - SPECKLE_RADIUS; x <= cx + SPECKLE_RADIUS; x++) {
                    int channel = dominantChannel(frame.getRGB(x, y));
                    if (channel != dominantChannel(frame.getRGB(x + 1, y)) && channel != dominantChannel(frame.getRGB(x - 1, y))
                            && channel != dominantChannel(frame.getRGB(x, y + 1)) && channel != dominantChannel(frame.getRGB(x, y - 1))) {
                        speckles++;
                    }
                }
            }
            PaintClientTests.check(speckles <= MAX_SPECKLES, "Expected clean edges around the " + name + " overlap, but "
                    + speckles + " pixels differ in color from all their neighbors");
        } catch (IOException e) {
            throw new AssertionError("Failed to read " + shot, e);
        }
    }

    /**
     * 0, 1 or 2 for a clearly red, green or blue pixel, -1 otherwise
     */
    private static int dominantChannel(int rgb) {
        int[] channels = {rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF};
        for (int i = 0; i < 3; i++) {
            if (channels[i] - Math.max(channels[(i + 1) % 3], channels[(i + 2) % 3]) > CHANNEL_DIFF) {
                return i;
            }
        }
        return -1;
    }

    private static File goldenFile() {
        String base = System.getProperty("fabric.client.gametest.testModResourcesPath");
        return new File(base == null ? "" : base, "templates/" + GOLDEN + ".png");
    }

    private static void assertDiffersFromGolden(ClientGameTestContext context) {
        Path live = context.takeScreenshot(GOLDEN + "_without_canvases");
        try {
            BufferedImage frame = ImageIO.read(live.toFile());
            BufferedImage reference = ImageIO.read(goldenFile());
            int differing = 0;
            for (int y = 0; y < Math.min(frame.getHeight(), reference.getHeight()); y++) {
                for (int x = 0; x < Math.min(frame.getWidth(), reference.getWidth()); x++) {
                    int a = frame.getRGB(x, y);
                    int b = reference.getRGB(x, y);
                    int diff = Math.max(Math.abs((a >> 16 & 0xFF) - (b >> 16 & 0xFF)),
                            Math.max(Math.abs((a >> 8 & 0xFF) - (b >> 8 & 0xFF)), Math.abs((a & 0xFF) - (b & 0xFF))));
                    if (diff > CHANNEL_DIFF) {
                        differing++;
                    }
                }
            }
            PaintClientTests.check(differing >= MIN_DIFFERING_PIXELS, "Expected " + GOLDEN
                    + " to clearly show the canvases, but only " + differing + " pixels differ from the scene without them");
        } catch (IOException e) {
            throw new AssertionError("Failed to compare against " + GOLDEN, e);
        }
    }
}

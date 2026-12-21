package xerca.xercapaint.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotComparisonOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.entity.EntityEasel;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.Items;
import xerca.xercapaint.tests.SsimComparisonAlgorithm;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Client render gametest for the canvas sizes beyond 2x2 on walls, easels, item frames and the hotbar, SSIM-diffed against goldens.
 */
@SuppressWarnings("unused")
public final class CanvasSizesRenderClientTest implements FabricClientGameTest {
    private static final double EQUALS_THRESHOLD = 0.99;
    private static final int CHANNEL_DIFF = 48;
    private static final int MIN_DIFFERING_PIXELS = 5000;
    private static final String GOLDEN_WALL = "canvas_sizes_wall";
    private static final String GOLDEN_ITEMS = "canvas_sizes_items";
    private static final List<CanvasType> SIZES = List.of(CanvasType.SIZE_3X2, CanvasType.SIZE_2X3, CanvasType.SIZE_3X3,
            CanvasType.SIZE_4X2, CanvasType.SIZE_2X4, CanvasType.SIZE_4X3, CanvasType.SIZE_3X4, CanvasType.SIZE_4X4);
    private static final int WALL_Z = 6;
    /**
     * Screen areas of the items golden as x, y, width and height
     */
    private static final Map<String, int[]> ITEM_REGIONS = Map.of(
            "easels", new int[]{32, 292, 792, 144},
            "item frames", new int[]{264, 220, 328, 44},
            "hotbar", new int[]{240, 432, 376, 48});
    private static final int BORDER = 0xFF202020;
    private static final int MARKER = 0xFFE01818;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();
        boolean goldensExisted = goldenFile(GOLDEN_WALL).isFile() && goldenFile(GOLDEN_ITEMS).isFile();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);
            TestServerContext server = singleplayer.getServer();
            server.runCommand("effect give @a minecraft:night_vision infinite 1 true");
            server.runCommand("gamerule minecraft:advance_time false");
            server.runCommand("time set 6000");
            server.runCommand("weather clear 1000000");
            server.runCommand("fill -16 84 " + WALL_Z + " 16 120 " + WALL_Z + " minecraft:stone");

            // Wall: the eight sizes packed by width (columns) and height (rows), seen from a fixed spectator camera
            server.runCommand("gamemode spectator @a");
            server.runCommand("tp @p 2.5 99.9 -4.5 facing 2.5 101.5 5.9");
            context.runOnClient(client -> {
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
            });
            server.runOnServer(s -> {
                ServerLevel level = s.overworld();
                for (CanvasType type : SIZES) {
                    int blocksWide = CanvasType.getWidth(type) / 16;
                    int blocksTall = CanvasType.getHeight(type) / 16;
                    int x = switch (blocksWide) {
                        case 4 -> 6;
                        case 3 -> 1;
                        default -> -2;
                    };
                    int y = switch (blocksTall) {
                        case 4 -> 104;
                        case 3 -> 100;
                        default -> 96;
                    };
                    ItemStack stack = paintedCanvas(type);
                    level.addFreshEntity(new EntityCanvas(level, stack, new BlockPos(x, y, WALL_Z - 1), Direction.NORTH, type, 0));
                }
            });
            settle(context, singleplayer);
            assertMatchesGolden(context, GOLDEN_WALL);
            assertCanvasTexturesDumped(context);

            server.runOnServer(s -> s.overworld().getEntitiesOfClass(EntityCanvas.class, new AABB(BlockPos.ZERO.atY(100)).inflate(30))
                    .forEach(EntityCanvas::discard));
            settle(context, singleplayer);
            if (goldensExisted) {
                assertDiffersFromGolden(context, GOLDEN_WALL);
            }

            // Easels, item frames and the hotbar, seen by an invisible player holding nothing
            server.runCommand("fill -8 99 -6 8 99 5 minecraft:stone");
            server.runCommand("gamemode creative @a");
            server.runCommand("effect give @a minecraft:invisibility infinite 0 true");
            server.runCommand("tp @p 0.0 100 -1.5 facing 0.0 101.8 5");
            context.runOnClient(client -> {
                if (client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.chatVisibility().set(ChatVisiblity.HIDDEN);
                client.player.getInventory().setSelectedSlot(8);
            });
            server.runOnServer(s -> {
                ServerLevel level = s.overworld();
                ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
                for (int i = 0; i < SIZES.size(); i++) {
                    CanvasType type = SIZES.get(i);
                    EntityEasel easel = new EntityEasel(level);
                    easel.snapTo(-4.9 + i * 1.4, 100, 3.5, 180, 0);
                    easel.setItem(paintedCanvas(type), false);
                    level.addFreshEntity(easel);

                    ItemFrame frame = new ItemFrame(level, new BlockPos(i - 4, 103, WALL_Z - 1), Direction.NORTH);
                    frame.setItem(paintedCanvas(type), false);
                    level.addFreshEntity(frame);

                    player.getInventory().setItem(i, paintedCanvas(type));
                }
            });
            settle(context, singleplayer);
            assertMatchesGolden(context, GOLDEN_ITEMS);
            if (goldensExisted) {
                assertItemRegions(context, true);
            }

            server.runOnServer(s -> {
                ServerLevel level = s.overworld();
                AABB area = new AABB(BlockPos.ZERO.atY(100)).inflate(30);
                level.getEntitiesOfClass(EntityEasel.class, area).forEach(easel -> easel.setItem(ItemStack.EMPTY, false));
                level.getEntitiesOfClass(ItemFrame.class, area).forEach(frame -> frame.setItem(ItemStack.EMPTY, false));
                s.getPlayerList().getPlayers().getFirst().getInventory().clearContent();
            });
            settle(context, singleplayer);
            if (goldensExisted) {
                assertDiffersFromGolden(context, GOLDEN_ITEMS);
                assertItemRegions(context, false);
            }
        }
    }

    /**
     * Compares the easel, item frame and hotbar areas one by one, since small missing paintings barely change a whole frame
     */
    private static void assertItemRegions(ClientGameTestContext context, boolean expectMatch) {
        Path live = context.takeScreenshot(GOLDEN_ITEMS + (expectMatch ? "_regions" : "_without_canvases_regions"));
        try {
            BufferedImage frame = ImageIO.read(live.toFile());
            BufferedImage reference = ImageIO.read(goldenFile(GOLDEN_ITEMS));
            SsimComparisonAlgorithm ssim = SsimComparisonAlgorithm.withThreshold(EQUALS_THRESHOLD);
            for (Map.Entry<String, int[]> region : ITEM_REGIONS.entrySet()) {
                int[] r = region.getValue();
                double similarity = ssim.similarity(frame.getRGB(r[0], r[1], r[2], r[3], null, 0, r[2]),
                        reference.getRGB(r[0], r[1], r[2], r[3], null, 0, r[2]), r[2], r[3]);
                PaintClientTests.check((similarity >= EQUALS_THRESHOLD) == expectMatch, "Expected the " + region.getKey() + " of "
                        + GOLDEN_ITEMS + (expectMatch ? " to match" : " to differ without canvases") + ", SSIM " + similarity);
            }
        } catch (IOException e) {
            throw new AssertionError("Failed to compare regions of " + GOLDEN_ITEMS, e);
        }
    }

    /**
     * The debug texture dump writes each wall canvas from its pixels, since its GPU texture cannot be read back
     */
    private static void assertCanvasTexturesDumped(ClientGameTestContext context) {
        Path dir = context.computeOnClient(client -> {
            Path target = client.gameDirectory.toPath().resolve("canvas_texture_dump");
            try {
                if (Files.isDirectory(target)) {
                    try (Stream<Path> old = Files.list(target)) {
                        for (Path file : old.toList()) {
                            Files.delete(file);
                        }
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            client.getTextureManager().dumpTextures(target);
            return target;
        });
        for (CanvasType type : SIZES) {
            int width = CanvasType.getWidth(type);
            int height = CanvasType.getHeight(type);
            String prefix = "xercapaint_dynamic_canvas_sizes_" + type.toByte() + "-" + width + "x" + height + "_";
            try (Stream<Path> files = Files.list(dir)) {
                Path dump = files.filter(file -> file.getFileName().toString().startsWith(prefix)).findFirst()
                        .orElseThrow(() -> new AssertionError("Expected the texture dump to hold the " + type + " canvas"));
                BufferedImage image = ImageIO.read(dump.toFile());
                PaintClientTests.check(image.getWidth() == width && image.getHeight() == height
                        && image.getRGB(0, 0) == BORDER && image.getRGB(4, 4) == MARKER, "Expected the dumped " + type + " canvas to show its painting");
            } catch (IOException e) {
                throw new AssertionError("Failed to read the texture dump", e);
            }
        }
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.waitTicks(40);
        singleplayer.getConnection().waitForChunksRender();
        // Receiving canvases unlocks recipes, whose toasts would cover the scene
        context.runOnClient(client -> client.gui.toastManager().clear());
    }

    private static void assertMatchesGolden(ClientGameTestContext context, String golden) {
        context.assertScreenshotEquals(TestScreenshotComparisonOptions.of(golden)
                .withAlgorithm(SsimComparisonAlgorithm.withThreshold(EQUALS_THRESHOLD))
                .save());
    }

    /**
     * Each size gets its own background, a dark border and a red top-left marker.
     */
    private static ItemStack paintedCanvas(CanvasType type) {
        int width = CanvasType.getWidth(type);
        int height = CanvasType.getHeight(type);
        int hue = type.toByte() * 37;
        int background = 0xFF000000 | (0x80 + hue % 0x80) << 16 | (0xC0 - hue % 0x40) << 8 | 0x90 + hue * 3 % 0x60;
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, background);
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                if (row == 0 || col == 0 || row == height - 1 || col == width - 1) {
                    pixels[row * width + col] = BORDER;
                } else if (row >= 2 && row < 8 && col >= 2 && col < 8) {
                    pixels[row * width + col] = MARKER;
                }
            }
        }
        ItemStack stack = new ItemStack(ItemCanvas.canvasItemFor(type, false));
        stack.set(Items.CANVAS_ID, "sizes_" + type.toByte());
        stack.set(Items.CANVAS_VERSION, 1);
        stack.set(Items.CANVAS_PIXELS, Arrays.stream(pixels).boxed().toList());
        return stack;
    }

    private static File goldenFile(String name) {
        String base = System.getProperty("fabric.client.gametest.testModResourcesPath");
        return new File(base == null ? "" : base, "templates/" + name + ".png");
    }

    private static void assertDiffersFromGolden(ClientGameTestContext context, String golden) {
        Path live = context.takeScreenshot(golden + "_without_canvases");
        try {
            BufferedImage frame = ImageIO.read(live.toFile());
            BufferedImage reference = ImageIO.read(goldenFile(golden));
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
            PaintClientTests.check(differing >= MIN_DIFFERING_PIXELS, "Expected " + golden
                    + " to clearly show the canvases, but only " + differing + " pixels differ from the scene without them");
        } catch (IOException e) {
            throw new AssertionError("Failed to compare against " + golden, e);
        }
    }
}

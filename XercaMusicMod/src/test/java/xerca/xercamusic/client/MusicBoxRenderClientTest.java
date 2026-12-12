package xerca.xercamusic.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotComparisonOptions;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.block.BlockMusicBox;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.tile_entity.TileEntityMusicBox;
import xerca.xercamusic.tests.SsimComparisonAlgorithm;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static xerca.xercamusic.client.MusicClientTests.check;

/**
 * Client gametest for {@link MusicBoxRenderer}: the inserted instrument's icon is drawn on the front
 * panel (SSIM against a golden, and must differ from the bare panel golden), and looking at the front
 * or top face labels the box with the instrument name or the inserted sheet's title.
 */
public final class MusicBoxRenderClientTest implements FabricClientGameTest {
    private static final double SSIM_THRESHOLD = 0.98;
    private static final String GOLDEN_PANEL = "music_box_front_panel";
    private static final String GOLDEN_GUITAR = "music_box_front_guitar";
    private static final String GOLDEN_FRONT_LABEL = "music_box_front_label";
    private static final BlockPos BOX = new BlockPos(0, 100, 0);
    private static final String SONG_TITLE = "Box Song";
    // Spectator eye height, subtracted from the desired eye position in tp commands.
    private static final double EYE_HEIGHT = 1.62;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();
        context.runOnClient(client -> {
            if (!client.gui.hud.isHidden()) {
                client.gui.hud.toggle();
            }
            client.options.cloudStatus().set(CloudStatus.OFF);
            client.options.chatVisibility().set(ChatVisiblity.HIDDEN);
        });

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getConnection().waitForChunksRender();

            TestServerContext server = singleplayer.getServer();
            server.runCommand("gamerule minecraft:send_command_feedback false");
            server.runCommand("time set 6000");
            server.runCommand("gamemode spectator @a");
            server.runCommand("fill -6 95 -1 6 106 -1 minecraft:white_concrete");
            // Facing north puts the front panel on the south face, toward the camera.
            server.runCommand("setblock 0 100 0 xercamusic:music_box[facing=north,has_instrument=true]");
            teleportEye(server, 1.9, 100.5, 0);
            settle(context, singleplayer);

            // The closed panel without an instrument icon: what a broken renderer would show.
            assertScreenshot(context, GOLDEN_PANEL);

            server.runOnServer(s -> insertInstrumentAndSheet(s.overworld()));
            settle(context, singleplayer);
            assertScreenshot(context, GOLDEN_GUITAR);
            assertLiveDiffersFrom(GOLDEN_GUITAR, GOLDEN_PANEL);

            context.runOnClient(client -> {
                if (client.gui.hud.isHidden()) {
                    client.gui.hud.toggle();
                }
            });
            teleportEye(server, 3.5, 100.5, 0);
            settle(context, singleplayer);
            check(lookedAtFace(context) == Direction.SOUTH, "Expected the camera to look at the music box front");
            String guitarName = context.computeOnClient(client -> new ItemStack(Items.GUITAR).getHoverName().getString());
            check(guitarName.equals(extractLabel(context)), "Expected the front face label to show the instrument name");
            assertScreenshot(context, GOLDEN_FRONT_LABEL);

            teleportEye(server, 2.0, 102.5, 45);
            settle(context, singleplayer);
            check(lookedAtFace(context) == Direction.UP, "Expected the camera to look at the music box top");
            check(SONG_TITLE.equals(extractLabel(context)), "Expected the top face label to show the sheet title");

            teleportEye(server, 6.0, 100.5, 0);
            settle(context, singleplayer);
            check(lookedAtFace(context) == null, "Expected the music box to be out of reach");
            check(extractLabel(context) == null, "Expected no label when the music box is not looked at");
        }
    }

    private static void insertInstrumentAndSheet(ServerLevel level) {
        BlockMusicBox.insertInstrument(level, BOX, level.getBlockState(BOX), new ItemStack(Items.GUITAR));

        UUID id = UUID.randomUUID();
        List<NoteEvent> notes = new ArrayList<>();
        notes.add(new NoteEvent((byte) 64, (short) 0, (byte) 100, (byte) 1));
        MusicManager.setMusicData(id, 1, notes, null, level.getServer());
        ItemStack sheet = new ItemStack(Items.MUSIC_SHEET);
        sheet.set(Items.SHEET_ID, id);
        sheet.set(Items.SHEET_VERSION, 1);
        sheet.set(Items.SHEET_LENGTH, 8);
        sheet.set(Items.SHEET_BPS, (byte) 8);
        sheet.set(Items.SHEET_VOLUME, 1.0f);
        sheet.set(Items.SHEET_TITLE, SONG_TITLE);
        BlockMusicBox.insertMusic(level, BOX, level.getBlockState(BOX), sheet);
    }

    // Places the eye on the box's center column at the given z and y, facing north with the given pitch.
    private static void teleportEye(TestServerContext server, double eyeZ, double eyeY, int pitch) {
        server.runCommand("tp @a 0.5 " + (eyeY - EYE_HEIGHT) + " " + eyeZ + " 180 " + pitch);
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.waitTicks(20);
        singleplayer.getConnection().waitForChunksRender();
    }

    private static void assertScreenshot(ClientGameTestContext context, String golden) {
        context.assertScreenshotEquals(TestScreenshotComparisonOptions.of(golden)
                .withAlgorithm(SsimComparisonAlgorithm.withThreshold(SSIM_THRESHOLD))
                .saveWithFileName(golden + "_live")
                .disableCounterPrefix());
    }

    private static @Nullable Direction lookedAtFace(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(BOX) ? hit.getDirection() : null);
    }

    private static @Nullable String extractLabel(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            ClientLevel level = Objects.requireNonNull(client.level);
            LocalPlayer player = Objects.requireNonNull(client.player);
            TileEntityMusicBox musicBox = (TileEntityMusicBox) Objects.requireNonNull(level.getBlockEntity(BOX));
            BlockEntityRenderer<TileEntityMusicBox, MusicBoxRenderer.MusicBoxRenderState> renderer =
                    Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(musicBox);
            MusicBoxRenderer.MusicBoxRenderState state = renderer.createRenderState();
            renderer.extractRenderState(musicBox, state, 0.0f, player.getEyePosition(), null);
            Component label = state.label;
            return label != null ? label.getString() : null;
        });
    }

    // Reuses the frame the golden assertion saved: a fresh capture drifts sub-pixel from tick interpolation.
    private static void assertLiveDiffersFrom(String liveGolden, String template) {
        BufferedImage live = readImage(Path.of("screenshots", liveGolden + "_live.png"));
        BufferedImage reference = readTemplate(template);
        int width = live.getWidth();
        int height = live.getHeight();
        int[] livePixels = live.getRGB(0, 0, width, height, null, 0, width);
        int[] referencePixels = reference.getRGB(0, 0, width, height, null, 0, width);
        if (SsimComparisonAlgorithm.withThreshold(SSIM_THRESHOLD).matchesEqualSize(livePixels, referencePixels, width, height)) {
            throw new AssertionError("Frame unexpectedly matched '" + template + "': the instrument icon appears to be missing");
        }
    }

    private static BufferedImage readImage(Path path) {
        try {
            return ImageIO.read(path.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Reads from the resources directory so goldens written earlier in this run (first-run generation) are found.
    private static BufferedImage readTemplate(String template) {
        String resourcesPath = Objects.requireNonNull(System.getProperty("fabric.client.gametest.testModResourcesPath"),
                "fabric.client.gametest.testModResourcesPath is not set");
        return readImage(Path.of(resourcesPath, "templates", template + ".png"));
    }
}

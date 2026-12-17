package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.entity.EntityEasel;
import xerca.xercapaint.item.Items;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

import static xerca.xercapaint.client.PaintClientTests.check;

/**
 * Client gametest for painting a placed canvas with a palette through {@link GuiCanvasEdit}, its paint lock and signing on the wall.
 */
@SuppressWarnings({"DataFlowIssue", "unused"})
public final class CanvasWallPaintingClientTest implements FabricClientGameTest {
    private static final String CANVAS_ID = "wall_painting_client_test";
    private static final BlockPos CANVAS_POS = new BlockPos(1, 101, 5);
    private static final Vec3 EASEL_POS = new Vec3(3.5D, 100.0D, 3.5D);
    private static final String SIGNED_TITLE = "Mural";
    private static final int AREA = CanvasType.getWidth(CanvasType.SMALL) * CanvasType.getHeight(CanvasType.SMALL);
    private static final int BLUE = 0xFF336699;
    private static final int BLACK = 0xFF1D1D21; // BasePalette.BASIC_COLORS[0]
    private static final int CELL = 2 * CanvasType.getWidth(CanvasType.SMALL) + 2;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);
            TestServerContext server = singleplayer.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("fill -2 99 -2 4 99 6 minecraft:stone");
            server.runCommand("fill -2 100 6 4 103 6 minecraft:stone");
            server.runCommand("tp @p 1.5 100 3.5 0 0");
            server.runOnServer(s -> {
                ServerLevel level = s.overworld();
                level.addFreshEntity(new EntityCanvas(level, canvasStack(CANVAS_ID), CANVAS_POS, Direction.NORTH, CanvasType.SMALL, 0));
                s.getPlayerList().getPlayers().getFirst().setItemSlot(EquipmentSlot.MAINHAND, fullPalette());
            });
            context.runOnClient(client -> client.player.setItemSlot(EquipmentSlot.MAINHAND, fullPalette()));
            context.waitFor(client -> client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof EntityCanvas);

            context.getInput().pressKey(options -> options.keyUse);
            context.waitFor(client -> client.gui.screen() != null);
            Screen screen = context.computeOnClient(client -> client.gui.screen());
            check(screen instanceof GuiCanvasEdit, "Expected the palette to open the canvas editor, got " + screen.getClass().getSimpleName());
            Object holder = context.computeOnClient(client -> PaintClientTests.readField(client.gui.screen(), GuiCanvasEdit.class, "holder"));
            check(holder instanceof EntityCanvas canvas && CANVAS_ID.equals(canvas.getCanvasID()), "Expected the editor to paint the canvas on the wall");
            check(pixel(context, CELL) == BLUE, "Expected the editor to start from the canvas's picture");
            check(pollServer(context, singleplayer, canvas -> canvas.getPaintLock().getPainter() != null), "Expected the server to lock the canvas for the painter");

            // A held use key can send a second interaction before the first editor opens, on a laggy connection
            server.runOnServer(s -> {
                EntityCanvas canvas = serverCanvas(s, CANVAS_ID);
                canvas.interact(s.getPlayerList().getPlayers().getFirst(), InteractionHand.MAIN_HAND, canvas.position());
            });
            context.waitTicks(10);
            check(context.computeOnClient(client -> client.gui.screen()) == screen, "Expected a repeated open to keep the open editor");
            check(server.computeOnServer(s -> serverCanvas(s, CANVAS_ID).getPaintLock().getPainter() != null), "Expected a repeated open to keep the paint lock");

            // A repeated open that arrives while the controls screen covers the editor keeps both too
            PaintControlsClientTest.clickControlsButton(context, (GuiCanvasEdit) screen);
            context.waitForScreen(PaintControlsScreen.class);
            Screen controls = context.computeOnClient(client -> client.gui.screen());
            server.runOnServer(s -> {
                EntityCanvas canvas = serverCanvas(s, CANVAS_ID);
                canvas.interact(s.getPlayerList().getPlayers().getFirst(), InteractionHand.MAIN_HAND, canvas.position());
            });
            context.waitTicks(10);
            check(context.computeOnClient(client -> client.gui.screen()) == controls, "Expected a repeated open to keep the controls screen");
            check(server.computeOnServer(s -> serverCanvas(s, CANVAS_ID).getPaintLock().getPainter() != null),
                    "Expected a repeated open over the controls screen to keep the paint lock");
            context.clickScreenButton("gui.done");
            context.waitFor(client -> client.gui.screen() == screen);

            double[] geom = geometry(context);
            double[] palettePos = palettePos(context);
            PaintClientTests.clickAt(context, palettePos[0] + BasePalette.BASIC_COLOR_CENTERS[0].x,
                    palettePos[1] + BasePalette.BASIC_COLOR_CENTERS[0].y, InputConstants.MOUSE_BUTTON_LEFT);
            PaintClientTests.clickAt(context, geom[0] + 2.5 * geom[2], geom[1] + 2.5 * geom[2], InputConstants.MOUSE_BUTTON_LEFT);
            check(pixel(context, CELL) == BLACK, "Expected the stroke to paint the cell");
            check(pollServer(context, singleplayer, canvas -> paintedOnServer(canvas) && canvas.getPaintLock().getPainter() != null),
                    "Expected the stroke to reach the canvas while the editor is open");

            context.setScreen(() -> null);
            context.waitForScreen(null);
            check(pollServer(context, singleplayer, canvas -> paintedOnServer(canvas) && canvas.getPaintLock().getPainter() == null && canvas.getVersion() > 1),
                    "Expected closing the editor to save the painting and free the canvas");

            // The palette can leave the hand while the open request travels, and the editor that cannot open then gives back the lock
            context.runOnClient(client -> client.player.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY));
            check(server.computeOnServer(s -> {
                EntityCanvas canvas = serverCanvas(s, CANVAS_ID);
                canvas.interact(s.getPlayerList().getPlayers().getFirst(), InteractionHand.MAIN_HAND, canvas.position());
                return canvas.getPaintLock().getPainter() != null;
            }), "Expected the server to lock the canvas for the open request");
            context.waitTicks(10);
            check(context.computeOnClient(client -> client.gui.screen()) == null, "Expected no editor without a palette in hand");
            check(pollServer(context, singleplayer, canvas -> canvas.getPaintLock().getPainter() == null), "Expected an editor that did not open to give back the paint lock");
            context.runOnClient(client -> client.player.setItemSlot(EquipmentSlot.MAINHAND, fullPalette()));

            // The editor keeps watching its holder beneath the controls screen, so walking away closes both and frees the canvas
            context.getInput().pressKey(options -> options.keyUse);
            context.waitFor(client -> client.gui.screen() instanceof GuiCanvasEdit);
            PaintControlsClientTest.clickControlsButton(context, (GuiCanvasEdit) context.computeOnClient(client -> client.gui.screen()));
            context.waitForScreen(PaintControlsScreen.class);
            server.runCommand("tp @p 1.5 100 -10.5 0 0");
            context.waitForScreen(null);
            check(pollServer(context, singleplayer, canvas -> canvas.getPaintLock().getPainter() == null),
                    "Expected walking away beneath the controls screen to free the canvas");
            server.runCommand("tp @p 1.5 100 3.5 0 0");
            context.waitFor(client -> client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof EntityCanvas);

            // Signing closes the editor with a full update, which saves the signature into the canvas on the wall
            context.getInput().pressKey(options -> options.keyUse);
            context.waitFor(client -> client.gui.screen() instanceof GuiCanvasEdit);
            pressButton(context, "buttonSign");
            PaintClientTests.typeChars(context, SIGNED_TITLE);
            pressButton(context, "buttonFinalize");
            context.waitForScreen(null);
            check(pollServer(context, singleplayer, canvas -> canvas.isSigned() && SIGNED_TITLE.equals(canvas.getItem().get(Items.CANVAS_TITLE))
                    && paintedOnServer(canvas) && canvas.getPaintLock().getPainter() == null), "Expected signing on the wall to save the signed painting and free the canvas");

            context.waitFor(client -> client.level.getEntitiesOfClass(EntityCanvas.class, new AABB(CANVAS_POS).inflate(1.0D), EntityCanvas::isSigned).size() == 1);
            context.getInput().pressKey(options -> options.keyUse);
            context.waitFor(client -> client.gui.screen() instanceof GuiCanvasView);
            String title = context.computeOnClient(client -> PaintClientTests.readField(client.gui.screen(), GuiCanvasView.class, "canvasTitle"));
            check(SIGNED_TITLE.equals(title), "Expected the palette to open the view of a signed canvas with its title, got " + title);
            context.setScreen(() -> null);
            context.waitForScreen(null);

            // An easel's editor must survive a repeated open the same way
            server.runOnServer(s -> {
                ServerLevel level = s.overworld();
                EntityEasel easel = new EntityEasel(level);
                easel.snapTo(EASEL_POS);
                level.addFreshEntity(easel);
                easel.setItem(canvasStack("wall_painting_client_test_easel"));
            });
            context.waitFor(client -> !client.level.getEntitiesOfClass(EntityEasel.class, AABB.ofSize(EASEL_POS, 4.0D, 4.0D, 4.0D),
                    easel -> !easel.getItem().isEmpty()).isEmpty());
            openEasel(server);
            context.waitFor(client -> client.gui.screen() instanceof GuiCanvasEdit);
            Screen easelEditor = context.computeOnClient(client -> client.gui.screen());
            openEasel(server);
            context.waitTicks(10);
            check(context.computeOnClient(client -> client.gui.screen()) == easelEditor, "Expected a repeated open to keep the open easel editor");
            check(server.computeOnServer(s -> serverEasel(s).getPaintLock().getPainter() != null), "Expected a repeated open to keep the easel's paint lock");
            context.setScreen(() -> null);
            context.waitForScreen(null);

            // A picture of the wrong size, as from a broken paint file, opens blank instead of crashing the client
            ItemStack broken = canvasStack("wall_painting_client_test_broken");
            broken.set(Items.CANVAS_PIXELS, List.of(BLUE, BLUE, BLUE));
            context.setScreen(() -> new GuiCanvasView(broken, Component.empty(), CanvasType.SMALL, false, null));
            context.waitTicks(2);
            check(context.computeOnClient(client -> PaintClientTests.<int[]>readField(client.gui.screen(), GuiCanvasView.class, "pixels").length) == AREA,
                    "Expected the view to show a broken picture blank");
            context.setScreen(() -> new GuiCanvasEdit(Minecraft.getInstance().player, broken, fullPalette(), Component.empty(), CanvasType.SMALL, false, null));
            context.waitTicks(2);
            check(context.computeOnClient(client -> PaintClientTests.<int[]>readField(client.gui.screen(), GuiCanvasEdit.class, "pixels").length) == AREA,
                    "Expected the editor to start a broken picture blank");
            context.setScreen(() -> null);
            context.waitForScreen(null);

            // A player who missed a repaint asks for the new picture, and the canvas must redraw once it arrives
            int drawn = context.computeOnClient(client -> {
                String canvasId = "wall_painting_client_test_stale";
                RenderEntityCanvas renderer = RenderEntityCanvas.theInstance;
                EntityCanvas.PICTURES.put(canvasId, filledPicture(1, BLUE));
                renderer.getCanvasRendererInstance(canvasId, 1, 16, 16);
                renderer.getCanvasRendererInstance(canvasId, 2, 16, 16);
                EntityCanvas.PICTURES.put(canvasId, filledPicture(2, BLACK));
                return renderer.getCanvasRendererInstance(canvasId, 2, 16, 16).canvasTexture.getPixels().getPixel(0, 0);
            });
            check(drawn == BLACK, "Expected the canvas texture to show the newer picture once it arrived");
        }
    }

    private static EntityCanvas.Picture filledPicture(int version, int color) {
        int[] pixels = new int[AREA];
        Arrays.fill(pixels, color);
        return new EntityCanvas.Picture(version, pixels, false, new int[0]);
    }

    private static void pressButton(ClientGameTestContext context, String fieldName) {
        context.runOnClient(client -> {
            Button button = PaintClientTests.readField(client.gui.screen(), GuiCanvasEdit.class, fieldName);
            button.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        });
        context.waitTick();
    }

    private static ItemStack canvasStack(String canvasId) {
        ItemStack stack = new ItemStack(Items.ITEM_CANVAS);
        stack.set(Items.CANVAS_ID, canvasId);
        stack.set(Items.CANVAS_VERSION, 1);
        stack.set(Items.CANVAS_PIXELS, Collections.nCopies(AREA, BLUE));
        return stack;
    }

    private static EntityCanvas serverCanvas(MinecraftServer server, String canvasId) {
        return server.overworld().getEntitiesOfClass(EntityCanvas.class, new AABB(CANVAS_POS).inflate(4.0D),
                canvas -> canvasId.equals(canvas.getCanvasID())).getFirst();
    }

    private static EntityEasel serverEasel(MinecraftServer server) {
        return server.overworld().getEntitiesOfClass(EntityEasel.class, AABB.ofSize(EASEL_POS, 4.0D, 4.0D, 4.0D)).getFirst();
    }

    private static void openEasel(TestServerContext server) {
        server.runOnServer(s -> {
            EntityEasel easel = serverEasel(s);
            easel.interact(s.getPlayerList().getPlayers().getFirst(), InteractionHand.MAIN_HAND, easel.position());
        });
    }

    private static boolean paintedOnServer(EntityCanvas canvas) {
        EntityCanvas.Picture picture = EntityCanvas.PICTURES.get(canvas.getCanvasID());
        return picture != null && picture.pixels()[CELL] == BLACK && picture.pixels()[CELL + 4] == BLUE;
    }

    private static ItemStack fullPalette() {
        ItemStack palette = new ItemStack(Items.ITEM_PALETTE);
        byte[] basics = new byte[16];
        Arrays.fill(basics, (byte) 1);
        palette.set(Items.PALETTE_BASIC_COLORS, basics);
        return palette;
    }

    private static int pixel(ClientGameTestContext context, int index) {
        return context.computeOnClient(client -> {
            int[] pixels = PaintClientTests.readField(client.gui.screen(), GuiCanvasEdit.class, "pixels");
            return pixels[index];
        });
    }

    private static double[] geometry(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            double cx = PaintClientTests.<Double>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasX");
            double cy = PaintClientTests.<Double>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasY");
            int scale = PaintClientTests.<Integer>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasPixelScale");
            return new double[]{cx, cy, scale};
        });
    }

    private static double[] palettePos(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            BasePalette palette = (BasePalette) client.gui.screen();
            return new double[]{palette.paletteX, palette.paletteY};
        });
    }

    private static boolean pollServer(ClientGameTestContext context, TestSingleplayerContext singleplayer, Predicate<EntityCanvas> predicate) {
        for (int i = 0; i < 20; i++) {
            boolean satisfied = singleplayer.getServer().computeOnServer(server -> {
                List<EntityCanvas> canvases = server.overworld().getEntitiesOfClass(EntityCanvas.class, new AABB(CANVAS_POS).inflate(2.0D));
                return canvases.size() == 1 && predicate.test(canvases.getFirst());
            });
            if (satisfied) {
                return true;
            }
            context.waitTicks(5);
        }
        return false;
    }
}

package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotComparisonOptions;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.sdl.SDLKeyboard;
import org.lwjgl.sdl.SDLKeycode;
import org.lwjgl.sdl.SDLMouse;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.PaletteUtil;
import xerca.xercapaint.item.Items;
import xerca.xercapaint.tests.SsimComparisonAlgorithm;

import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

import static xerca.xercapaint.client.PaintClientTests.check;

/**
 * Client gametest for the canvas editor GUI ({@link GuiCanvasEdit}): every canvas item routes to an editor
 * with the right type, a brush stroke paints cells, ctrl+Z undoes the whole stroke and ctrl+Y or ctrl+shift+Z
 * redo it, the brush-size wheel and the brush keys change the brush, the colour picker (clicked or taken with
 * C) samples a painted cell, and the sign / cancel /
 * finalize flow closes the screen. Finalizing sends the {@code CanvasUpdatePacket}, so the painted,
 * signed canvas is verified end-to-end on the server. Before signing, the editor is rendered over a solid
 * black-concrete backdrop and the frame is SSIM-diffed against a golden, guarding that the palette and the
 * canvas (with its painted pixels) draw correctly.
 */
@SuppressWarnings({"DataFlowIssue", "unused"})
public final class GuiCanvasEditClientTest implements FabricClientGameTest {
    private static final int BLACK = 0xFF1D1D21; // BasePalette.BASIC_COLORS[0]
    private static final int WHITE = 0xFFF9FFFE; // BasePalette.BASIC_COLORS[15], the paper canvas default fill
    private static final int SMALL_CANVAS_WIDTH = 16;
    private static final int PAINT_CELL_INDEX = cellIndex(2, 2); // probe stroke cell for the functional checks
    // Palette basic-colour indices for the three composition bands, and the cell where they all cross.
    private static final int RED_INDEX = 1;
    private static final int YELLOW_INDEX = 11;
    private static final int BLUE_INDEX = 4;
    private static final int CENTER_INDEX = cellIndex(7, 7);
    private static final String TITLE = "Masterpiece";
    // SSIM >= this to pass. Rendering the same static editor over the same backdrop sits very close to 1.0.
    private static final double SSIM_THRESHOLD = 0.95;
    private static final String GOLDEN = "canvas_editor_painted";

    private record CanvasCase(Item item, CanvasType type, boolean glass) {
    }

    private static final CanvasCase[] CANVAS_CASES = {
            new CanvasCase(Items.ITEM_CANVAS, CanvasType.SMALL, false),
            new CanvasCase(Items.ITEM_CANVAS_2X1, CanvasType.SIZE_2X1, false),
            new CanvasCase(Items.ITEM_CANVAS_1X2, CanvasType.SIZE_1X2, false),
            new CanvasCase(Items.ITEM_CANVAS_2X2, CanvasType.SIZE_2X2, false),
            new CanvasCase(Items.ITEM_CANVAS_3X2, CanvasType.SIZE_3X2, false),
            new CanvasCase(Items.ITEM_CANVAS_2X3, CanvasType.SIZE_2X3, false),
            new CanvasCase(Items.ITEM_CANVAS_3X3, CanvasType.SIZE_3X3, false),
            new CanvasCase(Items.ITEM_CANVAS_4X2, CanvasType.SIZE_4X2, false),
            new CanvasCase(Items.ITEM_CANVAS_2X4, CanvasType.SIZE_2X4, false),
            new CanvasCase(Items.ITEM_CANVAS_4X3, CanvasType.SIZE_4X3, false),
            new CanvasCase(Items.ITEM_CANVAS_3X4, CanvasType.SIZE_3X4, false),
            new CanvasCase(Items.ITEM_CANVAS_4X4, CanvasType.SIZE_4X4, false),
            new CanvasCase(Items.ITEM_CANVAS_GLASS, CanvasType.SMALL, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_2X1, CanvasType.SIZE_2X1, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_1X2, CanvasType.SIZE_1X2, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_2X2, CanvasType.SIZE_2X2, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_3X2, CanvasType.SIZE_3X2, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_2X3, CanvasType.SIZE_2X3, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_3X3, CanvasType.SIZE_3X3, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_4X2, CanvasType.SIZE_4X2, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_2X4, CanvasType.SIZE_2X4, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_4X3, CanvasType.SIZE_4X3, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_3X4, CanvasType.SIZE_3X4, true),
            new CanvasCase(Items.ITEM_CANVAS_GLASS_4X4, CanvasType.SIZE_4X4, true),
    };

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);

            // Every canvas item (each shape, paper and glass) opens an editor of the matching type.
            for (CanvasCase canvasCase : CANVAS_CASES) {
                context.runOnClient(client -> {
                    client.player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(canvasCase.item()));
                    client.player.setItemSlot(EquipmentSlot.OFFHAND, fullPalette());
                    ModClient.showCanvasGui(client.player);
                });
                context.waitForScreen(GuiCanvasEdit.class);
                context.waitTicks(2);
                check(canvasType(context) == canvasCase.type() && glass(context) == canvasCase.glass(),
                        "Expected " + canvasCase.item() + " to open a " + canvasCase.type()
                                + (canvasCase.glass() ? " glass" : "") + " editor");
                check(canvasFitsOnScreen(context), "Expected the " + canvasCase.type() + " canvas and its painted sides to fit on screen");
                // The canvas and its sides draw as one texture, since an element per pixel makes big canvases lag
                CanvasSidesClientTest.clickSidesToggle(context);
                check(context.computeOnClient(client -> PaintClientTests.<Boolean>readField(client.gui.screen(), GuiCanvasEdit.class, "sidesActive")),
                        "Expected the toggle to turn the " + canvasCase.type() + " canvas sides on");
                int elements = guiElementCount(context);
                check(elements < SMALL_CANVAS_WIDTH * SMALL_CANVAS_WIDTH, "Expected the " + canvasCase.type()
                        + " editor to draw fewer GUI elements than a 1x1 canvas has pixels, got " + elements);
                check(!context.computeOnClient(client -> SDLMouse.SDL_CursorVisible()), "Expected the editor to hide the cursor");
                context.setScreen(() -> null);
                context.waitTick();
                check(context.computeOnClient(client -> SDLMouse.SDL_CursorVisible()), "Expected closing the editor to show the cursor");
            }

            // Draw on a fresh small paper canvas held in hand (offhand palette) so the update round-trips.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_CANVAS));
                player.setItemSlot(EquipmentSlot.OFFHAND, fullPalette());
            });
            context.runOnClient(client -> {
                client.player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_CANVAS));
                client.player.setItemSlot(EquipmentSlot.OFFHAND, fullPalette());
                ModClient.showCanvasGui(client.player);
            });
            context.waitForScreen(GuiCanvasEdit.class);
            context.waitTicks(2);

            double[] geom = geometry(context);
            double[] palettePos = palettePos(context);

            // Select black from the palette, then paint a short horizontal stroke.
            selectBasicColor(context, palettePos, 0);
            paintStroke(context, geom);
            check(pixel(context, PAINT_CELL_INDEX) == BLACK, "Expected the painted cell to take the selected colour");
            check(pixel(context, PAINT_CELL_INDEX + 1) == BLACK && pixel(context, PAINT_CELL_INDEX + 2) == BLACK,
                    "Expected the whole stroke to be painted");

            // A right click erases the cell, and ctrl+Z restores it; Z is wherever the keyboard layout puts it.
            PaintClientTests.clickAt(context, cellX(geom, 2), cellY(geom, 2), InputConstants.MOUSE_BUTTON_RIGHT);
            check(pixel(context, PAINT_CELL_INDEX) == PaletteUtil.Color.WHITE.rgbVal(), "Expected a right click to erase the cell");
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Z, SDLKeycode.SDL_KMOD_LCTRL);
            check(pixel(context, PAINT_CELL_INDEX) == BLACK, "Expected ctrl+Z to restore the erased cell");

            // Ctrl+Z undoes the entire stroke.
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Z, SDLKeycode.SDL_KMOD_LCTRL);
            check(pixel(context, PAINT_CELL_INDEX) == WHITE, "Expected ctrl+Z to undo the stroke");

            // Ctrl+Y and Ctrl+Shift+Z redo, in the order the steps were undone, and stop once nothing is left to redo.
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Y, SDLKeycode.SDL_KMOD_LCTRL);
            check(pixel(context, PAINT_CELL_INDEX) == BLACK, "Expected ctrl+Y to redo the stroke");
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Z, SDLKeycode.SDL_KMOD_LCTRL | SDLKeycode.SDL_KMOD_LSHIFT);
            check(pixel(context, PAINT_CELL_INDEX) == PaletteUtil.Color.WHITE.rgbVal(), "Expected ctrl+shift+Z to redo the erase");
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Y, SDLKeycode.SDL_KMOD_LCTRL);
            check(pixel(context, PAINT_CELL_INDEX) == PaletteUtil.Color.WHITE.rgbVal() && pixel(context, PAINT_CELL_INDEX + 1) == BLACK,
                    "Expected ctrl+Y to do nothing once everything is redone");

            // A click that paints nothing keeps the redo steps, and a new stroke drops them.
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Z, SDLKeycode.SDL_KMOD_LCTRL);
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Z, SDLKeycode.SDL_KMOD_LCTRL);
            check(pixel(context, PAINT_CELL_INDEX + 1) == WHITE, "Expected two undos to clear the stroke again");
            selectBasicColor(context, palettePos, 0);
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Y, SDLKeycode.SDL_KMOD_LCTRL);
            check(pixel(context, PAINT_CELL_INDEX) == BLACK, "Expected picking a colour to keep the redo steps");
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Z, SDLKeycode.SDL_KMOD_LCTRL);
            paintStroke(context, geom);
            check(pixel(context, PAINT_CELL_INDEX) == BLACK, "Expected the re-painted cell to be black again");
            check(redoSteps(context) == 0, "Expected a new stroke to drop the redo steps");

            // Undo waits for a held click to end, so the release still drops that click's empty undo step.
            PaintClientTests.mouseDown(context, 2, 2, InputConstants.MOUSE_BUTTON_LEFT);
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Z, SDLKeycode.SDL_KMOD_LCTRL);
            check(pixel(context, PAINT_CELL_INDEX) == BLACK, "Expected ctrl+Z to wait while a click is held");
            PaintClientTests.mouseUp(context, 2, 2, InputConstants.MOUSE_BUTTON_LEFT);
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Z, SDLKeycode.SDL_KMOD_LCTRL);
            check(pixel(context, PAINT_CELL_INDEX) == WHITE, "Expected the stroke's undo step to survive the held click");
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Y, SDLKeycode.SDL_KMOD_LCTRL);
            check(pixel(context, PAINT_CELL_INDEX) == BLACK, "Expected ctrl+Y to bring the stroke back");

            // The scroll wheel over the canvas changes the brush size (and wraps back).
            double canvasCenterX = geom[0] + 8 * geom[2];
            double canvasCenterY = geom[1] + 8 * geom[2];
            PaintClientTests.scrollVertically(context, canvasCenterX, canvasCenterY, 1);
            check(brushSize(context) == 1, "Expected scrolling up to grow the brush");
            PaintClientTests.scrollVertically(context, canvasCenterX, canvasCenterY, -1);
            check(brushSize(context) == 0, "Expected scrolling down to shrink the brush");

            // The O key cycles the brush opacity.
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_O, 0);
            check(brushOpacity(context) == 1, "Expected the O key to advance the brush opacity");

            // B cycles the brush size, 1 to 4 pick it from small to big, and shift+1 to 4 pick the opacity from faint to opaque.
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_B, 0);
            check(brushSize(context) == 1, "Expected the B key to grow the brush");
            PaintClientTests.pressLayoutKey(context, SDLKeycode.SDLK_4, 0);
            check(brushSize(context) == 3, "Expected the 4 key to pick the biggest brush");
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_B, 0);
            check(brushSize(context) == 0, "Expected the B key to wrap to the smallest brush");
            PaintClientTests.pressLayoutKey(context, SDLKeycode.SDLK_2, 0);
            check(brushSize(context) == 1, "Expected the 2 key to pick the second brush");
            PaintClientTests.pressLayoutKey(context, SDLKeycode.SDLK_1, 0);
            check(brushSize(context) == 0 && brushOpacity(context) == 1, "Expected the 1 key to pick the smallest brush and keep the opacity");
            PaintClientTests.pressLayoutKey(context, SDLKeycode.SDLK_1, SDLKeycode.SDL_KMOD_LSHIFT);
            check(brushOpacity(context) == 3 && brushSize(context) == 0, "Expected shift+1 to pick the faintest opacity and keep the brush");
            PaintClientTests.pressLayoutKey(context, SDLKeycode.SDLK_4, SDLKeycode.SDL_KMOD_LSHIFT);
            check(brushOpacity(context) == 0, "Expected shift+4 to pick full opacity");
            PaintClientTests.pressLayoutKey(context, SDLKeycode.SDLK_3, SDLKeycode.SDL_KMOD_LSHIFT);
            check(brushOpacity(context) == 1, "Expected shift+3 to pick 75% opacity");

            // The C key takes the colour picker, but only from a palette that has the picker.
            context.runOnClient(client -> ((BasePalette) client.gui.screen()).paletteComplete = false);
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_C, 0);
            check(!pickingColor(context), "Expected the C key to do nothing without the colour picker");
            context.runOnClient(client -> ((BasePalette) client.gui.screen()).paletteComplete = true);
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_C, 0);
            check(pickingColor(context), "Expected the C key to enter colour-picking mode");
            PaintClientTests.clickAt(context, cellX(geom, 2), cellY(geom, 2), InputConstants.MOUSE_BUTTON_LEFT);
            check(!pickingColor(context) && carriedColorRgb(context) == BLACK, "Expected the C key's picker to sample the painted cell");

            // The colour picker samples the painted cell.
            PaintClientTests.clickAt(context,
                    palettePos[0] + BasePalette.COLOR_PICKER_POS_X + BasePalette.COLOR_PICKER_SIZE / 2.0,
                    palettePos[1] + BasePalette.COLOR_PICKER_POS_Y + BasePalette.COLOR_PICKER_SIZE / 2.0,
                    InputConstants.MOUSE_BUTTON_LEFT);
            check(pickingColor(context), "Expected clicking the picker to enter colour-picking mode");
            PaintClientTests.clickAt(context, cellX(geom, 2), cellY(geom, 2), InputConstants.MOUSE_BUTTON_LEFT);
            check(!pickingColor(context), "Expected sampling a cell to leave picking mode");
            check(carriedColorRgb(context) == BLACK, "Expected the picker to sample the painted cell's colour");

            // Clear the probe stroke, then paint the composition to snapshot: switch to the biggest brush at a
            // low opacity and lay down three overlapping colour bands whose intersections blend to new colours.
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_Z, SDLKeycode.SDL_KMOD_LCTRL);
            for (int i = 0; i < 3; i++) {
                PaintClientTests.scrollVertically(context, canvasCenterX, canvasCenterY, 1);
            }
            check(brushSize(context) == 3, "Expected the wheel to reach the biggest brush");
            PaintClientTests.pressLayoutKey(context, InputConstants.KEYCODE_O, 0);
            check(brushOpacity(context) == 2, "Expected a low (50%) brush opacity");

            selectBasicColor(context, palettePos, RED_INDEX);
            paintBand(context, geom, diagonalBand());
            selectBasicColor(context, palettePos, YELLOW_INDEX);
            paintBand(context, geom, horizontalBand());
            selectBasicColor(context, palettePos, BLUE_INDEX);
            paintBand(context, geom, antiDiagonalBand());

            int redBand = pixel(context, cellIndex(11, 11));
            int yellowBand = pixel(context, cellIndex(3, 7));
            int blueBand = pixel(context, cellIndex(12, 3));
            int centerBlend = pixel(context, CENTER_INDEX);
            check(redBand != WHITE && yellowBand != WHITE && blueBand != WHITE,
                    "Expected all three colour bands to be painted");
            check(redBand != yellowBand && yellowBand != blueBand && redBand != blueBand,
                    "Expected the three bands to be three different colours");
            check(centerBlend != WHITE && centerBlend != redBand && centerBlend != yellowBand && centerBlend != blueBand,
                    "Expected the triple intersection to blend to a distinct colour");

            // Build a solid black-concrete backdrop directly behind the (transparent-background) editor,
            // then snapshot the palette + painted canvas and diff against the golden.
            TestServerContext server = singleplayer.getServer();
            server.runCommand("gamerule minecraft:advance_time false");
            server.runCommand("time set 1000");
            server.runCommand("fill -4 110 -3 4 110 8 minecraft:black_concrete"); // floor to stand on
            server.runCommand("fill -16 111 5 16 141 5 minecraft:black_concrete"); // backdrop wall
            server.runCommand("tp @p 0.5 111 3 0 0"); // stand on the floor, face the wall
            context.runOnClient(client -> {
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
            });
            context.waitTicks(40);
            singleplayer.getConnection().waitForChunksRender();
            context.assertScreenshotEquals(TestScreenshotComparisonOptions.of(GOLDEN)
                    .withAlgorithm(SsimComparisonAlgorithm.withThreshold(SSIM_THRESHOLD))
                    .save());

            // Signing lays the canvas out anew, and cancelling must bring it back where the painter dragged it
            double[] placed = geometry(context);
            boolean sidesActive = context.computeOnClient(client -> PaintClientTests.<Boolean>readField(client.gui.screen(), GuiCanvasEdit.class, "sidesActive"));
            double holderX = placed[0] + SMALL_CANVAS_WIDTH * placed[2] / 2;
            // The holder sits above the canvas, one side pixel higher once sides are on
            double holderY = placed[1] - (sidesActive ? placed[2] : 0) - 5;
            // The drag leaves the canvas half a pixel off the whole-pixel grid it is drawn on
            double dragX = Math.floor(placed[0]) + 30.5 - placed[0];
            PaintClientTests.mouseDown(context, holderX, holderY, InputConstants.MOUSE_BUTTON_LEFT);
            PaintClientTests.mouseDragTo(context, holderX + dragX, holderY + 10, InputConstants.MOUSE_BUTTON_LEFT, dragX, 10);
            PaintClientTests.mouseUp(context, holderX + dragX, holderY + 10, InputConstants.MOUSE_BUTTON_LEFT);
            double[] dragged = geometry(context);
            check(dragged[0] == placed[0] + dragX && dragged[1] == placed[1] + 10, "Expected the holder to drag the canvas");
            int firstColumnCell = cellIndex(0, 12);
            int firstColumnBefore = pixel(context, firstColumnCell);
            PaintClientTests.clickAt(context, Math.floor(dragged[0]) + 0.25, cellY(dragged, 12), InputConstants.MOUSE_BUTTON_LEFT);
            check(pixel(context, firstColumnCell) != firstColumnBefore, "Expected the screen column the canvas starts at to paint its first column");

            // Sign flow: sign, cancel back out, sign again, type a title, then finalize (closes the screen).
            pressButton(context, "buttonSign");
            check(gettingSigned(context), "Expected the sign button to enter signing mode");
            check(textInputActive(context), "Expected signing to start SDL text input");
            // Signing overlay: the prompt text must actually render over the box
            // (regression: color-0 text became invisible with the 1.21.6 GUI rework).
            context.waitTicks(2);
            assertSigningTextRendered(context.takeScreenshot("canvas_signing_live"), signingBoxFramebufferRect(context));
            pressButton(context, "buttonCancel");
            check(!gettingSigned(context), "Expected cancel to leave signing mode");
            check(!textInputActive(context), "Expected cancel to stop SDL text input");
            double[] cancelled = geometry(context);
            check(cancelled[0] == dragged[0] && cancelled[1] == dragged[1], "Expected cancelling the signing to put the canvas back where it was dragged");

            // Remembered positions belong to one screen size, so another size starts from a layout that fits
            int[] screenSize = context.computeOnClient(client -> new int[]{client.gui.screen().width, client.gui.screen().height});
            context.runOnClient(client -> client.gui.screen().resize(screenSize[0] - 40, screenSize[1]));
            check(geometry(context)[0] != dragged[0] && canvasFitsOnScreen(context), "Expected another screen size to lay the canvas out again");
            context.runOnClient(client -> client.gui.screen().resize(screenSize[0], screenSize[1]));
            pressButton(context, "buttonSign");
            // Another screen closing back to the editor runs init again, which must keep signing's cursor and typing
            GuiCanvasEdit editor = context.computeOnClient(client -> (GuiCanvasEdit) client.gui.screen());
            context.setScreen(() -> new ChatScreen("", false));
            context.setScreen(() -> editor);
            check(gettingSigned(context) && textInputActive(context) && context.computeOnClient(client -> SDLMouse.SDL_CursorVisible()),
                    "Expected signing to keep SDL text input and the cursor when the editor is shown again");
            PaintClientTests.typeChars(context, TITLE);
            check(TITLE.equals(canvasTitle(context)), "Expected typed characters to build the title");
            pressButton(context, "buttonFinalize");
            context.waitForScreen(null);
            check(!textInputActive(context), "Expected closing the editor to stop SDL text input");

            check(pollServer(context, singleplayer, player -> isSavedSignedCanvas(player, centerBlend)),
                    "Expected the painted, signed canvas to be saved to the held stack on the server");
        }
    }

    private static boolean textInputActive(ClientGameTestContext context) {
        return context.computeOnClient(client -> SDLKeyboard.SDL_TextInputActive(client.getWindow().handle()));
    }

    private static void paintStroke(ClientGameTestContext context, double[] geom) {
        double y = cellY(geom, 2);
        PaintClientTests.mouseDown(context, cellX(geom, 2), y, InputConstants.MOUSE_BUTTON_LEFT);
        PaintClientTests.mouseDragTo(context, cellX(geom, 3), y, InputConstants.MOUSE_BUTTON_LEFT, geom[2], 0);
        PaintClientTests.mouseDragTo(context, cellX(geom, 4), y, InputConstants.MOUSE_BUTTON_LEFT, geom[2], 0);
        PaintClientTests.mouseUp(context, cellX(geom, 4), y, InputConstants.MOUSE_BUTTON_LEFT);
    }

    private static double cellX(double[] geom, int col) {
        return geom[0] + col * geom[2] + geom[2] / 2.0;
    }

    private static double cellY(double[] geom, int row) {
        return geom[1] + row * geom[2] + geom[2] / 2.0;
    }

    private static int cellIndex(int col, int row) {
        return row * SMALL_CANVAS_WIDTH + col;
    }

    private static void selectBasicColor(ClientGameTestContext context, double[] palettePos, int index) {
        PaintClientTests.clickAt(context,
                palettePos[0] + BasePalette.BASIC_COLOR_CENTERS[index].x,
                palettePos[1] + BasePalette.BASIC_COLOR_CENTERS[index].y, InputConstants.MOUSE_BUTTON_LEFT);
    }

    /**
     * Paints one continuous brush stroke through the given canvas cells (one drag segment per step).
     */
    private static void paintBand(ClientGameTestContext context, double[] geom, int[][] cells) {
        PaintClientTests.mouseDown(context, cellX(geom, cells[0][0]), cellY(geom, cells[0][1]), InputConstants.MOUSE_BUTTON_LEFT);
        for (int i = 1; i < cells.length; i++) {
            PaintClientTests.mouseDragTo(context, cellX(geom, cells[i][0]), cellY(geom, cells[i][1]), InputConstants.MOUSE_BUTTON_LEFT, geom[2], 0);
        }
        int last = cells.length - 1;
        PaintClientTests.mouseUp(context, cellX(geom, cells[last][0]), cellY(geom, cells[last][1]), InputConstants.MOUSE_BUTTON_LEFT);
    }

    private static int[][] diagonalBand() {
        int[][] cells = new int[10][2];
        for (int i = 0; i < cells.length; i++) {
            cells[i][0] = 3 + i;
            cells[i][1] = 3 + i;
        }
        return cells;
    }

    private static int[][] horizontalBand() {
        int[][] cells = new int[10][2];
        for (int i = 0; i < cells.length; i++) {
            cells[i][0] = 3 + i;
            cells[i][1] = 7;
        }
        return cells;
    }

    private static int[][] antiDiagonalBand() {
        int[][] cells = new int[10][2];
        for (int i = 0; i < cells.length; i++) {
            cells[i][0] = 3 + i;
            cells[i][1] = 12 - i;
        }
        return cells;
    }

    static ItemStack fullPalette() {
        ItemStack palette = new ItemStack(Items.ITEM_PALETTE);
        byte[] basics = new byte[16];
        Arrays.fill(basics, (byte) 1);
        palette.set(Items.PALETTE_BASIC_COLORS, basics);
        return palette;
    }

    private static boolean isSavedSignedCanvas(ServerPlayer player, int expectedCenter) {
        ItemStack canvas = player.getMainHandItem();
        List<Integer> pixels = canvas.get(Items.CANVAS_PIXELS);
        if (pixels == null || pixels.size() <= CENTER_INDEX) {
            return false;
        }
        return pixels.get(CENTER_INDEX) == expectedCenter
                && TITLE.equals(canvas.get(Items.CANVAS_TITLE))
                && canvas.get(Items.CANVAS_AUTHOR) != null
                && canvas.getOrDefault(Items.CANVAS_GENERATION, 0) == 1;
    }

    // The drawSigning box (canvasX+10, canvasY+10, 140x140) in framebuffer pixels, inset to skip edges.
    private static int[] signingBoxFramebufferRect(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            double cx = PaintClientTests.<Double>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasX");
            double cy = PaintClientTests.<Double>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasY");
            int scale = client.getWindow().getGuiScale();
            return new int[]{(int) ((cx + 12) * scale), (int) ((cy + 12) * scale), 136 * scale, 136 * scale};
        });
    }

    private static void assertSigningTextRendered(java.nio.file.Path screenshot, int[] rect) {
        java.awt.image.BufferedImage image;
        try {
            image = javax.imageio.ImageIO.read(screenshot.toFile());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        int dark = 0;
        int light = 0;
        for (int y = rect[1]; y < rect[1] + rect[3]; y++) {
            for (int x = rect[0]; x < rect[0] + rect[2]; x++) {
                int rgb = image.getRGB(x, y);
                int luminance = ((rgb >> 16 & 0xFF) + (rgb >> 8 & 0xFF) + (rgb & 0xFF)) / 3;
                if (luminance < 100) {
                    dark++;
                } else if (luminance > 220) {
                    light++;
                }
            }
        }
        int area = rect[2] * rect[3];
        check(light > area / 2, "Expected the signing box to render as a light panel, got " + light + "/" + area + " light pixels");
        check(dark >= 40, "Expected the signing prompt text to render dark pixels over the box, got " + dark);
    }

    private static void pressButton(ClientGameTestContext context, String fieldName) {
        context.runOnClient(client -> {
            Button button = PaintClientTests.readField(client.gui.screen(), GuiCanvasEdit.class, fieldName);
            button.onPress(new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        });
        context.waitTick();
    }

    private static double[] geometry(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            double cx = PaintClientTests.<Double>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasX");
            double cy = PaintClientTests.<Double>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasY");
            int scale = PaintClientTests.<Integer>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasPixelScale");
            return new double[]{cx, cy, scale};
        });
    }

    private static boolean canvasFitsOnScreen(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            GuiCanvasEdit editor = (GuiCanvasEdit) client.gui.screen();
            double x = PaintClientTests.<Double>readField(editor, GuiCanvasEdit.class, "canvasX");
            double y = PaintClientTests.<Double>readField(editor, GuiCanvasEdit.class, "canvasY");
            int scale = PaintClientTests.<Integer>readField(editor, GuiCanvasEdit.class, "canvasPixelScale");
            int width = PaintClientTests.<Integer>readField(editor, GuiCanvasEdit.class, "canvasWidth");
            int height = PaintClientTests.<Integer>readField(editor, GuiCanvasEdit.class, "canvasHeight");
            // The holder above the canvas sits one side pixel higher once sides are on
            return x - scale >= 0 && y - scale - 10 >= 0
                    && x + width + scale <= editor.width && y + height + scale <= editor.height;
        });
    }

    private static int guiElementCount(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            GuiRenderState state = new GuiRenderState();
            client.gui.screen().extractRenderState(new GuiGraphicsExtractor(client, state, 0, 0), 0, 0, 0);
            int[] count = {0};
            state.forEachElement(element -> count[0]++, GuiRenderState.TraverseRange.ALL);
            return count[0];
        });
    }

    private static double[] palettePos(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            BasePalette palette = (BasePalette) client.gui.screen();
            return new double[]{palette.paletteX, palette.paletteY};
        });
    }

    private static int pixel(ClientGameTestContext context, int index) {
        return context.computeOnClient(client -> {
            int[] pixels = PaintClientTests.readField(client.gui.screen(), GuiCanvasEdit.class, "pixels");
            return pixels[index];
        });
    }

    private static CanvasType canvasType(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                PaintClientTests.readField(client.gui.screen(), GuiCanvasEdit.class, "canvasType"));
    }

    private static boolean glass(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                PaintClientTests.<Boolean>readField(client.gui.screen(), GuiCanvasEdit.class, "glass"));
    }

    private static int brushSize(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                PaintClientTests.<Integer>readField(client.gui.screen(), GuiCanvasEdit.class, "brushSize"));
    }

    private static int brushOpacity(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                PaintClientTests.<Integer>readField(client.gui.screen(), GuiCanvasEdit.class, "brushOpacitySetting"));
    }

    private static int redoSteps(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                PaintClientTests.<Deque<?>>readField(client.gui.screen(), GuiCanvasEdit.class, "redoStack").size());
    }

    private static boolean gettingSigned(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                PaintClientTests.<Boolean>readField(client.gui.screen(), GuiCanvasEdit.class, "gettingSigned"));
    }

    private static String canvasTitle(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                PaintClientTests.readField(client.gui.screen(), GuiCanvasEdit.class, "canvasTitle"));
    }

    private static boolean pickingColor(ClientGameTestContext context) {
        return context.computeOnClient(client -> ((BasePalette) client.gui.screen()).isPickingColor);
    }

    private static int carriedColorRgb(ClientGameTestContext context) {
        return context.computeOnClient(client -> ((BasePalette) client.gui.screen()).carriedColor.rgbVal());
    }

    static boolean pollServer(ClientGameTestContext context, TestSingleplayerContext singleplayer,
                                      Predicate<ServerPlayer> predicate) {
        for (int i = 0; i < 20; i++) {
            boolean satisfied = singleplayer.getServer().computeOnServer(server ->
                    predicate.test(server.getPlayerList().getPlayers().getFirst()));
            if (satisfied) {
                return true;
            }
            context.waitTicks(5);
        }
        return false;
    }
}

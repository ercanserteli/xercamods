package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import xerca.xercapaint.item.Items;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.file.Files;
import java.util.*;

import static xerca.xercapaint.client.PaintClientTests.check;

/**
 * Client gametest for the rebindable canvas editor keys: the defaults read as Ctrl+Z and O whatever the keyboard
 * layout, the controls button opens the controls screen over the editor without closing it or leaving an undo step and shows the cursor there,
 * the canvas and its holder take the clicks where they cover the button, a press begun on a button paints nothing when dragged onto the
 * canvas, the screen rebinds, marks shared keys, unbinds and resets, the editor follows the new keys, closing over the
 * controls screen still saves the painting, the bindings survive a reload of the client config, and long labels and the
 * key prompt keep to their room.
 */
public final class PaintControlsClientTest implements FabricClientGameTest {
    private static final int SMALL_CANVAS_WIDTH = 16;
    private static final int CELL = 2;
    private static final int CELL_INDEX = CELL * SMALL_CANVAS_WIDTH + CELL;
    // A cell left white, where a stray stroke would show
    private static final int OTHER_CELL = 5;
    private static final int OTHER_CELL_INDEX = OTHER_CELL * SMALL_CANVAS_WIDTH + OTHER_CELL;
    private static final int WHITE = 0xFFF9FFFE;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);
            context.runOnClient(client -> ClientConfig.resetBindings());
            try {
                editorFollowsReboundKeys(context, singleplayer);
                bindingsSurviveReload(context);
                longTextKeepsToItsRoom(context);
            } finally {
                context.runOnClient(client -> ClientConfig.resetBindings());
            }
        }
    }

    private static void editorFollowsReboundKeys(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_CANVAS));
            player.setItemSlot(EquipmentSlot.OFFHAND, GuiCanvasEditClientTest.fullPalette());
        });
        context.runOnClient(client -> {
            client.player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_CANVAS));
            client.player.setItemSlot(EquipmentSlot.OFFHAND, GuiCanvasEditClientTest.fullPalette());
            BasePalette.currentColor = BasePalette.BASIC_COLORS[0];
            ModClient.showCanvasGui(client.player);
        });
        context.waitForScreen(GuiCanvasEdit.class);
        context.waitTicks(2);
        GuiCanvasEdit editor = context.computeOnClient(client -> (GuiCanvasEdit) client.gui.screen());
        paintCell(context);

        // The controls button is an icon square named by its tooltip
        check(context.computeOnClient(client -> {
            Button controls = PaintClientTests.readField(editor, GuiCanvasEdit.class, "buttonControls");
            return controls.getWidth() == controls.getHeight()
                    && Component.translatable("canvas.controls.title").equals(PaintClientTests.tooltipMessage(controls));
        }), "Expected the controls button to be a square with a Controls tooltip");

        // A right press on the controls button opens nothing, and dragging it onto the canvas paints nothing
        double[] button = controlsButtonCenter(context, editor);
        double[] other = cellCenter(context, OTHER_CELL);
        int steps = undoSteps(context, editor);
        PaintClientTests.mouseDown(context, button[0], button[1], InputConstants.MOUSE_BUTTON_RIGHT);
        PaintClientTests.mouseDragTo(context, other[0], other[1], InputConstants.MOUSE_BUTTON_RIGHT, other[0] - button[0], other[1] - button[1]);
        PaintClientTests.mouseUp(context, other[0], other[1], InputConstants.MOUSE_BUTTON_RIGHT);
        check(context.computeOnClient(client -> client.gui.screen() == editor), "Expected a right press not to open the controls screen");
        check(pixel(context, OTHER_CELL_INDEX) == WHITE && undoSteps(context, editor) == steps,
                "Expected a right press dragged off the controls button to paint nothing");

        // A press on the help button toggles the help, and dragging it onto the canvas paints nothing either
        double[] help = helpButtonCenter(context);
        boolean helpShown = helpShown(context);
        PaintClientTests.mouseDown(context, help[0], help[1], InputConstants.MOUSE_BUTTON_LEFT);
        PaintClientTests.mouseDragTo(context, other[0], other[1], InputConstants.MOUSE_BUTTON_LEFT, other[0] - help[0], other[1] - help[1]);
        PaintClientTests.mouseUp(context, other[0], other[1], InputConstants.MOUSE_BUTTON_LEFT);
        check(helpShown(context) != helpShown, "Expected a press on the help button to toggle the help");
        check(pixel(context, OTHER_CELL_INDEX) == WHITE && undoSteps(context, editor) == steps,
                "Expected a press dragged off the help button to paint nothing");
        PaintClientTests.clickAt(context, help[0], help[1], InputConstants.MOUSE_BUTTON_LEFT);

        // The canvas is drawn over the buttons, so where it covers the controls button it takes the click
        int deltaX = (int) Math.round(button[0] - other[0]);
        int deltaY = (int) Math.round(button[1] - other[1]);
        dragCanvas(context, deltaX, deltaY);
        PaintClientTests.clickAt(context, button[0], button[1], InputConstants.MOUSE_BUTTON_LEFT);
        check(context.computeOnClient(client -> client.gui.screen() == editor), "Expected a click on the canvas over the controls button not to open the controls screen");
        check(pixel(context, OTHER_CELL_INDEX) != WHITE, "Expected a click on the canvas over the controls button to paint it");
        dragCanvas(context, -deltaX, -deltaY);
        PaintClientTests.pressLayoutKey(context, InputConstants.KEY_Z, InputConstants.MOD_CONTROL);
        check(pixel(context, OTHER_CELL_INDEX) == WHITE, "Expected ctrl+Z to undo the click over the controls button");

        // The canvas holder is drawn over the buttons too, so where it covers the controls button it still drags the canvas
        double[] holder = holderCenter(context);
        deltaX = (int) Math.round(button[0] - holder[0]);
        deltaY = (int) Math.round(button[1] - holder[1]);
        double[] start = canvasPos(context);
        dragCanvas(context, deltaX, deltaY);
        dragCanvas(context, -deltaX, -deltaY);
        check(context.computeOnClient(client -> client.gui.screen() == editor), "Expected pressing the holder over the controls button not to open the controls screen");
        check(Arrays.equals(canvasPos(context), start), "Expected the holder over the controls button to drag the canvas back");
        int undoSteps = undoSteps(context, editor);

        // The button opens the controls screen over the editor, and its click adds no undo step
        clickControlsButton(context, editor);
        context.waitForScreen(PaintControlsScreen.class);
        check(controlsOpen(context, editor), "Expected the editor to stay open beneath the controls screen");
        check(context.computeOnClient(client -> PaintClientTests.cursorVisible(client)), "Expected the controls screen to show the cursor");
        check(undoSteps(context, editor) == undoSteps, "Expected clicking the controls button to add no undo step");
        check(rows(context).equals(List.of(PaintControl.values())), "Expected the controls screen to list every editor key");
        check("Ctrl + Z".equals(changeButtonText(context, PaintControl.UNDO)), "Expected undo to default to the key the layout labels Z, got "
                + changeButtonText(context, PaintControl.UNDO));
        // Naming a code that is not a key is a GLFW error, which finding the default keys must not cause
        int glfwErrors = context.computeOnClient(client -> {
            int[] count = {0};
            GLFWErrorCallback counting = GLFWErrorCallback.create((error, description) -> count[0]++);
            GLFWErrorCallback previous = GLFW.glfwSetErrorCallback(counting);
            for (PaintControl control : PaintControl.values()) {
                control.defaultBinding();
            }
            GLFW.glfwSetErrorCallback(previous);
            counting.free();
            return count[0];
        });
        check(glfwErrors == 0, "Expected the default keys to be found without GLFW errors, got " + glfwErrors);
        check("O".equals(changeButtonText(context, PaintControl.CYCLE_OPACITY)), "Expected the opacity key to default to the key the layout labels O");
        String one = layoutKeyName(context, InputConstants.KEY_1);
        String four = layoutKeyName(context, InputConstants.KEY_4);
        Map<PaintControl, String> defaults = Map.of(PaintControl.REDO, "Ctrl + Y", PaintControl.REDO_ALT, "Ctrl + Shift + Z",
                PaintControl.COLOR_PICKER, "C", PaintControl.CYCLE_BRUSH_SIZE, "B", PaintControl.BRUSH_SIZE_1, one,
                PaintControl.BRUSH_SIZE_4, four, PaintControl.OPACITY_25, "Shift + " + one, PaintControl.OPACITY_100, "Shift + " + four);
        defaults.forEach((control, expected) -> check(expected.equals(changeButtonText(context, control)),
                "Expected " + control + " to default to " + expected + ", got " + changeButtonText(context, control)));
        check(context.computeOnClient(client -> "Brush size (4)".equals(PaintControl.BRUSH_SIZE_4.label().getString())
                        && "Brush opacity (25%)".equals(PaintControl.OPACITY_25.label().getString())),
                "Expected the brush size and opacity keys to be labeled with the level they pick");

        // A lone modifier keeps the control waiting for the key pressed with it
        ControlBinding shiftU = ControlBinding.key(InputConstants.KEY_U, InputConstants.MOD_SHIFT);
        pressChangeButton(context, PaintControl.UNDO);
        PaintClientTests.pressKey(context, InputConstants.KEY_LSHIFT, 0, InputConstants.MOD_SHIFT);
        check(selected(context) == PaintControl.UNDO, "Expected a lone modifier to keep undo waiting");
        PaintClientTests.pressKey(context, InputConstants.KEY_U, 0, InputConstants.MOD_SHIFT);
        check(binding(context, PaintControl.UNDO).equals(shiftU), "Expected Shift+U to bind undo");

        // Two controls on one key are marked, and Escape unbinds the waiting control
        pressChangeButton(context, PaintControl.CYCLE_OPACITY);
        PaintClientTests.pressKey(context, InputConstants.KEY_U, 0, InputConstants.MOD_SHIFT);
        check(changeButtonText(context, PaintControl.UNDO).startsWith("[ ") && changeButtonText(context, PaintControl.CYCLE_OPACITY).startsWith("[ "),
                "Expected both controls to show they share Shift+U");
        pressChangeButton(context, PaintControl.CYCLE_OPACITY);
        PaintClientTests.pressKey(context, InputConstants.KEY_ESCAPE, 0, 0);
        check(binding(context, PaintControl.CYCLE_OPACITY).isUnbound(), "Expected Escape to unbind the waiting control");
        check(context.computeOnClient(client -> client.gui.screen() instanceof PaintControlsScreen), "Expected Escape not to close the screen while waiting");
        check(!changeButtonText(context, PaintControl.UNDO).startsWith("[ "), "Expected undo to stop sharing its key once the other is unbound");
        pressChangeButton(context, PaintControl.CYCLE_OPACITY);
        PaintClientTests.pressKey(context, InputConstants.KEY_K, 0, 0);
        check(binding(context, PaintControl.CYCLE_OPACITY).equals(ControlBinding.key(InputConstants.KEY_K, 0)), "Expected K to bind the opacity key");

        // Done returns to the same editor on its press, and dragging the held press onto the canvas paints nothing
        double[] done = doneButtonCenter(context);
        PaintClientTests.mouseDown(context, done[0], done[1], InputConstants.MOUSE_BUTTON_LEFT);
        context.waitForScreen(GuiCanvasEdit.class);
        PaintClientTests.mouseDragTo(context, other[0], other[1], InputConstants.MOUSE_BUTTON_LEFT, other[0] - done[0], other[1] - done[1]);
        PaintClientTests.mouseUp(context, other[0], other[1], InputConstants.MOUSE_BUTTON_LEFT);
        check(pixel(context, OTHER_CELL_INDEX) == WHITE, "Expected a held Done press dragged onto the canvas to paint nothing");
        check(context.computeOnClient(client -> client.gui.screen() == editor), "Expected Done to return to the editor it opened over");
        check(!controlsOpen(context, editor), "Expected the editor to know the controls screen closed");
        check(pixel(context) != WHITE, "Expected the editor to keep its unsaved painting");
        check(!context.computeOnClient(client -> PaintClientTests.cursorVisible(client)), "Expected the editor to hide the cursor again");

        // The editor follows the new keys and ignores the old ones
        PaintClientTests.pressLayoutKey(context, InputConstants.KEY_Z, InputConstants.MOD_CONTROL);
        check(pixel(context) != WHITE, "Expected Ctrl+Z not to undo once undo is bound elsewhere");
        PaintClientTests.pressKey(context, InputConstants.KEY_U, 0, InputConstants.MOD_SHIFT);
        check(pixel(context) == WHITE, "Expected Shift+U to undo once undo is bound to it");
        int opacity = brushOpacity(context);
        PaintClientTests.pressLayoutKey(context, InputConstants.KEY_O, 0);
        check(brushOpacity(context) == opacity, "Expected O not to change the opacity once its key moved");
        PaintClientTests.pressKey(context, InputConstants.KEY_K, 0, 0);
        check(brushOpacity(context) == (opacity + 1) % 4, "Expected K to cycle the opacity once bound to it");

        // Reset All brings back the defaults, and closing over the controls screen closes and saves the editor too
        paintCell(context);
        clickControlsButton(context, editor);
        context.waitForScreen(PaintControlsScreen.class);
        context.clickScreenButton("controls.resetAll");
        for (PaintControl control : PaintControl.values()) {
            check(binding(context, control).equals(defaultBinding(context, control)), "Expected Reset All to restore the default of " + control);
        }
        context.setScreen(() -> null);
        check(!controlsOpen(context, editor), "Expected closing over the controls screen to close the editor too");
        check(GuiCanvasEditClientTest.pollServer(context, singleplayer, player -> {
            List<Integer> pixels = player.getMainHandItem().get(Items.CANVAS_PIXELS);
            return pixels != null && pixels.get(CELL_INDEX) != WHITE;
        }), "Expected closing over the controls screen to save the painting");
    }

    private static void bindingsSurviveReload(ClientGameTestContext context) {
        ControlBinding shiftU = ControlBinding.key(InputConstants.KEY_U, InputConstants.MOD_SHIFT);
        context.runOnClient(client -> ClientConfig.setBinding(PaintControl.UNDO, shiftU));
        Properties saved = readConfig();
        check("shift+key.keyboard.u".equals(saved.getProperty("control.undo")), "Expected undo to be saved as Shift+U, got " + saved.getProperty("control.undo"));
        check(!saved.containsKey("control.cycle_opacity"), "Expected default bindings to stay out of the config");

        // Mouse buttons and keys that do not parse are ignored, so their controls load their defaults
        for (String invalid : List.of("key.mouse.left", "ctrl+key.keyboard.nonsense")) {
            saved.setProperty("control.cycle_opacity", invalid);
            writeConfig(saved);
            context.runOnClient(client -> ClientConfig.load());
            check(binding(context, PaintControl.UNDO).equals(shiftU), "Expected the undo binding to survive a reload");
            check(binding(context, PaintControl.CYCLE_OPACITY).equals(defaultBinding(context, PaintControl.CYCLE_OPACITY)),
                    "Expected the opacity key saved as " + invalid + " to be ignored");
        }
    }

    // Russian has the longest control label and a long prompt, which must scroll within their room instead of running off it
    private static void longTextKeepsToItsRoom(ClientGameTestContext context) {
        context.runOnClient(client -> Language.inject(ClientLanguage.loadFrom(client.getResourceManager(), List.of("en_us", "ru_ru"), false)));
        try {
            context.setScreen(() -> new PaintControlsScreen(new Screen(Component.empty()) {
            }, () -> {
            }));
            // Rows lay out as they are drawn, and the opacity row starts below the fold
            double[] middle = context.computeOnClient(client -> new double[]{client.gui.screen().width / 2.0, client.gui.screen().height / 2.0});
            PaintClientTests.scrollVertically(context, middle[0], middle[1], -20);
            context.waitTicks(2);
            int[] widths = context.computeOnClient(client -> {
                for (Object entry : controlEntries(client.gui.screen())) {
                    if (PaintClientTests.readField(entry, entry.getClass(), "control") == PaintControl.CYCLE_OPACITY) {
                        StringWidget label = PaintClientTests.readField(entry, entry.getClass(), "label");
                        Button change = PaintClientTests.readField(entry, entry.getClass(), "changeButton");
                        return new int[]{client.font.width(label.getMessage()), label.getWidth(), change.getX() - label.getX()};
                    }
                }
                throw new AssertionError("No row for " + PaintControl.CYCLE_OPACITY);
            });
            check(widths[0] > widths[2], "Expected the Russian opacity label to be longer than its room, got " + widths[0] + " for " + widths[2]);
            check(widths[1] < widths[2], "Expected the long label to keep to its room, got " + widths[1] + " for " + widths[2]);

            // On the narrowest screen Minecraft allows, the prompt for a key stays on screen
            context.runOnClient(client -> client.gui.screen().resize(320, 240));
            pressChangeButton(context, PaintControl.UNDO);
            int[] prompt = context.computeOnClient(client -> {
                StringWidget widget = PaintClientTests.readField(client.gui.screen(), PaintControlsScreen.class, "prompt");
                return new int[]{client.font.width(widget.getMessage()), widget.getX(), widget.getX() + widget.getWidth()};
            });
            check(prompt[0] > 320, "Expected the Russian prompt to be wider than the narrowest screen, got " + prompt[0]);
            check(prompt[1] >= 0 && prompt[2] <= 320, "Expected the prompt to stay on the narrowest screen, got " + prompt[1] + " to " + prompt[2]);
        } finally {
            context.runOnClient(client -> client.getLanguageManager().onResourceManagerReload(client.getResourceManager()));
            context.setScreen(() -> null);
        }
    }

    private static void paintCell(ClientGameTestContext context) {
        double[] cell = cellCenter(context, CELL);
        PaintClientTests.clickAt(context, cell[0], cell[1], InputConstants.MOUSE_BUTTON_LEFT);
        check(pixel(context) != WHITE, "Expected a click to paint the cell");
    }

    private static double[] cellCenter(ClientGameTestContext context, int cell) {
        return context.computeOnClient(client -> {
            GuiCanvasEdit editor = (GuiCanvasEdit) client.gui.screen();
            double x = PaintClientTests.<Double>readField(editor, GuiCanvasEdit.class, "canvasX");
            double y = PaintClientTests.<Double>readField(editor, GuiCanvasEdit.class, "canvasY");
            int scale = PaintClientTests.<Integer>readField(editor, GuiCanvasEdit.class, "canvasPixelScale");
            return new double[]{x + (cell + 0.5) * scale, y + (cell + 0.5) * scale};
        });
    }

    // What the current keyboard layout types with the key, which is "&" for the 1 key on AZERTY
    private static String layoutKeyName(ClientGameTestContext context, int keyCode) {
        return context.computeOnClient(client -> {
            return GLFW.glfwGetKeyName(keyCode, -1).toUpperCase(Locale.ROOT);
        });
    }

    private static double[] canvasPos(ClientGameTestContext context) {
        return context.computeOnClient(client -> new double[]{
                PaintClientTests.<Double>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasX"),
                PaintClientTests.<Double>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasY")});
    }

    // The holder sits above the middle of the canvas
    private static double[] holderCenter(ClientGameTestContext context) {
        double[] canvas = canvasPos(context);
        int scale = context.computeOnClient(client -> PaintClientTests.<Integer>readField(client.gui.screen(), GuiCanvasEdit.class, "canvasPixelScale"));
        return new double[]{canvas[0] + SMALL_CANVAS_WIDTH * scale / 2.0, canvas[1] - 5};
    }

    private static void dragCanvas(ClientGameTestContext context, int deltaX, int deltaY) {
        double[] holder = holderCenter(context);
        PaintClientTests.mouseDown(context, holder[0], holder[1], InputConstants.MOUSE_BUTTON_LEFT);
        PaintClientTests.mouseDragTo(context, holder[0] + deltaX, holder[1] + deltaY, InputConstants.MOUSE_BUTTON_LEFT, deltaX, deltaY);
        PaintClientTests.mouseUp(context, holder[0] + deltaX, holder[1] + deltaY, InputConstants.MOUSE_BUTTON_LEFT);
    }

    // Pressed through the editor and released on whatever screen is open then, as a real click is
    static void clickControlsButton(ClientGameTestContext context, GuiCanvasEdit editor) {
        double[] center = controlsButtonCenter(context, editor);
        PaintClientTests.mouseDown(context, center[0], center[1], InputConstants.MOUSE_BUTTON_LEFT);
        PaintClientTests.mouseUp(context, center[0], center[1], InputConstants.MOUSE_BUTTON_LEFT);
    }

    private static double[] helpButtonCenter(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            for (GuiEventListener child : client.gui.screen().children()) {
                if (child instanceof GuiCanvasEdit.ToggleHelpButton button) {
                    return center(button);
                }
            }
            throw new AssertionError("Expected the editor to have a help button");
        });
    }

    private static boolean helpShown(ClientGameTestContext context) {
        return context.computeOnClient(client -> PaintClientTests.<Boolean>readField(null, GuiCanvasEdit.class, "showHelp"));
    }

    private static double[] controlsButtonCenter(ClientGameTestContext context, GuiCanvasEdit editor) {
        return context.computeOnClient(client -> center(PaintClientTests.readField(editor, GuiCanvasEdit.class, "buttonControls")));
    }

    private static double[] doneButtonCenter(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            for (GuiEventListener child : client.gui.screen().children()) {
                if (child instanceof Button button && button.getMessage().equals(CommonComponents.GUI_DONE)) {
                    return center(button);
                }
            }
            throw new AssertionError("No Done button on " + client.gui.screen());
        });
    }

    private static double[] center(Button button) {
        return new double[]{button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0};
    }

    private static int pixel(ClientGameTestContext context) {
        return pixel(context, CELL_INDEX);
    }

    private static int pixel(ClientGameTestContext context, int index) {
        return context.computeOnClient(client -> PaintClientTests.<int[]>readField(client.gui.screen(), GuiCanvasEdit.class, "pixels")[index]);
    }

    private static int undoSteps(ClientGameTestContext context, GuiCanvasEdit editor) {
        return context.computeOnClient(client -> PaintClientTests.<Deque<?>>readField(editor, GuiCanvasEdit.class, "undoStack").size());
    }

    private static int brushOpacity(ClientGameTestContext context) {
        return context.computeOnClient(client -> PaintClientTests.<Integer>readField(client.gui.screen(), GuiCanvasEdit.class, "brushOpacitySetting"));
    }

    private static boolean controlsOpen(ClientGameTestContext context, GuiCanvasEdit editor) {
        return context.computeOnClient(client -> PaintClientTests.<Boolean>readField(editor, GuiCanvasEdit.class, "controlsOpen"));
    }

    private static @Nullable PaintControl selected(ClientGameTestContext context) {
        return context.computeOnClient(client -> ((PaintControlsScreen) client.gui.screen()).selected);
    }

    private static ControlBinding binding(ClientGameTestContext context, PaintControl control) {
        return context.computeOnClient(client -> control.binding());
    }

    // Looked up on the client thread, since GLFW only names keys there
    private static ControlBinding defaultBinding(ClientGameTestContext context, PaintControl control) {
        return context.computeOnClient(client -> control.defaultBinding());
    }

    private static void pressChangeButton(ClientGameTestContext context, PaintControl control) {
        context.runOnClient(client -> changeButton(client.gui.screen(), control).onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)));
        context.waitTick();
    }

    private static String changeButtonText(ClientGameTestContext context, PaintControl control) {
        return context.computeOnClient(client -> changeButton(client.gui.screen(), control).getMessage().getString());
    }

    private static Button changeButton(GuiEventListener screen, PaintControl control) {
        for (Object entry : controlEntries(screen)) {
            if (PaintClientTests.readField(entry, entry.getClass(), "control") == control) {
                return PaintClientTests.readField(entry, entry.getClass(), "changeButton");
            }
        }
        throw new AssertionError("No row for " + control);
    }

    private static List<PaintControl> rows(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            List<PaintControl> rows = new ArrayList<>();
            for (Object entry : controlEntries(client.gui.screen())) {
                rows.add(PaintClientTests.readField(entry, entry.getClass(), "control"));
            }
            return rows;
        });
    }

    private static List<Object> controlEntries(GuiEventListener screen) {
        List<Object> entries = new ArrayList<>();
        for (GuiEventListener child : ((PaintControlsScreen) screen).children()) {
            if (child instanceof ContainerObjectSelectionList<?> list) {
                entries.addAll(list.children());
            }
        }
        return entries;
    }

    private static Properties readConfig() {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(ClientConfig.FILE)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }

    private static void writeConfig(Properties properties) {
        try (Writer writer = Files.newBufferedWriter(ClientConfig.FILE)) {
            properties.store(writer, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

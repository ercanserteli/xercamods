package xerca.xercamusic.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotComparisonOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.tests.SsimComparisonAlgorithm;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static xerca.xercamusic.client.MusicClientTests.check;

/**
 * Client gametest for the instrument keyboard GUI ({@link GuiInstrument}), porting the instrument
 * half of {@code testItemsInCreative}: opening the GUI, playing notes from the keyboard, moving
 * the octave with the on-screen buttons (with clamping), and the Keys and Notes label toggles; the toggles and octave persist
 * across restarts.
 */
@SuppressWarnings({"DataFlowIssue", "unused"})
public final class InstrumentGuiClientTest implements FabricClientGameTest {
    private static final double SSIM_THRESHOLD = 0.95;
    private static final String GOLDEN = "instrument_gui_guitar";
    private static final String GOLDEN_NOTES = "instrument_gui_guitar_notes";
    private static final String GOLDEN_PLAIN = "instrument_gui_guitar_plain";
    // By default the number row from 1 plays the keyboard octave and the letter row from Q the octave above it, and Shift
    // or Caps Lock moves both up two octaves; keys keep their place whatever the layout, so the layout does not matter.
    // GuiInstrument.decreaseOctave allows the keyboard octave down to -3 regardless of the instrument.
    private static final int MIN_KEYBOARD_OCTAVE = -3;
    // GUI-space strips relative to the GUI origin: key labels over the four keyboard octaves, note labels over the first,
    // and the rows under the key labels where the Shift markers of the upper two keyboard octaves go.
    private static final int[] KEY_LABEL_STRIP = {7, 12, 387, 20};
    private static final int[] NOTE_LABEL_STRIP = {7, 81, 95, 10};
    private static final int[] UNSHIFTED_MARKER_STRIP = {7, 25, 193, 7};
    private static final int[] SHIFTED_MARKER_STRIP = {201, 25, 193, 7};

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);

            // Settings saved by an earlier run would hide the defaults.
            try {
                Files.deleteIfExists(ClientConfig.FILE);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            context.runOnClient(client -> ClientConfig.load());
            IItemInstrument instrument = (IItemInstrument) Items.GUITAR;
            openGui(context, instrument);

            check(keyLabelsShown(context) && !noteLabelsShown(context),
                    "Expected keyboard key labels on and note labels off by default");
            check(keyboardOctave(context) == 0, "Expected keyboard octave 0 by default but was " + keyboardOctave(context));
            check(lockKeyMods(context) == GLFW.GLFW_TRUE, "Expected Caps Lock to be reported while the GUI is open");

            int maxOctave = instrument.getMaxOctave();
            // Octave up clamps at the instrument's max octave, which MIDI input is transposed by.
            for (int i = 0; i < maxOctave + MIN_KEYBOARD_OCTAVE * -1 + 5; i++) {
                context.clickScreenButton("note.upButton");
            }
            check(keyboardOctave(context) == maxOctave,
                    "Expected keyboard octave to clamp up at " + maxOctave + " but was " + keyboardOctave(context));
            check(midiOctave(context) == maxOctave,
                    "Expected MIDI octave " + maxOctave + " but was " + midiOctave(context));

            // The number row plays the top octave, and keys past it do nothing.
            assertKeyPlays(context, GLFW.GLFW_KEY_1, 0, List.of(12 * maxOctave));
            assertKeyPlays(context, GLFW.GLFW_KEY_RIGHT_BRACKET, 0, List.of());
            assertKeyPlays(context, GLFW.GLFW_KEY_1, GLFW.GLFW_MOD_SHIFT, List.of());

            // Shift plays the two octaves above the unshifted rows, up to the top note three octaves higher.
            for (int i = 0; i < 3; i++) {
                context.clickScreenButton("note.downButton");
            }
            int firstNoteId = 12 * (maxOctave - 3);
            assertKeyPlays(context, GLFW.GLFW_KEY_1, GLFW.GLFW_MOD_SHIFT, List.of(firstNoteId + 24));
            assertKeyPlays(context, GLFW.GLFW_KEY_RIGHT_BRACKET, GLFW.GLFW_MOD_SHIFT, List.of(firstNoteId + 47));

            // Caps Lock acts as a toggled Shift, and holding Shift with it on plays the unshifted octaves.
            assertKeyPlays(context, GLFW.GLFW_KEY_1, GLFW.GLFW_MOD_CAPS_LOCK, List.of(firstNoteId + 24));
            assertKeyPlays(context, GLFW.GLFW_KEY_1, GLFW.GLFW_MOD_CAPS_LOCK | GLFW.GLFW_MOD_SHIFT,
                    List.of(firstNoteId));

            // Octave down clamps at -3.
            for (int i = 0; i < maxOctave - MIN_KEYBOARD_OCTAVE + 5; i++) {
                context.clickScreenButton("note.downButton");
            }
            check(keyboardOctave(context) == MIN_KEYBOARD_OCTAVE,
                    "Expected keyboard octave to clamp down at " + MIN_KEYBOARD_OCTAVE
                            + " but was " + keyboardOctave(context));

            // Stabilize the world behind the (transparent-background) GUI, then snapshot it.
            singleplayer.getServer().runCommand("time set 1000");
            singleplayer.getServer().runCommand("tp @p 0.0 200.0 0.0 0.0 90.0");
            context.waitTicks(5);
            BufferedImage keysFrame = captureScreenshot(context, GOLDEN);

            context.clickScreenButton("ins.notesToggle");
            context.clickScreenButton("ins.keysToggle");
            check(!keyLabelsShown(context) && noteLabelsShown(context),
                    "Expected the toggles to turn key labels off and note labels on");
            context.waitTicks(2);
            BufferedImage notesFrame = captureScreenshot(context, GOLDEN_NOTES);

            Properties saved = savedConfig();
            check("false".equals(saved.getProperty(ClientConfig.SHOW_KEY_LABELS))
                            && "true".equals(saved.getProperty(ClientConfig.SHOW_NOTE_LABELS))
                            && Integer.toString(MIN_KEYBOARD_OCTAVE).equals(saved.getProperty(ClientConfig.KEYBOARD_OCTAVE)),
                    "Expected the toggles and octave to be saved but the config had " + saved);

            // A restart starts from the defaults and reads the saved settings back, and the reopened GUI's buttons follow them.
            context.setScreen(() -> null);
            context.runOnClient(client -> {
                MusicClientTests.writeField(null, ClientConfig.class, "showKeyLabels", true);
                MusicClientTests.writeField(null, ClientConfig.class, "showNoteLabels", false);
                MusicClientTests.writeField(null, ClientConfig.class, "keyboardOctave", 0);
                ClientConfig.load();
            });
            check(!keyLabelsShown(context) && noteLabelsShown(context),
                    "Expected the saved toggles to be loaded after a restart");
            check(keyboardOctave(context) == MIN_KEYBOARD_OCTAVE,
                    "Expected the saved octave to be loaded after a restart but was " + keyboardOctave(context));
            openGui(context, instrument);

            context.clickScreenButton("ins.notesToggle");
            check(!noteLabelsShown(context), "Expected the toggle to turn note labels back off");
            context.waitTicks(2);
            BufferedImage plainFrame = captureScreenshot(context, GOLDEN_PLAIN);

            // Labels are too small to sway a whole-frame SSIM, so compare only the strips they are drawn in.
            int[] keyStrip = screenRegion(context, KEY_LABEL_STRIP);
            int[] noteStrip = screenRegion(context, NOTE_LABEL_STRIP);
            check(!regionsMatch(keysFrame, plainFrame, keyStrip), "Expected key labels on the keyboard octave");
            check(regionsMatch(notesFrame, plainFrame, keyStrip), "Expected no key labels with the Keys toggle off");
            check(!regionsMatch(notesFrame, plainFrame, noteStrip), "Expected note labels with the Notes toggle on");
            check(regionsMatch(keysFrame, plainFrame, noteStrip), "Expected no note labels with the Notes toggle off");
            check(!regionsMatch(keysFrame, plainFrame, screenRegion(context, SHIFTED_MARKER_STRIP)),
                    "Expected Shift markers on the shifted keyboard octaves");
            check(regionsMatch(keysFrame, plainFrame, screenRegion(context, UNSHIFTED_MARKER_STRIP)),
                    "Expected no Shift markers on the unshifted keyboard octaves");

            context.setScreen(() -> null);
            check(lockKeyMods(context) == GLFW.GLFW_FALSE, "Expected the GUI to restore Caps Lock reporting when closed");
        }
    }

    private static int lockKeyMods(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                GLFW.glfwGetInputMode(client.getWindow().handle(), GLFW.GLFW_LOCK_KEY_MODS));
    }

    private static boolean keyLabelsShown(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientConfig.showKeyLabels());
    }

    private static boolean noteLabelsShown(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientConfig.showNoteLabels());
    }

    private static void openGui(ClientGameTestContext context, IItemInstrument instrument) {
        context.setScreen(() -> new GuiInstrument(Minecraft.getInstance().player, instrument,
                Component.literal("test"), null));
        context.waitForScreen(GuiInstrument.class);
        context.waitTicks(2);
    }

    private static Properties savedConfig() {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(ClientConfig.FILE)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }

    private static int keyboardOctave(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientConfig.keyboardOctave());
    }

    private static int midiOctave(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            MidiHandler handler = MusicClientTests.readField(client.gui.screen(), GuiInstrument.class, "midiHandler");
            return MusicClientTests.<Integer>readField(handler, MidiHandler.class, "currentOctave");
        });
    }

    // Pressing the key holds exactly the given notes, and releasing it lets go even after Shift is let go first.
    static void assertKeyPlays(ClientGameTestContext context, int keyCode, int modifiers, List<Integer> notes) {
        int scanCode = MusicClientTests.scanCode(context, keyCode);
        MusicClientTests.pressKey(context, keyCode, scanCode, modifiers);
        List<Integer> held = pushedNotes(context);
        check(held.equals(notes), "Expected key " + keyCode + " with modifiers " + modifiers
                + " to hold " + notes + " but held " + held);
        MusicClientTests.releaseKey(context, keyCode, scanCode, 0);
        check(pushedNotes(context).isEmpty(), "Expected the note to be released after key " + keyCode + " is released");
    }

    private static List<Integer> pushedNotes(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            boolean[] states = MusicClientTests.readField(client.gui.screen(), GuiInstrument.class, "buttonPushStates");
            List<Integer> pushed = new ArrayList<>();
            for (int noteId = 0; noteId < states.length; noteId++) {
                if (states[noteId]) {
                    pushed.add(noteId);
                }
            }
            return pushed;
        });
    }

    private static BufferedImage captureScreenshot(ClientGameTestContext context, String golden) {
        context.assertScreenshotEquals(TestScreenshotComparisonOptions.of(golden)
                .withAlgorithm(SsimComparisonAlgorithm.withThreshold(SSIM_THRESHOLD))
                .saveWithFileName(golden + "_live")
                .disableCounterPrefix());
        try {
            return ImageIO.read(Path.of("screenshots", golden + "_live.png").toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Converts a GUI-space strip relative to the GUI origin into a screen-pixel {x, y, width, height}.
    private static int[] screenRegion(ClientGameTestContext context, int[] strip) {
        return context.computeOnClient(client -> {
            int scale = client.getWindow().getGuiScale();
            int baseX = MusicClientTests.readField(client.gui.screen(), GuiInstrument.class, "guiBaseX");
            int baseY = MusicClientTests.readField(client.gui.screen(), GuiInstrument.class, "guiBaseY");
            return new int[]{(baseX + strip[0]) * scale, (baseY + strip[1]) * scale, strip[2] * scale, strip[3] * scale};
        });
    }

    private static boolean regionsMatch(BufferedImage a, BufferedImage b, int[] region) {
        int[] pixelsA = a.getRGB(region[0], region[1], region[2], region[3], null, 0, region[2]);
        int[] pixelsB = b.getRGB(region[0], region[1], region[2], region[3], null, 0, region[2]);
        return SsimComparisonAlgorithm.withThreshold(SSIM_THRESHOLD).matchesEqualSize(pixelsA, pixelsB, region[2], region[3]);
    }
}

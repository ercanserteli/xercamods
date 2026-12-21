package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

import static xerca.xercamusic.client.MusicClientTests.*;

/**
 * Client gametest for the rebindable music controls: the sheet and instrument GUIs follow rebound keys and drags, the
 * controls screen binds drags only to mouse buttons and keys only to keys, opens over a GUI without closing it to
 * show only that GUI's controls, the instrument's octave keys are bound apart from the sheet's, the note keys of both
 * GUIs are rebindable with their labels following them, the instrument's note keys past its fourth octave start unbound
 * and play once bound, and the bindings survive a reload of the client config.
 */
@SuppressWarnings("PMD.AvoidAccessibilityAlteration")
public final class MusicControlsClientTest implements FabricClientGameTest {
    private static final List<Bindable> ALL_CONTROLS = Bindable.all();
    private static final List<Bindable> SHEET_ROWS = Stream.concat(MusicControl.SHEET_CONTROLS.stream(), NoteKey.SHEET.stream()).toList();
    private static final List<Bindable> INSTRUMENT_ROWS = Stream.concat(MusicControl.INSTRUMENT_CONTROLS.stream(), NoteKey.INSTRUMENT.stream()).toList();
    private static final int NOTE_REGION_LEFT = 44;
    private static final int NOTE_REGION_TOP = 39;
    private static final int PX_PER_CELL = 3;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);
            context.runOnClient(client -> ClientConfig.resetBindings(ALL_CONTROLS));
            try {
                sheetFollowsReboundControls(context);
                glissandoKeepsItsClicksWhenPanIsRebound(context);
                controlsScreenBindsDragsOnlyToMouseButtons(context);
                sheetEndsHeldKeysForControls(context);
                instrumentOctaveKeysFollowBindings(context);
                sheetNoteKeysFollowBindings(context);
                instrumentNoteKeysFollowBindings(context);
                instrumentUpperOctaveKeysStartUnbound(context);
                bindingsSurviveReload(context);
            } finally {
                context.runOnClient(client -> ClientConfig.resetBindings(ALL_CONTROLS));
            }
        }
    }

    private static void sheetFollowsReboundControls(ClientGameTestContext context) {
        openSheet(context);
        context.runOnClient(client -> {
            ClientConfig.setBinding(MusicControl.EDIT_NOTES, ControlBinding.mouse(InputConstants.MOUSE_BUTTON_RIGHT, 0));
            ClientConfig.setBinding(MusicControl.RECT_SELECT, ControlBinding.mouse(InputConstants.MOUSE_BUTTON_LEFT, 0));
            ClientConfig.setBinding(MusicControl.PAN, ControlBinding.mouse(InputConstants.MOUSE_BUTTON_LEFT, InputConstants.MOD_CONTROL));
            ClientConfig.setBinding(MusicControl.PREVIEW, ControlBinding.key(InputConstants.KEY_K));
        });

        // The left button now selects, so a left drag over empty cells marks a rectangle and places nothing.
        mouseDown(context, gridX(context, 10), gridY(context, 20), InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, gridX(context, 20), gridY(context, 25), InputConstants.MOUSE_BUTTON_LEFT, 30, 15);
        mouseUp(context, gridX(context, 20), gridY(context, 25), InputConstants.MOUSE_BUTTON_LEFT);
        check(context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).notes.isEmpty()),
                "Expected a left drag bound to selection to place no note");
        check(context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            return sheet.rectSelection && sheet.editCursor == 10 && sheet.editCursorEnd == 20;
        }), "Expected the left drag to select beats 10 to 20 as a rectangle");

        // The right button now edits notes, so a right drag places a note and stretches it.
        mouseDown(context, gridX(context, 30), gridY(context, 5), InputConstants.MOUSE_BUTTON_RIGHT);
        mouseDragTo(context, gridX(context, 34), gridY(context, 5), InputConstants.MOUSE_BUTTON_RIGHT, 12, 0);
        mouseUp(context, gridX(context, 34), gridY(context, 5), InputConstants.MOUSE_BUTTON_RIGHT);
        check(context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            return sheet.notes.size() == 1 && sheet.notes.getFirst().time == 30 && sheet.notes.getFirst().length == 4;
        }), "Expected a right drag bound to note editing to place a four beat note at beat 30");

        // Panning needs Ctrl with the left button, so the plain left drag above did not pan and this one does.
        int rowsBefore = context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).noteRowOffset());
        context.getInput().holdControl();
        mouseDown(context, gridX(context, 50), gridY(context, 30), InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, gridX(context, 50), gridY(context, 25), InputConstants.MOUSE_BUTTON_LEFT, 0, -15);
        mouseUp(context, gridX(context, 50), gridY(context, 25), InputConstants.MOUSE_BUTTON_LEFT);
        context.getInput().releaseControl();
        int rowsAfter = context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).noteRowOffset());
        check(rowsAfter == rowsBefore - 5, "Expected a Ctrl+left drag bound to panning to pan five rows, went from "
                + rowsBefore + " to " + rowsAfter);

        // Enter no longer previews, while the key it was moved to does.
        pressKey(context, InputConstants.KEY_RETURN, 0, 0);
        check(!previewing(context), "Expected Enter to stop previewing once preview is bound elsewhere");
        pressKey(context, InputConstants.KEY_K, 0, 0);
        check(previewing(context), "Expected K to preview once preview is bound to it");
        pressKey(context, InputConstants.KEY_K, 0, 0);
        check(!previewing(context), "Expected K to stop the preview it started");

        // The help panel shows the bindings in use.
        check("K".equals(helpKeyText(context, "note.helpPlay1a")), "Expected the help to show preview on K");
        check("Right Drag".equals(helpKeyText(context, "note.helpMouse5a")), "Expected the help to show moving notes with a right drag");
        check("Ctrl + Left Click".equals(helpKeyText(context, "note.helpMouse4a")), "Expected the help to show editing a note with a Ctrl+left click");

        context.runOnClient(client -> ClientConfig.resetBindings(ALL_CONTROLS));
        context.setScreen(() -> null);
    }

    private static void glissandoKeepsItsClicksWhenPanIsRebound(ClientGameTestContext context) {
        openSheet(context);
        context.runOnClient(client -> {
            ClientConfig.setBinding(MusicControl.EDIT_NOTES, ControlBinding.mouse(InputConstants.MOUSE_BUTTON_MIDDLE, 0));
            ClientConfig.setBinding(MusicControl.PAN, ControlBinding.mouse(InputConstants.MOUSE_BUTTON_LEFT, 0));
            ClientConfig.setBinding(MusicControl.CRESCENDO, ControlBinding.mouse(InputConstants.MOUSE_BUTTON_RIGHT, 0));
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            int pitch = sheet.noteFromPixelY(10 * PX_PER_CELL + 1);
            sheet.notes.add(new NoteEvent((byte) pitch, (short) 40, (byte) 64, (byte) 4));
        });
        pressKey(context, InputConstants.KEY_G, 0, 0);
        check(context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).glissandoMode), "Expected G to enter glissando mode");

        // A left click picks the glissando's note even though panning is bound to it.
        clickAt(context, gridX(context, 41), gridY(context, 10), InputConstants.MOUSE_BUTTON_LEFT);
        check(context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).glissandoSourceNote != null),
                "Expected a left click in glissando mode to pick the note rather than pan");

        // A right click finishes it even though a crescendo drag is bound to it.
        clickAt(context, gridX(context, 41), gridY(context, 20), InputConstants.MOUSE_BUTTON_RIGHT);
        check(context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            return !sheet.glissandoMode && sheet.volumeMarkers.isEmpty();
        }), "Expected a right click to finish glissando mode without placing a marker");

        context.runOnClient(client -> ClientConfig.resetBindings(ALL_CONTROLS));
        context.setScreen(() -> null);
    }

    private static void controlsScreenBindsDragsOnlyToMouseButtons(ClientGameTestContext context) {
        openSheet(context);
        GuiMusicSheet sheet = sheet(context);
        context.runOnClient(client -> {
            sheet.notes.add(new NoteEvent((byte) 50, (short) 3, (byte) 64, (byte) 1));
            sheet.setSliderPos(100);
        });
        context.runOnClient(client -> MusicClientTests.<Button>readField(sheet, GuiMusicSheet.class, "buttonControls")
                .onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)));
        context.waitForScreen(MusicControlsScreen.class);
        check(controlsOpen(context, sheet), "Expected the sheet to stay open beneath the controls screen");
        check(rows(context).equals(SHEET_ROWS), "Expected the sheet's controls screen to list every sheet control and note key");

        // A drag ignores keys while it waits, then takes the mouse button with the modifiers held.
        pressChangeButton(context, MusicControl.PAN);
        pressKey(context, InputConstants.KEY_K, 0, 0);
        check(binding(context, MusicControl.PAN).equals(MusicControl.PAN.defaultBinding()), "Expected a key not to bind a drag");
        check(selected(context) == MusicControl.PAN, "Expected the drag to keep waiting after a key");
        context.getInput().holdShift();
        clickControls(context, InputConstants.MOUSE_BUTTON_RIGHT);
        context.getInput().releaseShift();
        check(binding(context, MusicControl.PAN).equals(ControlBinding.mouse(InputConstants.MOUSE_BUTTON_RIGHT, InputConstants.MOD_SHIFT)),
                "Expected a Shift+right click to bind the drag, got " + binding(context, MusicControl.PAN).serialize());
        check(changeButtonText(context, MusicControl.PAN).startsWith("[ "),
                "Expected the drag to show it shares Shift+right with range selection");

        // A key control takes no mouse button, and waits past a lone modifier for the key pressed with it.
        pressChangeButton(context, MusicControl.COPY);
        clickControls(context, InputConstants.MOUSE_BUTTON_LEFT);
        check(binding(context, MusicControl.COPY).equals(MusicControl.COPY.defaultBinding()), "Expected a click not to bind a key control");
        check(selected(context) == null, "Expected a click to stop waiting for a key");
        pressChangeButton(context, MusicControl.COPY);
        pressKey(context, InputConstants.KEY_LCONTROL, 0, InputConstants.MOD_CONTROL);
        check(selected(context) == MusicControl.COPY, "Expected a lone modifier to keep the key control waiting");
        pressKey(context, InputConstants.KEY_K, 0, InputConstants.MOD_CONTROL);
        check(binding(context, MusicControl.COPY).equals(ControlBinding.key(InputConstants.KEY_K, InputConstants.MOD_CONTROL)),
                "Expected Ctrl+K to bind copying");

        // Minecraft takes the fullscreen and screenshot keys before any screen, so a held one's repeats bind nothing either.
        pressChangeButton(context, MusicControl.PREVIEW);
        repeatKey(context, InputConstants.KEY_F11, 0, 0);
        repeatKey(context, InputConstants.KEY_F2, 0, 0);
        check(selected(context) == MusicControl.PREVIEW && binding(context, MusicControl.PREVIEW).equals(MusicControl.PREVIEW.defaultBinding()),
                "Expected the fullscreen and screenshot keys not to bind");
        clickControls(context, InputConstants.MOUSE_BUTTON_LEFT);

        // Escape unbinds, and the reset buttons bring back the defaults.
        pressChangeButton(context, MusicControl.GLISSANDO);
        pressKey(context, InputConstants.KEY_ESCAPE, 0, 0);
        check(binding(context, MusicControl.GLISSANDO).isUnbound(), "Expected Escape to unbind the waiting control");
        check(context.computeOnClient(client -> client.gui.screen() instanceof MusicControlsScreen), "Expected Escape not to close the screen while waiting");
        context.clickScreenButton("controls.resetAll");
        check(context.computeOnClient(client -> {
            for (MusicControl control : MusicControl.values()) {
                if (!control.binding().equals(control.defaultBinding())) {
                    return false;
                }
            }
            return true;
        }), "Expected Reset All to restore every default");

        // Done returns to the same sheet, which was never saved and closed.
        context.clickScreenButton("gui.done");
        context.waitForScreen(GuiMusicSheet.class);
        check(context.computeOnClient(client -> client.gui.screen() == sheet), "Expected Done to return to the sheet it opened over");
        check(!controlsOpen(context, sheet), "Expected the sheet to know the controls screen closed");
        check(context.computeOnClient(client -> sheet.notes.size() == 1), "Expected the sheet to keep its unsaved note");
        check(context.computeOnClient(client -> sheet.sliderPosition == 100
                        && MusicClientTests.<BetterSlider>readField(sheet, GuiMusicSheet.class, "sliderTime").getValue() > 0),
                "Expected the sheet and its timeline slider to stay scrolled to beat 100");
        context.setScreen(() -> null);
    }

    private static void sheetEndsHeldKeysForControls(ClientGameTestContext context) {
        openSheet(context);
        GuiMusicSheet sheet = sheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet.setCurrentOctave(2);
            sheet.recording = true;
        });

        // A key held as recording stops is let go over the controls screen, so the sheet ends its note on opening it.
        pressNoteKey(context, 0, 0);
        check(sheetHeldNotes(context, sheet) == 1, "Expected the note key to sound while recording");
        context.runOnClient(client -> {
            sheet.stopRecording();
            sheet.openControls();
        });
        context.waitForScreen(MusicControlsScreen.class);
        check(sheetHeldNotes(context, sheet) == 0, "Expected opening the controls screen to end the held key's note");

        // The key's next press sounds again rather than being taken for the press the sheet missed the release of.
        context.clickScreenButton("gui.done");
        context.waitForScreen(GuiMusicSheet.class);
        context.runOnClient(client -> sheet.recording = true);
        pressNoteKey(context, 0, 0);
        check(sheetHeldNotes(context, sheet) == 1, "Expected the key's first press after the controls screen to sound");
        releaseNoteKey(context, 0, 0);
        context.runOnClient(client -> sheet.stopRecording());
        context.setScreen(() -> null);
    }

    private static int sheetHeldNotes(ClientGameTestContext context, GuiMusicSheet sheet) {
        return context.computeOnClient(client -> {
            boolean[] states = readField(sheet, GuiMusicSheet.class, "buttonPushStates");
            int held = 0;
            for (boolean state : states) {
                held += state ? 1 : 0;
            }
            return held;
        });
    }

    private static void instrumentOctaveKeysFollowBindings(ClientGameTestContext context) {
        IItemInstrument instrument = (IItemInstrument) Items.GUITAR;
        context.runOnClient(client -> {
            ClientConfig.setKeyboardOctave(0);
            ClientConfig.setBinding(MusicControl.INSTRUMENT_OCTAVE_UP, ControlBinding.key(InputConstants.KEY_K));
            ClientConfig.setBinding(MusicControl.OCTAVE_DOWN, ControlBinding.key(InputConstants.KEY_J));
            ClientConfig.setBinding(MusicControl.PREVIEW, ControlBinding.key(InputConstants.KEY_K));
        });

        // The instrument and sheet octave keys are bound apart, so moving one leaves the other on its key.
        check(context.computeOnClient(client -> MusicControl.forKey(InputConstants.KEY_S, 0, 0) == MusicControl.OCTAVE_UP),
                "Expected S to still raise the sheet's octave once the instrument's octave up moves to K");
        check(context.computeOnClient(client -> MusicControl.forKey(InputConstants.KEY_A, 0, 0) == null),
                "Expected the sheet to ignore A once its octave down moves to J, though the instrument keeps A");
        context.setScreen(() -> new GuiInstrument(Minecraft.getInstance().player, instrument, Component.literal("test"), null));
        context.waitForScreen(GuiInstrument.class);
        context.waitTicks(2);
        GuiInstrument instrumentScreen = context.computeOnClient(client -> (GuiInstrument) client.gui.screen());

        pressKey(context, InputConstants.KEY_S, 0, 0);
        check(keyboardOctave(context) == 0, "Expected S to leave the octave once octave up is bound elsewhere");
        pressKey(context, InputConstants.KEY_K, 0, 0);
        check(keyboardOctave(context) == 1, "Expected K to raise the octave once octave up is bound to it");
        pressKey(context, InputConstants.KEY_J, 0, 0);
        check(keyboardOctave(context) == 1, "Expected the sheet's octave down key to leave the instrument's octave");
        pressKey(context, InputConstants.KEY_A, 0, 0);
        check(keyboardOctave(context) == 0, "Expected A to still lower the instrument's octave");

        // The instrument GUI keeps its settings while the controls screen is over it, and restores them once it goes.
        context.clickScreenButton("note.controls.title");
        context.waitForScreen(MusicControlsScreen.class);
        check(!midiClosed(context, instrumentScreen), "Expected the instrument GUI to stay open beneath the controls screen");

        // It lists only the instrument's keys, marks keys shared among them but not with the sheet, and resets only what it lists.
        check(rows(context).equals(INSTRUMENT_ROWS), "Expected the instrument's controls screen to list only its octave and note keys");
        check(!changeButtonText(context, MusicControl.INSTRUMENT_OCTAVE_UP).startsWith("[ "),
                "Expected octave up not to clash with the sheet's preview on K");
        pressChangeButton(context, MusicControl.INSTRUMENT_OCTAVE_DOWN);
        pressKey(context, InputConstants.KEY_K, 0, 0);
        check(changeButtonText(context, MusicControl.INSTRUMENT_OCTAVE_UP).startsWith("[ ")
                && changeButtonText(context, MusicControl.INSTRUMENT_OCTAVE_DOWN).startsWith("[ "), "Expected both octave keys to show they share K");
        NoteKey noteKey = NoteKey.INSTRUMENT.get(2);
        pressChangeButton(context, noteKey);
        pressKey(context, InputConstants.KEY_K, 0, 0);
        check(binding(context, noteKey).equals(ControlBinding.key(InputConstants.KEY_K)), "Expected the screen to bind a note key");
        check(changeButtonText(context, noteKey).startsWith("[ "), "Expected the note key to show it shares K with the octave keys");
        context.clickScreenButton("controls.resetAll");
        check(binding(context, noteKey).equals(noteKey.defaultBinding()), "Expected Reset All to restore the note key");
        check(binding(context, MusicControl.INSTRUMENT_OCTAVE_UP).equals(MusicControl.INSTRUMENT_OCTAVE_UP.defaultBinding())
                        && binding(context, MusicControl.INSTRUMENT_OCTAVE_DOWN).equals(MusicControl.INSTRUMENT_OCTAVE_DOWN.defaultBinding()),
                "Expected Reset All to restore the instrument's octave keys");
        check(binding(context, MusicControl.PREVIEW).equals(ControlBinding.key(InputConstants.KEY_K))
                        && binding(context, MusicControl.OCTAVE_DOWN).equals(ControlBinding.key(InputConstants.KEY_J)),
                "Expected Reset All to leave the sheet's keys alone");
        context.setScreen(() -> null);
        check(midiClosed(context, instrumentScreen), "Expected closing over the controls screen to close the instrument GUI too");
        context.runOnClient(client -> ClientConfig.resetBindings(ALL_CONTROLS));
    }

    private static void sheetNoteKeysFollowBindings(ClientGameTestContext context) {
        context.runOnClient(client -> ClientConfig.setBinding(NoteKey.SHEET.getFirst(), ControlBinding.key(InputConstants.KEY_Z)));
        openSheet(context);
        GuiMusicSheet sheet = sheet(context);
        context.runOnClient(client -> GuiMusicSheet.setCurrentOctave(2));

        // The first note key moved from Q to Z, and takes no modifiers it was not bound with.
        pressNoteKey(context, 0, 0);
        check(context.computeOnClient(client -> sheet.notes.isEmpty()), "Expected Q to type no note once its note key moves to Z");
        int keyCode = keyCode(context, InputConstants.KEY_Z);
        pressKey(context, InputConstants.KEY_Z, keyCode, InputConstants.MOD_SHIFT);
        check(context.computeOnClient(client -> sheet.notes.isEmpty()), "Expected Shift+Z to type no note");
        pressKey(context, InputConstants.KEY_Z, keyCode, 0);
        releaseKey(context, InputConstants.KEY_Z, keyCode, 0);
        check(context.computeOnClient(client -> sheet.notes.size() == 1 && sheet.notes.getFirst().note == IItemInstrument.MIN_NOTE + 24),
                "Expected Z to type the lowest note of the octave");
        // Rebound note keys are each listed in the help, while the defaults read as a range.
        StringBuilder listed = new StringBuilder(keyName(context, InputConstants.KEY_Z));
        for (int scanCode : new int[]{InputConstants.KEY_W, InputConstants.KEY_E, InputConstants.KEY_R, InputConstants.KEY_T, InputConstants.KEY_Y, InputConstants.KEY_U,
                InputConstants.KEY_I, InputConstants.KEY_O, InputConstants.KEY_P, InputConstants.KEY_LBRACKET, InputConstants.KEY_RBRACKET}) {
            listed.append(' ').append(keyName(context, scanCode));
        }
        check(listed.toString().equals(helpKeyText(context, "note.helpPlay3a")),
                "Expected the help to list each note key, got " + helpKeyText(context, "note.helpPlay3a"));
        context.runOnClient(client -> ClientConfig.resetBindings(ALL_CONTROLS));
        String range = keyName(context, InputConstants.KEY_Q) + "-" + keyName(context, InputConstants.KEY_RBRACKET);
        check(range.equals(helpKeyText(context, "note.helpPlay3a")), "Expected the help to show the default note keys as a range, got "
                + helpKeyText(context, "note.helpPlay3a"));

        context.setScreen(() -> null);
    }

    private static void instrumentNoteKeysFollowBindings(ClientGameTestContext context) {
        IItemInstrument instrument = (IItemInstrument) Items.GUITAR;
        int firstNoteId = 12 * (instrument.getMaxOctave() - 3);
        ControlBinding altF5 = ControlBinding.key(InputConstants.KEY_F5, InputConstants.MOD_ALT);
        ControlBinding ctrlK = ControlBinding.key(InputConstants.KEY_K, InputConstants.MOD_CONTROL);
        context.runOnClient(client -> {
            ClientConfig.setKeyboardOctave(instrument.getMaxOctave() - 3);
            ClientConfig.setBinding(NoteKey.INSTRUMENT.getFirst(), altF5);
            ClientConfig.setBinding(NoteKey.INSTRUMENT.get(1), ctrlK);
        });
        context.setScreen(() -> new GuiInstrument(Minecraft.getInstance().player, instrument, Component.literal("test"), null));
        context.waitForScreen(GuiInstrument.class);
        context.waitTicks(2);

        // Rebound notes play from their new keys with exactly their modifiers, and the old keys play nothing.
        InstrumentGuiClientTest.assertKeyPlays(context, InputConstants.KEY_F5, InputConstants.MOD_ALT, List.of(firstNoteId));
        InstrumentGuiClientTest.assertKeyPlays(context, InputConstants.KEY_F5, 0, List.of());
        InstrumentGuiClientTest.assertKeyPlays(context, InputConstants.KEY_1, 0, List.of());
        InstrumentGuiClientTest.assertKeyPlays(context, InputConstants.KEY_K, InputConstants.MOD_CONTROL, List.of(firstNoteId + 1));
        InstrumentGuiClientTest.assertKeyPlays(context, InputConstants.KEY_2, InputConstants.MOD_SHIFT, List.of(firstNoteId + 25));

        // Labels cut long names to a first letter over an ellipsis and mark each modifier, and hovering spells out the cut names and Ctrl and Alt.
        GuiInstrument gui = context.computeOnClient(client -> (GuiInstrument) client.gui.screen());
        ControlBinding shiftOne = NoteKey.INSTRUMENT.get(24).binding();
        ControlBinding everything = ControlBinding.key(InputConstants.KEY_F5, InputConstants.MOD_SHIFT | InputConstants.MOD_CONTROL | InputConstants.MOD_ALT);
        check(context.computeOnClient(client -> gui.keyLabel(altF5)).equals(List.of("F", "...", "◇")), "Expected Alt+F5 to read F, an ellipsis and the Alt marker");
        check(context.computeOnClient(client -> gui.keyLabel(ctrlK)).equals(List.of(keyName(context, InputConstants.KEY_K), "^")),
                "Expected Ctrl+K to read K and the Ctrl marker");
        check(context.computeOnClient(client -> gui.keyLabel(shiftOne)).equals(List.of(keyName(context, InputConstants.KEY_1), "△")),
                "Expected Shift+1 to read 1 and the Shift marker");
        check(context.computeOnClient(client -> gui.keyLabel(everything)).equals(List.of("F", "...", "△", "^", "◇")),
                "Expected the markers to follow the ellipsis in the order Shift, Ctrl, Alt");
        check("Alt + F5".equals(context.computeOnClient(client -> tooltipText(gui, altF5))), "Expected the shortened key's tooltip to spell it out");
        check(("Ctrl + " + keyName(context, InputConstants.KEY_K)).equals(context.computeOnClient(client -> tooltipText(gui, ctrlK))),
                "Expected a Ctrl key's tooltip to spell it out");
        check(context.computeOnClient(client -> gui.keyTooltip(shiftOne) == null), "Expected no tooltip on a key its label already spells out");

        context.setScreen(() -> null);
        context.runOnClient(client -> ClientConfig.resetBindings(ALL_CONTROLS));
    }

    private static void instrumentUpperOctaveKeysStartUnbound(ClientGameTestContext context) {
        IItemInstrument instrument = (IItemInstrument) Items.SMALL_MUSIC_BOX;
        NoteKey topKey = NoteKey.INSTRUMENT.getLast();
        check(NoteKey.INSTRUMENT.size() == IItemInstrument.TOTAL_NOTES, "Expected an instrument note key for each note of the eight octaves");
        check(NoteKey.INSTRUMENT.stream().allMatch(key -> key.defaultBinding().isUnbound() == key.semitone() >= 4 * NoteKey.OCTAVE),
                "Expected exactly the keys past the fourth octave to start unbound");
        check("Note keys, octave +7".equals(context.computeOnClient(client -> topKey.category().getString())),
                "Expected the last note key to be listed under octave +7");
        check(context.computeOnClient(client -> NoteKey.anyBound(NoteKey.INSTRUMENT, 3) && !NoteKey.anyBound(NoteKey.INSTRUMENT, 4)),
                "Expected only the first four octaves to be highlighted by default");
        context.runOnClient(client -> ClientConfig.setKeyboardOctave(0));
        context.setScreen(() -> new GuiInstrument(Minecraft.getInstance().player, instrument, Component.literal("test"), null));
        context.waitForScreen(GuiInstrument.class);
        context.waitTicks(2);

        // The unbound keys share no key with one another, and binding one makes it play the note eight octaves up.
        context.clickScreenButton("note.controls.title");
        context.waitForScreen(MusicControlsScreen.class);
        check(!changeButtonText(context, topKey).startsWith("[ "), "Expected the unbound note keys not to show as sharing a key");
        pressChangeButton(context, topKey);
        pressKey(context, InputConstants.KEY_F6, 0, 0);
        check(binding(context, topKey).equals(ControlBinding.key(InputConstants.KEY_F6)), "Expected the screen to bind the last note key");
        context.clickScreenButton("gui.done");
        context.waitForScreen(GuiInstrument.class);
        InstrumentGuiClientTest.assertKeyPlays(context, InputConstants.KEY_F6, 0, List.of(IItemInstrument.TOTAL_NOTES - 1));
        check(context.computeOnClient(client -> NoteKey.anyBound(NoteKey.INSTRUMENT, 7)), "Expected the octave with a bound key to be highlighted");

        context.setScreen(() -> null);
        context.runOnClient(client -> ClientConfig.resetBindings(ALL_CONTROLS));
    }

    // Printable keys are named by the current layout, so the expected names are read from it too
    private static String keyName(ClientGameTestContext context, int scanCode) {
        return context.computeOnClient(client -> ControlBinding.key(scanCode).keyName().getString());
    }

    private static @Nullable String tooltipText(GuiInstrument gui, ControlBinding binding) {
        Component tooltip = gui.keyTooltip(binding);
        return tooltip == null ? null : tooltip.getString();
    }

    private static void bindingsSurviveReload(ClientGameTestContext context) {
        ControlBinding copy = ControlBinding.key(InputConstants.KEY_K, InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT);
        context.runOnClient(client -> {
            ClientConfig.setBinding(MusicControl.COPY, copy);
            ClientConfig.setBinding(MusicControl.CRESCENDO, ControlBinding.mouse(InputConstants.MOUSE_BUTTON_MIDDLE, InputConstants.MOD_ALT));
        });
        Properties saved = readConfig();
        check("ctrl+shift+key.keyboard.k".equals(saved.getProperty("control.copy")),
                "Expected copying to be saved as Ctrl+Shift+K, got " + saved.getProperty("control.copy"));
        check("alt+key.mouse.middle".equals(saved.getProperty("control.crescendo")),
                "Expected the saved middle-button binding to keep its existing name");
        check(!saved.containsKey("control.paste"), "Expected default bindings to stay out of the config");

        // Inputs a control cannot take or that do not parse are ignored, so those controls load their defaults.
        saved.setProperty("control.pan", "key.keyboard.k");
        saved.setProperty("control.undo", "ctrl+key.keyboard.nonsense");
        saved.setProperty("control.redo", "ctrl+key.keyboard");
        saved.setProperty("control.copy_note", "key.mouse.0");
        saved.setProperty("control.instrument_note_5", "alt+key.keyboard.f5");
        saved.setProperty("control.sheet_note_3", "key.mouse.1");
        writeConfig(saved);
        context.runOnClient(client -> ClientConfig.load());
        check(binding(context, MusicControl.COPY).equals(copy), "Expected the copy binding to survive a reload");
        check(binding(context, MusicControl.CRESCENDO).equals(ControlBinding.mouse(InputConstants.MOUSE_BUTTON_MIDDLE, InputConstants.MOD_ALT)),
                "Expected the crescendo drag to survive a reload");
        check(binding(context, MusicControl.PAN).equals(MusicControl.PAN.defaultBinding()), "Expected a drag saved on a key to be ignored");
        check(binding(context, MusicControl.UNDO).equals(MusicControl.UNDO.defaultBinding()), "Expected an unknown key to be ignored");
        check(binding(context, MusicControl.REDO).equals(MusicControl.REDO.defaultBinding()), "Expected a key name without its code to be ignored");
        check(binding(context, MusicControl.COPY_NOTE).equals(MusicControl.COPY_NOTE.defaultBinding()), "Expected an invalid mouse button to be ignored");
        check(binding(context, NoteKey.INSTRUMENT.get(5)).equals(ControlBinding.key(InputConstants.KEY_F5, InputConstants.MOD_ALT)),
                "Expected an instrument note key to survive a reload");
        check(binding(context, NoteKey.SHEET.get(3)).equals(NoteKey.SHEET.get(3).defaultBinding()), "Expected a note key saved on a mouse button to be ignored");
    }

    private static void openSheet(ClientGameTestContext context) {
        context.setScreen(() -> new GuiMusicSheet(Minecraft.getInstance().player,
                new ItemStack(Items.MUSIC_SHEET), Component.literal("test")));
        context.waitForScreen(GuiMusicSheet.class);
        // Drags only move things once the sheet has been open for ten ticks
        context.waitTicks(12);
    }

    private static GuiMusicSheet sheet(ClientGameTestContext context) {
        return context.computeOnClient(client -> (GuiMusicSheet) client.gui.screen());
    }

    private static boolean previewing(ClientGameTestContext context) {
        return context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).previewing);
    }

    private static int keyboardOctave(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientConfig.keyboardOctave());
    }

    private static boolean controlsOpen(ClientGameTestContext context, GuiMusicSheet sheet) {
        return context.computeOnClient(client -> MusicClientTests.<Boolean>readField(sheet, GuiMusicSheet.class, "controlsOpen"));
    }

    private static @Nullable Bindable selected(ClientGameTestContext context) {
        return context.computeOnClient(client -> ((MusicControlsScreen) client.gui.screen()).selected);
    }

    private static double gridX(ClientGameTestContext context, int beat) {
        return context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).noteImageLeftX)
                + NOTE_REGION_LEFT + beat * PX_PER_CELL + 1;
    }

    private static double gridY(ClientGameTestContext context, int row) {
        return context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).noteImageY)
                + NOTE_REGION_TOP + row * PX_PER_CELL + 1;
    }

    private static ControlBinding binding(ClientGameTestContext context, Bindable control) {
        return context.computeOnClient(client -> control.binding());
    }

    // Set once the instrument GUI really closes, rather than only hiding beneath the controls screen
    private static boolean midiClosed(ClientGameTestContext context, GuiInstrument instrument) {
        return context.computeOnClient(client -> MusicClientTests.<Boolean>readField(
                readField(instrument, GuiInstrument.class, "midiHandler"), MidiHandler.class, "closed"));
    }

    private static void clickControls(ClientGameTestContext context, int button) {
        context.runOnClient(client -> client.gui.screen().mouseClicked(new MouseButtonEvent(5, 5, new MouseButtonInfo(button, 0)), false));
        context.waitTick();
    }

    private static void pressChangeButton(ClientGameTestContext context, Bindable control) {
        context.runOnClient(client -> changeButton(client.gui.screen(), control).onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)));
        context.waitTick();
    }

    private static String changeButtonText(ClientGameTestContext context, Bindable control) {
        return context.computeOnClient(client -> changeButton(client.gui.screen(), control).getMessage().getString());
    }

    private static Button changeButton(GuiEventListener screen, Bindable control) {
        for (Object entry : controlEntries(screen)) {
            if (readField(entry, entry.getClass(), "control") == control) {
                return readField(entry, entry.getClass(), "changeButton");
            }
        }
        throw new AssertionError("No row for " + control);
    }

    private static List<Bindable> rows(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            List<Bindable> rows = new ArrayList<>();
            for (Object entry : controlEntries(client.gui.screen())) {
                rows.add(readField(entry, entry.getClass(), "control"));
            }
            return rows;
        });
    }

    private static List<Object> controlEntries(GuiEventListener screen) {
        List<Object> entries = new ArrayList<>();
        for (GuiEventListener child : ((MusicControlsScreen) screen).children()) {
            if (child instanceof ContainerObjectSelectionList<?> list) {
                for (Object entry : list.children()) {
                    if ("ControlEntry".equals(entry.getClass().getSimpleName())) {
                        entries.add(entry);
                    }
                }
            }
        }
        return entries;
    }

    @SuppressWarnings("RethrowReflectiveOperationExceptionAsLinkageError")
    private static String helpKeyText(ClientGameTestContext context, String key) {
        return context.computeOnClient(client -> {
            try {
                Method method = GuiMusicSheet.class.getDeclaredMethod("helpKeyText", String.class);
                method.setAccessible(true);
                return (String) method.invoke(null, key);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("Could not read the help text of " + key, e);
            }
        });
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

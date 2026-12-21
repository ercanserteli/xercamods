package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import xerca.xercamusic.common.MusicClipboard;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.VolumeMarker;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import static xerca.xercamusic.client.MusicClientTests.*;

/**
 * Client gametest for editing a selection in {@link GuiMusicSheet}: the edit button on a selection's top right corner,
 * whose box sets the volume, pitch and vibrato of every selected note at once, and the move handle on a rectangular
 * selection's top edge, which drags the selected notes.
 */
public final class MusicSheetSelectionClientTest implements FabricClientGameTest {
    private static final int SIZE = GuiMusicSheet.SELECTION_BUTTON_SIZE;
    // At the default zoom and view: 3 px per beat and per note row, with pitches 33 to 80 visible.
    private static final int PX_PER_CELL = 3;
    private static final int BUTTON_BACKGROUND = 0x555555;
    private static final byte VOLUME = 40;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);

            context.setScreen(() -> new GuiMusicSheet(Minecraft.getInstance().player,
                    new ItemStack(Items.MUSIC_SHEET), Component.literal("test")));
            context.waitForScreen(GuiMusicSheet.class);
            // The note grid ignores drags until the GUI has ticked 10 times.
            context.waitTicks(12);
            moveCursorTo(context, 0, 0);

            assertButtonPlacement(context);
            assertRightDragFollowsCursorOutsideGrid(context);
            assertSelectedNotesOutlinedGreen(context);
            assertOctaveShiftUsesSelectionRules(context);
            assertOctaveShiftKeepsMarkersInRange(context);
            assertCopyTakesSelectedMarkersOnly(context);
            assertCopyAtLoneCursorTakesWholeChord(context);
            assertEditBoxAppliesChanges(context);
            assertEditBoxLeavesNotesWhenNothingIsApplied(context);
            assertSelectionKeysCloseEditBox(context);
            assertRemoveVibrato(context);
            assertPitchShiftClampsAndKeepsShiftedNotes(context);
            assertMoveHandleDragsNotes(context);
            assertKeyEndsSelectionDrag(context);
            assertDragsStopAtGridEdges(context);
            assertRightPressAtGridEdgeAnchorsOnVisibleBeat(context);
            assertRightPressOnEditButtonKeepsSelection(context);

            context.setScreen(() -> null);
        }
    }

    private static void assertButtonPlacement(ClientGameTestContext context) {
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.layoutSelectionButtons();
            check(!edit(sheet).isVisible() && !move(sheet).isVisible(), "Expected no selection buttons without a selection");
        });

        // A shift + right drag selects every pitch, so the edit button sits inside the grid's top edge.
        int[] origin = layout(context);
        double gridY = origin[1] + GuiMusicSheet.NOTE_REGION_TOP + 60;
        context.getInput().holdShift();
        mouseDown(context, beatX(origin, 10), gridY, InputConstants.MOUSE_BUTTON_RIGHT);
        mouseDragTo(context, beatX(origin, 20), gridY, InputConstants.MOUSE_BUTTON_RIGHT, 30, 0);
        mouseUp(context, beatX(origin, 20), gridY, InputConstants.MOUSE_BUTTON_RIGHT);
        context.getInput().releaseShift();
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            check(sheet.editCursor == 10 && sheet.editCursorEnd == 20 && !sheet.rectSelection,
                    "Expected a shift + right drag to select beats 10 to 20, got " + sheet.editCursor + " to " + sheet.editCursorEnd);
            sheet.layoutSelectionButtons();
            AbstractWidget edit = edit(sheet);
            check(edit.isVisible() && !move(sheet).isVisible(), "Expected only the edit button on a plain selection");
            check(edit.getY() == gridTop(sheet), "Expected the edit button on the grid's top edge, got y " + edit.getY());
            check(edit.getX() + SIZE == selectionRight(sheet), "Expected the edit button's right edge on the selection's");
        });

        // A plain right drag selects a rectangle, with both buttons resting on its top edge.
        int[] rows = context.computeOnClient(client -> new int[]{sheet(client).noteCenterY(60), sheet(client).noteCenterY(55)});
        mouseDown(context, beatX(origin, 10), rows[0], InputConstants.MOUSE_BUTTON_RIGHT);
        mouseDragTo(context, beatX(origin, 30), rows[1], InputConstants.MOUSE_BUTTON_RIGHT, 60, rows[1] - rows[0]);
        mouseUp(context, beatX(origin, 30), rows[1], InputConstants.MOUSE_BUTTON_RIGHT);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            check(sheet.rectSelection && sheet.rectSelectNoteTop == 60 && sheet.rectSelectNoteBottom == 55,
                    "Expected a plain right drag to select pitches 55 to 60");
            sheet.layoutSelectionButtons();
            AbstractWidget edit = edit(sheet);
            AbstractWidget move = move(sheet);
            check(edit.isVisible() && move.isVisible(), "Expected the edit button and the move handle on a rectangular selection");
            check(move.getY() + SIZE == sheet.noteToPixelY(60) && edit.getY() == move.getY(),
                    "Expected both buttons right above the rectangle's top edge");
            check(edit.getX() + SIZE == selectionRight(sheet), "Expected the edit button's right edge on the rectangle's");
            check(move.getX() == (selectionLeft(sheet) + selectionRight(sheet) - SIZE) / 2,
                    "Expected the move handle centred on the rectangle's top edge");
        });
        assertButtonsDrawn(context);

        // Parts of the selection out of view snap the buttons to the grid's edges, and they never overlap.
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.editCursorEnd = 200;
            sheet.rectSelectNoteTop = 100;
            sheet.layoutSelectionButtons();
            check(edit(sheet).getX() + SIZE == gridRight(sheet), "Expected the edit button at the grid's right edge");
            check(edit(sheet).getY() == gridTop(sheet), "Expected the buttons at the grid's top edge");
            assertInGridWithoutOverlap(sheet, "a selection past the right and top edges");

            sheet.editCursorEnd = 20;
            sheet.rectSelectNoteTop = 40;
            sheet.rectSelectNoteBottom = 21;
            sheet.setNoteRowOffset(30);
            sheet.layoutSelectionButtons();
            check(edit(sheet).getY() + SIZE == gridBottom(sheet), "Expected the buttons at the grid's bottom edge");
            assertInGridWithoutOverlap(sheet, "a selection below the grid");

            sheet.setNoteRowOffset(12);
            sheet.rectSelectNoteTop = 60;
            sheet.rectSelectNoteBottom = 55;
            sheet.setSliderPos(300);
            sheet.layoutSelectionButtons();
            check(move(sheet).getX() == gridLeft(sheet), "Expected the move handle at the grid's left edge");
            assertInGridWithoutOverlap(sheet, "a selection left of the grid");

            sheet.setSliderPos(0);
            sheet.editCursorEnd = 11;
            sheet.layoutSelectionButtons();
            assertInGridWithoutOverlap(sheet, "a two beat selection");
            sheet.editCursorEnd = 20;
        });
    }

    // Outside the grid a right drag keeps following the cursor on the axis still in view, held to the visible beats and pitches.
    private static void assertRightDragFollowsCursorOutsideGrid(ClientGameTestContext context) {
        int[] view = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.setSliderPos(0);
            sheet.setNoteRowOffset(12);
            int lowest = sheet.lowestVisibleNote();
            return new int[]{gridLeft(sheet), gridRight(sheet), gridTop(sheet), gridBottom(sheet), sheet.noteCenterY(60), sheet.noteCenterY(55),
                    lowest, lowest + sheet.visibleNoteRows() - 1, sheet.beatsInScreen() - 1};
        });
        int[] origin = layout(context);
        mouseDown(context, beatX(origin, 10), view[4], InputConstants.MOUSE_BUTTON_RIGHT);
        mouseDragTo(context, view[1] + 30, view[5], InputConstants.MOUSE_BUTTON_RIGHT, 30, 0);
        check(selection(context).equals("10-" + view[8] + " 55-60"),
                "Expected a drag past the right edge to stop at the last visible beat and keep following the pitch, got " + selection(context));
        mouseDragTo(context, beatX(origin, 40), view[2] - 20, InputConstants.MOUSE_BUTTON_RIGHT, 0, -20);
        check(selection(context).equals("10-40 60-" + view[7]),
                "Expected a drag above the grid to stop at the top visible pitch and keep following the beat, got " + selection(context));
        mouseDragTo(context, view[0] - 50, view[3] + 30, InputConstants.MOUSE_BUTTON_RIGHT, -50, 30);
        mouseUp(context, view[0] - 50, view[3] + 30, InputConstants.MOUSE_BUTTON_RIGHT);
        check(selection(context).equals("0-10 " + view[6] + "-60"),
                "Expected a drag past the bottom left corner to stop at the first visible beat and the lowest visible pitch, got " + selection(context));

        // A right drag that starts outside the grid leaves the selection alone, even once it crosses into the grid.
        String before = selection(context);
        mouseDown(context, origin[0] + 5, view[4], InputConstants.MOUSE_BUTTON_RIGHT);
        mouseDragTo(context, beatX(origin, 50), view[5], InputConstants.MOUSE_BUTTON_RIGHT, 50, 0);
        mouseDragTo(context, view[1] + 30, view[5], InputConstants.MOUSE_BUTTON_RIGHT, 30, 0);
        mouseUp(context, view[1] + 30, view[5], InputConstants.MOUSE_BUTTON_RIGHT);
        check(selection(context).equals(before), "Expected a right drag from outside the grid to leave the selection " + before + ", got " + selection(context));
    }

    // The selected beats and, for a rectangle, pitches as "start-end bottom-top"
    private static String selection(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            String beats = sheet.editCursor + "-" + sheet.editCursorEnd;
            return sheet.rectSelection ? beats + " " + sheet.rectSelectNoteBottom + "-" + sheet.rectSelectNoteTop : beats;
        });
    }

    private static void assertInGridWithoutOverlap(GuiMusicSheet sheet, String situation) {
        for (AbstractWidget button : new AbstractWidget[]{edit(sheet), move(sheet)}) {
            check(button.getX() >= gridLeft(sheet) && button.getX() + SIZE <= gridRight(sheet)
                            && button.getY() >= gridTop(sheet) && button.getY() + SIZE <= gridBottom(sheet),
                    "Expected the selection buttons inside the grid for " + situation);
        }
        check(edit(sheet).getX() > move(sheet).getX() + SIZE, "Expected the edit button right of the move handle for " + situation);
    }

    private static void assertButtonsDrawn(ClientGameTestContext context) {
        int[] buttons = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            return new int[]{edit(sheet).getX(), edit(sheet).getY(), move(sheet).getX(), move(sheet).getY(),
                    client.getWindow().getGuiScale()};
        });
        context.waitTicks(2);
        BufferedImage image = readScreenshot(context.takeScreenshot("selection_buttons"));
        int scale = buttons[4];
        check(isNearColor(pixel(image, buttons[0] + 1, buttons[1] + 5, scale), BUTTON_BACKGROUND), "Expected the edit button's background drawn");
        check(isNearColor(pixel(image, buttons[0] + 5, buttons[1] + 3, scale), 0xFFFFFF), "Expected the edit button's top slider track drawn");
        check(isNearColor(pixel(image, buttons[2] + 1, buttons[3] + 1, scale), BUTTON_BACKGROUND), "Expected the move handle's background drawn");
        check(isNearColor(pixel(image, buttons[2] + 5, buttons[3] + 5, scale), 0xFFFFFF), "Expected the move handle's arrows crossing at its centre");
    }

    // Only the notes and markers wholly inside the rectangle get a green outline, and only while it is selected.
    private static void assertSelectedNotesOutlinedGreen(ClientGameTestContext context) {
        setUpRectangleNotes(context);
        // Decrescendos, whose own border is already greenish, so the selected outline must still stand apart from it.
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.volumeMarkers.add(new VolumeMarker((short) 11, (short) 15, (byte) 96, (byte) 32, (byte) 56, (byte) 59));
            sheet.volumeMarkers.add(new VolumeMarker((short) 18, (short) 25, (byte) 96, (byte) 32, (byte) 56, (byte) 58));
        });
        // Top left corners as {beat, pitch}: two selected notes, three unselected notes, then the selected and the unselected marker.
        int[][] corners = {{12, 58}, {15, 60}, {12, 50}, {30, 58}, {19, 57}, {11, 59}, {18, 58}};
        int[] pixels = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            int[] result = new int[corners.length * 2 + 1];
            for (int i = 0; i < corners.length; i++) {
                result[2 * i] = sheet.noteToPixelX(corners[i][0] - sheet.sliderPosition);
                result[2 * i + 1] = sheet.noteToPixelY(corners[i][1]);
            }
            result[corners.length * 2] = client.getWindow().getGuiScale();
            return result;
        });
        int scale = pixels[corners.length * 2];
        context.waitTicks(2);
        BufferedImage selected = readScreenshot(context.takeScreenshot("selection_outlines"));
        for (int i = 0; i < 5; i++) {
            int expected = i < 2 ? GuiMusicSheet.SELECTED_OUTLINE_RGB : 0;
            int rgb = pixel(selected, pixels[2 * i], pixels[2 * i + 1], scale);
            check(isNearColor(rgb, expected), "Expected the note on beat " + corners[i][0] + " at pitch " + corners[i][1] + " outlined #"
                    + Integer.toHexString(expected) + ", got #" + Integer.toHexString(rgb & 0xFFFFFF));
        }
        int selectedMarker = pixel(selected, pixels[10], pixels[11], scale);
        check(isNearColor(selectedMarker, GuiMusicSheet.SELECTED_OUTLINE_RGB),
                "Expected the selected marker outlined green, got #" + Integer.toHexString(selectedMarker & 0xFFFFFF));
        int unselectedMarker = pixel(selected, pixels[12], pixels[13], scale);
        check(!isNearColor(unselectedMarker, GuiMusicSheet.SELECTED_OUTLINE_RGB),
                "Expected the marker running past the selection to keep its own border, got #" + Integer.toHexString(unselectedMarker & 0xFFFFFF));

        context.runOnClient(client -> sheet(client).editCursorEnd = sheet(client).editCursor);
        context.waitTicks(2);
        BufferedImage deselected = readScreenshot(context.takeScreenshot("selection_outlines_cleared"));
        int rgb = pixel(deselected, pixels[0], pixels[1], scale);
        check(isNearColor(rgb, 0), "Expected the note outline back to black without a selection, got #" + Integer.toHexString(rgb & 0xFFFFFF));
        int marker = pixel(deselected, pixels[10], pixels[11], scale);
        check(!isNearColor(marker, GuiMusicSheet.SELECTED_OUTLINE_RGB),
                "Expected the marker to lose its green outline without a selection, got #" + Integer.toHexString(marker & 0xFFFFFF));
    }

    // Ctrl+C copies the notes and markers wholly inside the selection, leaving out a marker outside the rectangle's pitches.
    private static void assertCopyTakesSelectedMarkersOnly(ClientGameTestContext context) {
        setUpRectangleNotes(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.volumeMarkers.add(new VolumeMarker((short) 11, (short) 15, (byte) 32, (byte) 96, (byte) 56, (byte) 59));
            sheet.volumeMarkers.add(new VolumeMarker((short) 11, (short) 15, (byte) 32, (byte) 96, (byte) 40, (byte) 45));
        });
        pressKey(context, InputConstants.KEY_C, 0, InputConstants.MOD_CONTROL);
        MusicClipboard.ParsedMusic copied = context.computeOnClient(client -> {
            String clip = client.keyboardHandler.getClipboard();
            return clip == null ? null : MusicClipboard.decode(clip);
        });
        check(copied != null && copied.notes().size() == 2, "Expected Ctrl+C to copy the two selected notes");
        check(copied.volumeMarkers().size() == 1 && copied.volumeMarkers().getFirst().lowNote == 56,
                "Expected Ctrl+C to copy only the marker inside the rectangle, got " + copied.volumeMarkers().size());
    }

    // A, S, D and F move the pitch of the notes and markers wholly inside the selection only, and they win over what they land on.
    private static void assertOctaveShiftUsesSelectionRules(ClientGameTestContext context) {
        setUpRectangleNotes(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.volumeMarkers.add(new VolumeMarker((short) 11, (short) 15, (byte) 32, (byte) 96, (byte) 56, (byte) 59));
            sheet.volumeMarkers.add(new VolumeMarker((short) 18, (short) 25, (byte) 32, (byte) 96, (byte) 56, (byte) 58));
            // Just above the rectangle, where the selected note on beat 15 and the selected marker land
            sheet.insertNoteSorted(new NoteEvent((byte) 61, (short) 15, (byte) 99, (byte) 1));
            sheet.volumeMarkers.add(new VolumeMarker((short) 11, (short) 15, (byte) 96, (byte) 32, (byte) 60, (byte) 62));
        });
        pressKey(context, InputConstants.KEY_F, 0, 0);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            check(noteAt(sheet, 12, 59) != null && noteAt(sheet, 15, 61) != null, "Expected F to raise the selected notes by one");
            check(sheet.notes.stream().filter(note -> note.time == 15 && note.note == 61).count() == 1
                            && Objects.requireNonNull(noteAt(sheet, 15, 61)).volume == VOLUME,
                    "Expected the raised note to replace the note it landed on");
            assertUntouched(sheet, 19, 57);
            assertUntouched(sheet, 12, 50);
            assertUntouched(sheet, 30, 58);
            check(sheet.volumeMarkers.size() == 2, "Expected the raised marker to replace the marker it came to overlap");
            check(sheet.volumeMarkers.get(0).lowNote == 57 && sheet.volumeMarkers.get(0).highNote == 60,
                    "Expected F to raise the marker inside the selection");
            check(sheet.volumeMarkers.get(1).lowNote == 56 && sheet.volumeMarkers.get(1).highNote == 58,
                    "Expected F to leave the marker running past the selection");
            check(sheet.rectSelectNoteTop == 61 && sheet.rectSelectNoteBottom == 56, "Expected the rectangle to follow the shift");
        });
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        context.runOnClient(client -> check(sheet(client).notes.size() == 6 && sheet(client).volumeMarkers.size() == 3,
                "Expected undo to bring back the replaced note and marker"));
    }

    // Like a note, a selected marker that an octave shift would push past the top pitch stays, and the rectangle stays in range.
    private static void assertOctaveShiftKeepsMarkersInRange(ClientGameTestContext context) {
        int max = IItemInstrument.MAX_NOTE;
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.clear();
            sheet.volumeMarkers.clear();
            sheet.insertNoteSorted(new NoteEvent((byte) (max - 12), (short) 12, VOLUME, (byte) 1));
            sheet.volumeMarkers.add(new VolumeMarker((short) 11, (short) 15, (byte) 32, (byte) 96, (byte) (max - 6), (byte) max));
            select(sheet, 10, 20, true, max, max - 12);
            sheet.updateLength();
        });
        pressKey(context, InputConstants.KEY_S, 0, 0);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            check(noteAt(sheet, 12, max) != null, "Expected S to raise the selected note an octave");
            VolumeMarker marker = sheet.volumeMarkers.getFirst();
            check(marker.lowNote == max - 6 && marker.highNote == max,
                    "Expected the marker an octave would push past the top pitch to stay, got " + describeMarker(marker));
            check(sheet.rectSelectNoteTop == max && sheet.rectSelectNoteBottom == max && sheet.rectSelectNoteStart == max,
                    "Expected the rectangle held inside the range, got " + sheet.rectSelectNoteBottom + " to " + sheet.rectSelectNoteTop);
        });
    }

    // A plain right click begins a rectangle, yet the lone cursor it leaves copies every pitch of the chord on its beat.
    private static void assertCopyAtLoneCursorTakesWholeChord(ClientGameTestContext context) {
        int y = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.setSliderPos(0);
            sheet.setNoteRowOffset(12);
            sheet.notes.clear();
            sheet.volumeMarkers.clear();
            for (int pitch : new int[]{50, 55, 58}) {
                sheet.insertNoteSorted(new NoteEvent((byte) pitch, (short) 12, VOLUME, (byte) 1));
            }
            select(sheet, 0, 0, false, 0, 0);
            sheet.updateLength();
            return sheet.noteCenterY(58);
        });
        clickAt(context, beatX(layout(context), 12), y, InputConstants.MOUSE_BUTTON_RIGHT);
        check("12-12 58-58".equals(selection(context)), "Expected a plain right click to place the cursor and begin a rectangle, got " + selection(context));
        pressKey(context, InputConstants.KEY_C, 0, InputConstants.MOD_CONTROL);
        MusicClipboard.ParsedMusic copied = context.computeOnClient(client -> {
            String clip = client.keyboardHandler.getClipboard();
            return clip == null ? null : MusicClipboard.decode(clip);
        });
        check(copied != null && copied.notes().size() == 3,
                "Expected Ctrl+C at a lone cursor to copy the whole chord, got " + (copied == null ? "nothing" : copied.notes().size() + " notes"));
    }

    private static void assertEditBoxAppliesChanges(ClientGameTestContext context) {
        setUpRectangleNotes(context);
        int undosBefore = context.computeOnClient(client -> sheet(client).undoStack.size());
        openEditBox(context);
        context.runOnClient(client -> {
            GuiMusicSheet.SelectionEditBox box = box(client);
            AbstractWidget edit = edit(sheet(client));
            check(box.getX() == edit.getX() && box.getY() > edit.getY(), "Expected the edit box to open under the edit button");
            check(!box.sliderVolume.isVisible() && !box.vibrato.sliderDepth.isVisible() && pitchShift(box) == 0,
                    "Expected the box to open with only the pitch shift slider, at 0");
            assertTogglesFit(client, box);
        });

        clickIn(context, box -> box.buttonSetVolume, 0.5);
        check(context.computeOnClient(client -> box(client).setVolume && box(client).sliderVolume.isVisible()),
                "Expected the set volume button to show the volume slider");
        clickIn(context, box -> box.sliderVolume, 1);
        for (int i = 0; i < 5; i++) {
            clickIn(context, box -> box.buttonPitchUp, 0.5);
        }
        check(context.computeOnClient(client -> pitchShift(box(client))) == 5, "Expected five pitch steps to shift by 5");

        // Set and remove vibrato turn each other off.
        clickIn(context, box -> box.vibrato.button, 0.5);
        check(context.computeOnClient(client -> box(client).vibratoTemplate.hasVibrato() && box(client).vibrato.sliderDepth.isVisible()),
                "Expected the set vibrato button to show the vibrato sliders");
        clickIn(context, box -> box.vibrato.sliderDepth, 1);
        clickIn(context, box -> box.buttonRemoveVibrato, 0.5);
        check(context.computeOnClient(client -> box(client).removeVibrato && !box(client).vibratoTemplate.hasVibrato()
                && !box(client).vibrato.sliderDepth.isVisible()), "Expected remove vibrato to turn set vibrato off");
        context.runOnClient(client -> assertTogglesFit(client, box(client)));
        clickIn(context, box -> box.vibrato.button, 0.5);
        check(context.computeOnClient(client -> !box(client).removeVibrato && box(client).vibratoTemplate.hasVibrato()),
                "Expected set vibrato to turn remove vibrato off");
        context.runOnClient(client -> {
            GuiMusicSheet.SelectionEditBox box = box(client);
            assertTogglesFit(client, box);
            check(Math.round(box.vibrato.sliderDepth.getValue()) == NoteEvent.MAX_VIBRATO_DEPTH_CENTS, "Expected set vibrato to keep the depth chosen before");
            check(box.buttonApply.getY() >= box.vibrato.sliderFade.getY() + box.vibrato.sliderFade.getHeight()
                            && box.buttonApply.getY() + box.buttonApply.getHeight() <= box.getY() + box.getHeight(),
                    "Expected apply and cancel below the vibrato sliders, inside the box");
        });
        context.waitTicks(2);
        context.takeScreenshot("selection_edit_box");

        clickIn(context, box -> box.buttonApply, 0.5);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            check(!box(client).isVisible(), "Expected apply to close the box");
            for (int[] moved : new int[][]{{12, 63}, {15, 65}}) {
                NoteEvent note = noteAt(sheet, moved[0], moved[1]);
                check(note != null, "Expected the selected note on beat " + moved[0] + " shifted to pitch " + moved[1]);
                check(note.volume == 127, "Expected the selected note's volume set to 127, got " + note.volume);
                check(note.hasVibrato() && note.vibratoDepthCents() == NoteEvent.MAX_VIBRATO_DEPTH_CENTS,
                        "Expected the selected note to get the box's vibrato");
            }
            assertUntouched(sheet, 12, 50);
            assertUntouched(sheet, 30, 58);
            assertUntouched(sheet, 19, 57);
            check(sheet.rectSelectNoteTop == 65 && sheet.rectSelectNoteBottom == 60, "Expected the rectangle to follow the shifted notes");
            check(sheet.undoStack.size() == undosBefore + 1, "Expected applying to push one undo step");
        });

        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            assertUntouched(sheet, 12, 58);
            assertUntouched(sheet, 15, 60);
        });
    }

    private static void assertEditBoxLeavesNotesWhenNothingIsApplied(ClientGameTestContext context) {
        setUpRectangleNotes(context);
        int undosBefore = context.computeOnClient(client -> sheet(client).undoStack.size());

        openEditBox(context);
        clickIn(context, box -> box.buttonSetVolume, 0.5);
        clickIn(context, box -> box.buttonPitchUp, 0.5);
        clickIn(context, box -> box.vibrato.button, 0.5);
        clickIn(context, box -> box.buttonCancel, 0.5);
        check(!context.computeOnClient(client -> box(client).isVisible()), "Expected cancel to close the box");
        assertRectangleNotesUntouched(context, "cancel");

        openEditBox(context);
        check(context.computeOnClient(client -> !box(client).setVolume && !box(client).vibratoTemplate.hasVibrato()
                && pitchShift(box(client)) == 0), "Expected the box to reopen with nothing chosen");
        clickIn(context, box -> box.buttonPitchUp, 0.5);
        clickAt(context, 2, 2, InputConstants.MOUSE_BUTTON_LEFT);
        check(!context.computeOnClient(client -> box(client).isVisible()), "Expected a click outside to close the box");
        assertRectangleNotesUntouched(context, "a click outside");

        // Pressing set vibrato a second time takes its sliders away, so applying sets no vibrato.
        openEditBox(context);
        clickIn(context, box -> box.vibrato.button, 0.5);
        clickIn(context, box -> box.vibrato.button, 0.5);
        check(!context.computeOnClient(client -> box(client).vibrato.sliderDepth.isVisible()), "Expected a second press to hide the vibrato sliders");
        clickIn(context, box -> box.buttonApply, 0.5);
        assertRectangleNotesUntouched(context, "applying with set vibrato pressed twice");
        check(context.computeOnClient(client -> sheet(client).undoStack.size()) == undosBefore,
                "Expected nothing to apply to push no undo step");
    }

    // The box applies to whatever is selected, so a key that changes the selection closes it, while one that leaves it keeps it open.
    private static void assertSelectionKeysCloseEditBox(ClientGameTestContext context) {
        setUpRectangleNotes(context);
        openEditBox(context);
        pressKey(context, InputConstants.KEY_LSHIFT, 0, InputConstants.MOD_SHIFT);
        check(context.computeOnClient(client -> box(client).isVisible()), "Expected a key that leaves the selection to keep the edit box open");
        pressKey(context, InputConstants.KEY_A, 0, InputConstants.MOD_CONTROL);
        check(context.computeOnClient(client -> !box(client).isVisible() && !sheet(client).rectSelection),
                "Expected Ctrl+A to select the whole sheet and close the edit box");
        assertRectangleNotesUntouched(context, "Ctrl+A with the edit box open");
    }

    private static void assertRemoveVibrato(ClientGameTestContext context) {
        setUpRectangleNotes(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            Objects.requireNonNull(noteAt(sheet, 12, 58)).setVibratoEnabled(true);
            Objects.requireNonNull(noteAt(sheet, 12, 50)).setVibratoEnabled(true);
        });
        openEditBox(context);
        clickIn(context, box -> box.buttonRemoveVibrato, 0.5);
        clickIn(context, box -> box.buttonApply, 0.5);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            check(!Objects.requireNonNull(noteAt(sheet, 12, 58)).hasVibrato(), "Expected remove vibrato to clear a selected note's vibrato");
            check(Objects.requireNonNull(noteAt(sheet, 12, 50)).hasVibrato(), "Expected remove vibrato to keep an unselected note's vibrato");
        });
    }

    private static void assertPitchShiftClampsAndKeepsShiftedNotes(ClientGameTestContext context) {
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            GuiMusicSheet.SelectionEditBox box = box(client);
            int max = IItemInstrument.MAX_NOTE;
            box.sliderPitch.setSliderValue(500);
            check(pitchShift(box) == 48, "Expected the pitch shift to stop at +48");
            box.sliderPitch.setSliderValue(-500);
            check(pitchShift(box) == -48, "Expected the pitch shift to stop at -48");

            // Shifting past the top of the range clamps both chord notes to it, where only one is kept.
            sheet.notes.clear();
            sheet.insertNoteSorted(new NoteEvent((byte) (max - 1), (short) 100, VOLUME, (byte) 1));
            sheet.insertNoteSorted(new NoteEvent((byte) (max - 3), (short) 100, VOLUME, (byte) 1));
            select(sheet, 95, 105, false, 0, 0);
            box.appear(0, 0);
            box.sliderPitch.setSliderValue(5);
            box.apply();
            check(sheet.notes.size() == 1 && sheet.notes.getFirst().note == max,
                    "Expected the clamped chord to leave one note at pitch " + max);

            // A shifted note landing on an unselected note's start replaces it.
            sheet.notes.clear();
            sheet.insertNoteSorted(new NoteEvent((byte) 55, (short) 120, (byte) 99, (byte) 1));
            sheet.insertNoteSorted(new NoteEvent((byte) 50, (short) 120, VOLUME, (byte) 1));
            select(sheet, 115, 125, true, 51, 49);
            box.appear(0, 0);
            box.sliderPitch.setSliderValue(5);
            box.apply();
            check(sheet.notes.size() == 1 && sheet.notes.getFirst().note == 55 && sheet.notes.getFirst().volume == VOLUME,
                    "Expected the shifted note to replace the note it landed on");
            check(sheet.rectSelectNoteTop == 56 && sheet.rectSelectNoteBottom == 54, "Expected the rectangle to follow the shift");
        });
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        context.runOnClient(client -> check(sheet(client).notes.size() == 2, "Expected undo to bring back the replaced note"));

        // Selected markers shift with the notes, clamped to the range, and replace the markers they come to overlap.
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            GuiMusicSheet.SelectionEditBox box = box(client);
            int max = IItemInstrument.MAX_NOTE;
            sheet.notes.clear();
            sheet.volumeMarkers.clear();
            VolumeMarker shifted = new VolumeMarker((short) 130, (short) 134, (byte) 32, (byte) 96, (byte) 50, (byte) 52);
            VolumeMarker overlapped = new VolumeMarker((short) 130, (short) 134, (byte) 96, (byte) 32, (byte) 55, (byte) 57);
            VolumeMarker later = new VolumeMarker((short) 140, (short) 145, (byte) 32, (byte) 96, (byte) 50, (byte) 52);
            sheet.volumeMarkers.addAll(List.of(shifted, overlapped, later));
            select(sheet, 128, 136, true, 53, 49);
            box.appear(0, 0);
            box.sliderPitch.setSliderValue(4);
            box.apply();
            check("130-134 54-56 32>96".equals(describeMarker(shifted)), "Expected the selected marker shifted up by 4, got " + describeMarker(shifted));
            check(sheet.volumeMarkers.size() == 2 && sheet.volumeMarkers.contains(shifted) && sheet.volumeMarkers.contains(later),
                    "Expected the shifted marker to replace the marker it came to overlap, and the one after the selection to stay");
            check("140-145 50-52 32>96".equals(describeMarker(later)), "Expected the marker after the selection left as it was");

            VolumeMarker top = new VolumeMarker((short) 150, (short) 154, (byte) 32, (byte) 96, (byte) (max - 2), (byte) (max - 1));
            sheet.volumeMarkers.add(top);
            select(sheet, 148, 156, true, max, max - 3);
            box.appear(0, 0);
            box.sliderPitch.setSliderValue(5);
            box.apply();
            check(top.lowNote == max && top.highNote == max, "Expected the marker clamped to the top pitch, got " + describeMarker(top));
        });
    }

    private static void assertMoveHandleDragsNotes(ClientGameTestContext context) {
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.clear();
            sheet.insertNoteSorted(new NoteEvent((byte) 60, (short) 40, VOLUME, (byte) 2));
            sheet.insertNoteSorted(new NoteEvent((byte) 58, (short) 42, VOLUME, (byte) 1));
            sheet.insertNoteSorted(new NoteEvent((byte) 50, (short) 40, VOLUME, (byte) 1));
            sheet.insertNoteSorted(new NoteEvent((byte) 60, (short) 46, VOLUME, (byte) 1));
            sheet.volumeMarkers.clear();
            sheet.volumeMarkers.add(new VolumeMarker((short) 39, (short) 42, (byte) 32, (byte) 96, (byte) 59, (byte) 61));
            sheet.volumeMarkers.add(new VolumeMarker((short) 50, (short) 55, (byte) 96, (byte) 32, (byte) 57, (byte) 61));
            select(sheet, 38, 44, true, 61, 57);
            sheet.updateLength();
        });
        int[] handle = handleCenter(context);

        // Three cells right and two down move the notes and the crescendo 3 beats later and 2 pitches lower, along with the rectangle.
        mouseDown(context, handle[0], handle[1], InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, handle[0] + 3 * PX_PER_CELL, handle[1] + 2 * PX_PER_CELL, InputConstants.MOUSE_BUTTON_LEFT, 9, 6);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            check(noteAt(sheet, 43, 58) != null && noteAt(sheet, 45, 56) != null, "Expected the selected notes to follow the handle");
            check(noteAt(sheet, 40, 60) == null && noteAt(sheet, 42, 58) == null, "Expected the selected notes to leave their old places");
            check(noteAt(sheet, 40, 50) != null && noteAt(sheet, 46, 60) != null, "Expected the unselected notes to stay");
            check("42-45 57-59 32>96".equals(describeMarker(sheet.volumeMarkers.get(0))),
                    "Expected the selected crescendo to follow the handle, got " + describeMarker(sheet.volumeMarkers.get(0)));
            check("50-55 57-61 96>32".equals(describeMarker(sheet.volumeMarkers.get(1))), "Expected the unselected decrescendo to stay");
            check(sheet.editCursor == 41 && sheet.editCursorEnd == 47 && sheet.rectSelectNoteTop == 59 && sheet.rectSelectNoteBottom == 55,
                    "Expected the rectangle to move with its notes");
        });
        mouseUp(context, handle[0] + 3 * PX_PER_CELL, handle[1] + 2 * PX_PER_CELL, InputConstants.MOUSE_BUTTON_LEFT);
        check(context.computeOnClient(client -> sheet(client).notes.size()) == 4, "Expected moving to keep the note count");

        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        check(context.computeOnClient(client -> noteAt(sheet(client), 40, 60) != null && noteAt(sheet(client), 43, 58) == null
                        && "39-42 59-61 32>96".equals(describeMarker(sheet(client).volumeMarkers.get(0)))),
                "Expected undo to put the moved notes and crescendo back");

        // A move that would make the crescendo overlap another marker is refused until it clears that marker.
        context.runOnClient(client -> select(sheet(client), 38, 44, true, 61, 57));
        handle = handleCenter(context);
        mouseDown(context, handle[0], handle[1], InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, handle[0] + 10 * PX_PER_CELL, handle[1], InputConstants.MOUSE_BUTTON_LEFT, 30, 0);
        check(context.computeOnClient(client -> noteAt(sheet(client), 40, 60) != null
                        && "39-42 59-61 32>96".equals(describeMarker(sheet(client).volumeMarkers.get(0)))),
                "Expected a move into another marker to be refused");
        mouseDragTo(context, handle[0] + 17 * PX_PER_CELL, handle[1], InputConstants.MOUSE_BUTTON_LEFT, 21, 0);
        check(context.computeOnClient(client -> noteAt(sheet(client), 57, 60) != null
                        && "56-59 59-61 32>96".equals(describeMarker(sheet(client).volumeMarkers.get(0)))),
                "Expected the move to go on once the crescendo clears the other marker");
        mouseUp(context, handle[0] + 17 * PX_PER_CELL, handle[1], InputConstants.MOUSE_BUTTON_LEFT);
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);

        // A move that would start a note on another note's start is refused until the cursor reaches a free spot.
        context.runOnClient(client -> select(sheet(client), 38, 44, true, 61, 57));
        handle = handleCenter(context);
        mouseDown(context, handle[0], handle[1], InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, handle[0] + 6 * PX_PER_CELL, handle[1], InputConstants.MOUSE_BUTTON_LEFT, 18, 0);
        check(context.computeOnClient(client -> noteAt(sheet(client), 40, 60) != null && sheet(client).editCursor == 38),
                "Expected a move onto another note's start to be refused");
        mouseDragTo(context, handle[0] + 7 * PX_PER_CELL, handle[1], InputConstants.MOUSE_BUTTON_LEFT, 3, 0);
        check(context.computeOnClient(client -> noteAt(sheet(client), 47, 60) != null && noteAt(sheet(client), 46, 60) != null),
                "Expected the move to go on once the notes land on free spots");
        mouseUp(context, handle[0] + 7 * PX_PER_CELL, handle[1], InputConstants.MOUSE_BUTTON_LEFT);
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);

        // Dragging past the sheet's start stops the selection at beat 0.
        context.runOnClient(client -> select(sheet(client), 38, 44, true, 61, 57));
        handle = handleCenter(context);
        int[] origin = layout(context);
        mouseDown(context, handle[0], handle[1], InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, beatX(origin, 0), handle[1], InputConstants.MOUSE_BUTTON_LEFT, beatX(origin, 0) - handle[0], 0);
        mouseUp(context, beatX(origin, 0), handle[1], InputConstants.MOUSE_BUTTON_LEFT);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            check(sheet.editCursor == 0 && noteAt(sheet, 2, 60) != null && noteAt(sheet, 4, 58) != null,
                    "Expected the selection to stop at the sheet's start, got cursor " + sheet.editCursor);
        });

        // A plain selection has no move handle.
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.rectSelection = false;
            sheet.layoutSelectionButtons();
            check(!move(sheet).isVisible(), "Expected no move handle on a plain selection");
        });
    }

    // A key pressed while the move handle is held may move notes, so it ends the drag and later cursor moves leave the notes alone.
    private static void assertKeyEndsSelectionDrag(ClientGameTestContext context) {
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.setSliderPos(0);
            sheet.setNoteRowOffset(12);
            sheet.notes.clear();
            sheet.volumeMarkers.clear();
            sheet.insertNoteSorted(new NoteEvent((byte) 60, (short) 40, VOLUME, (byte) 2));
            sheet.insertNoteSorted(new NoteEvent((byte) 58, (short) 42, VOLUME, (byte) 1));
            sheet.insertNoteSorted(new NoteEvent((byte) 50, (short) 46, VOLUME, (byte) 1));
            select(sheet, 38, 44, true, 61, 57);
            sheet.updateLength();
        });
        int[] handle = handleCenter(context);
        mouseDown(context, handle[0], handle[1], InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, handle[0] + 3 * PX_PER_CELL, handle[1], InputConstants.MOUSE_BUTTON_LEFT, 9, 0);
        check(noteAt(context, 43, 60), "Expected the selected notes to follow the handle before the key press");
        pressKey(context, InputConstants.KEY_SPACE, 0, 0);
        String afterKey = context.computeOnClient(client -> describeNotes(sheet(client)));
        mouseDragTo(context, handle[0] + 6 * PX_PER_CELL, handle[1] + 2 * PX_PER_CELL, InputConstants.MOUSE_BUTTON_LEFT, 9, 6);
        mouseUp(context, handle[0] + 6 * PX_PER_CELL, handle[1] + 2 * PX_PER_CELL, InputConstants.MOUSE_BUTTON_LEFT);
        String afterDrag = context.computeOnClient(client -> describeNotes(sheet(client)));
        check(afterDrag.equals(afterKey), "Expected the drag to end at the key press, leaving " + afterKey + ", got " + afterDrag);
    }

    private static String describeNotes(GuiMusicSheet sheet) {
        return sheet.notes.stream().map(note -> note.time + "/" + note.note).toList().toString();
    }

    // At a zoom that shows part of a beat at the grid's right edge, a right press there anchors on the last whole beat, where a drag ends.
    private static void assertRightPressAtGridEdgeAnchorsOnVisibleBeat(ClientGameTestContext context) {
        int[] view = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.changeZoom(GuiMusicSheet.MAX_ZOOM_LEVEL);
            sheet.setSliderPos(0);
            check((GuiMusicSheet.NOTE_REGION_RIGHT - GuiMusicSheet.NOTE_REGION_LEFT + 1) % sheet.pixelsPerBeat() != 0,
                    "Expected the zoom to show part of a beat at the grid's right edge");
            return new int[]{gridRight(sheet) - 2, gridTop(sheet) + 40, sheet.beatsInScreen() - 1};
        });
        mouseDown(context, view[0], view[1], InputConstants.MOUSE_BUTTON_RIGHT);
        mouseDragTo(context, view[0], view[1] + 30, InputConstants.MOUSE_BUTTON_RIGHT, 0, 30);
        mouseUp(context, view[0], view[1] + 30, InputConstants.MOUSE_BUTTON_RIGHT);
        String beats = context.computeOnClient(client -> sheet(client).editCursor + "-" + sheet(client).editCursorEnd);
        context.runOnClient(client -> sheet(client).resetZoom());
        check(beats.equals(view[2] + "-" + view[2]),
                "Expected a vertical right drag at the grid's right edge to select only the last whole beat " + view[2] + ", got " + beats);
    }

    // A button the edit button ignores still lands on it, so a right press there does not start a new selection on the grid below.
    private static void assertRightPressOnEditButtonKeepsSelection(ClientGameTestContext context) {
        setUpRectangleNotes(context);
        int[] center = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.setSliderPos(0);
            sheet.setNoteRowOffset(12);
            sheet.layoutSelectionButtons();
            AbstractWidget edit = edit(sheet);
            int x = edit.getX() + SIZE / 2;
            int y = edit.getY() + SIZE / 2;
            check(edit.isMouseOver(x, y) && x > gridLeft(sheet) && x < gridRight(sheet) && y > gridTop(sheet) && y < gridBottom(sheet),
                    "Expected the edit button to take presses inside the grid");
            return new int[]{x, y};
        });
        String before = selection(context);
        clickAt(context, center[0], center[1], InputConstants.MOUSE_BUTTON_RIGHT);
        check(selection(context).equals(before), "Expected a right press on the edit button to keep the selection " + before + ", got " + selection(context));
        check(!context.computeOnClient(client -> box(client).isVisible()), "Expected a right press not to open the selection edit box");
        assertRectangleNotesUntouched(context, "a right press on the edit button");
    }

    // A dragged note or rectangle keeps following the cursor outside the grid, stopping where its own edge meets the grid's.
    private static void assertDragsStopAtGridEdges(ClientGameTestContext context) {
        int[] view = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.clear();
            sheet.volumeMarkers.clear();
            sheet.setSliderPos(0);
            sheet.setNoteRowOffset(12);
            select(sheet, 0, 0, false, 0, 0);
            sheet.insertNoteSorted(new NoteEvent((byte) 60, (short) 40, VOLUME, (byte) 3));
            sheet.insertNoteSorted(new NoteEvent((byte) 50, (short) 90, VOLUME, (byte) 1));
            sheet.updateButtons();
            return new int[]{gridLeft(sheet), gridRight(sheet), gridTop(sheet), gridBottom(sheet), sheet.noteCenterY(60), sheet.noteCenterY(50),
                    sheet.lowestVisibleNote(), sheet.lowestVisibleNote() + sheet.visibleNoteRows() - 1, sheet.beatsInScreen() - 1};
        });
        int[] origin = layout(context);
        int lowest = view[6];
        int highest = view[7];
        int lastBeat = view[8];

        mouseDown(context, beatX(origin, 40), view[4], InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, view[1] + 40, view[4], InputConstants.MOUSE_BUTTON_LEFT, 40, 0);
        check(noteAt(context, lastBeat - 2, 60), "Expected a note dragged past the right edge to stop with its end on the last visible beat");
        mouseDragTo(context, beatX(origin, 60), view[2] - 20, InputConstants.MOUSE_BUTTON_LEFT, 0, -20);
        check(noteAt(context, 60, highest), "Expected a note dragged above the grid to stop on the top visible pitch and keep following the beat");
        mouseDragTo(context, view[0] - 40, view[3] + 20, InputConstants.MOUSE_BUTTON_LEFT, -40, 20);
        mouseUp(context, view[0] - 40, view[3] + 20, InputConstants.MOUSE_BUTTON_LEFT);
        check(noteAt(context, 0, lowest), "Expected a note dragged past the bottom left corner to stop on the first beat and the lowest pitch");

        // A note already on the edge cannot move further out, and dragging out of the grid is not a click that removes it.
        mouseDown(context, beatX(origin, lastBeat), view[5], InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, view[1] + 40, view[5], InputConstants.MOUSE_BUTTON_LEFT, 40, 0);
        mouseUp(context, view[1] + 40, view[5], InputConstants.MOUSE_BUTTON_LEFT);
        check(noteAt(context, lastBeat, 50) && context.computeOnClient(client -> sheet(client).notes.size()) == 2,
                "Expected a note dragged out from the edge to stay where it was");

        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.clear();
            sheet.insertNoteSorted(new NoteEvent((byte) 60, (short) 40, VOLUME, (byte) 2));
            sheet.insertNoteSorted(new NoteEvent((byte) 58, (short) 42, VOLUME, (byte) 1));
            select(sheet, 38, 44, true, 61, 57);
        });
        int[] handle = handleCenter(context);
        mouseDown(context, handle[0], handle[1], InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, view[1] + 40, handle[1], InputConstants.MOUSE_BUTTON_LEFT, 40, 0);
        check(selection(context).equals((lastBeat - 6) + "-" + lastBeat + " 57-61") && noteAt(context, lastBeat - 4, 60),
                "Expected a rectangle dragged past the right edge to stop with its end on the last visible beat, got " + selection(context));
        mouseDragTo(context, handle[0], view[2] - 30, InputConstants.MOUSE_BUTTON_LEFT, 0, -30);
        check(selection(context).equals("38-44 " + (highest - 4) + "-" + highest) && noteAt(context, 40, highest - 1),
                "Expected a rectangle dragged above the grid to stop with its top on the top visible pitch, got " + selection(context));
        mouseDragTo(context, view[0] - 40, view[3] + 30, InputConstants.MOUSE_BUTTON_LEFT, -40, 30);
        mouseUp(context, view[0] - 40, view[3] + 30, InputConstants.MOUSE_BUTTON_LEFT);
        check(selection(context).equals("0-6 " + lowest + "-" + (lowest + 4)) && noteAt(context, 2, lowest + 3) && noteAt(context, 4, lowest + 1),
                "Expected a rectangle dragged past the bottom left corner to stop on the first beat and the lowest pitch, got " + selection(context));
    }

    private static boolean noteAt(ClientGameTestContext context, int time, int pitch) {
        return context.computeOnClient(client -> noteAt(sheet(client), time, pitch) != null);
    }

    // Selected: beats 12 and 15 inside pitches 55..60 of beats 10..20; not selected: below the pitches, after the beats, and running past them.
    private static void setUpRectangleNotes(ClientGameTestContext context) {
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.clear();
            sheet.volumeMarkers.clear();
            sheet.insertNoteSorted(new NoteEvent((byte) 58, (short) 12, VOLUME, (byte) 2));
            sheet.insertNoteSorted(new NoteEvent((byte) 60, (short) 15, VOLUME, (byte) 1));
            sheet.insertNoteSorted(new NoteEvent((byte) 50, (short) 12, VOLUME, (byte) 1));
            sheet.insertNoteSorted(new NoteEvent((byte) 58, (short) 30, VOLUME, (byte) 1));
            sheet.insertNoteSorted(new NoteEvent((byte) 57, (short) 19, VOLUME, (byte) 4));
            select(sheet, 10, 20, true, 60, 55);
            sheet.updateLength();
            sheet.updateButtons();
        });
    }

    private static void assertRectangleNotesUntouched(ClientGameTestContext context, String action) {
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            check(sheet.notes.size() == 5, "Expected " + action + " to keep every note");
            for (int[] note : new int[][]{{12, 58}, {15, 60}, {12, 50}, {30, 58}, {19, 57}}) {
                assertUntouched(sheet, note[0], note[1]);
            }
        });
    }

    private static void assertTogglesFit(Minecraft client, GuiMusicSheet.SelectionEditBox box) {
        for (AbstractWidget button : new AbstractWidget[]{box.buttonSetVolume, box.buttonRemoveVibrato, box.vibrato.button}) {
            check(client.font.width(button.getMessage()) <= button.getWidth() - 4,
                    "Expected \"" + button.getMessage().getString() + "\" to fit on its button");
        }
    }

    private static long pitchShift(GuiMusicSheet.SelectionEditBox box) {
        return Math.round(box.sliderPitch.getValue());
    }

    private static void assertUntouched(GuiMusicSheet sheet, int time, int pitch) {
        NoteEvent note = noteAt(sheet, time, pitch);
        check(note != null && note.volume == VOLUME && !note.hasVibrato(),
                "Expected the note on beat " + time + " at pitch " + pitch + " left as it was");
    }

    private static void select(GuiMusicSheet sheet, int start, int end, boolean rectangle, int top, int bottom) {
        sheet.editCursor = start;
        sheet.editCursorEnd = end;
        sheet.rectSelection = rectangle;
        sheet.rectSelectNoteTop = (byte) top;
        sheet.rectSelectNoteBottom = (byte) bottom;
        sheet.rectSelectNoteStart = (byte) top;
    }

    private static void openEditBox(ClientGameTestContext context) {
        int[] center = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.layoutSelectionButtons();
            AbstractWidget edit = edit(sheet);
            return new int[]{edit.getX() + SIZE / 2, edit.getY() + SIZE / 2};
        });
        clickAt(context, center[0], center[1], InputConstants.MOUSE_BUTTON_LEFT);
        check(context.computeOnClient(client -> box(client).isVisible()), "Expected the edit button to open the selection edit box");
    }

    // Clicks a control of the open selection edit box, at a fraction of its width from its left edge.
    private static void clickIn(ClientGameTestContext context, Function<GuiMusicSheet.SelectionEditBox, AbstractWidget> control, double fraction) {
        double[] point = context.computeOnClient(client -> {
            AbstractWidget widget = control.apply(box(client));
            check(widget.isVisible(), "Expected the box control to be shown before clicking it");
            return new double[]{widget.getX() + Math.min(fraction * widget.getWidth(), widget.getWidth() - 1), widget.getY() + widget.getHeight() / 2.0};
        });
        clickAt(context, point[0], point[1], InputConstants.MOUSE_BUTTON_LEFT);
    }

    private static int[] handleCenter(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.layoutSelectionButtons();
            AbstractWidget move = move(sheet);
            check(move.isVisible(), "Expected a move handle on the rectangular selection");
            return new int[]{move.getX() + SIZE / 2, move.getY() + SIZE / 2};
        });
    }

    private static String describeMarker(VolumeMarker marker) {
        return marker.startTime + "-" + marker.endTime + " " + marker.lowNote + "-" + marker.highNote + " " + marker.startVolume + ">" + marker.endVolume;
    }

    private static NoteEvent noteAt(GuiMusicSheet sheet, int time, int pitch) {
        return sheet.notes.stream().filter(note -> note.time == time && note.note == pitch).findFirst().orElse(null);
    }

    private static GuiMusicSheet sheet(Minecraft client) {
        return (GuiMusicSheet) client.gui.screen();
    }

    private static GuiMusicSheet.SelectionEditBox box(Minecraft client) {
        return Objects.requireNonNull(sheet(client).selectionEditBox);
    }

    private static AbstractWidget edit(GuiMusicSheet sheet) {
        return Objects.requireNonNull(sheet.buttonEditSelection);
    }

    private static AbstractWidget move(GuiMusicSheet sheet) {
        return Objects.requireNonNull(sheet.buttonMoveSelection);
    }

    private static int selectionLeft(GuiMusicSheet sheet) {
        return sheet.noteToPixelX(sheet.editCursor - sheet.sliderPosition) + 1;
    }

    private static int selectionRight(GuiMusicSheet sheet) {
        return sheet.noteToPixelX(sheet.editCursorEnd - sheet.sliderPosition) + 2;
    }

    private static int gridLeft(GuiMusicSheet sheet) {
        return sheet.noteImageLeftX + GuiMusicSheet.NOTE_REGION_LEFT;
    }

    private static int gridRight(GuiMusicSheet sheet) {
        return sheet.noteImageLeftX + GuiMusicSheet.NOTE_REGION_RIGHT;
    }

    private static int gridTop(GuiMusicSheet sheet) {
        return sheet.noteImageY + GuiMusicSheet.NOTE_REGION_TOP;
    }

    private static int gridBottom(GuiMusicSheet sheet) {
        return sheet.noteImageY + GuiMusicSheet.NOTE_REGION_BOTTOM;
    }

    private static int[] layout(ClientGameTestContext context) {
        return context.computeOnClient(client -> new int[]{sheet(client).noteImageLeftX, sheet(client).noteImageY});
    }

    private static double beatX(int[] origin, int beat) {
        return origin[0] + GuiMusicSheet.NOTE_REGION_LEFT + beat * PX_PER_CELL + 1;
    }

    private static void moveCursorTo(ClientGameTestContext context, double guiX, double guiY) {
        double[] windowPerGui = context.computeOnClient(client -> new double[]{
                (double) client.getWindow().getScreenWidth() / client.getWindow().getGuiScaledWidth(),
                (double) client.getWindow().getScreenHeight() / client.getWindow().getGuiScaledHeight()});
        context.getInput().setCursorPos(guiX * windowPerGui[0], guiY * windowPerGui[1]);
    }

    private static int pixel(BufferedImage image, int guiX, int guiY, int scale) {
        return image.getRGB(guiX * scale + scale / 2, guiY * scale + scale / 2);
    }

    private static boolean isNearColor(int rgb, int expected) {
        for (int shift = 0; shift <= 16; shift += 8) {
            if (Math.abs((rgb >> shift & 0xFF) - (expected >> shift & 0xFF)) > 8) {
                return false;
            }
        }
        return true;
    }

    private static BufferedImage readScreenshot(Path screenshot) {
        try {
            return ImageIO.read(screenshot.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

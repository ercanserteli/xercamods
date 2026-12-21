package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import xerca.xercamusic.common.MusicClipboard;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static xerca.xercamusic.client.MusicClientTests.*;

/**
 * Client gametest for editing an unsigned music sheet ({@link GuiMusicSheet}), porting the sheet
 * editing steps of {@code testItemsInCreative}: placing notes with the keyboard and the note grid,
 * the brush volume, tempo and measure-length buttons, the octave scroll wheel, the help panel, the
 * copy / paste / select-all / undo shortcuts, and the shift-modified crescendo marker and
 * beat selection. The modifier-gated mouse actions are simulatable because
 * {@code ControlBinding.heldModifiers()} reads {@code InputConstants.isKeyDown}, which the
 * client-gametest harness intercepts for {@link net.fabricmc.fabric.api.client.gametest.v1.TestInput#holdShift()}.
 */
@SuppressWarnings({"DataFlowIssue", "unused"})
public final class MusicSheetEditClientTest implements FabricClientGameTest {
    // Note-grid layout constants, mirroring GuiMusicSheet (3 screen px per beat).
    private static final int NOTE_REGION_LEFT = 44;
    private static final int NOTE_REGION_TOP = 39;
    private static final int PX_PER_BEAT = 3;
    private static final int MOUSE_NOTE_BEAT = 10;
    // Grid line colour baked into music_sheet.png, and the note edit box background.
    private static final int TEXTURE_GRID_COLOR = 0xB7A58F;
    private static final int EDIT_BOX_BACKGROUND = 0xEEEEEE;
    // A blank spot inside the collapsed note edit box, in a right-edge column that stays blank when the box is pushed up to fit on screen.
    private static final int EDIT_BOX_BLANK_X = 102;
    private static final int EDIT_BOX_BLANK_Y = 46;
    // Two grid rows, as y offsets into the note region, that note dragging moves between.
    private static final int DRAG_ROW_A_Y = 61;
    private static final int DRAG_ROW_B_Y = 91;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);

            context.setScreen(() -> new GuiMusicSheet(Minecraft.getInstance().player,
                    new ItemStack(Items.MUSIC_SHEET), Component.literal("test")));
            context.waitForScreen(GuiMusicSheet.class);
            context.waitTicks(2);
            check(!boolField(context, s -> s.isSigned), "Fresh sheet should be unsigned");

            // Keyboard note placement: three keys place three notes at consecutive beats.
            context.runOnClient(client -> GuiMusicSheet.brushVolume = 0.5f);
            for (int offset = 0; offset < 3; offset++) {
                pressNoteKey(context, offset, 0);
                releaseNoteKey(context, offset, 0);
            }
            check(noteCount(context) == 3, "Expected three notes after three keyboard key presses");
            check(intField(context, s -> (int) s.lengthBeats) > 0, "Expected sheet length to grow with notes");

            // Brush volume: a newly placed note takes its volume from the brush.
            context.runOnClient(client -> GuiMusicSheet.brushVolume = 0.75f);
            pressNoteKey(context, 4, 0);
            releaseNoteKey(context, 4, 0);
            byte expectedVolume = (byte) (127.f * 0.75f);
            check(hasNoteWithVolume(context, expectedVolume),
                    "Expected the placed note to use the brush volume " + expectedVolume);

            // Note-grid mouse placement: a left click in the grid adds a note at that beat.
            int notesBeforeMouse = noteCount(context);
            int[] layout = layout(context);
            double sx = layout[0] + NOTE_REGION_LEFT + MOUSE_NOTE_BEAT * PX_PER_BEAT;
            double sy = layout[1] + NOTE_REGION_TOP + 30;
            clickAt(context, sx, sy, InputConstants.MOUSE_BUTTON_LEFT);
            check(noteCount(context) == notesBeforeMouse + 1, "Expected a mouse click in the grid to add a note");
            check(hasNoteAtTime(context, MOUSE_NOTE_BEAT), "Expected the mouse-placed note to land on beat " + MOUSE_NOTE_BEAT);

            // Tempo buttons change the beats-per-second.
            int bpsBefore = bps(context);
            pressButton(context, "bpmUp", 3);
            check(bps(context) == bpsBefore + 3, "Expected tempo up to raise bps by three");
            pressButton(context, "bpmDown", 1);
            check(bps(context) == bpsBefore + 2, "Expected tempo down to lower bps by one");

            // Measure-length (highlight interval) buttons.
            int hlBefore = highlightInterval(context);
            pressButton(context, "hlUp", 3);
            check(highlightInterval(context) == hlBefore + 3, "Expected measure length up to raise the highlight interval");
            pressButton(context, "hlDown", 1);
            check(highlightInterval(context) == hlBefore + 2, "Expected measure length down to lower the highlight interval");

            // Octave scroll wheel moves the visible octave window.
            int rowOffsetBefore = intField(context, GuiMusicSheet::noteRowOffset);
            scrollVertically(context, 1);
            check(intField(context, GuiMusicSheet::noteRowOffset) == rowOffsetBefore + 12,
                    "Expected scrolling up to raise the octave position");
            scrollVertically(context, -1);
            check(intField(context, GuiMusicSheet::noteRowOffset) == rowOffsetBefore,
                    "Expected scrolling down to restore the octave position");

            // Every zoom level must be able to scroll to both ends of the note range
            // (regression: whole-octave paging left the top of the range unreachable at 5 of the 7 levels).
            context.runOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                Button up = readField(sheet, GuiMusicSheet.class, "octaveUp");
                Button down = readField(sheet, GuiMusicSheet.class, "octaveDown");
                sheet.resetZoom();
                for (int level = 0; level <= GuiMusicSheet.MAX_ZOOM_LEVEL; level++) {
                    for (int i = 0; i < 12; i++) {
                        down.onPress(new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
                    }
                    check(sheet.lowestVisibleNote() == IItemInstrument.MIN_NOTE,
                            "Expected zoom level " + level + " to scroll down to note " + IItemInstrument.MIN_NOTE
                                    + ", got " + sheet.lowestVisibleNote());
                    for (int i = 0; i < 12; i++) {
                        up.onPress(new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
                    }
                    int highest = sheet.lowestVisibleNote() + sheet.visibleNoteRows() - 1;
                    check(highest == IItemInstrument.MAX_NOTE,
                            "Expected zoom level " + level + " to scroll up to note " + IItemInstrument.MAX_NOTE
                                    + ", got " + highest);
                    check(sheet.isNoteVisible(IItemInstrument.MAX_NOTE),
                            "Expected note " + IItemInstrument.MAX_NOTE + " to be visible at zoom level " + level);
                    check(sheet.firstVisibleOctave() + sheet.visibleOctaves() <= 8,
                            "Octave tints overflow the palette at zoom level " + level);

                    // Note bars must tile their rows exactly: no gaps, no bleeding into the neighbours.
                    int lowest = sheet.lowestVisibleNote();
                    int spanned = 0;
                    for (int note = lowest; note < lowest + sheet.visibleNoteRows(); note++) {
                        int height = sheet.notePixelHeight(note);
                        check(sheet.noteToPixelY(note) + height == sheet.noteToPixelY(note - 1),
                                "Note " + note + " is drawn " + height + " px tall but its row ends "
                                        + (sheet.noteToPixelY(note - 1) - sheet.noteToPixelY(note))
                                        + " px below its top at zoom level " + level);
                        // Regression: rows grew slower than beats, stretching one-beat notes into flat bars.
                        check(height == sheet.pixelsPerBeat(), "Note " + note + " is " + sheet.pixelsPerBeat()
                                + " px per beat but " + height + " px tall at zoom level " + level);
                        spanned += height;
                    }
                    check(spanned == 144, "Expected the note rows to span the 144 px grid at zoom level "
                            + level + ", got " + spanned);
                    sheet.changeZoom(1, 136, 72);
                }
                sheet.resetZoom();
                sheet.setNoteRowOffset(rowOffsetBefore);
            });

            // Zooming holds the beat and note under the cursor, instead of anchoring to the left edge.
            context.runOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                sheet.resetZoom();
                sheet.setSliderPos(40);
                final int anchorX = 120;
                final int anchorY = 100;
                for (int direction : new int[]{1, 1, 1, 1, 1, 1, -1, -1, -1, -1, -1, -1}) {
                    int beatBefore = sheet.sliderPosition + anchorX / sheet.pixelsPerBeat();
                    int noteBefore = sheet.noteFromPixelY(anchorY);
                    sheet.changeZoom(direction, anchorX, anchorY);
                    int beatAfter = sheet.sliderPosition + anchorX / sheet.pixelsPerBeat();
                    check(beatAfter == beatBefore,
                            "Expected zoom to hold beat " + beatBefore + " under the cursor, got " + beatAfter);
                    int noteAfter = sheet.noteFromPixelY(anchorY);
                    check(noteAfter == noteBefore,
                            "Expected zoom to hold note " + noteBefore + " under the cursor, got " + noteAfter);
                }
                sheet.resetZoom();
                sheet.setSliderPos(0);
                sheet.setNoteRowOffset(rowOffsetBefore);
            });

            // The plus and minus buttons under the reset button zoom around the grid center, disabled at the limits.
            assertZoomButtons(context);
            context.runOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                sheet.resetZoom();
                sheet.setSliderPos(0);
                sheet.setNoteRowOffset(rowOffsetBefore);
            });

            // Octave paging snaps to octave boundaries when panning left the view between them.
            context.runOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                Button up = readField(sheet, GuiMusicSheet.class, "octaveUp");
                Button down = readField(sheet, GuiMusicSheet.class, "octaveDown");
                sheet.setNoteRowOffset(10);
                up.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
                check(sheet.noteRowOffset() == 12, "Expected octave up from row 10 to snap to row 12, got " + sheet.noteRowOffset());
                sheet.setNoteRowOffset(10);
                down.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
                check(sheet.noteRowOffset() == 0, "Expected octave down from row 10 to snap to row 0, got " + sheet.noteRowOffset());
                sheet.setNoteRowOffset(rowOffsetBefore);
            });

            // Middle drag pans in both axes, even from a note; a middle click without a drag still edits the note.
            assertMiddleDragPans(context, layout);
            context.runOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                sheet.resetZoom();
                sheet.setSliderPos(0);
                sheet.setNoteRowOffset(rowOffsetBefore);
            });

            // The texture's own grid ticks below the note region must not show under a zoomed grid.
            context.waitTicks(2);
            check(countTextureGridTicks(context, "music_sheet_ticks_zoom0") > 50,
                    "Expected the texture's grid ticks below the note region at the default zoom");
            context.runOnClient(client -> ((GuiMusicSheet) client.gui.screen()).changeZoom(1, 136, 72));
            context.waitTicks(2);
            int ticksWhenZoomed = countTextureGridTicks(context, "music_sheet_ticks_zoom1");
            check(ticksWhenZoomed == 0, "Expected the zoomed grid to cover the texture's grid ticks, "
                    + ticksWhenZoomed + " pixels still show");
            context.runOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                sheet.resetZoom();
                sheet.setSliderPos(0);
                sheet.setNoteRowOffset(rowOffsetBefore);
            });

            // An open note edit box is drawn over the widgets it covers, and they show no hover through it.
            for (String covered : new String[]{"sliderTime", "buttonSign", "buttonResetZoom"}) {
                assertCoveredByNoteEditBox(context, covered);
            }

            // Clicks inside the note edit box are silent (regression: every click played up to six UI clicks).
            assertNoteEditBoxClicksAreSilent(context);

            // The edit box pitch buttons never stack two notes on one beat and pitch (regression: they did).
            assertNoteEditBoxSkipsOccupiedPitches(context);

            // A glissando note's edit box shows its path, details each point, and can remove the glissando.
            assertNoteEditBoxShowsGlissando(context);

            // The add glissando button closes the box and starts a glissando from its note, like clicking it in glissando mode.
            assertNoteEditBoxAddsGlissando(context);

            // Glissando points clicked more than three octaves from their note are held to three octaves.
            assertGlissandoStaysWithinThreeOctaves(context);

            // A vibrato note's edit box draws a sample wave that follows the vibrato sliders as they move.
            assertNoteEditBoxShowsVibratoPreview(context);

            // The brush effect box sets up a vibrato that every note placed afterwards gets.
            assertBrushEffectGivesVibrato(context, layout);

            // Help panel toggles with H.
            pressKey(context, InputConstants.KEY_H, 0, 0);
            check(boolField(context, s -> s.helpOn), "Expected H to open the help panel");
            pressKey(context, InputConstants.KEY_H, 0, 0);
            check(!boolField(context, s -> s.helpOn), "Expected H to close the help panel");

            // Copy / paste / undo.
            pressKey(context, InputConstants.KEY_A, 0, InputConstants.MOD_CONTROL);
            pressKey(context, InputConstants.KEY_C, 0, InputConstants.MOD_CONTROL);
            MusicClipboard.ParsedMusic copied = context.computeOnClient(client -> {
                String clip = client.keyboardHandler.getClipboard();
                return clip == null ? null : MusicClipboard.decode(clip);
            });
            check(copied != null && !copied.notes().isEmpty(), "Expected Ctrl+C to place the selection on the clipboard");

            pressKey(context, InputConstants.KEY_RIGHT, 0, 0);
            int notesBeforePaste = noteCount(context);
            pressKey(context, InputConstants.KEY_V, 0, InputConstants.MOD_CONTROL);
            check(noteCount(context) > notesBeforePaste, "Expected Ctrl+V to paste the copied notes");

            pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
            check(noteCount(context) == notesBeforePaste, "Expected Ctrl+Z to undo the paste");

            // Select all + backspace deletes, then undo restores.
            int notesBeforeDelete = noteCount(context);
            pressKey(context, InputConstants.KEY_A, 0, InputConstants.MOD_CONTROL);
            pressKey(context, InputConstants.KEY_BACKSPACE, 0, 0);
            check(noteCount(context) < notesBeforeDelete, "Expected select-all + backspace to delete notes");
            pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
            check(noteCount(context) == notesBeforeDelete, "Expected undo to restore the deleted notes");

            // Shift + left drag creates a crescendo volume marker. The note grid ignores drags until
            // the GUI has ticked at least 10 times.
            context.waitTicks(12);
            int[] grid = layout(context);
            double markerY = grid[1] + NOTE_REGION_TOP + 30;
            int markersBefore = markerCount(context);
            context.getInput().holdShift();
            mouseDown(context, grid[0] + NOTE_REGION_LEFT + 20 * PX_PER_BEAT, markerY, InputConstants.MOUSE_BUTTON_LEFT);
            mouseDragTo(context, grid[0] + NOTE_REGION_LEFT + 25 * PX_PER_BEAT, markerY, InputConstants.MOUSE_BUTTON_LEFT, 15, 0);
            mouseUp(context, grid[0] + NOTE_REGION_LEFT + 25 * PX_PER_BEAT, markerY, InputConstants.MOUSE_BUTTON_LEFT);
            context.getInput().releaseShift();
            check(markerCount(context) == markersBefore + 1, "Expected shift+drag to add a crescendo volume marker");
            // Dismiss the marker edit box so it doesn't intercept the next clicks.
            context.runOnClient(client -> ((GuiMusicSheet) client.gui.screen()).updateButtons());

            // Shift + right drag selects beats across every pitch, and a plain right drag a rectangular (note-bounded) selection.
            context.getInput().holdShift();
            mouseDown(context, grid[0] + NOTE_REGION_LEFT + 5 * PX_PER_BEAT, grid[1] + NOTE_REGION_TOP + 20, InputConstants.MOUSE_BUTTON_RIGHT);
            mouseDragTo(context, grid[0] + NOTE_REGION_LEFT + 15 * PX_PER_BEAT, grid[1] + NOTE_REGION_TOP + 50, InputConstants.MOUSE_BUTTON_RIGHT, 30, 30);
            mouseUp(context, grid[0] + NOTE_REGION_LEFT + 15 * PX_PER_BEAT, grid[1] + NOTE_REGION_TOP + 50, InputConstants.MOUSE_BUTTON_RIGHT);
            context.getInput().releaseShift();
            check(!boolField(context, s -> s.rectSelection), "Expected shift+right-drag to select beats across every pitch");
            check(intField(context, s -> s.editCursorEnd - s.editCursor) > 0,
                    "Expected the shift+right-drag selection to span multiple beats");
            mouseDown(context, grid[0] + NOTE_REGION_LEFT + 5 * PX_PER_BEAT, grid[1] + NOTE_REGION_TOP + 20, InputConstants.MOUSE_BUTTON_RIGHT);
            mouseDragTo(context, grid[0] + NOTE_REGION_LEFT + 15 * PX_PER_BEAT, grid[1] + NOTE_REGION_TOP + 50, InputConstants.MOUSE_BUTTON_RIGHT, 30, 30);
            mouseUp(context, grid[0] + NOTE_REGION_LEFT + 15 * PX_PER_BEAT, grid[1] + NOTE_REGION_TOP + 50, InputConstants.MOUSE_BUTTON_RIGHT);
            check(boolField(context, s -> s.rectSelection), "Expected a plain right-drag to start a rectangular selection");
            check(intField(context, s -> s.editCursorEnd - s.editCursor) > 0,
                    "Expected the rectangular selection to span multiple beats");

            // Left-dragging a note moves it, but never onto another note's start; a plain click still removes it.
            assertDraggingMovesNotes(context);

            // Signing overlay: the prompt text must actually render over the white box
            // (regression: color-0 text became invisible with the 1.21.6 GUI rework).
            pressButton(context, "buttonSign", 1);
            check(boolField(context, s -> s.gettingSigned), "Expected the sign button to enter signing mode");
            context.waitTicks(2);
            int[] box = signingBoxFramebufferRect(context);
            assertSigningTextRendered(context.takeScreenshot("music_sheet_signing_live"), box);
            pressButton(context, "buttonCancel", 1);
            check(!boolField(context, s -> s.gettingSigned), "Expected cancel to leave signing mode");

            context.setScreen(() -> null);
        }
    }

    // Pixels in the tick strip below the note region that still show the sheet texture's grid colour.
    private static int countTextureGridTicks(ClientGameTestContext context, String screenshotName) {
        int[] origin = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            return new int[]{sheet.noteImageLeftX, sheet.noteImageY, client.getWindow().getGuiScale()};
        });
        BufferedImage image = readScreenshot(context.takeScreenshot(screenshotName));
        int scale = origin[2];
        int count = 0;
        for (int y = GuiMusicSheet.NOTE_REGION_BOTTOM; y < GuiMusicSheet.GRID_TICKS_BOTTOM; y++) {
            for (int x = GuiMusicSheet.NOTE_REGION_LEFT; x < GuiMusicSheet.NOTE_REGION_RIGHT; x++) {
                int rgb = image.getRGB((origin[0] + x) * scale + scale / 2, (origin[1] + y) * scale + scale / 2);
                if (isNearColor(rgb, TEXTURE_GRID_COLOR)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void assertZoomButtons(ClientGameTestContext context) {
        moveCursorTo(context, 0, 0);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.resetZoom();
            sheet.setSliderPos(40);
        });
        int[] reset = widgetPos(context, "buttonResetZoom");
        int[] zoomIn = widgetPos(context, "buttonZoomIn");
        int[] zoomOut = widgetPos(context, "buttonZoomOut");
        check(zoomIn[0] == reset[0] && zoomOut[0] == reset[0] && reset[1] < zoomIn[1] && zoomIn[1] < zoomOut[1],
                "Expected the zoom in and out buttons stacked under the reset button");

        for (int direction : new int[]{1, -1}) {
            String name = direction > 0 ? "buttonZoomIn" : "buttonZoomOut";
            int[] pos = direction > 0 ? zoomIn : zoomOut;
            for (int step = 0; step < GuiMusicSheet.MAX_ZOOM_LEVEL; step++) {
                check(isWidgetActive(context, name), "Expected " + name + " to be enabled before the zoom limit");
                int[] before = centerBeatNoteAndCellSize(context);
                clickAt(context, pos[0] + 8, pos[1] + 8, InputConstants.MOUSE_BUTTON_LEFT);
                int[] after = centerBeatNoteAndCellSize(context);
                check(Integer.signum(after[2] - before[2]) == direction,
                        "Expected " + name + " to change the cell size from " + before[2] + ", got " + after[2]);
                check(after[0] == before[0], "Expected " + name + " to hold beat " + before[0]
                        + " at the grid center, got " + after[0]);
                int centerNote = before[1];
                check(context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).isNoteVisible(centerNote)),
                        "Expected note " + centerNote + " at the grid center to stay visible after " + name);
            }
            check(!isWidgetActive(context, name), "Expected " + name + " to be disabled at the zoom limit");
            int cellSize = centerBeatNoteAndCellSize(context)[2];
            clickAt(context, pos[0] + 8, pos[1] + 8, InputConstants.MOUSE_BUTTON_LEFT);
            check(centerBeatNoteAndCellSize(context)[2] == cellSize, "Expected disabled " + name + " to do nothing");

            if (direction > 0) {
                // At the closest zoom: a greyed-out plus, and an enabled minus with no vertical stroke.
                context.waitTicks(2);
                int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
                BufferedImage image = readScreenshot(context.takeScreenshot("music_sheet_zoom_buttons_max"));
                int plusStroke = image.getRGB((zoomIn[0] + 7) * scale + scale / 2, (zoomIn[1] + 5) * scale + scale / 2);
                int minusAbove = image.getRGB((zoomOut[0] + 7) * scale + scale / 2, (zoomOut[1] + 5) * scale + scale / 2);
                int minusStroke = image.getRGB((zoomOut[0] + 7) * scale + scale / 2, (zoomOut[1] + 7) * scale + scale / 2);
                check(isNearColor(plusStroke, 0x999999), "Expected a greyed-out plus on the disabled zoom in button, got #"
                        + Integer.toHexString(plusStroke & 0xFFFFFF));
                check(isNearColor(minusAbove, 0x555555), "Expected no vertical stroke on the zoom out button, got #"
                        + Integer.toHexString(minusAbove & 0xFFFFFF));
                check(isNearColor(minusStroke, 0xFFFFFF), "Expected a white minus on the enabled zoom out button, got #"
                        + Integer.toHexString(minusStroke & 0xFFFFFF));
            }
        }
    }

    private static void assertMiddleDragPans(ClientGameTestContext context, int[] layout) {
        // The note placed by the earlier mouse click, at the default view.
        double noteX = layout[0] + NOTE_REGION_LEFT + MOUSE_NOTE_BEAT * PX_PER_BEAT + 1;
        double noteY = layout[1] + NOTE_REGION_TOP + 30;
        int notesBefore = noteCount(context);
        int rowsBefore = intField(context, GuiMusicSheet::noteRowOffset);

        // A middle press that moves less than the pan threshold is a click, opening the edit box on release.
        mouseDown(context, noteX, noteY, InputConstants.MOUSE_BUTTON_MIDDLE);
        mouseDragTo(context, noteX + 1, noteY, InputConstants.MOUSE_BUTTON_MIDDLE, 1, 0);
        check(!noteEditBoxVisible(context), "Expected the note edit box to wait for the middle button release");
        check(intField(context, s -> s.sliderPosition) == 0, "Expected a 1 px middle drag not to pan");
        mouseUp(context, noteX + 1, noteY, InputConstants.MOUSE_BUTTON_MIDDLE);
        check(noteEditBoxVisible(context), "Expected a middle click on a note to open its edit box");
        clickAt(context, noteX, noteY, InputConstants.MOUSE_BUTTON_MIDDLE);
        check(!noteEditBoxVisible(context), "Expected a second middle click to close the note edit box");

        // Dragging from the note pans the sheet with the cursor instead of editing or moving the note.
        mouseDown(context, noteX, noteY, InputConstants.MOUSE_BUTTON_MIDDLE);
        mouseDragTo(context, noteX - 5 * PX_PER_BEAT, noteY - 2 * PX_PER_BEAT, InputConstants.MOUSE_BUTTON_MIDDLE, -15, -6);
        check(intField(context, s -> s.sliderPosition) == 5, "Expected dragging 5 cells left to pan 5 beats forward, got "
                + intField(context, s -> s.sliderPosition));
        check(intField(context, GuiMusicSheet::noteRowOffset) == rowsBefore - 2,
                "Expected dragging 2 cells up to pan 2 rows down, got row " + intField(context, GuiMusicSheet::noteRowOffset));
        mouseUp(context, noteX - 5 * PX_PER_BEAT, noteY - 2 * PX_PER_BEAT, InputConstants.MOUSE_BUTTON_MIDDLE);
        check(!noteEditBoxVisible(context), "Expected a middle drag from a note not to open its edit box");
        check(noteCount(context) == notesBefore && hasNoteAtTime(context, MOUSE_NOTE_BEAT),
                "Expected a middle drag to leave the notes as they were");

        // Past an edge the drag re-anchors, so dragging back pans right away.
        mouseDown(context, noteX, noteY, InputConstants.MOUSE_BUTTON_MIDDLE);
        mouseDragTo(context, noteX + 8 * PX_PER_BEAT, noteY, InputConstants.MOUSE_BUTTON_MIDDLE, 24, 0);
        check(intField(context, s -> s.sliderPosition) == 0, "Expected panning to stop at the first beat");
        mouseDragTo(context, noteX + 6 * PX_PER_BEAT, noteY, InputConstants.MOUSE_BUTTON_MIDDLE, -6, 0);
        check(intField(context, s -> s.sliderPosition) == 2, "Expected dragging back from the edge to pan 2 beats, got "
                + intField(context, s -> s.sliderPosition));
        mouseUp(context, noteX + 6 * PX_PER_BEAT, noteY, InputConstants.MOUSE_BUTTON_MIDDLE);

        // When zoomed in, one cell is still one beat and one row.
        int[] before = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.changeZoom(1);
            sheet.changeZoom(1);
            return new int[]{sheet.sliderPosition, sheet.noteRowOffset(), sheet.pixelsPerBeat()};
        });
        int cell = before[2];
        double centerX = layout[0] + NOTE_REGION_LEFT + GuiMusicSheet.GRID_CENTER_X;
        double centerY = layout[1] + NOTE_REGION_TOP + GuiMusicSheet.GRID_CENTER_Y;
        mouseDown(context, centerX, centerY, InputConstants.MOUSE_BUTTON_MIDDLE);
        mouseDragTo(context, centerX - 4 * cell, centerY + 3 * cell, InputConstants.MOUSE_BUTTON_MIDDLE, -4.0 * cell, 3.0 * cell);
        mouseUp(context, centerX - 4 * cell, centerY + 3 * cell, InputConstants.MOUSE_BUTTON_MIDDLE);
        check(intField(context, s -> s.sliderPosition) == before[0] + 4, "Expected a zoomed drag of 4 cells left to pan 4 beats");
        check(intField(context, GuiMusicSheet::noteRowOffset) == before[1] + 3,
                "Expected a zoomed drag of 3 cells down to pan 3 rows up");
    }

    private static boolean noteEditBoxVisible(ClientGameTestContext context) {
        return context.computeOnClient(client -> Objects.requireNonNull(((GuiMusicSheet) client.gui.screen()).noteEditBox).isVisible());
    }

    // The beat and note under the grid center, and the zoomed cell size in px.
    private static int[] centerBeatNoteAndCellSize(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            return new int[]{sheet.sliderPosition + GuiMusicSheet.GRID_CENTER_X / sheet.pixelsPerBeat(),
                    sheet.noteFromPixelY(GuiMusicSheet.GRID_CENTER_Y), sheet.pixelsPerBeat()};
        });
    }

    private static int[] widgetPos(ClientGameTestContext context, String fieldName) {
        return context.computeOnClient(client -> {
            AbstractWidget widget = readField(client.gui.screen(), GuiMusicSheet.class, fieldName);
            return new int[]{widget.getX(), widget.getY()};
        });
    }

    private static boolean isWidgetActive(ClientGameTestContext context, String fieldName) {
        return context.computeOnClient(client -> {
            AbstractWidget widget = readField(client.gui.screen(), GuiMusicSheet.class, fieldName);
            return widget.isActive();
        });
    }

    private static void assertCoveredByNoteEditBox(ClientGameTestContext context, String fieldName) {
        int[] center = context.computeOnClient(client -> {
            AbstractWidget widget = readField(client.gui.screen(), GuiMusicSheet.class, fieldName);
            return new int[]{widget.getX() + widget.getWidth() / 2, widget.getY() + widget.getHeight() / 2,
                    client.getWindow().getGuiScale()};
        });
        moveCursorTo(context, center[0], center[1]);
        context.waitTicks(2);
        check(isHovered(context, fieldName), "Expected " + fieldName + " to show hover with nothing over it");

        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            GuiMusicSheet.NoteEditBox box = Objects.requireNonNull(sheet.noteEditBox);
            box.appear(center[0] - EDIT_BOX_BLANK_X, center[1] - EDIT_BOX_BLANK_Y, sheet.notes.getFirst());
            check(box.isMouseOver(center[0], center[1]), "Expected the note edit box to cover " + fieldName);
        });
        context.waitTicks(2);
        check(!isHovered(context, fieldName), "Expected " + fieldName + " under the note edit box to show no hover");
        check(isHovered(context, "noteEditBox"), "Expected the note edit box to take the hover over " + fieldName);

        int scale = center[2];
        BufferedImage image = readScreenshot(context.takeScreenshot("music_sheet_covered_" + fieldName));
        int rgb = image.getRGB(center[0] * scale + scale / 2, center[1] * scale + scale / 2);
        check(isNearColor(rgb, EDIT_BOX_BACKGROUND), "Expected the note edit box to be drawn over " + fieldName
                + ", got #" + Integer.toHexString(rgb & 0xFFFFFF));

        context.runOnClient(client -> ((GuiMusicSheet) client.gui.screen()).updateButtons());
        moveCursorTo(context, 0, 0);
    }

    private static void assertNoteEditBoxClicksAreSilent(ClientGameTestContext context) {
        AtomicInteger clicks = new AtomicInteger();
        Identifier clickSound = SoundEvents.UI_BUTTON_CLICK.value().location();
        SoundEventListener listener = (sound, accessor, range, loaded) -> {
            if (clickSound.equals(sound.getIdentifier())) {
                clicks.incrementAndGet();
            }
        };
        context.runOnClient(client -> client.getSoundManager().addListener(listener));
        try {
            context.runOnClient(client -> AbstractWidget.playButtonClickSound(client.getSoundManager()));
            if (clicks.get() == 0) {
                // Without a running sound engine no click can be heard, so there is nothing to compare.
                return;
            }
            clicks.set(0);
            int[] targets = context.computeOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                GuiMusicSheet.NoteEditBox box = Objects.requireNonNull(sheet.noteEditBox);
                box.appear(sheet.noteImageLeftX + 120, sheet.noteImageY + 60, sheet.notes.getFirst());
                return new int[]{box.buttonLengthUp.getX() + 2, box.buttonLengthUp.getY() + 2,
                        box.sliderVelocity.getX() + 20, box.sliderVelocity.getY() + 5,
                        box.getX() + EDIT_BOX_BLANK_X, box.getY() + EDIT_BOX_BLANK_Y};
            });
            int lengthBefore = context.computeOnClient(client -> (int) ((GuiMusicSheet) client.gui.screen()).notes.getFirst().length);
            for (int i = 0; i < targets.length; i += 2) {
                clickAt(context, targets[i], targets[i + 1], InputConstants.MOUSE_BUTTON_LEFT);
            }
            context.waitTicks(2);
            check(clicks.get() == 0, "Expected clicks inside the note edit box to be silent, heard " + clicks.get());
            check(context.computeOnClient(client -> (int) ((GuiMusicSheet) client.gui.screen()).notes.getFirst().length)
                    == lengthBefore + 1, "Expected the length button in the note edit box to still lengthen the note");
        } finally {
            context.runOnClient(client -> {
                client.getSoundManager().removeListener(listener);
                ((GuiMusicSheet) client.gui.screen()).updateButtons();
            });
        }
    }

    private static void assertNoteEditBoxSkipsOccupiedPitches(ClientGameTestContext context) {
        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            GuiMusicSheet.NoteEditBox box = Objects.requireNonNull(sheet.noteEditBox);
            MouseButtonInfo press = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0);
            short time = 200;
            byte base = 50;
            NoteEvent moved = new NoteEvent(base, time, (byte) 64, (byte) 1);
            sheet.insertNoteSorted(moved);
            sheet.insertNoteSorted(new NoteEvent((byte) (base + 1), time, (byte) 64, (byte) 1));
            sheet.insertNoteSorted(new NoteEvent((byte) (base + 3), time, (byte) 64, (byte) 1));

            box.appear(sheet.noteImageLeftX + 120, sheet.noteImageY + 60, moved);
            box.buttonNoteUp.onPress(press);
            check(moved.note == base + 2, "Expected note up to skip the taken pitch " + (base + 1) + ", got " + moved.note);
            box.buttonNoteUp.onPress(press);
            check(moved.note == base + 4, "Expected note up to skip the taken pitch " + (base + 3) + ", got " + moved.note);
            box.buttonNoteDown.onPress(press);
            check(moved.note == base + 2, "Expected note down to skip the taken pitch " + (base + 3) + ", got " + moved.note);

            NoteEvent top = new NoteEvent((byte) (IItemInstrument.MAX_NOTE - 1), time, (byte) 64, (byte) 1);
            sheet.insertNoteSorted(top);
            sheet.insertNoteSorted(new NoteEvent((byte) IItemInstrument.MAX_NOTE, time, (byte) 64, (byte) 1));
            box.appear(sheet.noteImageLeftX + 120, sheet.noteImageY + 60, top);
            box.buttonNoteUp.onPress(press);
            check(top.note == IItemInstrument.MAX_NOTE - 1, "Expected note up to stay put with only taken pitches above, got " + top.note);

            sheet.notes.removeIf(note -> note.time == time);
            sheet.updateButtons();
            sheet.updateLength();
        });
    }

    private static void assertNoteEditBoxShowsGlissando(ClientGameTestContext context) {
        final short time = 220;
        final String arrow = " → ";
        int[] row = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            GuiMusicSheet.NoteEditBox box = Objects.requireNonNull(sheet.noteEditBox);
            MouseButtonInfo press = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0);
            int boxX = sheet.noteImageLeftX + 120;
            int boxY = sheet.noteImageY + 20;

            NoteEvent plain = new NoteEvent((byte) 60, time, (byte) 64, (byte) 4);
            sheet.insertNoteSorted(plain);
            box.appear(boxX, boxY, plain);
            int plainHeight = box.getHeight();
            int plainVibratoY = box.vibrato.button.getY() - box.getY();
            check(!box.buttonClearGlissando.isVisible(), "Expected no glissando row for a note without glissando");
            check(box.buttonAddGlissando.isVisible(), "Expected an add glissando button for a note without glissando");
            check(box.buttonAddGlissando.getY() + box.buttonAddGlissando.getHeight() <= box.vibrato.button.getY(),
                    "Expected the add glissando button above the vibrato button");

            NoteEvent slide = new NoteEvent((byte) 60, (short) (time + 10), (byte) 64, (byte) 4);
            slide.setGlissandoWaypoints(new byte[]{4, 7}, new byte[]{50, 100});
            sheet.insertNoteSorted(slide);
            box.appear(boxX, boxY, slide);
            check(box.buttonClearGlissando.isVisible(), "Expected a remove button on the glissando row");
            check(!box.buttonAddGlissando.isVisible(), "Expected no add glissando button for a note that has a glissando");
            check(box.getHeight() == plainHeight && box.vibrato.button.getY() - box.getY() == plainVibratoY,
                    "Expected the glissando row to take the add button's place without moving the vibrato controls");
            checkText(box.glissandoSummary(client.font), "C4" + arrow + "E4" + arrow + "G4");
            checkText(box.glissandoTooltip().get(1), "Beat 2" + arrow + "E4 (+4)");
            checkText(box.glissandoTooltip().get(2), "Beat 4" + arrow + "G4 (+7)");

            // Points are stored relative to the note and as a share of its length, so both edits move them.
            box.buttonLengthUp.onPress(press);
            checkText(box.glissandoTooltip().get(1), "Beat 2.5" + arrow + "E4 (+4)");
            box.buttonNoteUp.onPress(press);
            checkText(box.glissandoSummary(client.font), "C#4" + arrow + "F4" + arrow + "G#4");

            NoteEvent winding = new NoteEvent((byte) 60, (short) (time + 20), (byte) 64, (byte) 8);
            winding.setGlissandoWaypoints(new byte[]{1, 3, 5, 7, 8}, null);
            sheet.insertNoteSorted(winding);
            box.appear(boxX, boxY, winding);
            checkText(box.glissandoSummary(client.font), "C4" + arrow + "…" + arrow + "G#4");
            checkText(box.glissandoTooltip().get(1), "Beat 1.6" + arrow + "C#4 (+1)");
            checkText(box.glissandoTooltip().get(5), "Beat 8" + arrow + "G#4 (+8)");

            // A target below the instrument range is named and flagged in red instead of crashing the render.
            NoteEvent low = new NoteEvent((byte) IItemInstrument.MIN_NOTE, (short) (time + 30), (byte) 64, (byte) 2);
            low.setGlissando(true, (byte) -3);
            sheet.insertNoteSorted(low);
            box.appear(boxX, boxY, low);
            Component lowSummary = box.glissandoSummary(client.font);
            checkText(lowSummary, "A0" + arrow + "F#0");
            Component lowTarget = lowSummary.getSiblings().getLast();
            check(lowTarget.getStyle().getColor() != null, "Expected the out-of-range target to be coloured");

            box.appear(boxX, boxY, slide);
            return new int[]{box.getX() + 5, box.getY() + 53, box.buttonClearGlissando.getX(), client.getWindow().getGuiScale()};
        });
        context.waitTicks(2);
        check(countGlissandoRowPixels(context, row, "note_edit_box_glissando") > 20,
                "Expected the glissando row to be drawn in the glissando blue");

        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            GuiMusicSheet.NoteEditBox box = Objects.requireNonNull(sheet.noteEditBox);
            NoteEvent slide = sheet.notes.stream().filter(note -> note.time == time + 10).findFirst().orElseThrow();
            box.appear(sheet.noteImageLeftX + 120, sheet.noteImageY + 20, slide);
            box.buttonClearGlissando.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            check(!slide.hasGlissando(), "Expected the remove button to clear the glissando");
            check(!box.buttonClearGlissando.isVisible(), "Expected the glissando row to disappear after removal");
            check(box.buttonAddGlissando.isVisible(), "Expected the add glissando button to return after removal");
        });
        context.waitTicks(2);
        check(countGlissandoRowPixels(context, row, "note_edit_box_glissando_removed") == 0,
                "Expected no glissando row after removing the glissando");

        context.runOnClient(client -> ((GuiMusicSheet) client.gui.screen()).updateButtons());
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        check(context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).notes.stream()
                        .anyMatch(note -> note.time == time + 10 && note.hasGlissando())),
                "Expected undo to restore the removed glissando");

        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.notes.removeIf(note -> note.time >= time && note.time <= time + 30);
            sheet.updateButtons();
            sheet.updateLength();
        });
    }

    private static void assertNoteEditBoxAddsGlissando(ClientGameTestContext context) {
        final short time = 60;
        Object[] setup = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.setSliderPos(0);
            NoteEvent note = new NoteEvent((byte) sheet.noteFromPixelY(DRAG_ROW_B_Y), time, (byte) 64, (byte) 4);
            sheet.insertNoteSorted(note);
            sheet.updateLength();
            GuiMusicSheet.NoteEditBox box = Objects.requireNonNull(sheet.noteEditBox);
            box.appear(sheet.noteImageLeftX + 120, sheet.noteImageY + 20, note);
            return new Object[]{note, new int[]{sheet.noteImageLeftX, sheet.noteImageY,
                    sheet.noteFromPixelY(DRAG_ROW_A_Y) - note.note,
                    box.buttonAddGlissando.getX() + 5, box.buttonAddGlissando.getY() + 5}};
        });
        NoteEvent note = (NoteEvent) setup[0];
        int[] origin = (int[]) setup[1];

        // The click lands on the button only: no waypoint is placed under it once glissando mode starts.
        clickAt(context, origin[3], origin[4], InputConstants.MOUSE_BUTTON_LEFT);
        check(context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            return !Objects.requireNonNull(sheet.noteEditBox).isVisible() && sheet.glissandoMode
                    && sheet.glissandoSourceNote == note
                    && Objects.requireNonNull(sheet.glissandoPendingWaypoints).isEmpty();
        }), "Expected the add glissando button to close the box and start a glissando from its note");

        // Clicking the note's last beat at another pitch finishes the glissando, as after picking the note in glissando mode.
        clickAt(context, beatX(origin, time + 3), rowY(origin, DRAG_ROW_A_Y), InputConstants.MOUSE_BUTTON_LEFT);
        String result = context.computeOnClient(client ->
                ((GuiMusicSheet) client.gui.screen()).glissandoMode + " " + Arrays.toString(note.getEffectiveWaypoints()));
        check(result.equals("false [" + origin[2] + "]"),
                "Expected the target click to finish a glissando of " + origin[2] + " semitones, got " + result);

        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.notes.remove(note);
            sheet.updateButtons();
            sheet.updateLength();
        });
    }

    private static void assertGlissandoStaysWithinThreeOctaves(ClientGameTestContext context) {
        final short time = 60;
        // The top and bottom grid rows, and the row 30 semitones above the bottom one.
        final int topRowY = 1;
        final int bottomRowY = 47 * PX_PER_BEAT + 1;
        final int nearRowY = 17 * PX_PER_BEAT + 1;
        Object[] setup = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.setSliderPos(0);
            NoteEvent low = new NoteEvent((byte) sheet.noteFromPixelY(bottomRowY), time, (byte) 64, (byte) 4);
            NoteEvent high = new NoteEvent((byte) sheet.noteFromPixelY(topRowY), (short) (time + 10), (byte) 64, (byte) 4);
            sheet.insertNoteSorted(low);
            sheet.insertNoteSorted(high);
            sheet.updateLength();
            return new Object[]{low, high, new int[]{sheet.noteImageLeftX, sheet.noteImageY,
                    high.note - low.note, sheet.noteFromPixelY(nearRowY) - low.note}};
        });
        NoteEvent low = (NoteEvent) setup[0];
        NoteEvent high = (NoteEvent) setup[1];
        int[] origin = (int[]) setup[2];
        check(origin[2] == 47 && origin[3] == 30, "Expected the grid to show 48 rows, got a span of " + origin[2]
                + " and a near row " + origin[3] + " semitones up");

        // Up from the bottom row: the top row point is held to 36 semitones while the nearer last point keeps its 30.
        pressKey(context, InputConstants.KEY_G, 0, 0);
        clickAt(context, beatX(origin, time), rowY(origin, bottomRowY), InputConstants.MOUSE_BUTTON_LEFT);
        clickAt(context, beatX(origin, time + 1), rowY(origin, topRowY), InputConstants.MOUSE_BUTTON_LEFT);
        clickAt(context, beatX(origin, time + 3), rowY(origin, nearRowY), InputConstants.MOUSE_BUTTON_LEFT);
        String up = context.computeOnClient(client -> Arrays.toString(low.getEffectiveWaypoints()));
        check("[36, 30]".equals(up), "Expected glissando points up to stay within 36 semitones, got " + up);

        // Down from the top row: the bottom row point is held to -36 semitones.
        pressKey(context, InputConstants.KEY_G, 0, 0);
        clickAt(context, beatX(origin, time + 10), rowY(origin, topRowY), InputConstants.MOUSE_BUTTON_LEFT);
        clickAt(context, beatX(origin, time + 13), rowY(origin, bottomRowY), InputConstants.MOUSE_BUTTON_LEFT);
        String down = context.computeOnClient(client ->
                ((GuiMusicSheet) client.gui.screen()).glissandoMode + " " + Arrays.toString(high.getEffectiveWaypoints()));
        check("false [-36]".equals(down), "Expected a glissando point down to stay within 36 semitones, got " + down);

        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.notes.remove(low);
            sheet.notes.remove(high);
            sheet.updateButtons();
            sheet.updateLength();
        });
    }

    private static void assertNoteEditBoxShowsVibratoPreview(ClientGameTestContext context) {
        final short time = 260;
        final int amplitude = VibratoControls.PREVIEW_AMPLITUDE;
        assertVibratoPreviewShape();

        moveCursorTo(context, 0, 0);
        int[] preview = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            GuiMusicSheet.NoteEditBox box = Objects.requireNonNull(sheet.noteEditBox);
            NoteEvent note = vibratoNote(time, NoteEvent.MAX_VIBRATO_DEPTH_CENTS, 40, 0, 0);
            sheet.insertNoteSorted(note);
            box.appear(sheet.noteImageLeftX + 120, sheet.noteImageY + 20, note);
            int top = box.vibrato.button.getY() + VibratoControls.PREVIEW_Y;
            check(box.vibrato.button.getY() + box.vibrato.button.getHeight() <= top, "Expected the vibrato preview below the vibrato button");
            check(top + VibratoControls.PREVIEW_HEIGHT <= box.vibrato.sliderDepth.getY(),
                    "Expected the vibrato preview above the depth slider");
            check(box.vibrato.sliderFade.getY() + box.vibrato.sliderFade.getHeight() <= box.getY() + box.getHeight(),
                    "Expected the edit box to fit the vibrato sliders below the preview");
            return new int[]{box.vibrato.button.getX(), top, client.getWindow().getGuiScale(),
                    box.vibrato.sliderDepth.getX(), box.vibrato.sliderDepth.getY()};
        });
        context.waitTicks(2);
        int fullDepthRows = countVibratoPreviewRows(context, preview, "note_edit_box_vibrato_preview");
        check(fullDepthRows == 2 * amplitude + 1, "Expected a full-depth wave to span " + (2 * amplitude + 1) + " rows, got " + fullDepthRows);

        // Clicking the depth slider's left end drops it to the minimum, and the next frame draws a shallower wave.
        clickAt(context, preview[3] + 1, preview[4] + 5, InputConstants.MOUSE_BUTTON_LEFT);
        int depth = context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).notes.stream()
                .filter(note -> note.time == time).findFirst().orElseThrow().vibratoDepthCents());
        check(depth == NoteEvent.MIN_VIBRATO_DEPTH_CENTS, "Expected the depth slider's left end to set the minimum depth, got " + depth);
        context.waitTicks(2);
        int shallowRows = countVibratoPreviewRows(context, preview, "note_edit_box_vibrato_preview_shallow");
        check(shallowRows > 1 && shallowRows < fullDepthRows,
                "Expected the minimum depth to draw a shallower but visible wave, got " + shallowRows + " rows");

        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.notes.removeIf(note -> note.time == time);
            sheet.updateButtons();
            sheet.updateLength();
        });
    }

    private static void assertBrushEffectGivesVibrato(ClientGameTestContext context, int[] layout) {
        final int vibratoBeat = 80;
        final int plainBeat = 82;
        final double gridY = layout[1] + NOTE_REGION_TOP + 30;
        final String expected = NoteEvent.MAX_VIBRATO_DEPTH_CENTS + "c " + NoteEvent.MIN_VIBRATO_RATE_TENTHS_HZ / 10.0f + "Hz 0% 0%";
        try {
            moveCursorTo(context, 0, 0);
            int[] effectButton = context.computeOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                Button button = readField(sheet, GuiMusicSheet.class, "buttonBrushEffect");
                AbstractWidget volume = readField(sheet, GuiMusicSheet.class, "sliderNoteVolume");
                check(button.getX() == volume.getX() && button.getWidth() == volume.getWidth()
                        && button.getY() >= volume.getY() + volume.getHeight(), "Expected the brush effect button right under the brush volume slider");
                check(client.font.width(button.getMessage()) <= button.getWidth() - 4,
                        "Expected \"" + button.getMessage().getString() + "\" to fit on the brush effect button");
                return new int[]{button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2, button.getY() + button.getHeight(),
                        button.getX(), button.getY(), button.getWidth(), button.getHeight(), client.getWindow().getGuiScale()};
            });
            int[] effectButtonRect = Arrays.copyOfRange(effectButton, 3, 8);
            clickAt(context, effectButton[0], effectButton[1], InputConstants.MOUSE_BUTTON_LEFT);
            int[] toggle = context.computeOnClient(client -> {
                GuiMusicSheet.BrushEffectBox box = brushEffectBox(client);
                check(box.isVisible(), "Expected the brush effect button to open its box");
                check(box.getY() >= effectButton[2], "Expected the brush effect box below its button");
                check(!box.vibrato.sliderDepth.isVisible(), "Expected the brush to start without vibrato");
                return new int[]{box.vibrato.button.getX() + 5, box.vibrato.button.getY() + 5};
            });

            // Turn the brush vibrato on, then drag the sliders to their ends: full depth, slowest rate, no delay or fade-in.
            clickAt(context, toggle[0], toggle[1], InputConstants.MOUSE_BUTTON_LEFT);
            int[] controls = context.computeOnClient(client -> {
                GuiMusicSheet.BrushEffectBox box = brushEffectBox(client);
                VibratoControls vibrato = box.vibrato;
                check(GuiMusicSheet.brushEffect.hasVibrato(), "Expected the box's vibrato button to turn the brush vibrato on");
                check(vibrato.sliderFade.isVisible() && vibrato.sliderFade.getY() + vibrato.sliderFade.getHeight() <= box.getY() + box.getHeight(),
                        "Expected the brush effect box to grow to show the vibrato sliders");
                return new int[]{
                        vibrato.sliderDepth.getX() + vibrato.sliderDepth.getWidth() - 1, vibrato.sliderDepth.getY() + 5,
                        vibrato.sliderRate.getX() + 1, vibrato.sliderRate.getY() + 5,
                        vibrato.sliderDelay.getX() + 1, vibrato.sliderDelay.getY() + 5,
                        vibrato.sliderFade.getX() + 1, vibrato.sliderFade.getY() + 5,
                        vibrato.button.getX(), vibrato.button.getY() + VibratoControls.PREVIEW_Y, client.getWindow().getGuiScale()};
            });
            for (int i = 0; i < 8; i += 2) {
                clickAt(context, controls[i], controls[i + 1], InputConstants.MOUSE_BUTTON_LEFT);
            }
            String brushVibrato = context.computeOnClient(client -> describeVibrato(GuiMusicSheet.brushEffect));
            check(brushVibrato.equals(expected), "Expected the box's sliders to set the brush vibrato to " + expected + ", got " + brushVibrato);
            context.waitTicks(2);
            int rows = countVibratoPreviewRows(context, new int[]{controls[8], controls[9], controls[10]}, "brush_effect_box_vibrato");
            check(rows == 2 * VibratoControls.PREVIEW_AMPLITUDE + 1, "Expected the box to preview the brush's full-depth vibrato, got " + rows + " rows");

            // Pressing the button again closes the box, and the next note placed in the grid takes the brush vibrato.
            clickAt(context, effectButton[0], effectButton[1], InputConstants.MOUSE_BUTTON_LEFT);
            check(!context.computeOnClient(client -> brushEffectBox(client).isVisible()), "Expected a second press of the brush effect button to close its box");
            context.waitTicks(2);
            int tinted = countVibratoTintPixels(context, effectButtonRect, "brush_effect_button_tinted");
            check(tinted > 20, "Expected the brush effect button's label tinted purple while the brush adds vibrato, got " + tinted + " purple pixels");
            clickAt(context, beatX(layout, vibratoBeat), gridY, InputConstants.MOUSE_BUTTON_LEFT);
            check(hasNoteAtTime(context, vibratoBeat), "Expected a click in the grid to place a note on beat " + vibratoBeat);
            String placed = context.computeOnClient(client -> describeVibrato(noteAtTime(client, vibratoBeat)));
            check(placed.equals(expected), "Expected the placed note to get the brush vibrato " + expected + ", got " + placed);

            // With the brush vibrato turned back off, new notes are plain again.
            clickAt(context, effectButton[0], effectButton[1], InputConstants.MOUSE_BUTTON_LEFT);
            clickAt(context, toggle[0], toggle[1], InputConstants.MOUSE_BUTTON_LEFT);
            check(!context.computeOnClient(client -> GuiMusicSheet.brushEffect.hasVibrato() || brushEffectBox(client).vibrato.sliderDepth.isVisible()),
                    "Expected the box's vibrato button to turn the brush vibrato back off");
            clickAt(context, effectButton[0], effectButton[1], InputConstants.MOUSE_BUTTON_LEFT);
            context.waitTicks(2);
            int untinted = countVibratoTintPixels(context, effectButtonRect, "brush_effect_button_plain");
            check(untinted == 0, "Expected the brush effect button's label back to plain without vibrato, got " + untinted + " purple pixels");
            clickAt(context, beatX(layout, plainBeat), gridY, InputConstants.MOUSE_BUTTON_LEFT);
            check(hasNoteAtTime(context, plainBeat), "Expected a click in the grid to place a note on beat " + plainBeat);
            String plain = context.computeOnClient(client -> describeVibrato(noteAtTime(client, plainBeat)));
            check("off".equals(plain), "Expected a note placed with the brush vibrato off to have no vibrato, got " + plain);
        } finally {
            context.runOnClient(client -> {
                GuiMusicSheet.brushEffect.copyVibratoFrom(new NoteEvent());
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                sheet.notes.removeIf(note -> note.time == vibratoBeat || note.time == plainBeat);
                sheet.updateButtons();
                sheet.updateLength();
            });
        }
    }

    // Screen pixels inside the GUI rectangle {x, y, width, height, guiScale} drawn in the vibrato purple.
    private static int countVibratoTintPixels(ClientGameTestContext context, int[] rect, String screenshotName) {
        BufferedImage image = readScreenshot(context.takeScreenshot(screenshotName));
        int scale = rect[4];
        int count = 0;
        for (int y = rect[1] * scale; y < (rect[1] + rect[3]) * scale; y++) {
            for (int x = rect[0] * scale; x < (rect[0] + rect[2]) * scale; x++) {
                if (isNearColor(image.getRGB(x, y), GuiMusicSheet.VIBRATO_WAVE_COLOR & 0xFFFFFF)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static GuiMusicSheet.BrushEffectBox brushEffectBox(Minecraft client) {
        return Objects.requireNonNull(((GuiMusicSheet) client.gui.screen()).brushEffectBox);
    }

    private static NoteEvent noteAtTime(Minecraft client, int time) {
        return ((GuiMusicSheet) client.gui.screen()).notes.stream().filter(note -> note.time == time).findFirst().orElseThrow();
    }

    private static String describeVibrato(NoteEvent note) {
        return note.hasVibrato()
                ? note.vibratoDepthCents() + "c " + note.vibratoRateHz() + "Hz " + note.vibratoDelayPercent() + "% " + note.vibratoFadePercent() + "%"
                : "off";
    }

    // Depth sets how far the wave swings, rate how many wobbles fit, and delay and fade-in where it starts and grows.
    private static void assertVibratoPreviewShape() {
        int amplitude = VibratoControls.PREVIEW_AMPLITUDE;
        int shallowSwing = maxSwing(previewOffsets(NoteEvent.MIN_VIBRATO_DEPTH_CENTS, 40, 0, 0), 0, 1);
        int defaultSwing = maxSwing(previewOffsets(NoteEvent.DEFAULT_VIBRATO_DEPTH_CENTS, 40, 0, 0), 0, 1);
        int fullSwing = maxSwing(previewOffsets(NoteEvent.MAX_VIBRATO_DEPTH_CENTS, 40, 0, 0), 0, 1);
        check(fullSwing == amplitude, "Expected full depth to swing the whole preview amplitude, got " + fullSwing);
        check(shallowSwing > 0 && shallowSwing < defaultSwing && defaultSwing < fullSwing,
                "Expected the swing to grow with depth and stay visible at the minimum, got " + shallowSwing + ", " + defaultSwing + ", " + fullSwing);
        check(defaultSwing >= 2, "Expected the default depth to swing clear of the note's fill, got " + defaultSwing);
        for (int rateTenthsHz : new int[]{20, 80}) {
            int wobbles = countWobbles(previewOffsets(100, rateTenthsHz, 0, 0));
            check(wobbles == rateTenthsHz / 10, "Expected " + rateTenthsHz / 10 + " wobbles at " + rateTenthsHz / 10 + " Hz, got " + wobbles);
        }
        int[] delayed = previewOffsets(100, 40, 50, 0);
        check(maxSwing(delayed, 0, 0.5f) == 0 && maxSwing(delayed, 0.5f, 1) == amplitude,
                "Expected a 50% delay to hold the first half flat and swing fully after it");
        int[] fading = previewOffsets(100, 40, 0, 100);
        check(maxSwing(fading, 0, 0.25f) < maxSwing(fading, 0.75f, 1), "Expected a full-note fade-in to grow the swing along the note");
    }

    private static int[] previewOffsets(int depthCents, int rateTenthsHz, int delayPercent, int fadePercent) {
        NoteEvent note = vibratoNote((short) 0, depthCents, rateTenthsHz, delayPercent, fadePercent);
        return VibratoControls.previewOffsets(note, VibratoControls.WIDTH - 2);
    }

    private static NoteEvent vibratoNote(short time, int depthCents, int rateTenthsHz, int delayPercent, int fadePercent) {
        NoteEvent note = new NoteEvent((byte) 60, time, (byte) 64, (byte) 4);
        note.setVibratoEnabled(true);
        note.setVibratoDepthCents(depthCents);
        note.setVibratoRateTenthsHz(rateTenthsHz);
        note.setVibratoDelayPercent(delayPercent);
        note.setVibratoFadePercent(fadePercent);
        return note;
    }

    // Largest distance from the centre line between two fractions of the preview's width.
    private static int maxSwing(int[] offsets, float from, float to) {
        int max = 0;
        for (int i = Math.round(from * offsets.length); i < Math.round(to * offsets.length); i++) {
            max = Math.max(max, Math.abs(offsets[i]));
        }
        return max;
    }

    // Number of times the wave rises above the centre line.
    private static int countWobbles(int[] offsets) {
        int wobbles = 0;
        int previous = 0;
        for (int offset : offsets) {
            if (previous <= 0 && offset > 0) {
                wobbles++;
            }
            previous = offset;
        }
        return wobbles;
    }

    // Rows of the vibrato preview that have the purple wave drawn in them.
    private static int countVibratoPreviewRows(ClientGameTestContext context, int[] preview, String screenshotName) {
        BufferedImage image = readScreenshot(context.takeScreenshot(screenshotName));
        int scale = preview[2];
        int rows = 0;
        for (int y = preview[1]; y < preview[1] + VibratoControls.PREVIEW_HEIGHT; y++) {
            for (int x = preview[0]; x < preview[0] + VibratoControls.WIDTH; x++) {
                if (isNearColor(image.getRGB(x * scale + scale / 2, y * scale + scale / 2), GuiMusicSheet.VIBRATO_WAVE_COLOR & 0xFFFFFF)) {
                    rows++;
                    break;
                }
            }
        }
        return rows;
    }

    private static void checkText(Component text, String expected) {
        check(text.getString().equals(expected), "Expected \"" + expected + "\", got \"" + text.getString() + "\"");
    }

    // Pixels in the glissando row, left of its remove button, drawn in the glissando blue.
    private static int countGlissandoRowPixels(ClientGameTestContext context, int[] row, String screenshotName) {
        BufferedImage image = readScreenshot(context.takeScreenshot(screenshotName));
        int scale = row[3];
        int count = 0;
        for (int y = row[1]; y < row[1] + 9; y++) {
            for (int x = row[0]; x < row[2]; x++) {
                if (isNearColor(image.getRGB(x * scale + scale / 2, y * scale + scale / 2), 0x4488FF)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void assertDraggingMovesNotes(ClientGameTestContext context) {
        int[] origin = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.setSliderPos(0);
            int pitchA = sheet.noteFromPixelY(DRAG_ROW_A_Y);
            int pitchB = sheet.noteFromPixelY(DRAG_ROW_B_Y);
            sheet.insertNoteSorted(new NoteEvent((byte) pitchA, (short) 40, (byte) 64, (byte) 3));
            sheet.insertNoteSorted(new NoteEvent((byte) pitchB, (short) 46, (byte) 64, (byte) 1));
            sheet.updateLength();
            return new int[]{sheet.noteImageLeftX, sheet.noteImageY, pitchA, pitchB};
        });
        int pitchA = origin[2];
        int pitchB = origin[3];
        int notesBefore = noteCount(context);

        // Grabbed by its second beat, the note keeps that offset and takes the pitch under the cursor.
        mouseDown(context, beatX(origin, 41), rowY(origin, DRAG_ROW_A_Y), InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, beatX(origin, 44), rowY(origin, DRAG_ROW_B_Y), InputConstants.MOUSE_BUTTON_LEFT, 9, 30);
        mouseUp(context, beatX(origin, 44), rowY(origin, DRAG_ROW_B_Y), InputConstants.MOUSE_BUTTON_LEFT);
        check(notesAt(context, 43, pitchB) == 1 && notesAt(context, 40, pitchA) == 0,
                "Expected dragging the note to move it to beat 43 at pitch " + pitchB);
        check(noteCount(context) == notesBefore, "Expected dragging a note to keep the note count");

        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        check(notesAt(context, 40, pitchA) == 1 && notesAt(context, 43, pitchB) == 0,
                "Expected undo to put the dragged note back");

        // Alt-dragging leaves the original in place and drops a full copy; an Alt-click alone changes nothing.
        context.getInput().holdAlt();
        mouseDown(context, beatX(origin, 40), rowY(origin, DRAG_ROW_A_Y), InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, beatX(origin, 50), rowY(origin, DRAG_ROW_B_Y), InputConstants.MOUSE_BUTTON_LEFT, 30, 30);
        mouseUp(context, beatX(origin, 50), rowY(origin, DRAG_ROW_B_Y), InputConstants.MOUSE_BUTTON_LEFT);
        clickAt(context, beatX(origin, 40), rowY(origin, DRAG_ROW_A_Y), InputConstants.MOUSE_BUTTON_LEFT);
        context.getInput().releaseAlt();
        check(notesAt(context, 40, pitchA) == 1 && notesAt(context, 50, pitchB) == 1,
                "Expected alt-dragging to copy the note to beat 50 and keep the original");
        check(noteCount(context) == notesBefore + 1, "Expected alt-dragging to add exactly one note");
        check(context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).notes.stream()
                        .anyMatch(note -> note.time == 50 && note.length == 3)),
                "Expected the copy to keep the original note's length");

        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        check(notesAt(context, 50, pitchB) == 0 && notesAt(context, 40, pitchA) == 1,
                "Expected undo to remove the copied note");

        mouseDown(context, beatX(origin, 40), rowY(origin, DRAG_ROW_A_Y), InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, beatX(origin, 46), rowY(origin, DRAG_ROW_B_Y), InputConstants.MOUSE_BUTTON_LEFT, 18, 30);
        mouseUp(context, beatX(origin, 46), rowY(origin, DRAG_ROW_B_Y), InputConstants.MOUSE_BUTTON_LEFT);
        check(notesAt(context, 40, pitchA) == 1 && notesAt(context, 46, pitchB) == 1,
                "Expected a drag onto another note's start to leave both notes in place");

        clickAt(context, beatX(origin, 40), rowY(origin, DRAG_ROW_A_Y), InputConstants.MOUSE_BUTTON_LEFT);
        check(notesAt(context, 40, pitchA) == 0, "Expected a click without dragging to remove the note");

        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.notes.removeIf(note -> note.time >= 40 && note.time <= 46);
            sheet.updateLength();
        });
    }

    private static double beatX(int[] origin, int beat) {
        return origin[0] + NOTE_REGION_LEFT + beat * PX_PER_BEAT + 1;
    }

    private static double rowY(int[] origin, int regionY) {
        return origin[1] + NOTE_REGION_TOP + regionY;
    }

    private static int notesAt(ClientGameTestContext context, int time, int pitch) {
        return context.computeOnClient(client -> {
            int count = 0;
            for (NoteEvent note : ((GuiMusicSheet) client.gui.screen()).notes) {
                if (note.time == time && note.note == pitch) {
                    count++;
                }
            }
            return count;
        });
    }

    private static void moveCursorTo(ClientGameTestContext context, double guiX, double guiY) {
        double[] windowPerGui = context.computeOnClient(client -> new double[]{
                (double) client.getWindow().getScreenWidth() / client.getWindow().getGuiScaledWidth(),
                (double) client.getWindow().getScreenHeight() / client.getWindow().getGuiScaledHeight()});
        context.getInput().setCursorPos(guiX * windowPerGui[0], guiY * windowPerGui[1]);
    }

    private static boolean isHovered(ClientGameTestContext context, String fieldName) {
        return context.computeOnClient(client -> {
            AbstractWidget widget = readField(client.gui.screen(), GuiMusicSheet.class, fieldName);
            return widget.isHovered();
        });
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

    // The drawSigning box (noteImageLeftX+100, noteImageY+40, 120x100) in framebuffer pixels, inset to skip edges.
    private static int[] signingBoxFramebufferRect(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            int scale = client.getWindow().getGuiScale();
            return new int[]{(sheet.noteImageLeftX + 102) * scale, (sheet.noteImageY + 42) * scale, 116 * scale, 96 * scale};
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

    private static void pressButton(ClientGameTestContext context, String fieldName, int times) {
        for (int i = 0; i < times; i++) {
            context.runOnClient(client -> {
                Button button = readField(client.gui.screen(), GuiMusicSheet.class, fieldName);
                button.onPress(new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            });
            context.waitTick();
        }
    }

    private static int noteCount(ClientGameTestContext context) {
        return context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).notes.size());
    }

    private static int markerCount(ClientGameTestContext context) {
        return context.computeOnClient(client -> ((GuiMusicSheet) client.gui.screen()).volumeMarkers.size());
    }

    private static boolean hasNoteAtTime(ClientGameTestContext context, int time) {
        return context.computeOnClient(client -> {
            for (NoteEvent note : ((GuiMusicSheet) client.gui.screen()).notes) {
                if (note.time == time) {
                    return true;
                }
            }
            return false;
        });
    }

    private static boolean hasNoteWithVolume(ClientGameTestContext context, byte volume) {
        return context.computeOnClient(client -> {
            for (NoteEvent note : ((GuiMusicSheet) client.gui.screen()).notes) {
                if (note.volume == volume) {
                    return true;
                }
            }
            return false;
        });
    }

    private static int bps(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                (int) MusicClientTests.<Byte>readField(client.gui.screen(), GuiMusicSheet.class, "bps"));
    }

    private static int highlightInterval(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                (int) MusicClientTests.<Byte>readField(client.gui.screen(), GuiMusicSheet.class, "highlightInterval"));
    }

    private static int[] layout(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            return new int[]{sheet.noteImageLeftX, sheet.noteImageY};
        });
    }

    private static int intField(ClientGameTestContext context, java.util.function.ToIntFunction<GuiMusicSheet> getter) {
        return context.computeOnClient(client -> getter.applyAsInt((GuiMusicSheet) client.gui.screen()));
    }

    private static boolean boolField(ClientGameTestContext context, java.util.function.Predicate<GuiMusicSheet> getter) {
        return context.computeOnClient(client -> getter.test((GuiMusicSheet) client.gui.screen()));
    }
}

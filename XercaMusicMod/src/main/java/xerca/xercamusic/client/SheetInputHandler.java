package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.StringUtil;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.MusicClipboard;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.VolumeMarker;
import xerca.xercamusic.common.item.IItemInstrument;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Handles all user input (keyboard and mouse) for the music sheet GUI.
 * Extracted from {@link GuiMusicSheet} to improve readability and separation of concerns.
 */
class SheetInputHandler {
    // GUI pixels a pan press must move before it pans instead of clicking.
    private static final double PAN_START_DISTANCE = 2;
    private final GuiMusicSheet gui;
    private @Nullable NoteDrag noteDrag;
    private @Nullable SelectionDrag selectionDrag;
    private @Nullable PanDrag panDrag;
    // The button whose selection drag began in the grid, so dragging it updates the selection even outside the grid, or -1
    private int selectButton = -1;
    // The button placing a note or marker or dragging a note, or -1
    private int editButton = -1;
    // The note each held note key started while recording, released at that pitch even if the octave changed since
    private final Map<InputConstants.Key, Integer> heldKeyNoteIds = new HashMap<>();

    SheetInputHandler(GuiMusicSheet gui) {
        this.gui = gui;
    }

    // --------- Mouse Input ----------

    boolean handleMouseClicked(double dmouseX, double dmouseY, int mouseButton) {
        if (mouseButton == selectButton) {
            selectButton = -1;
        }
        if (gui.helpOn) {
            int mx = (int) Math.round(dmouseX);
            int my = (int) Math.round(dmouseY);
            if (!gui.handleHelpClick(mx, my)) {
                gui.helpOn = false;
                gui.helpSearchFocused = false;
                gui.updateButtons();
            }
            return true;
        }

        if (handleTopLevelMouseClicked(dmouseX, dmouseY, mouseButton)) {
            return true;
        }

        gui.layoutSelectionButtons();
        if (mouseButton == 0 && gui.isOverSelectionMoveHandle(dmouseX, dmouseY)) {
            selectionDrag = grabSelection(dmouseX, dmouseY);
            return true;
        }

        if (gui.callSuperMouseClicked(dmouseX, dmouseY, mouseButton)) {
            gui.setDragging(true);
            return true;
        }

        int mouseX = (int) Math.round(dmouseX);
        int mouseY = (int) Math.round(dmouseY);
        MusicControl drag = MusicControl.forDrag(mouseButton);
        // Glissando mode takes left clicks for its points and right clicks to finish, whatever they are bound to
        boolean glissandoClick = !gui.gettingSigned && gui.glissandoMode && mouseButton <= 1;

        if (drag == MusicControl.PAN && !glissandoClick && !gui.gettingSigned && validClick(mouseX - gui.noteImageLeftX, mouseY - gui.noteImageY)) {
            panDrag = new PanDrag(dmouseX, dmouseY, gui.sliderPosition, gui.noteRowOffset(), mouseButton);
            return true;
        }

        boolean viewingSelfSigned = gui.isSigned && gui.selfSigned;
        boolean composing = !gui.isSigned && !gui.gettingSigned;

        if (glissandoClick && mouseButton == 1) {
            finishGlissando();
            return true;
        }
        if (!gui.gettingSigned && !gui.glissandoMode && (drag == MusicControl.RECT_SELECT || drag == MusicControl.RANGE_SELECT)) {
            int mx = mouseX - gui.noteImageLeftX;
            int my = mouseY - gui.noteImageY;
            if (validClick(mx, my)) {
                selectButton = mouseButton;
                // Held to the visible beats like the drag, since the grid's right edge can show part of a further beat
                gui.editCursor = heldBeat(rawBeat(mx));
                gui.editCursorEnd = gui.editCursor;
                gui.selectionStart = gui.editCursor;
                // A rectangle selects the pitches dragged across, and a range the beats across every pitch
                if (drag == MusicControl.RANGE_SELECT) {
                    gui.rectSelection = false;
                } else {
                    byte note = pixelToNote(my);
                    gui.rectSelection = true;
                    gui.rectSelectNoteStart = note;
                    gui.rectSelectNoteTop = note;
                    gui.rectSelectNoteBottom = note;
                }
            }
        }

        if (viewingSelfSigned && mouseButton == 0) {
            gui.editCursorEnd = gui.editCursor;
        }

        if (composing) {
            int mx = mouseX - gui.noteImageLeftX;
            int my = mouseY - gui.noteImageY;
            if (validClick(mx, my)) {
                int nrx = mx - GuiMusicSheet.NOTE_REGION_LEFT;
                int nry = my - GuiMusicSheet.NOTE_REGION_TOP;

                // Held to the visible beats, since the grid's right edge can show part of a beat that is not drawn
                int time = heldBeat(rawBeat(mx));
                int note = gui.noteFromPixelY(nry);
                boolean placesMarker = !gui.glissandoMode && (drag == MusicControl.CRESCENDO || drag == MusicControl.DECRESCENDO);
                boolean editsNote = drag == MusicControl.EDIT_NOTES || drag == MusicControl.COPY_NOTE;
                if (placesMarker || (gui.glissandoMode ? mouseButton == 0 : editsNote)) {
                    if (placesMarker) {
                        // Start creating a volume marker
                        editButton = mouseButton;
                        gui.creatingCrescendo = drag == MusicControl.CRESCENDO;
                        gui.markerStartTime = (short) time;
                        gui.markerStartNote = (byte) note;
                        byte startVol = gui.creatingCrescendo ? (byte) 32 : (byte) 96;
                        byte endVol = gui.creatingCrescendo ? (byte) 96 : (byte) 32;
                        VolumeMarker marker = new VolumeMarker(gui.markerStartTime, (short) (gui.markerStartTime + 1),
                                startVol, endVol, gui.markerStartNote, gui.markerStartNote);
                        gui.currentlyAddedMarker = isMarkerPlacementAvailable(marker) ? marker : null;
                    } else if (gui.glissandoMode) {
                        // Glissando placement mode
                        if (gui.glissandoSourceNote == null) {
                            // First click: find source note
                            int idx = findNote((byte) note, (short) time);
                            if (idx >= 0) {
                                NoteEvent clicked = gui.notes.get(idx);
                                if (clicked.hasGlissando()) {
                                    // Already has glissando: clear it
                                    pushUndo();
                                    clicked.setGlissando(false, (byte) 0);
                                    gui.dirtyFlag.hasNotes = true;
                                    gui.glissandoMode = false;
                                    gui.updateButtons();
                                } else {
                                    gui.startGlissandoFrom(clicked);
                                }
                            }
                        } else {
                            // Subsequent click: add or replace a waypoint snapped to a beat within the note
                            byte interval = GuiMusicSheet.glissandoInterval(gui.glissandoSourceNote, note);
                            int beatIndex = getGlissandoBeatIndex(nrx);
                            List<Byte> pendingPositions = requirePendingPositions();
                            List<Byte> pendingWaypoints = requirePendingWaypoints();
                            int existingIndex = pendingPositions.indexOf((byte) beatIndex);
                            if (existingIndex >= 0) {
                                pendingWaypoints.set(existingIndex, interval);
                            } else {
                                int insertIndex = 0;
                                while (insertIndex < pendingPositions.size()
                                        && (pendingPositions.get(insertIndex) & 0xFF) < beatIndex) {
                                    insertIndex++;
                                }
                                pendingPositions.add(insertIndex, (byte) beatIndex);
                                pendingWaypoints.add(insertIndex, interval);
                            }
                            if (gui.glissandoSourceNote.length > 0
                                    && beatIndex >= (gui.glissandoSourceNote.length & 0xFF)) {
                                finishGlissando();
                            }
                        }
                    } else {
                        // Copying only grabs a note, while editing places one on an empty cell
                        int clickedIndex = findNote((byte) note, (short) time);
                        if (clickedIndex >= 0) {
                            editButton = mouseButton;
                            noteDrag = new NoteDrag(gui.notes.get(clickedIndex), time, note, drag == MusicControl.COPY_NOTE);
                        } else if (drag == MusicControl.EDIT_NOTES && time < GuiMusicSheet.MAX_LENGTH_BEATS) {
                            editButton = mouseButton;
                            addNote((byte) note, (short) time);
                            gui.dirtyFlag.hasNotes = true;
                            gui.dirtyFlag.hasLength = true;
                        }
                    }

                    gui.editCursorEnd = gui.editCursor;
                }
            } else {
                // Test current octave clicks
                for (int i = 0; i < gui.visibleOctaves(); i++) {
                    final int x = GuiMusicSheet.NOTE_REGION_LEFT - 24;
                    final int y = gui.octaveLabelY(i) - gui.noteImageY;
                    if (mx >= x - 10 && mx <= x + 10 && my >= y - 4 && my <= y + 12) {
                        GuiMusicSheet.setCurrentOctave(gui.firstVisibleOctave() + i);
                        gui.midiHandler.setCurrentOctave(GuiMusicSheet.getCurrentOctave());
                        break;
                    }
                }
            }
        }
        return true;
    }

    boolean handleMouseDragged(double posX, double posY, int mouseButton, double deltaX, double deltaY) {
        if (handleTopLevelMouseDragged(posX, posY, mouseButton, deltaX, deltaY)) {
            return true;
        }

        GuiEventListener focused = gui.getFocused();
        if (focused != null && gui.isDragging()) {
            focused.mouseDragged(new MouseButtonEvent(posX, posY, new MouseButtonInfo(mouseButton, 0)), deltaX, deltaY);
            return true;
        }

        if (panDrag != null && mouseButton == panDrag.button) {
            pan(panDrag, posX, posY);
            return true;
        }

        int mouseX = (int) Math.round(posX);
        int mouseY = (int) Math.round(posY);

        int mx = mouseX - gui.noteImageLeftX;
        int my = mouseY - gui.noteImageY;

        if (gui.tickCount < 10) {
            // The note does not move this early, but a drag off its cell is still no click that removes it
            if (noteDrag != null && (rawBeat(mx) != noteDrag.grabTime || rawNote(my) != noteDrag.grabNote)) {
                noteDrag.cursorMoved = true;
            }
            return gui.callSuperMouseDragged(posX, posY, mouseButton, deltaX, deltaY);
        }

        if (mouseButton == selectButton) {
            // Outside the grid the cursor is held to its visible beats and pitches, one axis at a time
            int noteX = heldBeat(rawBeat(mx));
            gui.editCursor = Math.min(gui.selectionStart, noteX);
            gui.editCursorEnd = Math.max(gui.selectionStart, noteX);
            if (gui.rectSelection) {
                int nry = my - GuiMusicSheet.NOTE_REGION_TOP;
                byte note = (byte) gui.noteFromPixelY(nry);
                gui.rectSelectNoteTop = (byte) Math.max(gui.rectSelectNoteStart, note);
                gui.rectSelectNoteBottom = (byte) Math.min(gui.rectSelectNoteStart, note);
            }
        } else if (mouseButton == editButton) {
            if (gui.currentlyAddedMarker != null && validClick(mx, my)) {
                // Update volume marker being created
                VolumeMarker marker = getVolumeMarker(mx, my);
                if (isMarkerPlacementAvailable(marker)) {
                    gui.currentlyAddedMarker = marker;
                }
            } else if (gui.currentlyAddedNote != null && validClick(mx, my)) {
                int time = heldBeat(rawBeat(mx));
                // Dragging back onto the starting cell, or before it, returns the note to one beat
                if (time - gui.currentlyAddedNote.time <= GuiMusicSheet.MAX_NOTE_LENGTH && time <= GuiMusicSheet.MAX_LENGTH_BEATS) {
                    gui.currentlyAddedNote.length = (byte) Math.max(1, time - gui.currentlyAddedNote.time);
                }
            } else if (noteDrag != null) {
                dragNote(noteDrag, mx, my);
            }
        } else if (mouseButton == 0 && selectionDrag != null) {
            dragSelection(selectionDrag, mx, my);
        }

        return true;
    }

    // The beat under the cursor, counting beats past the grid's left and right edges
    private int rawBeat(int mx) {
        return Math.floorDiv(mx - GuiMusicSheet.NOTE_REGION_LEFT, gui.pixelsPerBeat()) + gui.sliderPosition;
    }

    // The pitch under the cursor, counting rows past the grid's top and bottom edges
    private int rawNote(int my) {
        int rows = gui.visibleNoteRows();
        return rows - 1 - Math.floorDiv((my - GuiMusicSheet.NOTE_REGION_TOP) * rows, 144) + gui.lowestVisibleNote();
    }

    private int heldBeat(int beat) {
        return Math.clamp(beat, gui.sliderPosition, lastVisibleBeat());
    }

    private int lastVisibleBeat() {
        return gui.sliderPosition + gui.beatsInScreen() - 1;
    }

    private int highestVisibleNote() {
        return gui.lowestVisibleNote() + gui.visibleNoteRows() - 1;
    }

    // Shift for a dragged span [low, high] that stops at the view's edges without pushing it further out; one wider than the view takes heldShift
    private static int shiftInView(int shift, int heldShift, int current, int low, int high, int viewLow, int viewHigh) {
        if (high - low > viewHigh - viewLow) {
            return heldShift;
        }
        return Math.clamp(shift, Math.min(current, viewLow - low), Math.max(current, viewHigh - high));
    }

    // Moves the sheet with the cursor, one beat and one note row per grid cell dragged.
    private void pan(PanDrag drag, double posX, double posY) {
        double dx = posX - drag.anchorX;
        double dy = posY - drag.anchorY;
        if (!drag.panning) {
            if (Math.abs(dx) < PAN_START_DISTANCE && Math.abs(dy) < PAN_START_DISTANCE) {
                return;
            }
            drag.panning = true;
        }
        int cellSize = gui.pixelsPerBeat();
        int targetBeat = drag.anchorBeat - (int) Math.round(dx / cellSize);
        gui.setSliderPos(targetBeat);
        if (gui.sliderPosition != targetBeat) {
            // Re-anchor at an edge, so dragging back moves the sheet right away.
            drag.anchorX = posX;
            drag.anchorBeat = gui.sliderPosition;
        }
        int targetRow = drag.anchorRow + (int) Math.round(dy / cellSize);
        gui.setNoteRowOffset(targetRow);
        if (gui.noteRowOffset() != targetRow) {
            drag.anchorY = posY;
            drag.anchorRow = gui.noteRowOffset();
        }
    }

    // Moves the note with the cursor, inside and outside the grid, stopping it at the grid's edges
    private void dragNote(NoteDrag drag, int mx, int my) {
        int time = rawBeat(mx);
        int cursorNote = rawNote(my);
        // Leaving the grid counts as moving, so a drag out from an edge note is not taken as a click that removes it
        if (time != drag.grabTime || cursorNote != drag.grabNote) {
            drag.cursorMoved = true;
        }
        NoteEvent event = drag.event;
        int timeShift = shiftInView(time - drag.grabOffset - event.time, heldBeat(time) - drag.grabOffset - event.time, 0,
                event.time, event.endTime(), gui.sliderPosition, lastVisibleBeat());
        int newTime = Math.clamp((long) event.time + timeShift, 0, GuiMusicSheet.MAX_LENGTH_BEATS - event.length);
        int heldNote = Math.clamp(cursorNote, gui.lowestVisibleNote(), highestVisibleNote());
        int note = event.note + shiftInView(cursorNote - event.note, heldNote - event.note, 0,
                event.note, event.note, gui.lowestVisibleNote(), highestVisibleNote());
        if ((newTime == event.time && note == event.note) || gui.hasOtherNoteStartingAt(event, newTime, note)) {
            return;
        }
        if (!drag.noteMoved) {
            drag.noteMoved = true;
            pushUndo();
            gui.dirtyFlag.hasNotes = true;
            gui.dirtyFlag.hasLength = true;
            if (drag.copying) {
                event = new NoteEvent(event);
                gui.notes.add(event);
                drag.event = event;
            }
        }
        event.time = (short) newTime;
        event.note = (byte) note;
        NoteEvent.sortNotes(gui.notes);
    }

    private SelectionDrag grabSelection(double mouseX, double mouseY) {
        int mx = (int) Math.round(mouseX) - gui.noteImageLeftX;
        int my = (int) Math.round(mouseY) - gui.noteImageY;
        int time = heldBeat(rawBeat(mx));
        int note = gui.noteFromPixelY(my - GuiMusicSheet.NOTE_REGION_TOP);
        return new SelectionDrag(gui, time, note);
    }

    // Moves the rectangle, its notes and its markers with the cursor, stopping at the grid's edges and holding where a note or marker would collide
    private void dragSelection(SelectionDrag drag, int mx, int my) {
        int time = rawBeat(mx);
        int note = rawNote(my);
        int heldNote = Math.clamp(note, gui.lowestVisibleNote(), highestVisibleNote());
        int timeShift = shiftInView(time - drag.grabTime, heldBeat(time) - drag.grabTime, drag.timeShift,
                drag.cursorStart, drag.cursorEnd, gui.sliderPosition, lastVisibleBeat());
        int noteShift = shiftInView(note - drag.grabNote, heldNote - drag.grabNote, drag.noteShift,
                drag.noteBottom, drag.noteTop, gui.lowestVisibleNote(), highestVisibleNote());
        timeShift = Math.clamp((long) timeShift, -drag.cursorStart, GuiMusicSheet.MAX_LENGTH_BEATS - 1 - drag.cursorEnd);
        noteShift = Math.clamp((long) noteShift, IItemInstrument.MIN_NOTE - drag.noteBottom, IItemInstrument.MAX_NOTE - drag.noteTop);
        if ((timeShift == drag.timeShift && noteShift == drag.noteShift)
                || drag.landsOnOtherNote(timeShift, noteShift) || drag.overlapsOtherMarker(timeShift, noteShift)) {
            return;
        }
        if (!drag.moved) {
            drag.moved = true;
            if (!drag.events.isEmpty() || !drag.markers.isEmpty()) {
                pushUndo();
                gui.dirtyFlag.hasNotes = true;
                gui.dirtyFlag.hasLength = true;
            }
        }
        for (int i = 0; i < drag.events.size(); i++) {
            NoteEvent event = drag.events.get(i);
            event.time = (short) (drag.startTimes[i] + timeShift);
            event.note = (byte) (drag.startNotes[i] + noteShift);
        }
        for (int i = 0; i < drag.markers.size(); i++) {
            drag.shiftedMarker(i, timeShift, noteShift, drag.markers.get(i));
        }
        gui.editCursor = drag.cursorStart + timeShift;
        gui.editCursorEnd = drag.cursorEnd + timeShift;
        gui.rectSelectNoteTop = (byte) (drag.noteTop + noteShift);
        gui.rectSelectNoteBottom = (byte) (drag.noteBottom + noteShift);
        gui.rectSelectNoteStart = (byte) (drag.noteStart + noteShift);
        drag.timeShift = timeShift;
        drag.noteShift = noteShift;
        NoteEvent.sortNotes(gui.notes);
    }

    private VolumeMarker getVolumeMarker(int mx, int my) {
        assert gui.currentlyAddedMarker != null;

        int nry = my - GuiMusicSheet.NOTE_REGION_TOP;
        int time = heldBeat(rawBeat(mx));
        int note = gui.noteFromPixelY(nry);

        // Update marker bounds
        short newStartTime = (short) Math.min(gui.markerStartTime, time);
        short newEndTime = (short) Math.max(gui.markerStartTime + 1, time + 1);
        byte newLowNote = (byte) Math.min(gui.markerStartNote, note);
        byte newHighNote = (byte) Math.max(gui.markerStartNote, note);

        return new VolumeMarker(newStartTime, newEndTime, gui.currentlyAddedMarker.startVolume,
                gui.currentlyAddedMarker.endVolume, newLowNote, newHighNote);
    }

    boolean handleMouseReleased(double posX, double posY, int mouseButton) {
        gui.setDragging(false);
        if (mouseButton == selectButton) {
            selectButton = -1;
        }
        if (handleTopLevelMouseReleased(posX, posY, mouseButton)) {
            return true;
        }

        if (mouseButton == editButton) {
            editButton = -1;
            finishAddingNote();
            finishAddingMarker((int) posX, (int) posY);
            finishDraggingNote();
        }
        if (mouseButton == 0) {
            finishDraggingSelection();
        }
        if (panDrag != null && mouseButton == panDrag.button) {
            finishPanning();
        }

        return true;
    }

    // A pan press that never moved far enough to pan is a click, which opens the edit box under it.
    private void finishPanning() {
        PanDrag drag = panDrag;
        if (drag == null) {
            return;
        }
        panDrag = null;
        if (drag.panning || gui.isSigned || gui.gettingSigned) {
            return;
        }
        int mouseX = (int) Math.round(drag.pressX);
        int mouseY = (int) Math.round(drag.pressY);
        int time = heldBeat(rawBeat(mouseX - gui.noteImageLeftX));
        int note = gui.noteFromPixelY(mouseY - gui.noteImageY - GuiMusicSheet.NOTE_REGION_TOP);
        int i = findNote((byte) note, (short) time);
        if (i >= 0) {
            GuiMusicSheet.requireWidget(gui.noteEditBox, "noteEditBox").appear(mouseX, mouseY, gui.notes.get(i));
        } else {
            VolumeMarker clickedMarker = findVolumeMarker((byte) note, (short) time);
            if (clickedMarker != null) {
                GuiMusicSheet.requireWidget(gui.markerEditBox, "markerEditBox").appear(mouseX, mouseY, clickedMarker);
            }
        }
    }

    private boolean handleTopLevelMouseClicked(double mouseX, double mouseY, int mouseButton) {
        MouseButtonEvent event = new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(mouseButton, 0));
        if (isActive(gui.markerEditBox)) {
            gui.markerEditBox.mouseClicked(event, false);
            return true;
        }
        if (isActive(gui.noteEditBox)) {
            gui.noteEditBox.mouseClicked(event, false);
            return true;
        }
        if (isActive(gui.brushEffectBox)) {
            gui.brushEffectBox.mouseClicked(new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(mouseButton, 0)), false);
            return true;
        }
        if (isActive(gui.selectionEditBox)) {
            gui.selectionEditBox.mouseClicked(new MouseButtonEvent(mouseX, mouseY, new MouseButtonInfo(mouseButton, 0)), false);
            return true;
        }
        return false;
    }

    private boolean handleTopLevelMouseDragged(double posX, double posY, int mouseButton, double deltaX, double deltaY) {
        MouseButtonEvent event = new MouseButtonEvent(posX, posY, new MouseButtonInfo(mouseButton, 0));
        if (isActive(gui.markerEditBox)) {
            gui.markerEditBox.mouseDragged(event, deltaX, deltaY);
            return true;
        }
        if (isActive(gui.noteEditBox)) {
            gui.noteEditBox.mouseDragged(event, deltaX, deltaY);
            return true;
        }
        if (isActive(gui.brushEffectBox)) {
            gui.brushEffectBox.mouseDragged(new MouseButtonEvent(posX, posY, new MouseButtonInfo(mouseButton, 0)), deltaX, deltaY);
            return true;
        }
        if (isActive(gui.selectionEditBox)) {
            gui.selectionEditBox.mouseDragged(new MouseButtonEvent(posX, posY, new MouseButtonInfo(mouseButton, 0)), deltaX, deltaY);
            return true;
        }
        return false;
    }

    private boolean handleTopLevelMouseReleased(double posX, double posY, int mouseButton) {
        MouseButtonEvent event = new MouseButtonEvent(posX, posY, new MouseButtonInfo(mouseButton, 0));
        if (isActive(gui.markerEditBox)) {
            gui.markerEditBox.mouseReleased(event);
            return true;
        }
        if (isActive(gui.noteEditBox)) {
            gui.noteEditBox.mouseReleased(event);
            return true;
        }
        if (isActive(gui.brushEffectBox)) {
            gui.brushEffectBox.mouseReleased(new MouseButtonEvent(posX, posY, new MouseButtonInfo(mouseButton, 0)));
            return true;
        }
        if (isActive(gui.selectionEditBox)) {
            gui.selectionEditBox.mouseReleased(new MouseButtonEvent(posX, posY, new MouseButtonInfo(mouseButton, 0)));
            return true;
        }
        return false;
    }

    private static boolean isActive(@Nullable AbstractWidget editBox) {
        return editBox != null && editBox.active && editBox.visible;
    }

    boolean handleMouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (gui.helpOn) {
            if (scrollY != 0) {
                gui.helpScrollOffset -= (int) (scrollY * 10);
            }
            return true;
        }
        if (isCtrlHeld() && scrollY != 0.d) {
            gui.changeZoom(scrollY > 0.d ? 1 : -1,
                    (int) Math.round(x) - gui.noteImageLeftX - GuiMusicSheet.NOTE_REGION_LEFT,
                    (int) Math.round(y) - gui.noteImageY - GuiMusicSheet.NOTE_REGION_TOP);
            return true;
        }
        if (isShiftHeld() && scrollY != 0.d) {
            // Shift+Scroll: horizontal scrolling
            int scrollAmount = 8;
            if (scrollY > 0) {
                gui.setSliderPos(gui.sliderPosition - scrollAmount);
            } else {
                gui.setSliderPos(gui.sliderPosition + scrollAmount);
            }
            return true;
        }
        // Also handle native horizontal scroll (scrollX) for mice with horizontal scroll wheels
        if (scrollX != 0.d) {
            int scrollAmount = 8;
            if (scrollX > 0) {
                gui.setSliderPos(gui.sliderPosition + scrollAmount);
            } else {
                gui.setSliderPos(gui.sliderPosition - scrollAmount);
            }
            return true;
        }
        if (scrollY != 0.d) {
            if (scrollY > 0) {
                Button octaveUp = GuiMusicSheet.requireWidget(gui.octaveUp, "octaveUp");
                octaveUp.playDownSound(Minecraft.getInstance().getSoundManager());
                octaveUp.onPress(new MouseButtonInfo(0, 0));
            } else if (scrollY < 0) {
                Button octaveDown = GuiMusicSheet.requireWidget(gui.octaveDown, "octaveDown");
                octaveDown.playDownSound(Minecraft.getInstance().getSoundManager());
                octaveDown.onPress(new MouseButtonInfo(0, 0));
            }
            return true;
        }
        return gui.callSuperMouseScrolled(x, y, scrollX, scrollY);
    }

    // --------- Keyboard Input ---------

    boolean handleKeyPressed(int keyCode, int scanCode, int modifiers) {
        // A key may edit the notes under a held selection, so the drag ends rather than keep moving them from where they were grabbed
        finishDraggingSelection();
        MusicControl control = MusicControl.forKey(keyCode, scanCode, modifiers);
        if (gui.helpOn) {
            // While the search is focused, a help key that types text goes into the search instead
            boolean helpKey = control == MusicControl.HELP || control == MusicControl.HELP_ALT;
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || (helpKey && !(gui.helpSearchFocused && typesText(keyCode, scanCode, modifiers)))) {
                gui.helpOn = false;
                gui.helpSearchFocused = false;
                gui.updateButtons();
            } else if (keyCode == GLFW.GLFW_KEY_BACKSPACE && gui.helpSearchFocused && !gui.helpSearch.isEmpty()) {
                gui.helpSearch = withoutLastCodePoint(gui.helpSearch);
                gui.helpScrollOffset = 0;
            }
            return true;
        }

        // Intercept ESC to cancel glissando mode without closing the screen
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && gui.glissandoMode) {
            gui.glissandoMode = false;
            gui.glissandoSourceNote = null;
            gui.glissandoPendingWaypoints = null;
            gui.glissandoPendingPositions = null;
            gui.updateButtons();
            return true;
        }

        SelectionBounds selectionBefore = SelectionBounds.of(gui);
        gui.setFocused(null);
        gui.callSuperKeyPressed(keyCode, scanCode, modifiers);

        // Copying when viewing self-signed
        boolean viewingSelfSigned = gui.isSigned && gui.selfSigned;
        if (viewingSelfSigned) {
            if (control == MusicControl.COPY) {
                encodeToClipboard();
            }
            if (control == MusicControl.SELECT_ALL) {
                gui.editCursor = 0;
                gui.editCursorEnd = Math.max(0, gui.contentEnd() - 1);
                gui.rectSelection = false;
            }
        }

        if (!gui.isSigned) {
            if (gui.gettingSigned) {
                switch (keyCode) {
                    case GLFW.GLFW_KEY_BACKSPACE -> {
                        if (!gui.noteTitle.isEmpty()) {
                            gui.noteTitle = withoutLastCodePoint(gui.noteTitle);
                            gui.updateButtons();
                        }
                    }
                    case GLFW.GLFW_KEY_ENTER -> {
                        if (!gui.noteTitle.isBlank()) {
                            gui.dirtyFlag.hasSigned = true;
                            gui.dirtyFlag.hasTitle = true;
                            gui.isSigned = true;
                            Minecraft.getInstance().setScreen(null);
                        }
                    }
                    default -> {
                        // do nothing
                    }
                }
                return true;
            } else {
                int x = gui.editCursor;
                boolean resetEditCursorEnd = true;
                switch (control) {
                    case null -> {
                        // Modifiers repeat while held for a modified drag, so they must not clear the selection
                        if (ControlBinding.isModifierKey(keyCode)) {
                            resetEditCursorEnd = false;
                        } else {
                            handleNoteKey(keyCode, scanCode, modifiers, x);
                        }
                    }
                    case DELETE -> {
                        // Markers count too, so a marker past the last note can still be deleted
                        if (gui.contentEnd() <= x) break;
                        pushUndo();
                        gui.dirtyFlag.hasNotes = true;
                        gui.dirtyFlag.hasLength = true;
                        // A rectangle one beat wide limits the edit to its pitches, unlike a plain cursor
                        if (gui.editCursorEnd == x && !gui.rectSelection) {
                            delAtCursor(x);
                        } else {
                            deleteSelected();
                            gui.updateLength();
                        }
                    }
                    case BACKSPACE -> {
                        if (gui.editCursorEnd == x && !gui.rectSelection) {
                            if (x == 0) {
                                break;
                            }
                            if (gui.contentEnd() < x) {
                                addEditCursor(-1);
                            } else {
                                pushUndo();

                                gui.dirtyFlag.hasNotes = true;
                                gui.dirtyFlag.hasLength = true;
                                addEditCursor(-1);
                                delAtCursor(gui.editCursor);
                            }
                        } else {
                            pushUndo();

                            gui.dirtyFlag.hasNotes = true;
                            gui.dirtyFlag.hasLength = true;
                            deleteSelected();
                            gui.updateLength();
                        }
                    }
                    case INSERT_SPACE -> putSpace(x - 1);
                    case CURSOR_RIGHT -> {
                        addEditCursor(1);
                        if (gui.editCursor > GuiMusicSheet.MAX_LENGTH_BEATS - 1)
                            setEditCursor(GuiMusicSheet.MAX_LENGTH_BEATS - 1);
                    }
                    case CURSOR_LEFT -> {
                        addEditCursor(-1);
                        if (gui.editCursor < 0) setEditCursor(0);
                    }
                    case PREVIEW -> {
                        if (gui.glissandoMode && gui.glissandoPendingWaypoints != null && !gui.glissandoPendingWaypoints.isEmpty()) {
                            finishGlissando();
                        } else if (gui.isPreviewButtonActive()) {
                            gui.previewButton();
                            // The preview stops at the end of the selection, so it stays selected
                            resetEditCursorEnd = false;
                        }
                    }
                    case RECORD -> {
                        // The record button is disabled while a preview plays, and its shortcut follows it
                        if (gui.recording || gui.preRecording || !gui.previewing) {
                            gui.recordButton();
                        }
                    }
                    case COPY -> encodeToClipboard();
                    case PASTE -> decodeFromClipboard(true);
                    case PASTE_OVERLAY -> decodeFromClipboard(false);
                    case HELP, HELP_ALT -> gui.toggleHelp();
                    case GLISSANDO -> {
                        if (gui.glissandoMode) {
                            finishGlissando();
                        } else {
                            // Enter glissando placement mode
                            gui.glissandoMode = true;
                            gui.glissandoSourceNote = null;
                            gui.glissandoPendingWaypoints = null;
                            gui.glissandoPendingPositions = null;
                            gui.updateButtons();
                        }
                    }
                    case UNDO -> undoOrRedo(false);
                    case REDO, REDO_ALT -> undoOrRedo(true);
                    case SELECT_ALL -> {
                        // Markers after the last note are part of the sheet too
                        gui.editCursor = 0;
                        gui.editCursorEnd = Math.max(0, gui.contentEnd() - 1);
                        gui.rectSelection = false;
                        resetEditCursorEnd = false;
                    }
                    case OCTAVE_DOWN -> {
                        if (gui.editCursor == gui.editCursorEnd) {
                            GuiMusicSheet.setCurrentOctave(GuiMusicSheet.getCurrentOctave() - 1);
                            if (GuiMusicSheet.getCurrentOctave() < -2) {
                                GuiMusicSheet.setCurrentOctave(-2);
                            }
                            gui.midiHandler.setCurrentOctave(GuiMusicSheet.getCurrentOctave());
                        } else {
                            if (shiftSelectedOctave(-12)) resetEditCursorEnd = false;
                        }
                    }
                    case OCTAVE_UP -> {
                        if (gui.editCursor == gui.editCursorEnd) {
                            GuiMusicSheet.setCurrentOctave(GuiMusicSheet.getCurrentOctave() + 1);
                            if (GuiMusicSheet.getCurrentOctave() > 7) {
                                GuiMusicSheet.setCurrentOctave(7);
                            }
                            gui.midiHandler.setCurrentOctave(GuiMusicSheet.getCurrentOctave());
                        } else {
                            if (shiftSelectedOctave(12)) resetEditCursorEnd = false;
                        }
                    }
                    case SEMITONE_DOWN -> {
                        if (gui.editCursor != gui.editCursorEnd && shiftSelectedOctave(-1)) resetEditCursorEnd = false;
                    }
                    case SEMITONE_UP -> {
                        if (gui.editCursor != gui.editCursorEnd && shiftSelectedOctave(1)) resetEditCursorEnd = false;
                    }
                    default -> {
                        // Drags are bound to mouse buttons, never to keys
                    }
                }
                if (resetEditCursorEnd) {
                    gui.editCursorEnd = gui.editCursor;
                    gui.rectSelection = false;
                }
            }
        }
        // The selection edit box applies to whatever is selected, so it closes when a key changes the selection under it
        if (gui.selectionEditBox != null && !SelectionBounds.of(gui).equals(selectionBefore)) {
            gui.selectionEditBox.close();
        }
        return true;
    }

    private void handleNoteKey(int keyCode, int scanCode, int modifiers, int x) {
        int keyIndex = NoteKey.find(NoteKey.SHEET, keyCode, scanCode, modifiers);
        if (keyIndex >= 0 && GuiMusicSheet.getCurrentOctave() >= 0) {
            if (gui.recording) {
                // Key repeats are ignored, so a held key keeps the pitch it started even after an octave change
                InputConstants.Key key = InputConstants.getKey(new KeyEvent(keyCode, scanCode, modifiers));
                int noteId = IItemInstrument.noteToId((byte) ((keyIndex + IItemInstrument.MIN_NOTE) + 12 * GuiMusicSheet.getCurrentOctave()));
                // A note the MIDI keyboard already holds stays its own, so releasing this key does not cut it off
                if (!heldKeyNoteIds.containsKey(key) && !gui.isNoteHeld(noteId)) {
                    heldKeyNoteIds.put(key, noteId);
                    gui.startSound(noteId, (byte) 100);
                }
            } else if (x < GuiMusicSheet.MAX_LENGTH_BEATS) {
                // Typing advances the cursor, which can then sit one beat past the sheet's last beat
                boolean shifted = putSpace(x - 1);
                typeNote((byte) ((keyIndex + IItemInstrument.MIN_NOTE) + 12 * GuiMusicSheet.getCurrentOctave()), (short) x, !shifted);
                finishAddingNote();
                gui.dirtyFlag.hasNotes = true;
                gui.dirtyFlag.hasLength = true;
            }
        }
    }

    // Ends the notes of held note keys, whose releases do not reach the sheet while another screen is over it
    void releaseHeldKeys() {
        heldKeyNoteIds.values().forEach(gui::endSound);
        heldKeyNoteIds.clear();
    }

    // Removes a whole surrogate pair, which would otherwise leave half a character behind
    private static String withoutLastCodePoint(String text) {
        return text.substring(0, text.offsetByCodePoints(text.length(), -1));
    }

    // Whether the key would type a character into a text field
    private static boolean typesText(int keyCode, int scanCode, int modifiers) {
        return (modifiers & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0
                && (keyCode == GLFW.GLFW_KEY_SPACE || GLFW.glfwGetKeyName(keyCode, scanCode) != null);
    }

    boolean handleKeyReleased(int keyCode, int scanCode, int modifiers) {
        gui.setFocused(null);
        gui.callSuperKeyReleased(keyCode, scanCode, modifiers);
        // The note ends with its key even if the modifiers it was pressed with were let go first
        Integer noteId = heldKeyNoteIds.remove(InputConstants.getKey(new KeyEvent(keyCode, scanCode, modifiers)));
        if (noteId != null) {
            gui.endSound(noteId);
        }
        return true;
    }

    // Takes whole code points, since characters outside the Basic Multilingual Plane do not fit in one char
    boolean handleCharTyped(int codePoint) {
        if (gui.helpOn) {
            gui.handleHelpCharacter(codePoint);
            return true;
        }
        gui.callSuperCharTyped(codePoint);

        if (!gui.isSigned) {
            if (gui.gettingSigned && gui.noteTitle.length() + Character.charCount(codePoint) <= 16 && StringUtil.isAllowedChatCharacter(codePoint)) {
                gui.noteTitle = gui.noteTitle + Character.toString(codePoint);
                gui.updateButtons();
            }
            return true;
        }
        return false;
    }

    // ----------- Editing Operations -------------

    // Inserts a beat after x, returning whether that shifted anything, which also records an undo step
    private boolean putSpace(int x) {
        if (x == GuiMusicSheet.MAX_LENGTH_BEATS - 1) {
            return false;
        }
        addEditCursor(1);
        if (gui.contentEnd() <= x || !fitsAfterInsert(x)) {
            return false;
        }

        pushUndo();
        gui.dirtyFlag.hasNotes = true;
        gui.dirtyFlag.hasLength = true;
        for (NoteEvent event : gui.notes) {
            if (event.time > x) {
                event.time += (short) 1;
            }
        }
        // Shift/expand volume markers
        for (VolumeMarker m : gui.volumeMarkers) {
            if (m.startTime > x) {
                m.startTime++;
                m.endTime++;
            } else if (m.endTime > x + 1) {
                // Marker spans the insertion point: expand it
                m.endTime++;
            }
        }
        gui.updateLength();
        return true;
    }

    // Whether everything a beat inserted after x moves still ends within the sheet, so no music is cut off its end
    private boolean fitsAfterInsert(int x) {
        for (NoteEvent event : gui.notes) {
            if (event.time > x && event.time + event.length >= GuiMusicSheet.MAX_LENGTH_BEATS) {
                return false;
            }
        }
        for (VolumeMarker m : gui.volumeMarkers) {
            if (m.endTime > x + 1 && m.endTime >= GuiMusicSheet.MAX_LENGTH_BEATS) {
                return false;
            }
        }
        return true;
    }

    private void delAtCursor(int x) {
        boolean doSort = false;
        for (int i = gui.notes.size() - 1; i >= 0; i--) {
            NoteEvent event = gui.notes.get(i);
            int start = event.time;
            int end = start + event.length;

            if (start > x) {
                event.time -= (short) 1;
                doSort = true;
            } else if (start < x && end > x) {
                event.length--;
            } else if (start == x) {
                if (event.length == 1) {
                    gui.notes.remove(i);
                } else {
                    event.length--;
                }
            }
        }
        // Shift/shrink volume markers
        for (int i = gui.volumeMarkers.size() - 1; i >= 0; i--) {
            VolumeMarker m = gui.volumeMarkers.get(i);
            if (m.startTime > x) {
                m.startTime--;
                m.endTime--;
            } else if (m.endTime > x) {
                m.endTime--;
                if (m.endTime - m.startTime < 2) {
                    gui.volumeMarkers.remove(i);
                }
            }
        }
        if (doSort) {
            NoteEvent.sortNotes(gui.notes);
            // A shifted note can land on the start of a same-pitch note, which the server would drop
            NoteEvent.removeDuplicates(gui.notes);
        }
        gui.updateLength();
    }

    private void deleteSelected() {
        if (gui.rectSelection) {
            deleteInsideRectangle();
            return;
        }
        boolean doSort = false;
        int selectionEndExclusive = gui.editCursorEnd + 1;
        Iterator<NoteEvent> it = gui.notes.iterator();
        while (it.hasNext()) {
            NoteEvent event = it.next();
            if (event.time >= gui.editCursor && event.endTime() <= gui.editCursorEnd) {
                it.remove();
            } else if (event.time < gui.editCursor && event.endTime() >= gui.editCursor && event.endTime() <= gui.editCursorEnd) {
                event.length = (byte) (gui.editCursor - event.time);
            } else if (event.time >= gui.editCursor && event.time <= gui.editCursorEnd && event.endTime() > gui.editCursorEnd) {
                // The tail after the cut moves left with everything else, landing where the cut began
                event.length = (byte) (event.endTime() - gui.editCursorEnd);
                event.time = (short) gui.editCursor;
                doSort = true;
            } else if (event.time < gui.editCursor && event.endTime() > gui.editCursorEnd) {
                // Spans the whole cut, so it loses the cut beats and keeps its tail, as deleting them one at a time does
                event.length -= (byte) (gui.editCursorEnd - gui.editCursor + 1);
            } else if (event.time > gui.editCursorEnd) {
                // after cut -> shift left
                event.time -= (short) (gui.editCursorEnd - gui.editCursor + 1);
                doSort = true;
            }
        }
        // Handle volume markers for the deleted selection
        int selLen = gui.editCursorEnd - gui.editCursor + 1;
        for (int i = gui.volumeMarkers.size() - 1; i >= 0; i--) {
            VolumeMarker m = gui.volumeMarkers.get(i);
            if (m.startTime >= gui.editCursor && m.endTime <= selectionEndExclusive) {
                // Fully inside selection: remove
                gui.volumeMarkers.remove(i);
            } else if (m.startTime < gui.editCursor && m.endTime > selectionEndExclusive) {
                // Spans entire selection: shrink
                m.endTime -= (short) selLen;
                if (m.endTime - m.startTime < 2) gui.volumeMarkers.remove(i);
            } else if (m.startTime < gui.editCursor && m.endTime > gui.editCursor) {
                // Starts before, ends inside: trim end
                m.endTime = (short) gui.editCursor;
                if (m.endTime - m.startTime < 2) gui.volumeMarkers.remove(i);
            } else if (m.startTime >= gui.editCursor && m.startTime < selectionEndExclusive) {
                // Starts inside selection, ends after: keep the tail, shift to editCursor
                short origEnd = m.endTime;
                m.startTime = (short) gui.editCursor;
                m.endTime = (short) (gui.editCursor + origEnd - selectionEndExclusive);
                if (m.endTime - m.startTime < 2) gui.volumeMarkers.remove(i);
            } else if (m.startTime >= selectionEndExclusive) {
                // Entirely after selection: shift left
                m.startTime -= (short) selLen;
                m.endTime -= (short) selLen;
            }
        }
        if (doSort) {
            NoteEvent.sortNotes(gui.notes);
            NoteEvent.removeDuplicates(gui.notes);
        }
    }

    // Removes the notes and markers lying inside the rectangle, without moving anything around it
    private void deleteInsideRectangle() {
        gui.notes.removeIf(event -> event.time >= gui.editCursor && event.endTime() <= gui.editCursorEnd
                && event.note >= gui.rectSelectNoteBottom && event.note <= gui.rectSelectNoteTop);
        gui.volumeMarkers.removeIf(marker -> marker.startTime >= gui.editCursor && marker.endTime <= gui.editCursorEnd + 1
                && marker.lowNote >= gui.rectSelectNoteBottom && marker.highNote <= gui.rectSelectNoteTop);
    }

    /**
     * Shift the pitch of all selected notes and volume markers by the given amount.
     * @return true if any note or marker was changed
     */
    private boolean shiftSelectedOctave(int semitones) {
        List<NoteEvent> shifted = new ArrayList<>();
        for (NoteEvent event : gui.notes) {
            int newId = IItemInstrument.noteToId((byte) (event.note + semitones));
            if (gui.isSelected(event) && newId >= 0 && newId < IItemInstrument.TOTAL_NOTES) {
                shifted.add(event);
            }
        }
        List<VolumeMarker> shiftedMarkers = new ArrayList<>();
        for (VolumeMarker m : gui.volumeMarkers) {
            // Like a note, a marker that would leave the instrument range stays where it is
            if (gui.isSelected(m) && m.lowNote + semitones >= IItemInstrument.MIN_NOTE && m.highNote + semitones <= IItemInstrument.MAX_NOTE) {
                shiftedMarkers.add(m);
            }
        }
        boolean changed = !shifted.isEmpty() || !shiftedMarkers.isEmpty();
        // Keep the shifted notes and markers over what they landed on
        if (changed) {
            pushUndo();
            gui.dirtyFlag.hasNotes = true;
            gui.dirtyFlag.hasLength = true;
            for (NoteEvent event : shifted) {
                event.note += (byte) semitones;
            }
            for (VolumeMarker m : shiftedMarkers) {
                m.lowNote += (byte) semitones;
                m.highNote += (byte) semitones;
            }
            gui.removeStackedNotes(shifted);
            gui.removeOverlappedMarkers(shiftedMarkers);
            gui.updateLength();
        }
        // Update rectangular selection bounds to follow the shifted notes
        if (changed && gui.rectSelection) {
            gui.rectSelectNoteTop = GuiMusicSheet.clampNoteToEditableRange(gui.rectSelectNoteTop + semitones);
            gui.rectSelectNoteBottom = GuiMusicSheet.clampNoteToEditableRange(gui.rectSelectNoteBottom + semitones);
            gui.rectSelectNoteStart = GuiMusicSheet.clampNoteToEditableRange(gui.rectSelectNoteStart + semitones);
        }
        return changed;
    }

    // ---------- Clipboard -------

    private void encodeToClipboard() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        ArrayList<NoteEvent> toBeCopied = new ArrayList<>();
        for (NoteEvent event : gui.notes) {
            if (event.time >= gui.editCursor && event.time <= gui.editCursorEnd && event.endTime() >= gui.editCursor && event.endTime() <= gui.editCursorEnd) {
                // For rectangular selection, also filter by note pitch; a lone cursor copies its whole chord even when its right click began a rectangle
                boolean lonePoint = gui.editCursor == gui.editCursorEnd && gui.rectSelectNoteTop == gui.rectSelectNoteBottom;
                if (gui.rectSelection && !lonePoint
                        && (event.note < gui.rectSelectNoteBottom || event.note > gui.rectSelectNoteTop)) {
                    continue;
                }
                toBeCopied.add(event);
            }
        }
        buffer.writeByte(MusicClipboard.COPY_BEGIN_BYTE);
        buffer.writeInt(gui.editCursorEnd - gui.editCursor);
        buffer.writeInt(toBeCopied.size());
        for (NoteEvent event : toBeCopied) {
            NoteEvent copy = new NoteEvent(event);
            copy.time -= (short) gui.editCursor;
            copy.encodeToBuffer(buffer);
        }

        // Collect volume markers that fall within the selection
        ArrayList<VolumeMarker> markersToCopy = new ArrayList<>();
        for (VolumeMarker marker : gui.volumeMarkers) {
            if (gui.isSelected(marker)) {
                markersToCopy.add(marker);
            }
        }
        buffer.writeInt(markersToCopy.size());
        for (VolumeMarker marker : markersToCopy) {
            VolumeMarker copy = new VolumeMarker(marker);
            copy.startTime = toSaturatedShort(copy.startTime - gui.editCursor);
            copy.endTime = toSaturatedShort(copy.endTime - gui.editCursor);
            copy.encodeToBuffer(buffer);
        }

        int index = buffer.writerIndex();
        byte[] bytes = new byte[index];
        buffer.getBytes(0, bytes);
        String encodeBytes = Base64.getEncoder().encodeToString(bytes);
        GLFW.glfwSetClipboardString(Minecraft.getInstance().getWindow().handle(), encodeBytes);

        gui.editCursorEnd = gui.editCursor;
    }

    private void decodeFromClipboard(boolean pushBack) {
        String encodedMusic = GLFW.glfwGetClipboardString(Minecraft.getInstance().getWindow().handle());
        if (encodedMusic != null && !encodedMusic.isEmpty()) {
            MusicClipboard.ParsedMusic parsedMusic = MusicClipboard.decode(encodedMusic);
            if (parsedMusic == null) {
                return;
            }
            int length = parsedMusic.length();
            List<NoteEvent> toBePasted = parsedMusic.notes();
            List<VolumeMarker> markersToPaste = parsedMusic.volumeMarkers();
            if (!fitsPaste(toBePasted, markersToPaste, length, pushBack)) {
                return;
            }

            pushUndo();
            if (pushBack) {
                // Push back the existing future note events
                for (NoteEvent event : gui.notes) {
                    if (event.time >= gui.editCursor) {
                        event.time += (short) length;
                    }
                }
                // Push back the existing future volume markers
                for (VolumeMarker marker : gui.volumeMarkers) {
                    if (marker.startTime >= gui.editCursor) {
                        marker.startTime = toSaturatedShort(marker.startTime + length);
                        marker.endTime = toSaturatedShort(marker.endTime + length);
                    }
                }
            }

            for (NoteEvent event : toBePasted) {
                event.time += (short) gui.editCursor;
                gui.notes.add(event);
            }
            for (VolumeMarker marker : markersToPaste) {
                marker.startTime = toSaturatedShort(marker.startTime + gui.editCursor);
                marker.endTime = toSaturatedShort(marker.endTime + gui.editCursor);
                // Only the first marker over a note applies, so a pasted marker replaces the ones it lands on
                gui.volumeMarkers.removeIf(marker::overlaps);
                gui.volumeMarkers.add(marker);
            }

            NoteEvent.sortNotes(gui.notes);
            NoteEvent.removeDuplicates(gui.notes);

            gui.updateLength();
            // Trailing silence in the copy can reach past the sheet's last beat
            gui.editCursor = Math.min(gui.editCursor + length, GuiMusicSheet.MAX_LENGTH_BEATS - 1);
            gui.editCursorEnd = gui.editCursor;

            gui.dirtyFlag.hasNotes = true;
            gui.dirtyFlag.hasLength = true;
        }
    }

    // Whether the pasted music, and what a pushing paste moves along, stays within the sheet and its marker limit
    private boolean fitsPaste(List<NoteEvent> pasted, List<VolumeMarker> pastedMarkers, int length, boolean pushBack) {
        if (gui.volumeMarkers.size() + pastedMarkers.size() > Mod.MAX_VOLUME_MARKERS_IN_PACKET) {
            return false;
        }
        int end = 0;
        for (NoteEvent event : pasted) {
            end = Math.max(end, gui.editCursor + event.time + event.length);
        }
        for (VolumeMarker marker : pastedMarkers) {
            end = Math.max(end, gui.editCursor + marker.endTime);
        }
        if (pushBack) {
            for (NoteEvent event : gui.notes) {
                if (event.time >= gui.editCursor) {
                    end = Math.max(end, event.time + event.length + length);
                }
            }
            for (VolumeMarker marker : gui.volumeMarkers) {
                if (marker.startTime >= gui.editCursor) {
                    end = Math.max(end, marker.endTime + length);
                }
            }
        }
        return end <= GuiMusicSheet.MAX_LENGTH_BEATS;
    }

    private static short toSaturatedShort(int value) {
        if (value > Short.MAX_VALUE) {
            return Short.MAX_VALUE;
        }
        if (value < Short.MIN_VALUE) {
            return Short.MIN_VALUE;
        }
        return (short) value;
    }

    // ----------- Undo ------------

    private void pushUndo() {
        gui.pushUndo();
    }

    private void undoOrRedo(boolean redo) {
        // An open edit box keeps editing the note or marker it holds, which undo would replace with a copy
        if ((gui.noteEditBox != null && gui.noteEditBox.active) || (gui.markerEditBox != null && gui.markerEditBox.active)) {
            return;
        }
        // Nothing to restore, so pending glissando points stay
        if ((redo ? gui.redoStack : gui.undoStack).isEmpty()) {
            return;
        }
        // Exit glissando mode on undo so state stays consistent
        if (gui.glissandoMode) {
            gui.glissandoMode = false;
            gui.glissandoSourceNote = null;
            gui.glissandoPendingWaypoints = null;
            gui.glissandoPendingPositions = null;
            gui.updateButtons();
        }
        if (redo) {
            gui.redo();
        } else {
            gui.undo();
        }
    }

    // ---------- Note Management ------------

    private void addNote(byte note, short time) {
        addNote(note, time, true);
    }

    private void addNote(byte note, short time, boolean doPushUndo) {
        if (doPushUndo) {
            pushUndo();
        }
        int i = findNote(note, time);
        if (i < 0) {
            addNote(note, time, GuiMusicSheet.brushNoteVolume());
        } else {
            gui.notes.remove(i);
        }
        gui.updateLength();
    }

    // Typing never removes a note: inside a held note of the same pitch, the held note ends where the typed one starts
    private void typeNote(byte note, short time, boolean doPushUndo) {
        if (doPushUndo) {
            pushUndo();
        }
        int i = findNote(note, time);
        if (i < 0) {
            addNote(note, time, GuiMusicSheet.brushNoteVolume());
        } else if (gui.notes.get(i).time < time) {
            NoteEvent held = gui.notes.get(i);
            held.length = (byte) (time - held.time);
            addNote(note, time, GuiMusicSheet.brushNoteVolume());
        }
        gui.updateLength();
    }

    private void addNote(byte note, short time, byte volume) {
        NoteEvent newEvent = new NoteEvent(note, time, volume, (byte) 1);
        if (GuiMusicSheet.brushEffect.hasVibrato()) {
            newEvent.copyVibratoFrom(GuiMusicSheet.brushEffect);
        }
        gui.currentlyAddedNote = newEvent;
        gui.insertNoteSorted(newEvent);
    }

    private void finishAddingNote() {
        if (gui.currentlyAddedNote == null) {
            return;
        }
        gui.auditionNote(gui.currentlyAddedNote);
        gui.currentlyAddedNote = null;
        gui.updateLength();
    }

    // A grabbed note that was never dragged off its cell counts as a click, which removes it unless copying
    private void finishDraggingNote() {
        NoteDrag drag = noteDrag;
        if (drag == null) {
            return;
        }
        noteDrag = null;
        if (drag.noteMoved) {
            gui.auditionNote(drag.event);
        } else if (!drag.cursorMoved && !drag.copying) {
            pushUndo();
            gui.notes.remove(drag.event);
            gui.dirtyFlag.hasNotes = true;
            gui.dirtyFlag.hasLength = true;
        }
        gui.updateLength();
    }

    private void finishDraggingSelection() {
        if (selectionDrag != null) {
            selectionDrag = null;
            gui.updateLength();
        }
    }

    private void finishAddingMarker(int mouseX, int mouseY) {
        VolumeMarker marker = gui.currentlyAddedMarker;
        if (marker == null) {
            return;
        }
        // Only add if the marker has some meaningful size
        if (marker.isValid() && isMarkerPlacementAvailable(marker)) {
            pushUndo();
            // Add the marker to the list and show the edit box
            gui.volumeMarkers.add(marker);
            gui.dirtyFlag.hasNotes = true;  // Volume markers are saved with notes
            GuiMusicSheet.requireWidget(gui.markerEditBox, "markerEditBox").appear(mouseX, mouseY, marker);
        }
        gui.currentlyAddedMarker = null;
    }

    /**
     * Finish and apply pending multi-point glissando waypoints, then reset glissando state.
     */
    private void finishGlissando() {
        if (gui.glissandoPendingWaypoints != null && !gui.glissandoPendingWaypoints.isEmpty() && gui.glissandoSourceNote != null) {
            pushUndo();
            byte[] waypoints = new byte[gui.glissandoPendingWaypoints.size()];
            for (int i = 0; i < waypoints.length; i++) {
                waypoints[i] = gui.glissandoPendingWaypoints.get(i);
            }
            byte[] positions = null;
            if (gui.glissandoPendingPositions != null && gui.glissandoPendingPositions.size() == waypoints.length) {
                positions = new byte[gui.glissandoPendingPositions.size()];
                int noteLength = gui.glissandoSourceNote.length & 0xFF;
                int previousPct = 0;
                for (int i = 0; i < positions.length; i++) {
                    int beatIndex = gui.glissandoPendingPositions.get(i) & 0xFF;
                    // Whole percents of a long note can round neighbouring beats together, so each point keeps one apiece for the points after it
                    int maxPct = Math.min(100, Math.max(100 - (positions.length - 1 - i), previousPct + 1));
                    int posPct = Math.clamp(Math.max(Math.round(beatIndex * 100.0f / noteLength), previousPct + 1), 1, maxPct);
                    positions[i] = (byte) posPct;
                    previousPct = posPct;
                }
            }
            gui.glissandoSourceNote.setGlissandoWaypoints(waypoints, positions);
            gui.dirtyFlag.hasNotes = true;
        }
        gui.glissandoMode = false;
        gui.glissandoSourceNote = null;
        gui.glissandoPendingWaypoints = null;
        gui.glissandoPendingPositions = null;
        gui.updateButtons();
    }

    private int findNote(byte note, short time) {
        for (int i = gui.notes.size() - 1; i >= 0; i--) {
            NoteEvent event = gui.notes.get(i);
            if ((event.time <= time && event.endTime() >= time) && event.note == note) {
                return i;
            }
        }
        return -1;
    }

    private @Nullable VolumeMarker findVolumeMarker(byte note, short time) {
        for (VolumeMarker marker : gui.volumeMarkers) {
            if (marker.affects(time, note)) {
                return marker;
            }
        }
        return null;
    }

    private boolean isMarkerPlacementAvailable(VolumeMarker candidate) {
        // A sheet cannot save more markers than its packet carries
        if (gui.volumeMarkers.size() >= Mod.MAX_VOLUME_MARKERS_IN_PACKET) {
            return false;
        }
        for (VolumeMarker marker : gui.volumeMarkers) {
            if (candidate.overlaps(marker)) {
                return false;
            }
        }
        return true;
    }

    private List<Byte> requirePendingWaypoints() {
        return GuiMusicSheet.requireWidget(gui.glissandoPendingWaypoints, "glissandoPendingWaypoints");
    }

    private List<Byte> requirePendingPositions() {
        return GuiMusicSheet.requireWidget(gui.glissandoPendingPositions, "glissandoPendingPositions");
    }

    private int getGlissandoBeatIndex(int noteRegionX) {
        if (gui.glissandoSourceNote == null || gui.glissandoSourceNote.length <= 0) {
            return 1;
        }
        float exactTime = noteRegionX / (float) gui.pixelsPerBeat() + gui.sliderPosition;
        int relativeBeat = (int) Math.floor(exactTime - gui.glissandoSourceNote.time);
        int noteLength = gui.glissandoSourceNote.length & 0xFF;
        return Math.clamp(relativeBeat + 1L, 1, noteLength);
    }

    // ------------ Cursor & Selection ---------------

    private void setEditCursor(int x) {
        if (gui.editCursor != gui.editCursorEnd) {
            gui.editCursor = x;
        } else {
            gui.editCursor = x;
            gui.editCursorEnd = x;
        }
    }

    private void addEditCursor(int x) {
        setEditCursor(gui.editCursor + x);
    }

    // ---------- Utility ----------

    private boolean validClick(int x, int y) {
        return x <= GuiMusicSheet.NOTE_REGION_RIGHT && x >= GuiMusicSheet.NOTE_REGION_LEFT
                && y <= GuiMusicSheet.NOTE_REGION_BOTTOM && y >= GuiMusicSheet.NOTE_REGION_TOP;
    }

    static boolean isShiftHeld() {
        com.mojang.blaze3d.platform.Window window = Minecraft.getInstance().getWindow();
        return InputConstants.isKeyDown(window, GLFW.GLFW_KEY_LEFT_SHIFT) ||
                InputConstants.isKeyDown(window, GLFW.GLFW_KEY_RIGHT_SHIFT);
    }

    static boolean isCtrlHeld() {
        com.mojang.blaze3d.platform.Window window = Minecraft.getInstance().getWindow();
        return InputConstants.isKeyDown(window, GLFW.GLFW_KEY_LEFT_CONTROL) ||
                InputConstants.isKeyDown(window, GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    private byte pixelToNote(int mouseRelY) {
        return (byte) gui.noteFromPixelY(mouseRelY - GuiMusicSheet.NOTE_REGION_TOP);
    }

    // A note held under the left mouse button, keeping the beat offset at which it was grabbed; copying drags a duplicate
    private static final class NoteDrag {
        NoteEvent event;
        final int grabTime;
        final int grabNote;
        final int grabOffset;
        final boolean copying;
        boolean cursorMoved;
        boolean noteMoved;

        NoteDrag(NoteEvent event, int grabTime, int grabNote, boolean copying) {
            this.event = event;
            this.grabTime = grabTime;
            this.grabNote = grabNote;
            this.grabOffset = grabTime - event.time;
            this.copying = copying;
        }
    }

    // The selection's beats and, for a rectangle, its pitches
    private record SelectionBounds(int start, int end, boolean rect, byte top, byte bottom) {
        static SelectionBounds of(GuiMusicSheet gui) {
            return new SelectionBounds(gui.editCursor, gui.editCursorEnd, gui.rectSelection, gui.rectSelectNoteTop, gui.rectSelectNoteBottom);
        }
    }

    // A rectangular selection held by its move handle, with where its notes, markers and bounds were when it was grabbed
    private static final class SelectionDrag {
        final List<NoteEvent> events;
        final short[] startTimes;
        final byte[] startNotes;
        // Beat and pitch keys of the unselected notes' starts, which no moved note may land on
        final Set<Integer> otherStarts = new HashSet<>();
        final List<VolumeMarker> markers = new ArrayList<>();
        // Copies of the selected markers where they were grabbed
        final List<VolumeMarker> markerStarts = new ArrayList<>();
        final List<VolumeMarker> otherMarkers = new ArrayList<>();
        final int grabTime;
        final int grabNote;
        final int cursorStart;
        final int cursorEnd;
        final byte noteTop;
        final byte noteBottom;
        final byte noteStart;
        int timeShift;
        int noteShift;
        boolean moved;

        SelectionDrag(GuiMusicSheet gui, int grabTime, int grabNote) {
            this.events = gui.selectedNotes();
            this.startTimes = new short[events.size()];
            this.startNotes = new byte[events.size()];
            for (int i = 0; i < events.size(); i++) {
                startTimes[i] = events.get(i).time;
                startNotes[i] = events.get(i).note;
            }
            Set<NoteEvent> selected = Collections.newSetFromMap(new IdentityHashMap<>());
            selected.addAll(events);
            for (NoteEvent event : gui.notes) {
                if (!selected.contains(event)) {
                    otherStarts.add(startKey(event.time, event.note));
                }
            }
            for (VolumeMarker marker : gui.volumeMarkers) {
                if (gui.isSelected(marker)) {
                    markers.add(marker);
                    markerStarts.add(new VolumeMarker(marker));
                } else {
                    otherMarkers.add(marker);
                }
            }
            this.grabTime = grabTime;
            this.grabNote = grabNote;
            this.cursorStart = gui.editCursor;
            this.cursorEnd = gui.editCursorEnd;
            this.noteTop = gui.rectSelectNoteTop;
            this.noteBottom = gui.rectSelectNoteBottom;
            this.noteStart = gui.rectSelectNoteStart;
        }

        boolean landsOnOtherNote(int timeShift, int noteShift) {
            for (int i = 0; i < events.size(); i++) {
                if (otherStarts.contains(startKey(startTimes[i] + timeShift, startNotes[i] + noteShift))) {
                    return true;
                }
            }
            return false;
        }

        boolean overlapsOtherMarker(int timeShift, int noteShift) {
            VolumeMarker moved = new VolumeMarker();
            for (int i = 0; i < markers.size(); i++) {
                shiftedMarker(i, timeShift, noteShift, moved);
                for (VolumeMarker other : otherMarkers) {
                    if (moved.overlaps(other)) {
                        return true;
                    }
                }
            }
            return false;
        }

        // Writes the i-th selected marker, moved from where it was grabbed, into target
        void shiftedMarker(int i, int timeShift, int noteShift, VolumeMarker target) {
            VolumeMarker start = markerStarts.get(i);
            target.startTime = (short) (start.startTime + timeShift);
            target.endTime = (short) (start.endTime + timeShift);
            target.startVolume = start.startVolume;
            target.endVolume = start.endVolume;
            target.lowNote = (byte) (start.lowNote + noteShift);
            target.highNote = (byte) (start.highNote + noteShift);
        }

        private static int startKey(int time, int note) {
            return (time << 8) | (note & 0xFF);
        }
    }

    private static final class PanDrag {
        final double pressX;
        final double pressY;
        final int button;
        double anchorX;
        double anchorY;
        int anchorBeat;
        int anchorRow;
        boolean panning;

        PanDrag(double pressX, double pressY, int anchorBeat, int anchorRow, int button) {
            this.pressX = pressX;
            this.pressY = pressY;
            this.button = button;
            this.anchorX = pressX;
            this.anchorY = pressY;
            this.anchorBeat = anchorBeat;
            this.anchorRow = anchorRow;
        }
    }
}

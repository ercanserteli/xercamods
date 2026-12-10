package xerca.xercamusic.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;
import xerca.xercamusic.common.MusicClipboard;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.VolumeMarker;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.packets.clientbound.ImportMusicPacket;
import xerca.xercamusic.common.packets.clientbound.ImportMusicPacketHandler;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.ShortMessage;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static xerca.xercamusic.client.MusicClientTests.check;
import static xerca.xercamusic.client.MusicClientTests.clickAt;
import static xerca.xercamusic.client.MusicClientTests.mouseDown;
import static xerca.xercamusic.client.MusicClientTests.mouseDragTo;
import static xerca.xercamusic.client.MusicClientTests.pressKey;
import static xerca.xercamusic.client.MusicClientTests.pressNoteKey;
import static xerca.xercamusic.client.MusicClientTests.readField;
import static xerca.xercamusic.client.MusicClientTests.releaseNoteKey;

/** Client gametest for sheet editing, input and playback regressions found in a review of the whole mod. */
@SuppressWarnings("RethrowReflectiveOperationExceptionAsLinkageError")
public final class MusicEditAndPlaybackClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext ignored = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);
            List<String> failures = new ArrayList<>();
            runScenario(context, failures, () -> assertRippleDeleteDropsStackedNotes(context));
            runScenario(context, failures, () -> assertRangeDeleteKeepsTheTailOfASpanningNote(context));
            runScenario(context, failures, () -> assertEnterPreviewKeepsTheSelection(context));
            runScenario(context, failures, () -> assertPlaybackKeysFollowTheirButtons(context));
            runScenario(context, failures, () -> assertScrollRangeReachesMarkersWithoutNotes(context));
            runScenario(context, failures, () -> assertKeyboardNoteStopsAtTheSheetEnd(context));
            runScenario(context, failures, () -> assertInsertedBeatKeepsMusicAtTheSheetEnd(context));
            runScenario(context, failures, () -> assertInsertAfterAMarkerLeavesItAlone(context));
            runScenario(context, failures, () -> assertGlissandoPointsAtALongNotesEndStayApart(context));
            runScenario(context, failures, () -> assertOctaveLabelClickKeepsRecordingNotes(context));
            runScenario(context, failures, () -> assertThirdTempoUndoesATripleStretch(context));
            runScenario(context, failures, () -> assertCopyKeepsAOneBeatRectanglesPitches(context));
            runScenario(context, failures, () -> assertStretchSilencesThePreview(context));
            runScenario(context, failures, () -> assertTitleTakesCharactersOutsideTheBmp(context));
            runScenario(context, failures, () -> assertClosingMidDragKeepsTheDraggedLength(context));
            runScenario(context, failures, () -> assertKeyboardKeyLeavesAMidiHeldNote(context));
            runScenario(context, failures, () -> assertSliderDragWithinAStepAppliesNothing(context));
            runScenario(context, failures, () -> assertTransposeMovesAMarkerOnlySelection(context));
            runScenario(context, failures, () -> assertMidiRetriggerAndPanicReleaseKeys(context));
            runScenario(context, failures, () -> assertAuditionFollowsItsMarker(context));
            runScenario(context, failures, () -> assertNotesOutOfHearingRangeAreNotPlayed(context));
            runScenario(context, failures, () -> assertGlissandoReachesFourOctavesUp(context));
            runScenario(context, failures, () -> assertTruncatedCacheFileIsDropped(context));
            runScenario(context, failures, () -> assertTruncatedSheetFileFailsTheImport(context));
            check(failures.isEmpty(), String.join("\n", failures));
        }
    }

    // Runs every scenario even when an earlier one fails, so one run reports all regressions.
    private static void runScenario(ClientGameTestContext context, List<String> failures, Runnable scenario) {
        try {
            scenario.run();
        } catch (AssertionError e) {
            failures.add(e.getMessage());
            context.getInput().releaseShift();
            context.getInput().releaseControl();
            context.setScreen(() -> null);
        }
    }

    private static void openSheet(ClientGameTestContext context, ItemStack stack, int ticks) {
        context.runOnClient(client -> GuiMusicSheet.setCurrentOctave(1));
        context.setScreen(() -> new GuiMusicSheet(Minecraft.getInstance().player, stack, Component.literal("test")));
        context.waitForScreen(GuiMusicSheet.class);
        context.waitTicks(ticks);
    }

    private static void openBlankSheet(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
    }

    private static void closeScreen(ClientGameTestContext context) {
        context.setScreen(() -> null);
        context.waitTicks(2);
    }

    private static GuiMusicSheet sheet(Minecraft client) {
        return (GuiMusicSheet) client.screen;
    }

    private static NoteEvent note(int note, int time, int length) {
        return new NoteEvent((byte) note, (short) time, (byte) 100, (byte) length);
    }

    private static VolumeMarker marker(int start, int end) {
        return new VolumeMarker((short) start, (short) end, (byte) 32, (byte) 96, (byte) 60, (byte) 70);
    }

    private static void select(GuiMusicSheet sheet, int start, int end) {
        sheet.selectionStart = start;
        sheet.editCursor = start;
        sheet.editCursorEnd = end;
        sheet.rectSelection = false;
    }

    private static void press(Minecraft client, String buttonField) {
        Button button = readField(client.screen, GuiMusicSheet.class, buttonField);
        button.onPress(new MouseButtonInfo(0, 0));
    }

    private static String describe(List<NoteEvent> notes) {
        StringBuilder builder = new StringBuilder();
        for (NoteEvent event : notes) {
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            builder.append(event.note).append('@').append(event.time).append('x').append(event.length);
        }
        return builder.toString();
    }

    private static float enginePitch(Minecraft client, NoteSound sound) {
        // The engine resolves a sound before it reads its pitch
        sound.resolve(client.getSoundManager());
        try {
            SoundEngine engine = readField(client.getSoundManager(), SoundManager.class, "soundEngine");
            Method calculatePitch = SoundEngine.class.getDeclaredMethod("calculatePitch", SoundInstance.class);
            calculatePitch.setAccessible(true);
            return (float) calculatePitch.invoke(engine, sound);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void assertRippleDeleteDropsStackedNotes(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(60, 0, 2));
            sheet.notes.add(new NoteEvent((byte) 60, (short) 1, (byte) 40, (byte) 1));
            sheet.updateLength();
            select(sheet, 0, 0);
        });
        pressKey(context, GLFW.GLFW_KEY_DELETE, 0, 0);
        String notes = context.computeOnClient(client -> describe(sheet(client).notes));
        closeScreen(context);
        check("60@0x1".equals(notes), "Expected a ripple delete to keep one note where two of a pitch landed on a beat, as the server does, got " + notes);
    }

    private static void assertRangeDeleteKeepsTheTailOfASpanningNote(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(60, 0, 8));
            sheet.updateLength();
            select(sheet, 3, 4);
        });
        pressKey(context, GLFW.GLFW_KEY_DELETE, 0, 0);
        String notes = context.computeOnClient(client -> describe(sheet(client).notes));
        closeScreen(context);
        check("60@0x6".equals(notes), "Expected deleting two beats inside a note to shorten it by two, got " + notes);
    }

    private static void assertEnterPreviewKeepsTheSelection(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 0, 1));
            sheet.notes.add(note(64, 10, 1));
            sheet.updateLength();
            select(sheet, 0, 4);
        });
        pressKey(context, GLFW.GLFW_KEY_ENTER, 0, 0);
        String state = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            String result = sheet.previewing + " " + sheet.editCursor + "-" + sheet.editCursorEnd;
            if (sheet.previewing) {
                sheet.previewButton();
            }
            return result;
        });
        closeScreen(context);
        check("true 0-4".equals(state), "Expected Enter to preview the selection and keep it, so the preview stops at its end, got " + state);
    }

    private static void assertPlaybackKeysFollowTheirButtons(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 0, 1));
            sheet.notes.add(note(64, 10, 1));
            sheet.updateLength();
            select(sheet, 0, 0);
            sheet.recordButton();
        });
        pressKey(context, GLFW.GLFW_KEY_ENTER, 0, 0);
        boolean previewedInCountIn = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            boolean previewing = sheet.previewing;
            sheet.stopRecording();
            sheet.previewButton();
            return previewing;
        });
        pressKey(context, GLFW.GLFW_KEY_X, 0, 0);
        boolean recordedInPreview = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            boolean counting = sheet.preRecording || sheet.recording;
            if (counting) {
                sheet.stopRecording();
            }
            if (sheet.previewing) {
                sheet.previewButton();
            }
            return counting;
        });
        closeScreen(context);
        check(!previewedInCountIn, "Expected Enter not to start a preview during the recording count-in, as its button is disabled");
        check(!recordedInPreview, "Expected X not to start recording during a preview, as its button is disabled");
    }

    private static void assertScrollRangeReachesMarkersWithoutNotes(ClientGameTestContext context) {
        openBlankSheet(context);
        int range = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.volumeMarkers.add(marker(2000, 2010));
            sheet.updateLength();
            return MusicClientTests.<Integer>readField(sheet, GuiMusicSheet.class, "maxSliderPosition");
        });
        closeScreen(context);
        check(range >= 2010, "Expected the scroll range to reach a marker on a sheet without notes, got " + range);
    }

    private static void assertKeyboardNoteStopsAtTheSheetEnd(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> select(sheet(client), GuiMusicSheet.MAX_LENGTH_BEATS, GuiMusicSheet.MAX_LENGTH_BEATS));
        pressNoteKey(context, 0, 0);
        releaseNoteKey(context, 0, 0);
        String notes = context.computeOnClient(client -> describe(sheet(client).notes));
        closeScreen(context);
        check(notes.isEmpty(), "Expected a note key not to place a note past the sheet's last beat, got " + notes);
    }

    private static void assertInsertedBeatKeepsMusicAtTheSheetEnd(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(62, 0, 1));
            sheet.notes.add(note(60, GuiMusicSheet.MAX_LENGTH_BEATS - 10, 10));
            sheet.updateLength();
            select(sheet, 100, 100);
        });
        pressKey(context, GLFW.GLFW_KEY_SPACE, 0, 0);
        String notes = context.computeOnClient(client -> describe(sheet(client).notes));
        closeScreen(context);
        check("62@0x1 60@31990x10".equals(notes), "Expected inserting a beat that would push a note past the sheet's end to be refused, got " + notes);
    }

    private static void assertInsertAfterAMarkerLeavesItAlone(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 5, 1));
            sheet.volumeMarkers.add(marker(0, 2));
            sheet.updateLength();
            select(sheet, 2, 2);
        });
        pressKey(context, GLFW.GLFW_KEY_SPACE, 0, 0);
        String state = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            VolumeMarker m = sheet.volumeMarkers.getFirst();
            return describe(sheet.notes) + " m" + m.startTime + "-" + m.endTime;
        });
        closeScreen(context);
        check("64@6x1 m0-2".equals(state), "Expected a beat inserted right after a marker to leave the marker as it was, got " + state);
    }

    private static void assertGlissandoPointsAtALongNotesEndStayApart(ClientGameTestContext context) {
        openBlankSheet(context);
        NoteEvent source = note(60, 0, 120);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(source);
            sheet.updateLength();
            sheet.startGlissandoFrom(source);
            List<Byte> waypoints = GuiMusicSheet.requireWidget(sheet.glissandoPendingWaypoints, "waypoints");
            List<Byte> positions = GuiMusicSheet.requireWidget(sheet.glissandoPendingPositions, "positions");
            for (int beat = 117; beat <= 120; beat++) {
                waypoints.add((byte) (beat - 115));
                positions.add((byte) beat);
            }
        });
        pressKey(context, GLFW.GLFW_KEY_ENTER, 0, 0);
        byte[] positions = context.computeOnClient(client -> source.getEffectivePositions());
        closeScreen(context);
        boolean increasing = positions != null && positions.length == 4 && positions[3] == 100;
        for (int i = 1; increasing && i < positions.length; i++) {
            increasing = positions[i] > positions[i - 1];
        }
        check(increasing, "Expected glissando points on a long note's last beats to keep rising positions ending at 100, got "
                + Arrays.toString(positions));
    }

    private static void assertOctaveLabelClickKeepsRecordingNotes(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 12);
        context.runOnClient(client -> press(client, "buttonRecord"));
        context.waitFor(client -> sheet(client).recording);
        int[] label = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.recordingNotes.add(note(64, 0, 1));
            int firstOctave = sheet.firstVisibleOctave();
            GuiMusicSheet.setCurrentOctave(firstOctave);
            // The middle label is clear of the octave buttons
            return new int[]{sheet.noteImageLeftX + GuiMusicSheet.NOTE_REGION_LEFT - 24, sheet.octaveLabelY(1) + 2, firstOctave + 1};
        });
        clickAt(context, label[0], label[1], 0);
        int[] result = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            int count = sheet.recordingNotes.size();
            sheet.stopRecording();
            return new int[]{GuiMusicSheet.getCurrentOctave(), count};
        });
        closeScreen(context);
        check(result[0] == label[2], "Expected the octave label to change the current octave while recording");
        check(result[1] == 1, "Expected clicking an octave label while recording to keep the held notes growing, " + result[1] + " left");
    }

    private static void assertThirdTempoUndoesATripleStretch(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 100, 1));
            sheet.updateLength();
        });
        context.getInput().holdShift();
        context.getInput().holdControl();
        context.waitTick();
        context.runOnClient(client -> press(client, "bpmUp"));
        context.runOnClient(client -> press(client, "bpmDown"));
        context.getInput().releaseControl();
        context.getInput().releaseShift();
        String notes = context.computeOnClient(client -> describe(sheet(client).notes));
        closeScreen(context);
        check("64@100x1".equals(notes), "Expected compressing to a third to undo stretching to three times, got " + notes);
    }

    private static void assertCopyKeepsAOneBeatRectanglesPitches(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(60, 2, 1));
            sheet.notes.add(note(64, 2, 1));
            sheet.notes.add(note(67, 2, 1));
            sheet.updateLength();
            select(sheet, 2, 2);
            sheet.rectSelection = true;
            sheet.rectSelectNoteTop = 67;
            sheet.rectSelectNoteBottom = 64;
        });
        pressKey(context, GLFW.GLFW_KEY_C, 0, GLFW.GLFW_MOD_CONTROL);
        int copied = context.computeOnClient(client -> {
            MusicClipboard.ParsedMusic parsed = MusicClipboard.decode(GLFW.glfwGetClipboardString(client.getWindow().handle()));
            return parsed == null ? -1 : parsed.notes().size();
        });
        closeScreen(context);
        check(copied == 2, "Expected copying a one-beat rectangle over two pitches to copy only those two notes, copied " + copied);
    }

    private static void assertStretchSilencesThePreview(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 0, 40));
            sheet.updateLength();
            select(sheet, 0, 0);
            sheet.previewButton();
        });
        context.waitTicks(5);
        List<NoteSound> sounds = context.computeOnClient(client ->
                new ArrayList<>(MusicClientTests.<List<NoteSound>>readField(client.screen, GuiMusicSheet.class, "previewSounds")));
        context.getInput().holdShift();
        context.waitTick();
        context.runOnClient(client -> press(client, "bpmUp"));
        context.getInput().releaseShift();
        String state = context.computeOnClient(client -> {
            StringBuilder result = new StringBuilder(sheet(client).previewing + " sounds " + sounds.size());
            for (NoteSound sound : sounds) {
                int remaining = MusicClientTests.<Integer>readField(sound, NoteSound.class, "remainingTicks");
                result.append(' ').append(sound.isStopped() || remaining <= 3 ? "stopping" : remaining);
            }
            return result.toString();
        });
        closeScreen(context);
        check("false sounds 1 stopping".equals(state), "Expected stretching during a preview to stop it and fade out its notes, got " + state);
    }

    private static void assertTitleTakesCharactersOutsideTheBmp(ClientGameTestContext context) {
        openBlankSheet(context);
        int musicalNote = 0x1F3B5;
        String typed = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.gettingSigned = true;
            sheet.updateButtons();
            sheet.charTyped(new CharacterEvent(musicalNote, 0));
            return sheet.noteTitle;
        });
        pressKey(context, GLFW.GLFW_KEY_BACKSPACE, 0, 0);
        String erased = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            String title = sheet.noteTitle;
            sheet.gettingSigned = false;
            return title;
        });
        closeScreen(context);
        check(Character.toString(musicalNote).equals(typed), "Expected a character outside the Basic Multilingual Plane to be typed whole, got "
                + typed.codePoints().mapToObj(Integer::toHexString).toList());
        check(erased.isEmpty(), "Expected backspace to erase the whole character, left " + erased.length() + " chars");
    }

    private static void assertClosingMidDragKeepsTheDraggedLength(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 12);
        int[] cells = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            int y = sheet.noteToPixelY(64) + 1;
            return new int[]{sheet.noteToPixelX(10 - sheet.sliderPosition) + 2, sheet.noteToPixelX(14 - sheet.sliderPosition) + 2, y};
        });
        mouseDown(context, cells[0], cells[2], 0);
        mouseDragTo(context, cells[1], cells[2], 0, cells[1] - cells[0], 0);
        GuiMusicSheet gui = context.computeOnClient(MusicEditAndPlaybackClientTest::sheet);
        closeScreen(context);
        String state = context.computeOnClient(client -> describe(gui.notes) + " length " + gui.lengthBeats);
        check("64@10x4 length 14".equals(state), "Expected a sheet closed during a note drag to save the dragged note's end as its length, got " + state);
    }

    private static void assertKeyboardKeyLeavesAMidiHeldNote(ClientGameTestContext context) {
        openBlankSheet(context);
        // Note key Q plays note id 12 in octave 1, which the MIDI keyboard holds first
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.recording = true;
            sheet.startSound(12, (byte) 100);
        });
        pressNoteKey(context, 0, 0);
        releaseNoteKey(context, 0, 0);
        boolean held = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            boolean stillHeld = sheet.isNoteHeld(12);
            sheet.endSound(12);
            sheet.recording = false;
            return stillHeld;
        });
        closeScreen(context);
        check(held, "Expected releasing a note key not to cut off the same note the MIDI keyboard still holds");
    }

    private static void assertSliderDragWithinAStepAppliesNothing(ClientGameTestContext context) {
        int applied = context.computeOnClient(client -> {
            int[] count = {0};
            BetterSlider slider = new BetterSlider(0, 0, 108, 10, Component.empty(), Component.empty(), 0, 100, 50, 10, false) {
                @Override
                public void applyValue() {
                    count[0]++;
                }
            };
            // The handle covers 100 pixels after a 4 pixel margin, so x 56 is 52 and snaps back to 50
            slider.onDrag(new MouseButtonEvent(56, 5, new MouseButtonInfo(0, 0)), 2, 0);
            return count[0];
        });
        check(applied == 0, "Expected a drag that keeps the snapped value not to apply it, applied " + applied + " times");
    }

    private static void assertTransposeMovesAMarkerOnlySelection(ClientGameTestContext context) {
        openBlankSheet(context);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.volumeMarkers.add(marker(4, 8));
            sheet.updateLength();
            select(sheet, 4, 7);
            sheet.rectSelection = true;
            sheet.rectSelectNoteTop = 72;
            sheet.rectSelectNoteBottom = 58;
        });
        pressKey(context, GLFW.GLFW_KEY_F, 0, 0);
        String range = context.computeOnClient(client -> {
            VolumeMarker m = sheet(client).volumeMarkers.getFirst();
            return m.lowNote + "-" + m.highNote;
        });
        closeScreen(context);
        check("61-71".equals(range), "Expected a semitone up to move a selected marker with no notes selected, got " + range);
    }

    private static void assertMidiRetriggerAndPanicReleaseKeys(ClientGameTestContext context) {
        List<String> events = new CopyOnWriteArrayList<>();
        MidiHandler handler = new MidiHandler(data -> events.add("on " + data.noteId()), key -> events.add("off " + key));
        try {
            MidiHandler.MidiInputReceiver receiver = handler.new MidiInputReceiver("test");
            // Messages arrive on a MIDI thread of their own, which the gametest thread is not allowed to stand in for
            Thread midiThread = new Thread(() -> {
                try {
                    handler.setCurrentOctave(1);
                    receiver.send(new ShortMessage(ShortMessage.NOTE_ON, 0, 60, 100), -1);
                    receiver.send(new ShortMessage(ShortMessage.NOTE_ON, 0, 60, 100), -1);
                    receiver.send(new ShortMessage(ShortMessage.NOTE_OFF, 0, 60, 0), -1);
                    receiver.send(new ShortMessage(ShortMessage.NOTE_ON, 0, 62, 100), -1);
                    receiver.send(new ShortMessage(ShortMessage.CONTROL_CHANGE, 0, 123, 0), -1);
                } catch (InvalidMidiDataException e) {
                    events.add(e.toString());
                }
            });
            midiThread.start();
            midiThread.join();
            context.waitTicks(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        } finally {
            handler.closeDevices();
        }
        check(List.of("on 51", "off 51", "on 51", "off 51", "on 53", "off 53").equals(events),
                "Expected a repeated note on to restart its key and All Notes Off to release held keys, got " + events);
    }

    private static void assertAuditionFollowsItsMarker(ClientGameTestContext context) {
        openBlankSheet(context);
        NoteSound sound = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            NoteEvent event = note(64, 0, 16);
            sheet.notes.add(event);
            sheet.volumeMarkers.add(new VolumeMarker((short) 0, (short) 16, (byte) 0, (byte) 127, (byte) 60, (byte) 70));
            sheet.updateLength();
            return sheet.auditionNote(event);
        });
        context.waitTicks(12);
        float volume = context.computeOnClient(client -> sound == null ? -2f : MusicClientTests.<Float>readField(sound, NoteSound.class, "dynamicVolume"));
        closeScreen(context);
        check(volume > 0, "Expected an auditioned note to swell with the crescendo it lies under, volume " + volume);
    }

    private static void assertNotesOutOfHearingRangeAreNotPlayed(ClientGameTestContext context) {
        String result = context.computeOnClient(client -> {
            double x = client.player.getX();
            double y = client.player.getY();
            double z = client.player.getZ();
            NoteSound far = ModClient.playNoteInRange(SoundEvents.NOTE_BLOCK_HARP.value(), x + 1000, y, z, SoundSource.RECORDS, 1.0f, 1.0f, 10);
            NoteSound near = ModClient.playNoteInRange(SoundEvents.NOTE_BLOCK_HARP.value(), x, y, z, SoundSource.RECORDS, 1.0f, 1.0f, 10);
            if (near != null) {
                near.stopSound();
            }
            return (far == null) + " " + (near != null);
        });
        check("true true".equals(result), "Expected only a note within hearing range to be played, got " + result);
    }

    private static void assertGlissandoReachesFourOctavesUp(ClientGameTestContext context) {
        float pitch = context.computeOnClient(client -> enginePitch(client,
                new NoteSound(SoundEvents.NOTE_BLOCK_HARP.value(), SoundSource.PLAYERS, 0, 0, 0, 0.0f, 16.0f, 10)));
        check(pitch == 16.0f, "Expected a note sound to keep a pitch four octaves above its sample, got " + pitch);
    }

    private static void assertTruncatedCacheFileIsDropped(ClientGameTestContext context) {
        UUID id = UUID.randomUUID();
        Path file = Path.of(MusicManagerClient.CACHE_DIR, id.toString());
        try {
            Files.createDirectories(file.getParent());
            writeTruncated(file, true);
            context.runOnClient(client -> MusicManagerClient.load());
            check(!Files.exists(file), "Expected a cut-off cache file to be deleted instead of failing the load");
        } catch (IOException e) {
            throw new AssertionError(e);
        } finally {
            deleteQuietly(file);
        }
    }

    private static void assertTruncatedSheetFileFailsTheImport(ClientGameTestContext context) {
        String name = "truncated_" + UUID.randomUUID().toString().substring(0, 8);
        Path file = Path.of("music_sheets", name + ".sheet");
        try {
            Files.createDirectories(file.getParent());
            writeTruncated(file, false);
            String failure = context.computeOnClient(client -> {
                try {
                    Method processMessage = ImportMusicPacketHandler.class.getDeclaredMethod("processMessage",
                            ImportMusicPacket.class, net.minecraft.client.player.LocalPlayer.class);
                    processMessage.setAccessible(true);
                    processMessage.invoke(null, new ImportMusicPacket(name), client.player);
                    return "";
                } catch (ReflectiveOperationException e) {
                    return String.valueOf(e.getCause());
                }
            });
            check(failure.isEmpty(), "Expected importing a cut-off sheet file to report a failure instead of throwing " + failure);
        } catch (IOException e) {
            throw new AssertionError(e);
        } finally {
            deleteQuietly(file);
        }
    }

    // Writes a sheet tag and cuts its last bytes off, like a file whose write was interrupted
    private static void writeTruncated(Path file, boolean compressed) throws IOException {
        CompoundTag tag = new CompoundTag();
        tag.putString("title", "a title long enough that cutting the end lands inside the tag");
        tag.putInt("ver", 1);
        if (compressed) {
            NbtIo.writeCompressed(tag, file);
        } else {
            NbtIo.write(tag, file);
        }
        byte[] bytes = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(bytes, bytes.length / 2));
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // A leftover test file does no harm
        }
    }
}

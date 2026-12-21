package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.TextInputManager;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.sdl.SDLKeyboard;
import xerca.xercamusic.common.*;
import xerca.xercamusic.common.block.Blocks;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.packets.clientbound.ImportMusicPacket;
import xerca.xercamusic.common.tile_entity.TileEntityMusicBox;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.ShortMessage;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static xerca.xercamusic.client.MusicClientTests.*;

/**
 * Client gametest for sheet editor, instrument and playback regressions that need a real client.
 */
@SuppressWarnings("RethrowReflectiveOperationExceptionAsLinkageError")
public final class MusicFixesClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);
            TestServerContext server = singleplayer.getServer();
            List<String> failures = new ArrayList<>();
            runScenario(context, failures, () -> assertBlankSheetStaysBlankAndKeyboardNotesSave(context, server));
            runScenario(context, failures, () -> assertSignedCopyCannotStretchItsNotes(context));
            runScenario(context, failures, () -> assertStretchMovesMarkersAndUndoRestoresTempo(context));
            runScenario(context, failures, () -> assertRedoReappliesUndoneStretch(context));
            runScenario(context, failures, () -> assertTempoUpKeepsPreviewClock(context));
            runScenario(context, failures, () -> assertNoteEditBoxLengthUpdatesSheetLength(context));
            runScenario(context, failures, () -> assertMarkerEditBoxFitsAndCanBeUndone(context));
            runScenario(context, failures, () -> assertSelectAllReachesTrailingMarkers(context));
            runScenario(context, failures, () -> assertPastePastSheetEndIsRefused(context));
            runScenario(context, failures, () -> assertRippleDeleteMovesTailToCutStart(context));
            runScenario(context, failures, () -> assertRecordedKeyReleasesItsOwnPitch(context));
            runScenario(context, failures, () -> assertEarlyDragDoesNotDeleteNote(context));
            runScenario(context, failures, () -> assertBlankTitleCannotSignWithEnter(context));
            runScenario(context, failures, () -> assertRightEdgeClickStaysOnDrawnBeat(context));
            runScenario(context, failures, () -> assertGlissandoPointsKeepDistinctPositions(context));
            runScenario(context, failures, () -> assertPreviewFindsNotesAfterRemoval(context));
            runScenario(context, failures, () -> assertMidiCannotRecordIntoSignedSheet(context));
            runScenario(context, failures, MusicFixesClientTest::assertLoudNotesKeepGhostAlpha);
            runScenario(context, failures, () -> assertNoteSoundsReachWidePitchesAndStartSilent(context));
            runScenario(context, failures, () -> assertControllerSustainsAndStopsItsNotes(context));
            runScenario(context, failures, () -> assertControllerStartsFromItsStartBeat(context));
            runScenario(context, failures, () -> assertMidiReleaseUsesNoteOnPitch(context));
            runScenario(context, failures, () -> assertInstrumentMouseAndKeyboardKeepTheirNotes(context));
            runScenario(context, failures, () -> assertOneBeatRectangleDeleteKeepsOtherPitches(context));
            runScenario(context, failures, () -> assertTypingInsideAHeldNoteCutsIt(context));
            runScenario(context, failures, () -> assertMidiEndOnABlankSheetStaysAtZero(context));
            runScenario(context, failures, () -> assertBlankSheetKeepsItsSavedSettings(context));
            runScenario(context, failures, () -> assertStretchRefusesToCutLongNotes(context));
            runScenario(context, failures, () -> assertGlissandoEndsOnItsLastWaypointAndReachesLowNotes(context));
            runScenario(context, failures, () -> assertInstrumentKeepsANegativeMidiOctave(context));
            runScenario(context, failures, () -> assertMidiReleaseKeepsAKeyboardHeldNote(context));
            runScenario(context, failures, () -> assertTitleAndHelpSearchTakeTextInput(context));
            runScenario(context, failures, () -> assertLocalImportFailureShowsWithChatHidden(context, server));
            check(failures.isEmpty(), String.join("\n", failures));
        }
    }

    // Runs every scenario even when an earlier one fails, so one run reports all regressions.
    private static void runScenario(ClientGameTestContext context, List<String> failures, Runnable scenario) {
        try {
            scenario.run();
        } catch (AssertionError e) {
            Throwable cause = e;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            failures.add(cause == e ? e.getMessage() : e.getMessage() + ", caused by " + cause + " at " + cause.getStackTrace()[0]);
            context.getInput().releaseShift();
            context.setScreen(() -> null);
        }
    }

    private static void openSheet(ClientGameTestContext context, ItemStack stack, int ticks) {
        context.runOnClient(client -> GuiMusicSheet.setCurrentOctave(1));
        context.setScreen(() -> new GuiMusicSheet(Minecraft.getInstance().player, stack, Component.literal("test")));
        context.waitForScreen(GuiMusicSheet.class);
        context.waitTicks(ticks);
    }

    private static void closeScreen(ClientGameTestContext context) {
        context.setScreen(() -> null);
        context.waitTicks(2);
    }

    private static GuiMusicSheet sheet(Minecraft client) {
        return (GuiMusicSheet) client.gui.screen();
    }

    private static NoteEvent note(int note, int time, int length) {
        return new NoteEvent((byte) note, (short) time, (byte) 100, (byte) length);
    }

    private static VolumeMarker marker(int start, int end) {
        return new VolumeMarker((short) start, (short) end, (byte) 32, (byte) 96, (byte) 60, (byte) 70);
    }

    private static void press(Minecraft client, String buttonField) {
        Button button = readField(client.gui.screen(), GuiMusicSheet.class, buttonField);
        button.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
    }

    private static byte bps(GuiMusicSheet sheet) {
        return readField(sheet, GuiMusicSheet.class, "bps");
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

    private static ItemStack signedSheet(UUID id, int generation) {
        ItemStack stack = new ItemStack(Items.MUSIC_SHEET);
        stack.set(Items.SHEET_ID, id);
        stack.set(Items.SHEET_VERSION, 1);
        stack.set(Items.SHEET_GENERATION, generation);
        stack.set(Items.SHEET_LENGTH, 6);
        stack.set(Items.SHEET_BPS, (byte) 8);
        stack.set(Items.SHEET_TITLE, "song");
        stack.set(Items.SHEET_AUTHOR, "someone else");
        return stack;
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static void assertBlankSheetStaysBlankAndKeyboardNotesSave(ClientGameTestContext context, TestServerContext server) {
        server.runOnServer(s -> player(s).getInventory().setItem(0, new ItemStack(Items.MUSIC_SHEET)));
        context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
        context.waitFor(client -> client.player.getMainHandItem().is(Items.MUSIC_SHEET));
        try {
            context.runOnClient(client -> GuiMusicSheet.setCurrentOctave(1));
            context.runOnClient(client -> ModClient.showMusicGui());
            context.waitForScreen(GuiMusicSheet.class);
            context.waitTicks(2);
            closeScreen(context);
            context.waitTicks(3);
            String untouched = server.computeOnServer(s -> String.valueOf(player(s).getInventory().getItem(0).get(Items.SHEET_ID)));
            check("null".equals(untouched), "Expected a sheet closed without edits to stay blank, got id " + untouched);

            context.runOnClient(client -> ModClient.showMusicGui());
            context.waitForScreen(GuiMusicSheet.class);
            context.waitTicks(2);
            pressNoteKey(context, 0, 0);
            releaseNoteKey(context, 0, 0);
            closeScreen(context);
            context.waitTicks(3);
            String saved = server.computeOnServer(s -> {
                ItemStack sheet = player(s).getInventory().getItem(0);
                UUID id = sheet.get(Items.SHEET_ID);
                MusicManager.MusicData data = id == null ? null : MusicManager.getMusicData(id, sheet.getOrDefault(Items.SHEET_VERSION, 0), s);
                return data == null ? "none" : data.notes().size() + " notes";
            });
            check("1 notes".equals(saved), "Expected a note typed on a blank sheet to be saved, got " + saved);
        } finally {
            server.runOnServer(s -> player(s).getInventory().setItem(0, ItemStack.EMPTY));
        }
    }

    private static void assertSignedCopyCannotStretchItsNotes(ClientGameTestContext context) {
        UUID id = UUID.randomUUID();
        context.runOnClient(client -> MusicManagerClient.setMusicData(id, 1, new ArrayList<>(List.of(note(64, 4, 2))), null));
        openSheet(context, signedSheet(id, 2), 2);
        context.getInput().holdShift();
        context.waitTick();
        context.runOnClient(client -> press(client, "bpmUp"));
        context.getInput().releaseShift();
        String state = context.computeOnClient(client -> describe(sheet(client).notes) + " bps " + bps(sheet(client)));
        closeScreen(context);
        check("64@4x2 bps 9".equals(state), "Expected shift + tempo up on a signed copy to only raise its tempo, got " + state);
    }

    private static void assertStretchMovesMarkersAndUndoRestoresTempo(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 4, 2));
            sheet.volumeMarkers.add(marker(4, 8));
            sheet.updateLength();
        });
        context.getInput().holdShift();
        context.waitTick();
        context.runOnClient(client -> press(client, "bpmUp"));
        context.getInput().releaseShift();
        String stretched = context.computeOnClient(client -> stretchState(sheet(client)));
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        String undone = context.computeOnClient(client -> stretchState(sheet(client)));

        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 20000, 1));
            sheet.updateLength();
        });
        context.getInput().holdShift();
        context.waitTick();
        context.runOnClient(client -> press(client, "bpmUp"));
        context.getInput().releaseShift();
        String overflow = context.computeOnClient(client -> describe(sheet(client).notes) + " bps " + bps(sheet(client)));
        closeScreen(context);
        check("64@8x4 m8-16 bps 16".equals(stretched), "Expected stretching to move the marker with the note, got " + stretched);
        check("64@4x2 m4-8 bps 8".equals(undone), "Expected undo to restore the notes, markers and tempo, got " + undone);
        check("64@4x2 64@20000x1 bps 8".equals(overflow), "Expected a stretch past the sheet's end to be refused, got " + overflow);
    }

    private static void assertRedoReappliesUndoneStretch(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 4, 2));
            sheet.volumeMarkers.add(marker(4, 8));
            sheet.updateLength();
        });
        context.getInput().holdShift();
        context.waitTick();
        context.runOnClient(client -> press(client, "bpmUp"));
        context.getInput().releaseShift();
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        pressKey(context, InputConstants.KEY_Y, 0, InputConstants.MOD_CONTROL);
        String redone = context.computeOnClient(client -> stretchState(sheet(client)));
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        String undoneAgain = context.computeOnClient(client -> stretchState(sheet(client)));
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT);
        String shiftRedone = context.computeOnClient(client -> stretchState(sheet(client)));

        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        pressKey(context, InputConstants.KEY_DELETE, 0, 0);
        String afterEdit = context.computeOnClient(client -> notesAndTempo(sheet(client)));
        pressKey(context, InputConstants.KEY_Y, 0, InputConstants.MOD_CONTROL);
        String afterStaleRedo = context.computeOnClient(client -> notesAndTempo(sheet(client)));

        context.getInput().holdShift();
        context.waitTick();
        context.runOnClient(client -> press(client, "bpmUp"));
        context.getInput().releaseShift();
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        context.runOnClient(client -> press(client, "bpmUp"));
        String afterTempo = context.computeOnClient(client -> notesAndTempo(sheet(client)));
        pressKey(context, InputConstants.KEY_Y, 0, InputConstants.MOD_CONTROL);
        String afterTempoRedo = context.computeOnClient(client -> notesAndTempo(sheet(client)));
        closeScreen(context);
        check("64@8x4 m8-16 bps 16".equals(redone), "Expected Ctrl+Y to redo the stretch and its tempo, got " + redone);
        check("64@4x2 m4-8 bps 8".equals(undoneAgain), "Expected undo after redo to restore the tempo, got " + undoneAgain);
        check("64@8x4 m8-16 bps 16".equals(shiftRedone), "Expected Ctrl+Shift+Z to redo, got " + shiftRedone);
        check(afterEdit.equals(afterStaleRedo), "Expected a new edit to clear redo, got " + afterEdit + " then " + afterStaleRedo);
        check(afterTempo.endsWith("bps 9") && afterTempo.equals(afterTempoRedo),
                "Expected a plain tempo change to clear redo, got " + afterTempo + " then " + afterTempoRedo);
    }

    private static String notesAndTempo(GuiMusicSheet sheet) {
        return describe(sheet.notes) + " bps " + bps(sheet);
    }

    private static String stretchState(GuiMusicSheet sheet) {
        VolumeMarker first = sheet.volumeMarkers.getFirst();
        return describe(sheet.notes) + " m" + first.startTime + "-" + first.endTime + " bps " + bps(sheet);
    }

    private static void assertTempoUpKeepsPreviewClock(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        long cumMillis = context.computeOnClient(client -> {
            writeField(client.gui.screen(), GuiMusicSheet.class, "cumMillis", 1000L);
            press(client, "bpmUp");
            return MusicClientTests.<Long>readField(client.gui.screen(), GuiMusicSheet.class, "cumMillis");
        });
        closeScreen(context);
        check(cumMillis == 888, "Expected tempo up from 8 to 9 to scale the preview clock to 888 ms, got " + cumMillis);
    }

    private static void assertNoteEditBoxLengthUpdatesSheetLength(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        int length = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            NoteEvent event = note(64, 0, 1);
            sheet.notes.add(event);
            sheet.updateLength();
            GuiMusicSheet.NoteEditBox box = GuiMusicSheet.requireWidget(sheet.noteEditBox, "noteEditBox");
            box.appear(10, 10, event);
            box.buttonLengthUp.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            box.buttonExit.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            return (int) sheet.lengthBeats;
        });
        closeScreen(context);
        check(length == 2, "Expected lengthening a note in the edit box to lengthen the sheet, got " + length);
    }

    private static void assertMarkerEditBoxFitsAndCanBeUndone(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        String placement = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            VolumeMarker created = marker(4, 8);
            sheet.volumeMarkers.add(created);
            GuiMusicSheet.MarkerEditBox box = GuiMusicSheet.requireWidget(sheet.markerEditBox, "markerEditBox");
            box.appear(sheet.width - 1, sheet.height - 1, created);
            boolean fits = box.getX() + box.getWidth() <= sheet.width && box.getY() + box.getHeight() <= sheet.height;
            box.buttonDelete.onPress(new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            return fits + " " + sheet.volumeMarkers.size();
        });
        pressKey(context, InputConstants.KEY_Z, 0, InputConstants.MOD_CONTROL);
        int restored = context.computeOnClient(client -> sheet(client).volumeMarkers.size());
        closeScreen(context);
        check("true 0".equals(placement), "Expected the marker box to fit on screen and Del to remove the marker, got " + placement);
        check(restored == 1, "Expected undo to bring back a marker deleted from its edit box, got " + restored + " markers");
    }

    private static void assertSelectAllReachesTrailingMarkers(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 0, 1));
            sheet.volumeMarkers.add(marker(4, 8));
            sheet.updateLength();
        });
        pressKey(context, InputConstants.KEY_A, 0, InputConstants.MOD_CONTROL);
        String selection = context.computeOnClient(client -> sheet(client).editCursor + "-" + sheet(client).editCursorEnd);
        closeScreen(context);
        check("0-7".equals(selection), "Expected select all to reach the marker after the last note, got " + selection);
    }

    private static void assertPastePastSheetEndIsRefused(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeByte(MusicClipboard.COPY_BEGIN_BYTE);
        buf.writeInt(14000);
        buf.writeInt(1);
        note(64, 14000, 1).encodeToBuffer(buf);
        buf.writeInt(0);
        byte[] bytes = new byte[buf.writerIndex()];
        buf.getBytes(0, bytes);
        String encoded = Base64.getEncoder().encodeToString(bytes);
        context.runOnClient(client -> {
            client.keyboardHandler.setClipboard(encoded);
            sheet(client).editCursor = 20000;
            sheet(client).editCursorEnd = 20000;
        });
        pressKey(context, InputConstants.KEY_V, 0, InputConstants.MOD_CONTROL | InputConstants.MOD_SHIFT);
        String notes = context.computeOnClient(client -> describe(sheet(client).notes));
        closeScreen(context);
        check(notes.isEmpty(), "Expected a paste ending past the sheet's last beat to be refused, got " + notes);
    }

    private static void assertRippleDeleteMovesTailToCutStart(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(60, 2, 3));
            sheet.notes.add(note(60, 5, 1));
            sheet.updateLength();
            sheet.selectionStart = 2;
            sheet.editCursor = 2;
            sheet.editCursorEnd = 3;
            sheet.rectSelection = false;
        });
        pressKey(context, InputConstants.KEY_DELETE, 0, 0);
        String notes = context.computeOnClient(client -> describe(sheet(client).notes));
        closeScreen(context);
        check("60@2x1 60@3x1".equals(notes), "Expected the cut note's tail to land where the cut began, got " + notes);
    }

    private static void assertRecordedKeyReleasesItsOwnPitch(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        context.runOnClient(client -> sheet(client).recording = true);
        pressNoteKey(context, 0, 0);
        pressKey(context, InputConstants.KEY_S, 0, 0);
        releaseNoteKey(context, 0, 0);
        String held = context.computeOnClient(client -> {
            boolean[] states = readField(client.gui.screen(), GuiMusicSheet.class, "buttonPushStates");
            List<Integer> pushed = new ArrayList<>();
            for (int noteId = 0; noteId < states.length; noteId++) {
                if (states[noteId]) {
                    pushed.add(noteId);
                }
            }
            sheet(client).recording = false;
            return pushed.toString();
        });
        closeScreen(context);
        check("[]".equals(held), "Expected a key held over an octave change to release the note it started, still held " + held);
    }

    private static void assertEarlyDragDoesNotDeleteNote(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 0);
        int[] cells = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 10, 1));
            sheet.updateLength();
            int y = sheet.noteToPixelY(64) + 1;
            return new int[]{sheet.noteToPixelX(10 - sheet.sliderPosition) + 2, sheet.noteToPixelX(14 - sheet.sliderPosition) + 2, y};
        });
        mouseDown(context, cells[0], cells[2], InputConstants.MOUSE_BUTTON_LEFT);
        mouseDragTo(context, cells[1], cells[2], InputConstants.MOUSE_BUTTON_LEFT, cells[1] - cells[0], 0);
        mouseUp(context, cells[1], cells[2], InputConstants.MOUSE_BUTTON_LEFT);
        String state = context.computeOnClient(client -> describe(sheet(client).notes) + " tick " + sheet(client).tickCount);
        closeScreen(context);
        check(state.startsWith("64@10x1 "), "Expected a drag released while the editor still ignores drags to keep the note, got " + state);
    }

    private static void assertBlankTitleCannotSignWithEnter(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.gettingSigned = true;
            sheet.noteTitle = "   ";
            sheet.updateButtons();
        });
        pressKey(context, InputConstants.KEY_RETURN, 0, 0);
        boolean signed = context.computeOnClient(client -> !(client.gui.screen() instanceof GuiMusicSheet sheet) || sheet.isSigned);
        context.runOnClient(client -> {
            if (client.gui.screen() instanceof GuiMusicSheet sheet) {
                sheet.gettingSigned = false;
            }
        });
        closeScreen(context);
        check(!signed, "Expected Enter not to sign a sheet whose title is only spaces");
    }

    private static boolean textInputEnabled(ClientGameTestContext context) {
        return context.computeOnClient(MusicFixesClientTest::textInputEnabled);
    }

    private static boolean textInputEnabled(Minecraft client) {
        return readField(client.textInputManager(), TextInputManager.class, "textInputEnabled");
    }

    // Read in the same client task as the click, since SDL drops characters typed before text input starts
    private static boolean textInputEnabledOnClick(ClientGameTestContext context, int x, int y) {
        return context.computeOnClient(client -> {
            MouseButtonEvent event = new MouseButtonEvent(x, y, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            sheet(client).mouseClicked(event, false);
            sheet(client).mouseReleased(event);
            return textInputEnabled(client);
        });
    }

    private static void assertTitleAndHelpSearchTakeTextInput(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        boolean composing = textInputEnabled(context);
        int[] sign = context.computeOnClient(client -> {
            Button button = readField(sheet(client), GuiMusicSheet.class, "buttonSign");
            return new int[]{button.getX() + 5, button.getY() + 5};
        });
        boolean signing = textInputEnabledOnClick(context, sign[0], sign[1]);
        boolean preeditTaken = context.computeOnClient(client -> sheet(client).preeditUpdated(new PreeditEvent("ka", 2, List.of("ka"), 0)));
        // A drawn frame places the composition overlay at the title cursor
        context.waitTick();
        boolean preeditShown = context.computeOnClient(client -> sheet(client).preeditOverlay != null);
        context.runOnClient(client -> {
            sheet(client).gettingSigned = false;
            sheet(client).updateButtons();
        });
        context.waitTick();
        boolean cancelled = textInputEnabled(context);
        boolean preeditCleared = context.computeOnClient(client -> sheet(client).preeditOverlay == null);

        context.runOnClient(client -> sheet(client).toggleHelp());
        context.waitTicks(2);
        boolean helpOpen = textInputEnabled(context);
        int[] search = context.computeOnClient(client -> new int[]{
                readField(sheet(client), GuiMusicSheet.class, "helpSearchX"),
                readField(sheet(client), GuiMusicSheet.class, "helpSearchY")});
        boolean searching = textInputEnabledOnClick(context, search[0] + 5, search[1] + 5);
        closeScreen(context);
        boolean closed = textInputEnabled(context);

        String state = "composing " + composing + ", signing " + signing + ", preedit taken " + preeditTaken + " shown " + preeditShown
                + ", cancelled " + cancelled + " preedit cleared " + preeditCleared + ", help open " + helpOpen + ", searching " + searching + ", closed " + closed;
        check(!composing && signing && preeditTaken && preeditShown && !cancelled && preeditCleared && !helpOpen && searching && !closed,
                "Expected text input (and so the IME) only while the title or help search takes typing, got " + state);
    }

    private static void assertLocalImportFailureShowsWithChatHidden(ClientGameTestContext context, TestServerContext server) {
        context.runOnClient(client -> {
            client.options.chatVisibility().set(ChatVisiblity.HIDDEN);
            client.player.refreshChatAbilities();
            client.gui.hud.getChat().clearMessages(false);
        });
        server.runOnServer(s -> Mod.sendToClient(player(s), new ImportMusicPacket("clienttest_missing_sheet")));
        boolean shown = false;
        for (int i = 0; i < 20 && !shown; i++) {
            context.waitTick();
            shown = context.computeOnClient(client -> {
                List<GuiMessage> messages = readField(client.gui.hud.getChat(), ChatComponent.class, "allMessages");
                return messages.stream().anyMatch(message -> message.content().getContents() instanceof TranslatableContents contents
                        && "xercamusic.import.fail.4".equals(contents.getKey()));
            });
        }
        context.runOnClient(client -> {
            client.options.chatVisibility().set(ChatVisiblity.FULL);
            client.player.refreshChatAbilities();
        });
        check(shown, "Expected a failed local import to report in chat even while chat is hidden");
    }

    private static void assertRightEdgeClickStaysOnDrawnBeat(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        int[] click = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.changeZoom(GuiMusicSheet.MAX_ZOOM_LEVEL);
            return new int[]{sheet.noteImageLeftX + GuiMusicSheet.NOTE_REGION_RIGHT, sheet.noteImageY + GuiMusicSheet.NOTE_REGION_TOP + 72};
        });
        clickAt(context, click[0], click[1], InputConstants.MOUSE_BUTTON_LEFT);
        String state = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            return describe(sheet.notes) + " last drawn " + (sheet.sliderPosition + sheet.beatsInScreen() - 1);
        });
        closeScreen(context);
        check(state.matches("\\d+@(\\d+)x1 last drawn \\1"), "Expected a click on the grid's right edge to land on the last drawn beat, got " + state);
    }

    private static void assertGlissandoPointsKeepDistinctPositions(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        NoteEvent source = note(60, 0, 120);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(source);
            sheet.updateLength();
            sheet.startGlissandoFrom(source);
            List<Byte> waypoints = GuiMusicSheet.requireWidget(sheet.glissandoPendingWaypoints, "waypoints");
            List<Byte> positions = GuiMusicSheet.requireWidget(sheet.glissandoPendingPositions, "positions");
            waypoints.add((byte) 2);
            waypoints.add((byte) 5);
            positions.add((byte) 3);
            positions.add((byte) 4);
        });
        pressKey(context, InputConstants.KEY_RETURN, 0, 0);
        byte[] positions = context.computeOnClient(client -> source.getEffectivePositions());
        closeScreen(context);
        check(positions != null && positions.length == 2 && positions[0] < positions[1],
                "Expected glissando points on neighbouring beats of a long note to keep separate positions, got "
                        + (positions == null ? "none" : positions[0] + "," + positions[positions.length - 1]));
    }

    private static void assertPreviewFindsNotesAfterRemoval(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        String played = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(64, 0, 2));
            sheet.notes.add(note(64, 16, 2));
            sheet.notes.add(note(64, 32, 2));
            // A marker over every note, so each played note is recorded as an active preview sound
            sheet.volumeMarkers.add(marker(0, 40));
            sheet.updateLength();
            try {
                Method playPreviewSound = GuiMusicSheet.class.getDeclaredMethod("playPreviewSound", int.class, int.class);
                playPreviewSound.setAccessible(true);
                List<?> active = readField(sheet, GuiMusicSheet.class, "previewActiveSounds");
                playPreviewSound.invoke(sheet, 0, 1);
                int first = active.size();
                sheet.notes.removeFirst();
                playPreviewSound.invoke(sheet, 1, 17);
                return first + " then " + active.size();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        closeScreen(context);
        check("1 then 2".equals(played), "Expected the preview to still play the beat 16 note after an earlier note was removed, got " + played);
    }

    private static void assertMidiCannotRecordIntoSignedSheet(ClientGameTestContext context) {
        UUID id = UUID.randomUUID();
        context.runOnClient(client -> MusicManagerClient.setMusicData(id, 1, new ArrayList<>(List.of(note(64, 4, 2))), null));
        openSheet(context, signedSheet(id, 1), 2);
        boolean recording = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.midiControlCommand(GuiMusicSheet.MidiControl.RECORD);
            return sheet.preRecording || sheet.recording;
        });
        closeScreen(context);
        check(!recording, "Expected a MIDI record command not to start recording into a signed sheet");
    }

    private static void assertLoudNotesKeepGhostAlpha() {
        for (int volume = 0; volume <= 127; volume++) {
            int rgb = GuiMusicSheet.noteFillRgb((byte) volume);
            check((rgb >>> 24) == 0, "Expected the note colour for volume " + volume + " to leave the alpha byte alone, got " + Integer.toHexString(rgb));
        }
        check(GuiMusicSheet.noteFillRgb((byte) 64) == 0xFFFF00 && GuiMusicSheet.noteFillRgb((byte) 127) == 0xFF0300,
                "Expected loud notes to keep running from yellow to red");
    }

    private static void assertNoteSoundsReachWidePitchesAndStartSilent(ClientGameTestContext context) {
        String result = context.computeOnClient(client -> {
            NoteSound sound = new NoteSound(SoundEvents.NOTE_BLOCK_HARP.value(), SoundSource.PLAYERS, 0, 0, 0, 0.0f, 4.0f, 10);
            // The engine resolves a sound before it reads its pitch
            sound.resolveAndSelectSound(client.getSoundManager());
            try {
                SoundEngine engine = readField(client.getSoundManager(), SoundManager.class, "soundEngine");
                Method calculatePitch = SoundEngine.class.getDeclaredMethod("calculatePitch", SoundInstance.class);
                calculatePitch.setAccessible(true);
                return sound.canStartSilent() + " " + calculatePitch.invoke(engine, sound);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        check("true 4.0".equals(result), "Expected a note sound to start silent and keep a pitch of 4, got " + result);
    }

    private static void assertControllerSustainsAndStopsItsNotes(ClientGameTestContext context) {
        List<SoundInstance> played = new CopyOnWriteArrayList<>();
        SoundEventListener listener = (sound, accessor, range, loaded) -> {
            // Listeners also hear sounds that an unloaded engine never starts
            if (loaded && sound instanceof NoteSound) {
                played.add(sound);
            }
        };
        context.runOnClient(client -> client.getSoundManager().addListener(listener));
        try {
            Vec3Holder pos = playerPos(context);
            // Built on the client thread, like the music boxes and spirits that make one, since it remembers the client level
            SoundController controller = context.computeOnClient(client -> new SoundController(new ArrayList<>(List.of(note(64, 0, 40))), null,
                    pos.x, pos.y, pos.z, (IItemInstrument) Items.GUITAR, (byte) 8, 1.0f, -1, -1));
            controller.start();
            context.waitTicks(10);
            boolean alive = controller.isAlive();
            check(played.size() == 1, "Expected the controller to start its note, heard " + played.size());
            context.runOnClient(client -> controller.setStop());
            int remaining = context.computeOnClient(client -> MusicClientTests.<Integer>readField(played.getFirst(), NoteSound.class, "remainingTicks"));
            check(alive, "Expected the controller to keep running while its last note still sounds");
            check(remaining <= 3, "Expected stopping the controller to fade out its sounding note, " + remaining + " ticks were left");
        } finally {
            context.runOnClient(client -> client.getSoundManager().removeListener(listener));
        }
    }

    private static void assertControllerStartsFromItsStartBeat(ClientGameTestContext context) {
        List<SoundInstance> played = new CopyOnWriteArrayList<>();
        SoundEventListener listener = (sound, accessor, range, loaded) -> {
            // Listeners also hear sounds that an unloaded engine never starts
            if (loaded && sound instanceof NoteSound) {
                played.add(sound);
            }
        };
        context.runOnClient(client -> client.getSoundManager().addListener(listener));
        try {
            Vec3Holder pos = playerPos(context);
            TileEntityMusicBox box = new TileEntityMusicBox(BlockPos.ZERO, Blocks.MUSIC_BOX.defaultBlockState());
            // Twenty ticks in is beat 20 at 20 beats per second, so beat 40 is a second away and the beat 0 note is already past
            SoundController controller = context.computeOnClient(client -> new SoundController(new ArrayList<>(List.of(note(64, 0, 1), note(67, 40, 1))), null,
                    pos.x, pos.y, pos.z, (IItemInstrument) Items.GUITAR, (byte) 20, 1.0f, box, 20));
            controller.start();
            context.waitTicks(8);
            int early = played.size();
            context.waitTicks(25);
            int later = played.size();
            context.runOnClient(client -> controller.setStop());
            check(early == 0 && later == 1, "Expected only the note after the start beat to play, a second in; heard "
                    + early + " early and " + later + " later");
        } finally {
            context.runOnClient(client -> client.getSoundManager().removeListener(listener));
        }
    }

    private record Vec3Holder(double x, double y, double z) {
    }

    private static Vec3Holder playerPos(ClientGameTestContext context) {
        return context.computeOnClient(client -> new Vec3Holder(client.player.getX(), client.player.getY(), client.player.getZ()));
    }

    private static void assertMidiReleaseUsesNoteOnPitch(ClientGameTestContext context) {
        List<String> events = new CopyOnWriteArrayList<>();
        MidiHandler handler = new MidiHandler(data -> events.add("on " + data.noteId()), key -> events.add("off " + key));
        try {
            MidiHandler.MidiInputReceiver receiver = handler.new MidiInputReceiver("test");
            // Messages arrive on a MIDI thread of their own, which the gametest thread is not allowed to stand in for
            Thread midiThread = new Thread(() -> {
                try {
                    handler.setCurrentOctave(1);
                    receiver.send(new ShortMessage(ShortMessage.NOTE_ON, 0, 60, 100), -1);
                    handler.setCurrentOctave(2);
                    receiver.send(new ShortMessage(ShortMessage.NOTE_OFF, 0, 60, 0), -1);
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
        check(List.of("on 51", "off 51").equals(events), "Expected a MIDI key to release the note its press started, got " + events);
    }

    private static void assertInstrumentMouseAndKeyboardKeepTheirNotes(ClientGameTestContext context) {
        context.setScreen(() -> new GuiInstrument(Minecraft.getInstance().player, (IItemInstrument) Items.GUITAR, Component.literal("test"), null));
        context.waitForScreen(GuiInstrument.class);
        context.waitTicks(2);
        int keyCode = context.computeOnClient(client -> SDLKeyboard.SDL_GetKeyFromScancode(InputConstants.KEY_1, (short) 0, false));
        pressKey(context, InputConstants.KEY_1, keyCode, 0);
        List<Integer> heldByKey = instrumentNotes(context);
        check(heldByKey.size() == 1, "Expected the number row key to hold one note, held " + heldByKey);
        int[] keyPos = context.computeOnClient(client -> {
            try {
                Method keyX = GuiInstrument.class.getDeclaredMethod("keyX", int.class);
                Method keyY = GuiInstrument.class.getDeclaredMethod("keyY", int.class);
                keyX.setAccessible(true);
                keyY.setAccessible(true);
                return new int[]{(int) keyX.invoke(client.gui.screen(), heldByKey.getFirst()) + 2, (int) keyY.invoke(client.gui.screen(), heldByKey.getFirst()) + 2};
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        clickAt(context, keyPos[0], keyPos[1], InputConstants.MOUSE_BUTTON_LEFT);
        List<Integer> afterClick = instrumentNotes(context);
        releaseKey(context, InputConstants.KEY_1, keyCode, 0);
        List<Integer> afterRelease = instrumentNotes(context);

        pressKey(context, InputConstants.KEY_1, keyCode, 0);
        GuiInstrument gui = context.computeOnClient(client -> (GuiInstrument) client.gui.screen());
        closeScreen(context);
        boolean[] statesAfterClose = context.computeOnClient(client -> readField(gui, GuiInstrument.class, "buttonPushStates"));
        List<Integer> heldAfterClose = new ArrayList<>();
        for (int noteId = 0; noteId < statesAfterClose.length; noteId++) {
            if (statesAfterClose[noteId]) {
                heldAfterClose.add(noteId);
            }
        }
        check(afterClick.equals(heldByKey), "Expected clicking a key the keyboard holds not to release it, held " + afterClick);
        check(afterRelease.isEmpty(), "Expected releasing the keyboard key to release the note, held " + afterRelease);
        check(heldAfterClose.isEmpty(), "Expected closing the instrument to release held notes, held " + heldAfterClose);
    }

    private static List<Integer> instrumentNotes(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            boolean[] states = readField(client.gui.screen(), GuiInstrument.class, "buttonPushStates");
            List<Integer> pushed = new ArrayList<>();
            for (int noteId = 0; noteId < states.length; noteId++) {
                if (states[noteId]) {
                    pushed.add(noteId);
                }
            }
            return pushed;
        });
    }

    private static void assertOneBeatRectangleDeleteKeepsOtherPitches(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(60, 2, 1));
            sheet.notes.add(note(64, 2, 1));
            sheet.notes.add(note(64, 5, 1));
            sheet.updateLength();
            sheet.editCursor = 2;
            sheet.editCursorEnd = 2;
            sheet.rectSelection = true;
            sheet.rectSelectNoteTop = 61;
            sheet.rectSelectNoteBottom = 59;
        });
        pressKey(context, InputConstants.KEY_DELETE, 0, 0);
        String notes = context.computeOnClient(client -> describe(sheet(client).notes));
        closeScreen(context);
        check("64@2x1 64@5x1".equals(notes), "Expected deleting a one-beat rectangle to remove only its pitches without shifting the rest, got " + notes);
    }

    private static void assertTypingInsideAHeldNoteCutsIt(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        pressNoteKey(context, 0, 0);
        releaseNoteKey(context, 0, 0);
        int pitch = context.computeOnClient(client -> (int) sheet(client).notes.getFirst().note);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.clear();
            sheet.notes.add(note(pitch, 0, 4));
            sheet.updateLength();
            sheet.editCursor = 2;
            sheet.editCursorEnd = 2;
        });
        pressNoteKey(context, 0, 0);
        releaseNoteKey(context, 0, 0);
        String notes = context.computeOnClient(client -> describe(sheet(client).notes));
        closeScreen(context);
        String expected = pitch + "@0x2 " + pitch + "@2x1";
        check(expected.equals(notes), "Expected typing a held note's pitch inside it to end it there and add the typed note, got " + notes);
    }

    private static void assertMidiEndOnABlankSheetStaysAtZero(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        String cursor = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.midiControlCommand(GuiMusicSheet.MidiControl.END);
            return sheet.editCursor + " " + sheet.editCursorEnd;
        });
        closeScreen(context);
        check("0 0".equals(cursor), "Expected the MIDI End button on a blank sheet to keep the cursor at beat 0, got " + cursor);
    }

    private static void assertBlankSheetKeepsItsSavedSettings(ClientGameTestContext context) {
        ItemStack blank = new ItemStack(Items.MUSIC_SHEET);
        blank.set(Items.SHEET_BPS, (byte) 12);
        openSheet(context, blank, 2);
        byte bps = context.computeOnClient(client -> bps(sheet(client)));
        closeScreen(context);
        check(bps == 12, "Expected a blank sheet to open with the tempo saved on it, got " + bps);
    }

    private static void assertStretchRefusesToCutLongNotes(ClientGameTestContext context) {
        openSheet(context, new ItemStack(Items.MUSIC_SHEET), 2);
        boolean fits = context.computeOnClient(client -> {
            GuiMusicSheet sheet = sheet(client);
            sheet.notes.add(note(60, 0, 100));
            sheet.updateLength();
            try {
                Method fitsAfterStretch = GuiMusicSheet.class.getDeclaredMethod("fitsAfterStretch", int.class);
                fitsAfterStretch.setAccessible(true);
                return (boolean) fitsAfterStretch.invoke(sheet, 2);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        closeScreen(context);
        check(!fits, "Expected doubling the tempo to be refused when a note could not double in length");
    }

    private static void assertGlissandoEndsOnItsLastWaypointAndReachesLowNotes(ClientGameTestContext context) {
        String result = context.computeOnClient(client -> {
            NoteSound slide = new NoteSound(SoundEvents.NOTE_BLOCK_HARP.value(), SoundSource.PLAYERS, 0, 0, 0, 1.0f, 1.0f, 10);
            // Two waypoints that a long note rounded to the same position
            slide.setGlissando(new float[]{2.0f, 3.0f}, new float[]{1.0f, 1.0f}, 4);
            for (int i = 0; i < 4; i++) {
                slide.tick();
            }
            float end = MusicClientTests.<Float>readField(slide, AbstractSoundInstance.class, "pitch");
            NoteSound low = new NoteSound(SoundEvents.NOTE_BLOCK_HARP.value(), SoundSource.PLAYERS, 0, 0, 0, 0.0f, 1.0f / 16, 10);
            low.resolveAndSelectSound(client.getSoundManager());
            try {
                SoundEngine engine = readField(client.getSoundManager(), SoundManager.class, "soundEngine");
                Method calculatePitch = SoundEngine.class.getDeclaredMethod("calculatePitch", SoundInstance.class);
                calculatePitch.setAccessible(true);
                return end + " " + calculatePitch.invoke(engine, low);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        check("3.0 0.0625".equals(result), "Expected a slide to end on its last waypoint and a four octave drop to keep its pitch, got " + result);
    }

    private static void assertInstrumentKeepsANegativeMidiOctave(ClientGameTestContext context) {
        int before = context.computeOnClient(client -> ClientConfig.keyboardOctave());
        try {
            context.runOnClient(client -> ClientConfig.setKeyboardOctave(-1));
            context.setScreen(() -> new GuiInstrument(Minecraft.getInstance().player, (IItemInstrument) Items.GUITAR, Component.literal("test"), null));
            context.waitForScreen(GuiInstrument.class);
            context.waitTicks(2);
            int octave = context.computeOnClient(client -> ClientConfig.keyboardOctave());
            closeScreen(context);
            check(octave == -1, "Expected opening the instrument to keep a negative MIDI octave, got " + octave);
        } finally {
            context.runOnClient(client -> ClientConfig.setKeyboardOctave(before));
        }
    }

    private static void assertMidiReleaseKeepsAKeyboardHeldNote(ClientGameTestContext context) {
        context.setScreen(() -> new GuiInstrument(Minecraft.getInstance().player, (IItemInstrument) Items.GUITAR, Component.literal("test"), null));
        context.waitForScreen(GuiInstrument.class);
        context.waitTicks(2);
        int keyCode = context.computeOnClient(client -> SDLKeyboard.SDL_GetKeyFromScancode(InputConstants.KEY_1, (short) 0, false));
        pressKey(context, InputConstants.KEY_1, keyCode, 0);
        List<Integer> heldByKey = instrumentNotes(context);
        check(heldByKey.size() == 1, "Expected the number row key to hold one note, held " + heldByKey);
        context.runOnClient(client -> {
            try {
                Method press = GuiInstrument.class.getDeclaredMethod("pressMidiNote", MidiHandler.MidiData.class);
                Method release = GuiInstrument.class.getDeclaredMethod("releaseMidiNote", int.class);
                press.setAccessible(true);
                release.setAccessible(true);
                press.invoke(client.gui.screen(), new MidiHandler.MidiData(heldByKey.getFirst(), 0.8f));
                release.invoke(client.gui.screen(), heldByKey.getFirst());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        List<Integer> afterMidi = instrumentNotes(context);
        releaseKey(context, InputConstants.KEY_1, keyCode, 0);
        List<Integer> afterRelease = instrumentNotes(context);
        closeScreen(context);
        check(afterMidi.equals(heldByKey), "Expected a MIDI key letting go not to cut a note the keyboard still holds, held " + afterMidi);
        check(afterRelease.isEmpty(), "Expected releasing the keyboard key to then release the note, held " + afterRelease);
    }
}

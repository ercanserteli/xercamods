package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;

import static xerca.xercamusic.client.MusicClientTests.*;

/**
 * Client gametest for the music sheet's playback and signing controls ({@link GuiMusicSheet}),
 * porting those steps of {@code testItemsInCreative}: the preview toggle, the record toggle, the
 * preview-instrument taken from the offhand, locking the previous instrument, and the sign flow
 * (entering a title and finalizing).
 */
@SuppressWarnings({"DataFlowIssue", "unused"})
public final class MusicSheetPlaybackClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);

            // Hold an instrument in the offhand so the sheet adopts it as the preview instrument.
            int fluteIndex = Items.INSTRUMENTS.indexOf((IItemInstrument) Items.FLUTE);
            context.runOnClient(client ->
                    client.player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.FLUTE)));
            context.setScreen(() -> new GuiMusicSheet(Minecraft.getInstance().player,
                    new ItemStack(Items.MUSIC_SHEET), Component.literal("test")));
            context.waitForScreen(GuiMusicSheet.class);
            context.waitTicks(2);

            check(intField(context, s -> s.previewInstrument) == fluteIndex,
                    "Expected the sheet to preview with the offhand instrument");

            // Place a few notes so preview has something to play.
            for (int offset = 0; offset < 3; offset++) {
                pressNoteKey(context, offset, 0);
                releaseNoteKey(context, offset, 0);
            }

            // Preview toggles on and off.
            context.runOnClient(client -> ((GuiMusicSheet) client.gui.screen()).editCursor = 0);
            context.runOnClient(client -> ((GuiMusicSheet) client.gui.screen()).previewButton());
            check(boolField(context, s -> s.previewing), "Expected preview to start");
            context.runOnClient(client -> ((GuiMusicSheet) client.gui.screen()).previewButton());
            check(!boolField(context, s -> s.previewing), "Expected a second press to stop preview");

            // Record toggles on (pre-recording) and off with the X key.
            pressKey(context, InputConstants.KEY_X, 0, 0);
            check(boolField(context, s -> s.preRecording), "Expected the X key to enter pre-recording");
            pressKey(context, InputConstants.KEY_X, 0, 0);
            check(!boolField(context, s -> s.preRecording) && !boolField(context, s -> s.recording),
                    "Expected a second X press to stop recording");

            assertLongNoteLastsItsLength(context);
            assertRecordingNoteStaysCappedAfterLongFrame(context);

            // Lock the previous instrument.
            pressButton(context, "buttonLockPrevIns");
            check(MusicClientTests.<Boolean>readField(sheet(context), GuiMusicSheet.class, "prevInsLocked"),
                    "Expected the lock button to lock the previous instrument");

            // Sign flow: enter signing mode, type a title, then finalize (which closes the screen).
            pressButton(context, "buttonSign");
            check(boolField(context, s -> s.gettingSigned), "Expected the sign button to enter signing mode");
            context.getInput().typeChars("Song");
            context.waitTick();
            check("Song".equals(strField(context, s -> s.noteTitle)), "Expected typed characters to build the title");
            pressButton(context, "buttonFinalize");
            context.waitForScreen(null);
        }
    }

    // Regression: note lengths in ticks went through a byte, so a 103-beat note at 8 bps stopped after 5 ticks
    private static void assertLongNoteLastsItsLength(ClientGameTestContext context) {
        int[] ticks = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            int bps = MusicClientTests.<Byte>readField(sheet, GuiMusicSheet.class, "bps");
            NoteSound sound = sheet.playSound(new NoteEvent((byte) 60, (short) 0, (byte) 64, (byte) 103), sheet.previewInstrument);
            check(sound != null, "Expected the preview instrument to play the long note");
            int remaining = MusicClientTests.<Integer>readField(sound, NoteSound.class, "remainingTicks");
            sound.stopSound();
            return new int[]{Math.round(103 * 20.0f / bps), remaining};
        });
        // NoteSound fades out over 3 ticks after the note's length
        check(ticks[1] == ticks[0] + 3,
                "Expected a 103-beat note to last " + ticks[0] + " ticks plus its fade, got " + ticks[1] + " remaining ticks");
    }

    // Regression: a frame that advanced 8+ beats wrapped a recording note held at the length cap to a negative length
    private static void assertRecordingNoteStaysCappedAfterLongFrame(ClientGameTestContext context) {
        NoteEvent held = new NoteEvent((byte) 60, (short) 0, (byte) 100, (byte) GuiMusicSheet.MAX_NOTE_LENGTH);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.notes.add(held);
            sheet.recordingNotes.add(held);
            writeField(sheet, GuiMusicSheet.class, "previewCursorStart", 0);
            writeField(sheet, GuiMusicSheet.class, "previewCursor", 0);
            writeField(sheet, GuiMusicSheet.class, "cumMillis", 0L);
            // The next frame sees two seconds pass, which is 16 beats at the default 8 bps
            writeField(sheet, GuiMusicSheet.class, "lastMillis", System.currentTimeMillis() - 2000L);
            sheet.recording = true;
        });
        context.waitTick();
        int[] result = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.recording = false;
            sheet.recordingNotes.clear();
            sheet.notes.remove(held);
            return new int[]{MusicClientTests.<Integer>readField(sheet, GuiMusicSheet.class, "previewCursor"), held.length};
        });
        check(result[0] >= 8, "Expected the long frame to advance the cursor by at least 8 beats, got " + result[0]);
        check(result[1] == GuiMusicSheet.MAX_NOTE_LENGTH,
                "Expected the held note to stay at " + GuiMusicSheet.MAX_NOTE_LENGTH + " beats, got " + result[1]);
    }

    private static void pressButton(ClientGameTestContext context, String fieldName) {
        context.runOnClient(client -> {
            Button button = readField(client.gui.screen(), GuiMusicSheet.class, fieldName);
            button.onPress(new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
        });
        context.waitTick();
    }

    private static Object sheet(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.gui.screen());
    }

    private static int intField(ClientGameTestContext context, java.util.function.ToIntFunction<GuiMusicSheet> getter) {
        return context.computeOnClient(client -> getter.applyAsInt((GuiMusicSheet) client.gui.screen()));
    }

    private static boolean boolField(ClientGameTestContext context, java.util.function.Predicate<GuiMusicSheet> getter) {
        return context.computeOnClient(client -> getter.test((GuiMusicSheet) client.gui.screen()));
    }

    private static String strField(ClientGameTestContext context, java.util.function.Function<GuiMusicSheet, String> getter) {
        return context.computeOnClient(client -> getter.apply((GuiMusicSheet) client.gui.screen()));
    }
}

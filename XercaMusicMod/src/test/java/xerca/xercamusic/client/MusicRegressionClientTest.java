package xerca.xercamusic.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.block.BlockMusicBox;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.tile_entity.TileEntityMusicBox;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static xerca.xercamusic.client.MusicClientTests.check;
import static xerca.xercamusic.client.MusicClientTests.mouseDown;
import static xerca.xercamusic.client.MusicClientTests.mouseDragTo;
import static xerca.xercamusic.client.MusicClientTests.mouseUp;
import static xerca.xercamusic.client.MusicClientTests.pressKey;
import static xerca.xercamusic.client.MusicClientTests.readField;

/** Client gametest for sheet editing and music box playback regressions that need a real client and server round trip. */
public final class MusicRegressionClientTest implements FabricClientGameTest {
    private static final BlockPos BOX = new BlockPos(0, 100, 0);

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);
            TestServerContext server = singleplayer.getServer();
            List<String> failures = new ArrayList<>();
            runScenario(context, failures, () -> assertShiftDragSelectionSurvivesShiftRepeat(context));
            runScenario(context, failures, () -> assertRectangleDeleteKeepsNotesOutsideIt(context));
            runScenario(context, failures, () -> assertStaleEditorDoesNotOverwriteAnotherSheet(context, server));
            runScenario(context, failures, () -> assertTempoRetimingIsSaved(context, server));
            runScenario(context, failures, () -> assertMusicBoxPlaysAfterLateSongData(context, server));
            check(failures.isEmpty(), String.join("\n", failures));
        }
    }

    // Runs every scenario even when an earlier one fails, so one run reports all regressions.
    private static void runScenario(ClientGameTestContext context, List<String> failures, Runnable scenario) {
        try {
            scenario.run();
        } catch (AssertionError e) {
            failures.add(e.getMessage());
            context.setScreen(() -> null);
        }
    }

    private static void assertShiftDragSelectionSurvivesShiftRepeat(ClientGameTestContext context) {
        context.setScreen(() -> new GuiMusicSheet(Minecraft.getInstance().player,
                new ItemStack(Items.MUSIC_SHEET), Component.literal("test")));
        context.waitForScreen(GuiMusicSheet.class);
        // The note grid ignores drags until the GUI has ticked 10 times.
        context.waitTicks(12);
        int[] grid = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.screen;
            return new int[]{sheet.noteImageLeftX + GuiMusicSheet.NOTE_REGION_LEFT, sheet.noteImageY + GuiMusicSheet.NOTE_REGION_TOP,
                    sheet.pixelsPerBeat()};
        });
        double startY = grid[1] + 20.0;
        double endY = grid[1] + 50.0;

        // Drag left past the start beat, then back right past it, while Shift auto-repeats like a held key does, last right before release.
        context.getInput().holdShift();
        mouseDown(context, beatX(grid, 10), startY, 1);
        mouseDragTo(context, beatX(grid, 5), endY, 1, -15, 30);
        pressKey(context, GLFW.GLFW_KEY_LEFT_SHIFT, 0, GLFW.GLFW_MOD_SHIFT);
        mouseDragTo(context, beatX(grid, 15), endY, 1, 30, 0);
        pressKey(context, GLFW.GLFW_KEY_LEFT_SHIFT, 0, GLFW.GLFW_MOD_SHIFT);
        mouseUp(context, beatX(grid, 15), endY, 1);
        context.getInput().releaseShift();

        String selection = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.screen;
            return "rect " + sheet.rectSelection + " beats " + sheet.editCursor + "-" + sheet.editCursorEnd;
        });
        context.setScreen(() -> null);
        context.waitTicks(5);
        String expected = "rect false beats 10-15";
        check(expected.equals(selection), "Expected shift + right drag to select " + expected + ", got " + selection);
    }

    private static double beatX(int[] grid, int beat) {
        return grid[0] + beat * grid[2] + 1.0;
    }

    private static void assertRectangleDeleteKeepsNotesOutsideIt(ClientGameTestContext context) {
        context.setScreen(() -> new GuiMusicSheet(Minecraft.getInstance().player,
                new ItemStack(Items.MUSIC_SHEET), Component.literal("test")));
        context.waitForScreen(GuiMusicSheet.class);
        context.waitTicks(2);
        context.runOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.screen;
            sheet.notes.add(new NoteEvent((byte) 60, (short) 1, (byte) 100, (byte) 1));
            sheet.notes.add(new NoteEvent((byte) 64, (short) 1, (byte) 100, (byte) 1));
            sheet.notes.add(new NoteEvent((byte) 60, (short) 5, (byte) 100, (byte) 1));
            sheet.updateLength();
            // Beats 0 to 2 on the row of note 60 only.
            sheet.selectionStart = 0;
            sheet.editCursor = 0;
            sheet.editCursorEnd = 2;
            sheet.rectSelection = true;
            sheet.rectSelectNoteStart = 60;
            sheet.rectSelectNoteBottom = 60;
            sheet.rectSelectNoteTop = 60;
        });
        pressKey(context, GLFW.GLFW_KEY_DELETE, 0, 0);
        String notes = context.computeOnClient(client -> describe(((GuiMusicSheet) client.screen).notes));
        context.setScreen(() -> null);
        // Let the server drop this sheet's save before the next scenario puts a sheet in hand.
        context.waitTicks(5);
        check("64@1 60@5".equals(notes),
                "Expected Delete to remove only the note inside the rectangle and move nothing else, got " + notes);
    }

    private static void assertStaleEditorDoesNotOverwriteAnotherSheet(ClientGameTestContext context, TestServerContext server) {
        UUID idA = UUID.randomUUID();
        UUID idB = UUID.randomUUID();
        server.runOnServer(s -> {
            MusicManager.setMusicData(idA, 1, notesAt(60, 0, 1), null, s);
            MusicManager.setMusicData(idB, 1, notesAt(72, 0, 1), null, s);
            ServerPlayer player = player(s);
            player.getInventory().setItem(0, unsignedSheet(idA, 8));
            player.getInventory().setItem(1, unsignedSheet(idB, 8));
        });
        context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
        context.waitFor(client -> idA.equals(client.player.getMainHandItem().get(Items.SHEET_ID)));

        // Open sheet A, whose notes the client has to fetch, and select sheet B before they arrive.
        context.runOnClient(client -> {
            ModClient.showMusicGui();
            client.player.getInventory().setSelectedSlot(1);
        });
        context.waitTicks(10);
        boolean opened = context.computeOnClient(client -> client.screen instanceof GuiMusicSheet);
        if (opened) {
            context.runOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.screen;
                sheet.notes.add(new NoteEvent((byte) 64, (short) 4, (byte) 100, (byte) 1));
                sheet.dirtyFlag.hasNotes = true;
            });
            context.setScreen(() -> null);
            context.waitTicks(5);
        }

        String dataB = server.computeOnServer(s -> {
            MusicManager.MusicData data = MusicManager.getMusicData(idB, 1, s);
            return data == null ? "none" : "v" + data.version() + " " + describe(data.notes());
        });
        check("v1 72@0".equals(dataB), "Expected sheet B to keep its own notes, got " + dataB);
        check(!opened, "Expected the editor for sheet A not to open once sheet B is held");
    }

    private static void assertTempoRetimingIsSaved(ClientGameTestContext context, TestServerContext server) {
        UUID id = UUID.randomUUID();
        context.runOnClient(client -> MusicManagerClient.setMusicData(id, 1, notesAt(64, 4, 2), null));
        server.runOnServer(s -> {
            MusicManager.setMusicData(id, 1, notesAt(64, 4, 2), null, s);
            player(s).getInventory().setItem(0, unsignedSheet(id, 6));
        });
        context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
        context.waitFor(client -> id.equals(client.player.getMainHandItem().get(Items.SHEET_ID)));

        context.runOnClient(client -> ModClient.showMusicGui());
        context.waitForScreen(GuiMusicSheet.class);
        context.waitTicks(2);
        context.getInput().holdShift();
        context.waitTick();
        context.runOnClient(client -> {
            Button up = readField(client.screen, GuiMusicSheet.class, "bpmUp");
            up.onPress(new MouseButtonInfo(0, 0));
        });
        context.getInput().releaseShift();
        String edited = context.computeOnClient(client -> describe(((GuiMusicSheet) client.screen).notes));
        check("64@8".equals(edited), "Expected shift + tempo up to double the note timing, got " + edited);
        context.setScreen(() -> null);
        context.waitTicks(5);

        String saved = server.computeOnServer(s -> {
            ItemStack sheet = player(s).getInventory().getItem(0);
            MusicManager.MusicData data = MusicManager.getMusicData(id, sheet.getOrDefault(Items.SHEET_VERSION, 0), s);
            String notes = data == null ? "none" : describe(data.notes()) + " len " + data.notes().getFirst().length;
            return "bps " + sheet.get(Items.SHEET_BPS) + " v" + sheet.get(Items.SHEET_VERSION) + " " + notes;
        });
        check("bps 16 v2 64@8 len 4".equals(saved), "Expected the new tempo and the retimed notes to be saved together, got " + saved);
    }

    private static void assertMusicBoxPlaysAfterLateSongData(ClientGameTestContext context, TestServerContext server) {
        server.runCommand("gamemode spectator @a");
        server.runCommand("tp @a 2.5 100 0.5");
        server.runCommand("setblock 0 100 0 xercamusic:music_box[facing=north]");
        context.waitTicks(20);
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GUITAR));
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(BOX), net.minecraft.core.Direction.SOUTH, BOX, false);
            // Item#useOn, since ItemStack#useOn refuses spectators
            Items.GUITAR.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        });
        context.waitTicks(5);

        // A ten second song the client has never seen, inserted and powered in the same tick.
        UUID id = UUID.randomUUID();
        server.runOnServer(s -> {
            List<NoteEvent> notes = new ArrayList<>();
            for (int beat = 0; beat < 80; beat += 8) {
                notes.add(new NoteEvent((byte) 64, (short) beat, (byte) 100, (byte) 1));
            }
            MusicManager.setMusicData(id, 1, notes, null, s);
            ServerLevel level = s.overworld();
            ItemStack sheet = unsignedSheet(id, 80);
            BlockMusicBox.insertMusic(level, BOX, level.getBlockState(BOX), sheet);
            level.setBlockAndUpdate(BOX.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        });
        context.waitTicks(10);

        String state = context.computeOnClient(client -> {
            TileEntityMusicBox box = (TileEntityMusicBox) client.level.getBlockEntity(BOX);
            List<NoteEvent> notes = readField(box, TileEntityMusicBox.class, "notes");
            SoundController controller = readField(box, TileEntityMusicBox.class, "soundController");
            return notes.size() + " notes, playing " + (controller != null && controller.isAlive());
        });
        check("10 notes, playing true".equals(state), "Expected the music box to play once its song arrived, got " + state);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static List<NoteEvent> notesAt(int note, int time, int length) {
        List<NoteEvent> notes = new ArrayList<>();
        notes.add(new NoteEvent((byte) note, (short) time, (byte) 100, (byte) length));
        return notes;
    }

    private static ItemStack unsignedSheet(UUID id, int length) {
        ItemStack stack = new ItemStack(Items.MUSIC_SHEET);
        stack.set(Items.SHEET_ID, id);
        stack.set(Items.SHEET_VERSION, 1);
        stack.set(Items.SHEET_GENERATION, 0);
        stack.set(Items.SHEET_LENGTH, length);
        stack.set(Items.SHEET_BPS, (byte) 8);
        stack.set(Items.SHEET_VOLUME, 1.0f);
        return stack;
    }

    private static String describe(List<NoteEvent> notes) {
        StringBuilder builder = new StringBuilder();
        for (NoteEvent note : notes) {
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            builder.append(note.note).append('@').append(note.time);
        }
        return builder.toString();
    }
}

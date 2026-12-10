package xerca.xercamusic.client;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.item.Items;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static xerca.xercamusic.client.MusicClientTests.check;

/**
 * Client gametest for glissando rendering in {@link GuiMusicSheet}: scrolling the sheet in time or pitch must only
 * translate and clip the drawn glissando path, even when the note or one of its waypoints leaves the visible grid.
 */
public final class MusicSheetGlissandoClientTest implements FabricClientGameTest {
    // Default zoom: 3 px per beat and per note row, 91 beats by 48 rows.
    private static final int PX_PER_CELL = 3;
    private static final int GRID_WIDTH = 91 * PX_PER_CELL;
    private static final int GRID_HEIGHT = 144;
    private static final int GLISSANDO_RGB = 0x4488FF;
    private static final int COLOR_TOLERANCE = 6;
    // Notes span beats 70..110; at this slider position they sit fully inside the grid.
    private static final int BASE_SLIDER = 30;
    // Visible pitches 33..80 at this row offset; the glissandi span 36..77.
    private static final int BASE_ROWS = 12;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);

            context.setScreen(() -> new GuiMusicSheet(Minecraft.getInstance().player,
                    new ItemStack(Items.MUSIC_SHEET), Component.literal("test")));
            context.waitForScreen(GuiMusicSheet.class);
            context.waitTicks(2);

            context.runOnClient(client -> {
                GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
                check(sheet.pixelsPerBeat() == PX_PER_CELL, "Expected a fresh sheet at the default zoom");
                NoteEvent positioned = new NoteEvent((byte) 56, (short) 70, (byte) 96, (byte) 40);
                positioned.setGlissandoWaypoints(new byte[]{21, -20, 5}, new byte[]{25, 60, 100});
                NoteEvent evenlySpaced = new NoteEvent((byte) 60, (short) 75, (byte) 96, (byte) 30);
                evenlySpaced.setGlissandoWaypoints(new byte[]{-24, 10}, null);
                sheet.notes.add(positioned);
                sheet.notes.add(evenlySpaced);
            });

            Set<Integer> base = capture(context, BASE_SLIDER, BASE_ROWS, "glissando_base");
            check(base.size() > 100, "Expected the fully visible glissandi to draw a path, got " + base.size() + " pixels");

            // Notes cut off by the left grid edge, then by the right grid edge.
            assertTranslatedAndClipped(capture(context, 80, BASE_ROWS, "glissando_clip_left"),
                    base, (BASE_SLIDER - 80) * PX_PER_CELL, 0, "left-clipped");
            assertTranslatedAndClipped(capture(context, 0, BASE_ROWS, "glissando_clip_right"),
                    base, BASE_SLIDER * PX_PER_CELL, 0, "right-clipped");

            // A waypoint above the visible rows, a waypoint below them, then the note itself below them.
            assertTranslatedAndClipped(capture(context, BASE_SLIDER, 5, "glissando_clip_top"),
                    base, 0, (5 - BASE_ROWS) * PX_PER_CELL, "top-clipped");
            assertTranslatedAndClipped(capture(context, BASE_SLIDER, 24, "glissando_clip_bottom"),
                    base, 0, (24 - BASE_ROWS) * PX_PER_CELL, "bottom-clipped");
            assertTranslatedAndClipped(capture(context, BASE_SLIDER, 36, "glissando_note_below"),
                    base, 0, (36 - BASE_ROWS) * PX_PER_CELL, "note-below");

            context.setScreen(() -> null);
        }
    }

    // Grid-relative coordinates (x + y * GRID_WIDTH) of every glissando-colored GUI pixel.
    private static Set<Integer> capture(ClientGameTestContext context, int sliderPosition, int rowOffset, String name) {
        int[] layout = context.computeOnClient(client -> {
            GuiMusicSheet sheet = (GuiMusicSheet) client.gui.screen();
            sheet.sliderPosition = sliderPosition;
            sheet.setNoteRowOffset(rowOffset);
            return new int[]{sheet.noteImageLeftX + GuiMusicSheet.NOTE_REGION_LEFT,
                    sheet.noteImageY + GuiMusicSheet.NOTE_REGION_TOP, client.getWindow().getGuiScale()};
        });
        context.waitTick();
        BufferedImage image = readImage(context.takeScreenshot(name));
        int scale = layout[2];
        Set<Integer> pixels = new HashSet<>();
        for (int y = 0; y < GRID_HEIGHT; y++) {
            for (int x = 0; x < GRID_WIDTH; x++) {
                int rgb = image.getRGB((layout[0] + x) * scale + scale / 2, (layout[1] + y) * scale + scale / 2);
                if (isGlissandoColor(rgb)) {
                    pixels.add(x + y * GRID_WIDTH);
                }
            }
        }
        return pixels;
    }

    private static void assertTranslatedAndClipped(Set<Integer> actual, Set<Integer> base, int dx, int dy, String label) {
        Set<Integer> expected = new HashSet<>();
        for (int pixel : base) {
            int x = pixel % GRID_WIDTH + dx;
            int y = pixel / GRID_WIDTH + dy;
            if (x >= 0 && x < GRID_WIDTH && y >= 0 && y < GRID_HEIGHT) {
                expected.add(x + y * GRID_WIDTH);
            }
        }
        check(!expected.isEmpty() && expected.size() < base.size(),
                label + ": scenario should leave the glissandi partly visible, kept " + expected.size() + "/" + base.size());
        Set<Integer> missing = new HashSet<>(expected);
        missing.removeAll(actual);
        Set<Integer> extra = new HashSet<>(actual);
        extra.removeAll(expected);
        check(missing.isEmpty() && extra.isEmpty(), label + ": glissando path should match the scrolled full path, "
                + missing.size() + " pixels missing, " + extra.size() + " unexpected (of " + expected.size() + ")");
    }

    private static boolean isGlissandoColor(int rgb) {
        return Math.abs((rgb >> 16 & 0xFF) - (GLISSANDO_RGB >> 16 & 0xFF)) <= COLOR_TOLERANCE
                && Math.abs((rgb >> 8 & 0xFF) - (GLISSANDO_RGB >> 8 & 0xFF)) <= COLOR_TOLERANCE
                && Math.abs((rgb & 0xFF) - (GLISSANDO_RGB & 0xFF)) <= COLOR_TOLERANCE;
    }

    private static BufferedImage readImage(Path path) {
        try {
            return ImageIO.read(path.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

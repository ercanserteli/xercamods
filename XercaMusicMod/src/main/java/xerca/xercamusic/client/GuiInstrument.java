package xerca.xercamusic.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.block.BlockInstrument;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.packets.serverbound.SingleNotePacket;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

import static xerca.xercamusic.client.ModClient.sendToServer;

public class GuiInstrument extends Screen {
    private static final Identifier INS_GUI_TEXTURES = Mod.id("textures/gui/instrument_gui.png");
    private static final int GUI_HEIGHT = 201;
    private static final int GUI_WIDTH = 401;
    private static final int GUI_MARGIN_WIDTH = 7;
    private static final int GUI_NOTE_WIDTH = 8;
    private static final int GUI_OCTAVE_WIDTH = GUI_NOTE_WIDTH * 12 + 1;
    private static final int GUI_OCTAVE_HIGHLIGHT_Y = 212;
    private static final int GUI_OCTAVE_HIGHLIGHT_WIDTH = 98;
    private static final int GUI_OCTAVE_HIGHLIGHT_HEIGHT = 92;
    private static final int GUI_TOP_KEYBOARD_BOTTOM = 94;
    private static final int GUI_BOTTOM_KEYBOARD_TOP = 105;
    private static final int GUI_OCTAVE_BLOCK_X = 99;
    private static final int GUI_OCTAVE_BLOCK_Y = 212;
    private static final int GUI_OCTAVE_BLOCK_WIDTH = 95;
    private static final int GUI_OCTAVE_BLOCK_HEIGHT = 82;
    private static final int OCTAVE_BUTTON_Y = 30;
    private static final int GUI_KEY_WIDTH = 7;
    private static final int GUI_KEY_HEIGHT = 82;
    // First keys of the number row and the letter row, which play the keyboard octave and the one above it
    private static final int[] NOTE_ROW_KEYS = {GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_Q};
    private static final int NOTE_KEY_COUNT = 12;
    // Holding Shift moves the note keys up past the octaves they play unshifted
    private static final int NOTE_KEYS = NOTE_ROW_KEYS.length * NOTE_KEY_COUNT;
    private static final int KEYBOARD_OCTAVES = 2 * NOTE_ROW_KEYS.length;
    private static final String SHIFT_MARKER = "△";
    // Leaves room for accents on capitals such as Ğ, which rise above the key label
    private static final int KEY_LABEL_Y = 4;
    private static final int NOTE_LABEL_Y = 71;
    private static final float NOTE_LABEL_SCALE = 0.5f;
    private static final int LABEL_COLOR = 0xFFFFFFFF;
    private static final int TOGGLE_HEIGHT = 12;
    private static final int TOGGLE_PADDING = 8;
    private static final int TOGGLE_GAP = 2;
    private static final Component KEYS_TOGGLE = Component.translatable("ins.keysToggle");
    private static final Component NOTES_TOGGLE = Component.translatable("ins.notesToggle");
    private static int currentKeyboardOctave;
    private static boolean showKeys = true;
    private static boolean showNotes;
    // Scancodes differ between platforms, so each row's first one is looked up and the rest follow it, as in GuiMusicSheet
    private final int[] noteRowScancodes = Arrays.stream(NOTE_ROW_KEYS).map(GLFW::glfwGetKeyScancode).toArray();
    private final String[] keyLabels = new String[NOTE_KEYS];
    // Notes started by each note key, so releasing it stops the same note even if Shift changed in between
    private final int[] heldKeyNotes = new int[NOTE_KEYS];
    private final boolean[] buttonPushStates;
    private final NoteSound[] noteSounds;
    private final Player player;
    private final IItemInstrument instrument;
    @Nullable
    private final BlockPos blockInsPos;
    private final MidiHandler midiHandler;
    private int guiBaseX = 45;
    private int guiBaseY = 80;
    private int octaveButtonX;
    private int previousLockKeyMods;

    GuiInstrument(Player player, IItemInstrument instrument, Component title, @Nullable BlockPos blockInsPos) {
        super(title);
        this.player = player;
        this.instrument = instrument;
        this.buttonPushStates = new boolean[IItemInstrument.TOTAL_NOTES];
        this.noteSounds = new NoteSound[IItemInstrument.TOTAL_NOTES];
        this.midiHandler = new MidiHandler(this::playSound, this::stopSound);
        this.blockInsPos = blockInsPos;
        Arrays.fill(heldKeyNotes, -1);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void init() {
        guiBaseX = (this.width - GUI_WIDTH) / 2;
        guiBaseY = (this.height - GUI_HEIGHT) / 2;
        octaveButtonX = guiBaseX - 10;

        if (currentKeyboardOctave < instrument.getMinOctave()) {
            currentKeyboardOctave = instrument.getMinOctave();
        } else if (currentKeyboardOctave > instrument.getMaxOctave()) {
            currentKeyboardOctave = instrument.getMaxOctave();
        }
        midiHandler.setCurrentOctave(currentKeyboardOctave);

        this.addRenderableWidget(Button.builder(Component.translatable("note.upButton"), button -> increaseOctave()).
                bounds(octaveButtonX, OCTAVE_BUTTON_Y, 10, 10).
                tooltip(Tooltip.create(Component.translatable("ins.octaveTooltip"))).build());

        this.addRenderableWidget(Button.builder(Component.translatable("note.downButton"), button -> decreaseOctave()).
                bounds(octaveButtonX, OCTAVE_BUTTON_Y + 25, 10, 10).
                tooltip(Tooltip.create(Component.translatable("ins.octaveTooltip"))).build());

        int toggleY = guiBaseY - TOGGLE_HEIGHT - 1;
        int notesWidth = toggleWidth(NOTES_TOGGLE);
        int keysWidth = toggleWidth(KEYS_TOGGLE);
        int notesX = guiBaseX + GUI_WIDTH - notesWidth;
        this.addRenderableWidget(CycleButton.onOffBuilder(showKeys)
                .withTooltip(value -> Tooltip.create(Component.translatable("ins.keysTooltip")))
                .create(notesX - TOGGLE_GAP - keysWidth, toggleY, keysWidth, TOGGLE_HEIGHT, KEYS_TOGGLE,
                        (button, value) -> showKeys = value));
        this.addRenderableWidget(CycleButton.onOffBuilder(showNotes)
                .withTooltip(value -> Tooltip.create(Component.translatable("ins.notesTooltip")))
                .create(notesX, toggleY, notesWidth, TOGGLE_HEIGHT, NOTES_TOGGLE,
                        (button, value) -> showNotes = value));

        // Names come from the active keyboard layout, so they match what the player presses
        for (int i = 0; i < keyLabels.length; i++) {
            String name = GLFW.glfwGetKeyName(GLFW.GLFW_KEY_UNKNOWN, noteRowScancodes[i / NOTE_KEY_COUNT] + i % NOTE_KEY_COUNT);
            keyLabels[i] = name == null ? "" : name.toUpperCase(Locale.ROOT);
        }
    }

    // Negative octaves only transpose MIDI input
    private static int firstKeyboardOctave() {
        return Math.max(0, currentKeyboardOctave);
    }

    private static int firstKeyboardNoteId() {
        return 12 * firstKeyboardOctave();
    }

    // Index of the scancode among the note keys, or -1 if it is not one
    private int noteKeyIndex(int scanCode) {
        for (int row = 0; row < noteRowScancodes.length; row++) {
            int key = scanCode - noteRowScancodes[row];
            if (key >= 0 && key < NOTE_KEY_COUNT) {
                return row * NOTE_KEY_COUNT + key;
            }
        }
        return -1;
    }

    private int toggleWidth(Component name) {
        return TOGGLE_PADDING + Math.max(font.width(CommonComponents.optionNameValue(name, CommonComponents.OPTION_ON)),
                font.width(CommonComponents.optionNameValue(name, CommonComponents.OPTION_OFF)));
    }

    @Override
    public void tick() {
        super.tick();
        Minecraft client = minecraft;
        if (blockInsPos != null && client != null) {
            if (player.level().getBlockState(blockInsPos).getBlock() instanceof BlockInstrument blockIns) {
                if (!Objects.equals(blockIns.getItemInstrument(), instrument)) {
                    client.setScreen(null);
                }
            } else {
                client.setScreen(null);
            }
        }
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // All rendering is handled in render()
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, INS_GUI_TEXTURES, guiBaseX, guiBaseY, 0, 0, GUI_WIDTH, GUI_HEIGHT, 512, 512);

        for (int i = 0; i < buttonPushStates.length; i++) {
            if (buttonPushStates[i]) {
                guiGraphics.blit(RenderPipelines.GUI_TEXTURED, INS_GUI_TEXTURES, keyX(i), keyY(i), 402, 11, GUI_KEY_WIDTH, GUI_KEY_HEIGHT, 512, 512);
            }
        }

        if (showKeys) {
            renderKeyLabels(guiGraphics);
        }
        if (showNotes) {
            renderNoteLabels(guiGraphics);
        }

        int firstKeyboardOctave = firstKeyboardOctave();
        int endKeyboardOctave = Math.min(firstKeyboardOctave + KEYBOARD_OCTAVES, IItemInstrument.TOTAL_NOTES / 12);
        for (int octave = firstKeyboardOctave; octave < endKeyboardOctave; octave++) {
            int octaveHighlightX = guiBaseX + GUI_MARGIN_WIDTH + octave * GUI_OCTAVE_WIDTH - 1;
            int octaveHighlightY = guiBaseY + 3;
            if (octave > 3) {
                octaveHighlightX -= 4 * GUI_OCTAVE_WIDTH;
                octaveHighlightY = guiBaseY + GUI_BOTTOM_KEYBOARD_TOP - 6;
            }
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, INS_GUI_TEXTURES, octaveHighlightX, octaveHighlightY, 0, GUI_OCTAVE_HIGHLIGHT_Y, GUI_OCTAVE_HIGHLIGHT_WIDTH, GUI_OCTAVE_HIGHLIGHT_HEIGHT, 512, 512);
        }

        for (int i = 0; i < 8; i++) {
            if (i < instrument.getMinOctave() || i > instrument.getMaxOctave()) {
                int x = guiBaseX + GUI_MARGIN_WIDTH + i * GUI_OCTAVE_WIDTH;
                int y = guiBaseY + 11;
                if (i > 3) {
                    x -= 4 * GUI_OCTAVE_WIDTH;
                    y = guiBaseY + GUI_BOTTOM_KEYBOARD_TOP + 2;
                }
                guiGraphics.blit(RenderPipelines.GUI_TEXTURED, INS_GUI_TEXTURES, x, y, GUI_OCTAVE_BLOCK_X, GUI_OCTAVE_BLOCK_Y, GUI_OCTAVE_BLOCK_WIDTH, GUI_OCTAVE_BLOCK_HEIGHT, 512, 512);
            }
        }

        guiGraphics.drawCenteredString(this.font, Integer.toString(currentKeyboardOctave), octaveButtonX + 4, OCTAVE_BUTTON_Y + 14, 0xFFFFFFFF);
        super.render(guiGraphics, mouseX, mouseY, partialTicks);
    }

    private void renderKeyLabels(GuiGraphics guiGraphics) {
        int firstNoteId = firstKeyboardNoteId();
        for (int i = 0; i < 2 * NOTE_KEYS && firstNoteId + i < IItemInstrument.TOTAL_NOTES; i++) {
            int noteId = firstNoteId + i;
            int y = keyY(noteId) + KEY_LABEL_Y;
            drawCentered(guiGraphics, keyLabels[i % NOTE_KEYS], keyX(noteId), GUI_KEY_WIDTH, y);
            if (i >= NOTE_KEYS) {
                drawCentered(guiGraphics, SHIFT_MARKER, keyX(noteId), GUI_KEY_WIDTH, y + font.lineHeight + 1);
            }
        }
    }

    // Note names are wider than a key, so they are drawn at a smaller scale with the octave below the pitch
    private void renderNoteLabels(GuiGraphics guiGraphics) {
        Matrix3x2fStack pose = guiGraphics.pose();
        int scaledKeyWidth = Math.round(GUI_KEY_WIDTH / NOTE_LABEL_SCALE);
        for (int noteId = 0; noteId < IItemInstrument.TOTAL_NOTES; noteId++) {
            pose.pushMatrix();
            pose.translate(keyX(noteId), (float) keyY(noteId) + NOTE_LABEL_Y);
            pose.scale(NOTE_LABEL_SCALE);
            drawCentered(guiGraphics, NoteNames.pitchClass(noteId), 0, scaledKeyWidth, 0);
            drawCentered(guiGraphics, Integer.toString(NoteNames.octave(noteId)), 0, scaledKeyWidth, font.lineHeight);
            pose.popMatrix();
        }
    }

    private void drawCentered(GuiGraphics guiGraphics, String text, int x, int width, int y) {
        // Font widths include one pixel of trailing spacing
        guiGraphics.drawString(font, text, x + (width - font.width(text) + 1) / 2, y, LABEL_COLOR);
    }

    private int keyX(int noteId) {
        int octave = noteId / 12;
        int x = guiBaseX + GUI_MARGIN_WIDTH + noteId * GUI_NOTE_WIDTH + octave;
        return octave > 3 ? x - 4 - 48 * GUI_NOTE_WIDTH : x;
    }

    private int keyY(int noteId) {
        return noteId / 12 > 3 ? guiBaseY + GUI_BOTTOM_KEYBOARD_TOP + 2 : guiBaseY + 11;
    }

    private int noteIdFromPos(int mouseX, int mouseY) {
        int buttonBaseX = guiBaseX + GUI_MARGIN_WIDTH;
        if (mouseX >= buttonBaseX && mouseX <= buttonBaseX + GUI_WIDTH - 14
                && mouseY >= guiBaseY + 9 && mouseY <= guiBaseY + GUI_HEIGHT - 10
                && (mouseY < guiBaseY + GUI_TOP_KEYBOARD_BOTTOM || mouseY > guiBaseY + GUI_BOTTOM_KEYBOARD_TOP)) {
            int octavePlus = (mouseY < guiBaseY + GUI_TOP_KEYBOARD_BOTTOM) ? 0 : 4;
            int octave = octavePlus + (mouseX - buttonBaseX) / GUI_OCTAVE_WIDTH;
            int note = ((mouseX - buttonBaseX) % GUI_OCTAVE_WIDTH) / GUI_NOTE_WIDTH;
            if (note < 12) {
                return octave * 12 + note;
            }
        }
        return -1;
    }

    private void playSound(int noteId) {
        playSound(new MidiHandler.MidiData(noteId, 0.8f));
    }

    private void playSound(MidiHandler.MidiData data) {
        int noteId = data.noteId();

        if (noteId >= 0 && noteId < buttonPushStates.length && !buttonPushStates[noteId]) {
            int note = IItemInstrument.idToNote(noteId);

            IItemInstrument.InsSound noteSound = instrument.getSound(note);
            if (noteSound == null) {
                return;
            }
            noteSounds[noteId] = ModClient.playNote(noteSound.sound(), player.getX(), player.getY(), player.getZ(), data.volume(), noteSound.pitch());
            player.level().addParticle(ParticleTypes.NOTE, player.getX(), player.getY() + 2.2D, player.getZ(), note / 24.0D, 0.0D, 0.0D);
            buttonPushStates[noteId] = true;

            SingleNotePacket pack = new SingleNotePacket(note, instrument, false, data.volume());
            sendToServer(pack);
        }
    }

    private void stopSound(int noteId) {
        if (noteId >= 0 && noteId < buttonPushStates.length && buttonPushStates[noteId] && noteSounds[noteId] != null) {
            noteSounds[noteId].stopSound();
            noteSounds[noteId] = null;
            buttonPushStates[noteId] = false;

            int note = IItemInstrument.idToNote(noteId);
            SingleNotePacket pack = new SingleNotePacket(note, instrument, true, 1f);
            sendToServer(pack);
        }
    }

    private void stopAllSounds() {
        for (int noteId = 0; noteId < buttonPushStates.length; noteId++) {
            stopSound(noteId);
        }
        Arrays.fill(heldKeyNotes, -1);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        int mouseX = (int) Math.round(event.x());
        int mouseY = (int) Math.round(event.y());

        int noteId = noteIdFromPos(mouseX, mouseY);
        playSound(noteId);
        return super.mouseClicked(event, isDoubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        int mouseX = (int) Math.round(event.x());
        int mouseY = (int) Math.round(event.y());

        int noteId = noteIdFromPos(mouseX, mouseY);
        stopSound(noteId);

        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        int mouseX = (int) Math.round(event.x());
        int mouseY = (int) Math.round(event.y());
        int prevMouseX = (int) Math.round(event.x() - deltaX);
        int prevMouseY = (int) Math.round(event.y() - deltaY);

        int prevNoteId = noteIdFromPos(prevMouseX, prevMouseY);
        int currentNoteId = noteIdFromPos(mouseX, mouseY);
        if (prevNoteId != currentNoteId) {
            stopSound(prevNoteId);
            playSound(currentNoteId);
        }

        return super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int keyCode = event.key();
        int scanCode = event.scancode();
        setFocused(null);
        super.keyPressed(event);

        int key = noteKeyIndex(scanCode);
        if (key >= 0 && heldKeyNotes[key] < 0) {
            // Caps Lock toggles Shift, so holding Shift with it on plays the unshifted octaves
            boolean shifted = event.hasShiftDown() != ((event.modifiers() & GLFW.GLFW_MOD_CAPS_LOCK) != 0);
            heldKeyNotes[key] = firstKeyboardNoteId() + key + (shifted ? NOTE_KEYS : 0);
            playSound(heldKeyNotes[key]);
        }

        if (keyCode == GLFW.GLFW_KEY_A) {
            decreaseOctave();
        } else if (keyCode == GLFW.GLFW_KEY_S) {
            increaseOctave();
        }
        return true;
    }

    private void decreaseOctave() {
        if (currentKeyboardOctave > -3) {
            currentKeyboardOctave--;
            midiHandler.setCurrentOctave(currentKeyboardOctave);
            stopAllSounds();
        }
    }

    private void increaseOctave() {
        if (currentKeyboardOctave < instrument.getMaxOctave()) {
            currentKeyboardOctave++;
            midiHandler.setCurrentOctave(currentKeyboardOctave);
            stopAllSounds();
        }
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        int key = noteKeyIndex(event.scancode());
        if (key >= 0) {
            stopSound(heldKeyNotes[key]);
            heldKeyNotes[key] = -1;
        }
        return true;
    }

    // GLFW reports Caps Lock in key modifiers only while lock key mods are on
    @Override
    public void added() {
        long window = Minecraft.getInstance().getWindow().handle();
        previousLockKeyMods = GLFW.glfwGetInputMode(window, GLFW.GLFW_LOCK_KEY_MODS);
        GLFW.glfwSetInputMode(window, GLFW.GLFW_LOCK_KEY_MODS, GLFW.GLFW_TRUE);
    }

    @Override
    public void removed() {
        GLFW.glfwSetInputMode(Minecraft.getInstance().getWindow().handle(), GLFW.GLFW_LOCK_KEY_MODS, previousLockKeyMods);
        midiHandler.closeDevices();
    }
}

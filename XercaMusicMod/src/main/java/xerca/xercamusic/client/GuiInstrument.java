package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.block.BlockInstrument;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.packets.serverbound.SingleNotePacket;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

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
    // Glyphs of the bitmap font, which stay sharp at a key's width where fallback glyphs such as ⌥ blur
    private static final String SHIFT_MARKER = "△";
    private static final String CTRL_MARKER = "^";
    private static final String ALT_MARKER = "◇";
    // Periods fit inside a key where the … glyph is wider than one
    private static final String ELLIPSIS = "...";
    // The periods sit on the baseline, so the ellipsis is raised to just under the letter it follows
    private static final int ELLIPSIS_RAISE = 7;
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
    private static final Component CONTROLS = Component.translatable("note.controls.title");
    // Octaves below zero only transpose MIDI input
    private static final int MIN_OCTAVE = -3;
    // Notes started by each held key, so releasing it stops the same note even if its modifiers changed in between
    private final Map<InputConstants.Key, Integer> heldKeyNotes = new HashMap<>();
    // The on-screen key held by the mouse, so mouse and keyboard only release their own notes
    private int mouseHeldNote = -1;
    // How many MIDI keys hold each note, so another input letting go of it does not cut it off
    private final int[] midiHolds = new int[IItemInstrument.TOTAL_NOTES];
    private final boolean[] buttonPushStates;
    private final @Nullable NoteSound[] noteSounds;
    private final Player player;
    private final IItemInstrument instrument;
    @Nullable
    private final BlockPos blockInsPos;
    private final MidiHandler midiHandler;
    private int guiBaseX = 45;
    private int guiBaseY = 80;
    private int octaveButtonX;
    private int previousLockKeyMods;
    // Set while the controls screen is shown over this GUI, which stays open beneath it
    private boolean controlsOpen;

    GuiInstrument(Player player, IItemInstrument instrument, Component title, @Nullable BlockPos blockInsPos) {
        super(title);
        this.player = player;
        this.instrument = instrument;
        this.buttonPushStates = new boolean[IItemInstrument.TOTAL_NOTES];
        this.noteSounds = new NoteSound[IItemInstrument.TOTAL_NOTES];
        this.midiHandler = new MidiHandler(this::pressMidiNote, this::releaseMidiNote);
        this.blockInsPos = blockInsPos;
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

        // A negative octave was chosen to transpose MIDI input, so only a playable keyboard octave is raised to the instrument's range
        if (ClientConfig.keyboardOctave() < MIN_OCTAVE) {
            ClientConfig.setKeyboardOctave(MIN_OCTAVE);
        } else if (ClientConfig.keyboardOctave() >= 0 && ClientConfig.keyboardOctave() < instrument.getMinOctave()) {
            ClientConfig.setKeyboardOctave(instrument.getMinOctave());
        } else if (ClientConfig.keyboardOctave() > instrument.getMaxOctave()) {
            ClientConfig.setKeyboardOctave(instrument.getMaxOctave());
        }
        midiHandler.setCurrentOctave(ClientConfig.keyboardOctave());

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
        this.addRenderableWidget(CycleButton.onOffBuilder(ClientConfig.showKeyLabels())
                .withTooltip(value -> Tooltip.create(Component.translatable("ins.keysTooltip")))
                .create(notesX - TOGGLE_GAP - keysWidth, toggleY, keysWidth, TOGGLE_HEIGHT, KEYS_TOGGLE,
                        (button, value) -> ClientConfig.setShowKeyLabels(value)));
        this.addRenderableWidget(CycleButton.onOffBuilder(ClientConfig.showNoteLabels())
                .withTooltip(value -> Tooltip.create(Component.translatable("ins.notesTooltip")))
                .create(notesX, toggleY, notesWidth, TOGGLE_HEIGHT, NOTES_TOGGLE,
                        (button, value) -> ClientConfig.setShowNoteLabels(value)));
        int controlsWidth = TOGGLE_PADDING + font.width(CONTROLS);
        this.addRenderableWidget(Button.builder(CONTROLS, button -> openControls())
                .bounds(notesX - 2 * TOGGLE_GAP - keysWidth - controlsWidth, toggleY, controlsWidth, TOGGLE_HEIGHT).build());
    }

    // Negative octaves only transpose MIDI input
    private static int firstKeyboardOctave() {
        return Math.max(0, ClientConfig.keyboardOctave());
    }

    private static int firstKeyboardNoteId() {
        return 12 * firstKeyboardOctave();
    }

    private int toggleWidth(Component name) {
        return TOGGLE_PADDING + Math.max(font.width(CommonComponents.optionNameValue(name, CommonComponents.OPTION_ON)),
                font.width(CommonComponents.optionNameValue(name, CommonComponents.OPTION_OFF)));
    }

    @Override
    public void tick() {
        super.tick();
        Minecraft client = minecraft;
        if (isBlockInstrumentGone()) {
            client.setScreen(null);
        }
    }

    private boolean isBlockInstrumentGone() {
        return blockInsPos != null && !(player.level().getBlockState(blockInsPos).getBlock() instanceof BlockInstrument blockIns
                && Objects.equals(blockIns.getItemInstrument(), instrument));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        // All rendering is handled in render()
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTicks) {
        guiGraphics.blit(RenderPipelines.GUI_TEXTURED, INS_GUI_TEXTURES, guiBaseX, guiBaseY, 0, 0, GUI_WIDTH, GUI_HEIGHT, 512, 512);

        for (int i = 0; i < buttonPushStates.length; i++) {
            if (buttonPushStates[i]) {
                guiGraphics.blit(RenderPipelines.GUI_TEXTURED, INS_GUI_TEXTURES, keyX(i), keyY(i), 402, 11, GUI_KEY_WIDTH, GUI_KEY_HEIGHT, 512, 512);
            }
        }

        if (ClientConfig.showKeyLabels()) {
            renderKeyLabels(guiGraphics, mouseX, mouseY);
        }
        if (ClientConfig.showNoteLabels()) {
            renderNoteLabels(guiGraphics);
        }

        int firstKeyboardOctave = firstKeyboardOctave();
        for (int octave = firstKeyboardOctave; octave < IItemInstrument.TOTAL_NOTES / 12; octave++) {
            if (!NoteKey.anyBound(NoteKey.INSTRUMENT, octave - firstKeyboardOctave)) {
                continue;
            }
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

        guiGraphics.centeredText(this.font, Integer.toString(ClientConfig.keyboardOctave()), octaveButtonX + 4, OCTAVE_BUTTON_Y + 14, 0xFFFFFFFF);
        super.extractRenderState(guiGraphics, mouseX, mouseY, partialTicks);
    }

    private void renderKeyLabels(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
        int hoveredNoteId = noteIdFromPos(mouseX, mouseY);
        for (NoteKey noteKey : NoteKey.INSTRUMENT) {
            int noteId = firstKeyboardNoteId() + noteKey.semitone();
            ControlBinding binding = noteKey.binding();
            if (noteId >= IItemInstrument.TOTAL_NOTES || binding.isUnbound()) {
                continue;
            }
            int y = keyY(noteId) + KEY_LABEL_Y;
            for (String line : keyLabel(binding)) {
                if (line.equals(ELLIPSIS)) {
                    y -= ELLIPSIS_RAISE;
                }
                drawCentered(guiGraphics, line, keyX(noteId), GUI_KEY_WIDTH, y);
                y += font.lineHeight + 1;
            }
            Component tooltip = noteId == hoveredNoteId ? keyTooltip(binding) : null;
            if (tooltip != null) {
                guiGraphics.setTooltipForNextFrame(font, tooltip, mouseX, mouseY);
            }
        }
    }

    // A shortened name and the less familiar Ctrl and Alt markers are spelled out on hover
    @Nullable Component keyTooltip(ControlBinding binding) {
        boolean shortened = keyLabel(binding).contains(ELLIPSIS);
        return shortened || (binding.modifiers() & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) != 0 ? binding.displayName(false) : null;
    }

    // The key's name, cut to its first letter over an ellipsis when wider than a key, then a marker for each modifier
    List<String> keyLabel(ControlBinding binding) {
        List<String> lines = new ArrayList<>();
        String name = binding.keyName().getString();
        if (font.width(name) > GUI_KEY_WIDTH + 1 && name.codePointCount(0, name.length()) > 1) {
            lines.add(name.substring(0, name.offsetByCodePoints(0, 1)));
            lines.add(ELLIPSIS);
        } else {
            lines.add(name);
        }
        if ((binding.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0) {
            lines.add(SHIFT_MARKER);
        }
        if ((binding.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
            lines.add(CTRL_MARKER);
        }
        if ((binding.modifiers() & GLFW.GLFW_MOD_ALT) != 0) {
            lines.add(ALT_MARKER);
        }
        return lines;
    }

    // Note names are wider than a key, so they are drawn at a smaller scale with the octave below the pitch
    private void renderNoteLabels(GuiGraphicsExtractor guiGraphics) {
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

    private void drawCentered(GuiGraphicsExtractor guiGraphics, String text, int x, int width, int y) {
        // Font widths include one pixel of trailing spacing
        guiGraphics.text(font, text, x + (width - font.width(text) + 1) / 2, y, LABEL_COLOR);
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
        // MIDI input still reaches this screen while the controls screen is over it, where the removal check does not tick
        if (isBlockInstrumentGone()) {
            return;
        }

        if (noteId >= 0 && noteId < buttonPushStates.length && !buttonPushStates[noteId]) {
            int note = IItemInstrument.idToNote(noteId);

            IItemInstrument.InsSound noteSound = instrument.getSound(note);
            if (noteSound == null) {
                return;
            }
            noteSounds[noteId] = ModClient.playNote(noteSound.sound(), player.getX(), player.getY(), player.getZ(), data.volume(), noteSound.pitch());
            player.level().addParticle(ParticleTypes.NOTE, player.getX(), player.getY() + 2.2D, player.getZ(), note / 24.0D, 0.0D, 0.0D);
            buttonPushStates[noteId] = true;

            // The preview-only harp has no network id
            if (instrument.getInstrumentId() >= 0) {
                SingleNotePacket pack = new SingleNotePacket(note, instrument, false, data.volume(), blockInsPos);
                sendToServer(pack);
            }
        }
    }

    @SuppressWarnings({"ConstantValue", "DataFlowIssue"})
    private void stopSound(int noteId) {
        if (noteId >= 0 && noteId < buttonPushStates.length && buttonPushStates[noteId]) {
            NoteSound sound = noteSounds[noteId];
            if (sound == null) {
                return;
            }
            sound.stopSound();
            noteSounds[noteId] = null;
            buttonPushStates[noteId] = false;

            if (instrument.getInstrumentId() >= 0) {
                int note = IItemInstrument.idToNote(noteId);
                SingleNotePacket pack = new SingleNotePacket(note, instrument, true, 1f, blockInsPos);
                sendToServer(pack);
            }
        }
    }

    private boolean isHeldByKeyboard(int noteId) {
        return heldKeyNotes.containsValue(noteId);
    }

    private boolean isHeldByMidi(int noteId) {
        return noteId >= 0 && noteId < midiHolds.length && midiHolds[noteId] > 0;
    }

    private void pressMidiNote(MidiHandler.MidiData data) {
        int noteId = data.noteId();
        if (noteId >= 0 && noteId < midiHolds.length) {
            midiHolds[noteId]++;
            playSound(data);
        }
    }

    private void releaseMidiNote(int noteId) {
        if (!isHeldByMidi(noteId)) {
            return;
        }
        midiHolds[noteId]--;
        if (midiHolds[noteId] == 0 && !isHeldByKeyboard(noteId) && noteId != mouseHeldNote) {
            stopSound(noteId);
        }
    }

    private void releaseMouseNote() {
        if (!isHeldByKeyboard(mouseHeldNote) && !isHeldByMidi(mouseHeldNote)) {
            stopSound(mouseHeldNote);
        }
        mouseHeldNote = -1;
    }

    private void stopAllSounds() {
        for (int noteId = 0; noteId < buttonPushStates.length; noteId++) {
            stopSound(noteId);
        }
        heldKeyNotes.clear();
        Arrays.fill(midiHolds, 0);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        int mouseX = (int) Math.round(event.x());
        int mouseY = (int) Math.round(event.y());

        releaseMouseNote();
        mouseHeldNote = noteIdFromPos(mouseX, mouseY);
        playSound(mouseHeldNote);
        return super.mouseClicked(event, isDoubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        releaseMouseNote();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        int mouseX = (int) Math.round(event.x());
        int mouseY = (int) Math.round(event.y());

        int currentNoteId = noteIdFromPos(mouseX, mouseY);
        if (currentNoteId != mouseHeldNote) {
            releaseMouseNote();
            mouseHeldNote = currentNoteId;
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

        // A key bound to an octave control changes the octave rather than playing a note
        if (MusicControl.INSTRUMENT_OCTAVE_DOWN.matchesKey(keyCode, scanCode, event.modifiers())) {
            decreaseOctave();
            return true;
        }
        if (MusicControl.INSTRUMENT_OCTAVE_UP.matchesKey(keyCode, scanCode, event.modifiers())) {
            increaseOctave();
            return true;
        }

        // Caps Lock toggles Shift, so holding Shift with it on plays the keys bound without it
        int modifiers = event.modifiers();
        if ((modifiers & GLFW.GLFW_MOD_CAPS_LOCK) != 0) {
            modifiers ^= GLFW.GLFW_MOD_SHIFT;
        }
        int semitone = NoteKey.find(NoteKey.INSTRUMENT, keyCode, scanCode, modifiers);
        InputConstants.Key key = InputConstants.getKey(event);
        if (semitone >= 0 && !heldKeyNotes.containsKey(key)) {
            int noteId = firstKeyboardNoteId() + semitone;
            heldKeyNotes.put(key, noteId);
            playSound(noteId);
        }
        return true;
    }

    // The GUI keeps its MIDI devices and sounds while the controls screen is over it, and closes once that screen goes
    private void openControls() {
        stopAllSounds();
        controlsOpen = true;
        minecraft.setScreen(new MusicControlsScreen(this, () -> {
            controlsOpen = false;
            removed();
        }, Stream.<Bindable>concat(MusicControl.INSTRUMENT_CONTROLS.stream(), NoteKey.INSTRUMENT.stream()).toList()));
    }

    private void decreaseOctave() {
        if (ClientConfig.keyboardOctave() > MIN_OCTAVE) {
            ClientConfig.setKeyboardOctave(ClientConfig.keyboardOctave() - 1);
            midiHandler.setCurrentOctave(ClientConfig.keyboardOctave());
            stopAllSounds();
        }
    }

    private void increaseOctave() {
        if (ClientConfig.keyboardOctave() < instrument.getMaxOctave()) {
            ClientConfig.setKeyboardOctave(ClientConfig.keyboardOctave() + 1);
            midiHandler.setCurrentOctave(ClientConfig.keyboardOctave());
            stopAllSounds();
        }
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        Integer noteId = heldKeyNotes.remove(InputConstants.getKey(event));
        if (noteId != null && noteId != mouseHeldNote && !isHeldByMidi(noteId)) {
            stopSound(noteId);
        }
        return true;
    }

    // GLFW reports Caps Lock in key modifiers only while lock key mods are on
    @Override
    public void added() {
        if (controlsOpen) {
            controlsOpen = false;
            return;
        }
        long window = Minecraft.getInstance().getWindow().handle();
        previousLockKeyMods = GLFW.glfwGetInputMode(window, GLFW.GLFW_LOCK_KEY_MODS);
        GLFW.glfwSetInputMode(window, GLFW.GLFW_LOCK_KEY_MODS, GLFW.GLFW_TRUE);
    }

    @Override
    public void removed() {
        if (controlsOpen) {
            return;
        }
        GLFW.glfwSetInputMode(Minecraft.getInstance().getWindow().handle(), GLFW.GLFW_LOCK_KEY_MODS, previousLockKeyMods);
        midiHandler.closeDevices();
        // Keys still held when the screen closes never get their release, so their notes end here
        stopAllSounds();
    }
}

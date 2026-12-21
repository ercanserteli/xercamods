package xerca.xercamusic.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.IMEPreeditOverlay;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.*;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringUtil;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.*;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.ItemMusicSheet;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.packets.serverbound.ImportMusicSendPacket;
import xerca.xercamusic.common.packets.serverbound.MusicUpdatePacket;
import xerca.xercamusic.common.packets.serverbound.SendNotesPartToServerPacket;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static xerca.xercamusic.client.ModClient.sendToServer;
import static xerca.xercamusic.common.Mod.MAX_NOTES_IN_PACKET;
import static xerca.xercamusic.common.Mod.onlyCallOnClient;

public class GuiMusicSheet extends Screen {
    private static final int[] ZOOM_CELL_SIZES = {3, 4, 6, 8, 12};
    static final int MAX_ZOOM_LEVEL = ZOOM_CELL_SIZES.length - 1;
    private static final String[] OCTAVE_NAMES = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII"};
    private static final Identifier NOTE_GUI_LEFT_TEXTURE = Mod.id("textures/gui/music_sheet_left.png");
    private static final Identifier NOTE_GUI_TEXTURES = Mod.id("textures/gui/music_sheet.png");
    private static final Identifier LOCK_TEXTURE = Mod.id("textures/gui/transparent_lock.png");
    private static final int INSTRUMENT_HOVER_COLOR = 0x8051A0D5;
    private static final int NOTE_IMAGE_LEFT_TEX_X = 175;
    private static final int NOTE_IMAGE_LEFT_TEX_Y = 51;
    private static final int NOTE_IMAGE_LEFT_WIDTH = 81;
    private static final int NOTE_IMAGE_LEFT_HEIGHT = 205;
    private static final int NOTE_IMAGE_TEX_X = 0;
    private static final int NOTE_IMAGE_TEX_Y = 44;
    private static final int NOTE_IMAGE_WIDTH = 256;
    private static final int NOTE_IMAGE_HEIGHT = 210;
    static final int NOTE_REGION_LEFT = 44;
    static final int NOTE_REGION_TOP = 39;
    static final int NOTE_REGION_RIGHT = 316;
    static final int NOTE_REGION_BOTTOM = 182;
    static final int GRID_TICKS_BOTTOM = NOTE_REGION_BOTTOM + 3;
    static final int GRID_CENTER_X = (NOTE_REGION_RIGHT - NOTE_REGION_LEFT) / 2;
    static final int GRID_CENTER_Y = 72;
    private static final int BPM_BUT_W = 10;
    private static final int BPM_BUT_H = 10;
    private static final int BPM_BUT_X = 245;
    private static final int BPM_BUT_Y = 12;
    private static final int HL_BUT_X = 261;
    private static final int HL_BUT_Y = 23;
    private static final int[] OCTAVE_COLORS = {0xFF5B3200, 0xFFFF0000, 0xFF0AEE00, 0xFF0059FF, 0xFF7B00FF, 0xFFEF00B7, 0xFF00E2DF, 0XFFF4E800};
    private static final int[] OCTAVE_COLORS_TRANS = {0x165B3200, 0x16FF0000, 0x160AEE00, 0x160059FF, 0x167B00FF, 0x16EF00B7, 0x1600E2DF, 0X16F4E800};
    private static final int[] VIBRATO_WAVE = {0, -1, 0, 1};
    static final int VIBRATO_WAVE_COLOR = 0xFFE65CFF;
    static final int SELECTED_OUTLINE_RGB = 0x00AA00;
    static final int MAX_LENGTH_BEATS = 32000;
    // Farthest a new glissando point may lie from its note, in semitones; loaded sheets may hold farther ones
    static final int MAX_GLISSANDO_INTERVAL = 36;
    static final int MAX_NOTE_LENGTH = 120;  // Max note length in beats (byte max is 127)
    static final int MAX_UNDO_LENGTH = 16;
    static final int SELECTION_BUTTON_SIZE = 11;
    private static final String NOTE_LEFT_STR_KEY = "note.leftButton";
    private static final String NOTE_RIGHT_STR_KEY = "note.rightButton";
    private static int currentOctave = 1;
    static float brushVolume = 0.5f;
    // Holds the vibrato that every note placed with the brush is given
    static final NoteEvent brushEffect = new NoteEvent();
    private final Player editingPlayer;
    private final @Nullable NoteSound[] notePlaySounds;
    final ArrayList<NoteEvent> recordingNotes = new ArrayList<>();
    private final boolean[] buttonPushStates = new boolean[IItemInstrument.TOTAL_NOTES];
    private final UUID id;
    // Whether the sheet was blank when opened, so it has no identity unless something is composed on it
    private final boolean newSheet;
    final MusicUpdatePacket.FieldFlag dirtyFlag = new MusicUpdatePacket.FieldFlag();

    // bps is the tempo to restore with the notes, or 0 when the edit left the tempo alone
    record UndoState(ArrayList<NoteEvent> notes, ArrayList<VolumeMarker> volumeMarkers, byte bps) {
    }
    final Deque<UndoState> undoStack = new ArrayDeque<>(MAX_UNDO_LENGTH);
    final Deque<UndoState> redoStack = new ArrayDeque<>(MAX_UNDO_LENGTH);
    private final ArrayList<ArrayList<NoteEvent>> neighborNotes = new ArrayList<>();
    private final ArrayList<List<VolumeMarker>> neighborMarkers = new ArrayList<>();
    private final ArrayList<Float> neighborVolumes = new ArrayList<>();
    private final ArrayList<Integer> neighborPreviewNextNoteIDs = new ArrayList<>();
    private final ArrayList<Integer> neighborPrevInstruments = new ArrayList<>();
    final MidiHandler midiHandler;
    private int noteImageX;
    int noteImageLeftX;
    int noteImageY;
    private byte highlightInterval = 12;
    boolean isSigned;
    private int generation;
    boolean gettingSigned;
    boolean previewing;
    private boolean previewStarted;
    boolean recording;
    boolean preRecording;
    private boolean preRecordPlayTick;
    private int previewCursor;
    private int previewCursorStart;
    private int oldPreRecordBeat;
    int editCursor;
    int editCursorEnd;
    int selectionStart; // the beat where the selection drag began
    int tickCount;
    String noteTitle = "";
    private @Nullable Button bpmUp;
    private @Nullable Button bpmDown;
    @Nullable Button octaveUp;
    @Nullable Button octaveDown;
    private @Nullable Button hlUp;
    private @Nullable Button hlDown;
    private @Nullable Button buttonSign;
    private @Nullable Button buttonCancel;
    private @Nullable Button buttonFinalize;
    private @Nullable Button buttonHelp;
    private @Nullable Button buttonResetZoom;
    private @Nullable Button buttonZoomIn;
    private @Nullable Button buttonZoomOut;
    private @Nullable Button buttonControls;
    // Set while the controls screen is shown over this sheet, which stays open beneath it
    private boolean controlsOpen;
    private @Nullable BetterSlider sliderTime;
    private @Nullable BetterSlider sliderSheetVolume;
    private @Nullable BetterSlider sliderNoteVolume;
    private @Nullable Button buttonBrushEffect;
    @Nullable NoteEditBox noteEditBox;
    @Nullable MarkerEditBox markerEditBox;
    @Nullable BrushEffectBox brushEffectBox;
    @Nullable SelectionEditBox selectionEditBox;
    @Nullable SelectionEditButton buttonEditSelection;
    @Nullable SelectionMoveHandle buttonMoveSelection;
    private @Nullable ChangeableImageButton buttonPreview;
    private @Nullable ChangeableImageButton buttonRecord;
    private @Nullable ChangeableImageButton buttonHideNeighbors;
    private @Nullable InstrumentItemButton buttonLockPrevIns;
    private boolean neighborsHidden;
    private boolean prevInsLocked;
    boolean selfSigned;
    private int version;
    ArrayList<NoteEvent> notes = new ArrayList<>();
    ArrayList<VolumeMarker> volumeMarkers = new ArrayList<>();
    short lengthBeats;
    private byte bps = 8;
    private int bpm;
    int previewInstrument = -1;
    private long lastMillis;
    private long cumMillis;
    @Nullable NoteEvent currentlyAddedNote;
    @Nullable VolumeMarker currentlyAddedMarker;  // For crescendo/decrescendo being placed
    short markerStartTime;  // Starting time when creating a volume marker
    byte markerStartNote;   // Starting note when creating a volume marker
    boolean creatingCrescendo;  // true for crescendo, false for decrescendo
    boolean glissandoMode;          // Whether we're in glissando placement mode
    @Nullable NoteEvent glissandoSourceNote;  // The source note for glissando (after first click)
    @Nullable ArrayList<Byte> glissandoPendingWaypoints; // Accumulated waypoints during multi-point placement
    @Nullable ArrayList<Byte> glissandoPendingPositions; // Beat index (1..note length) for each pending waypoint while editing
    private int renderMouseX = -1;
    private int renderMouseY = -1;
    int sliderPosition;
    private int maxSliderPosition = 500;
    // Note rows scrolled past at the bottom of the grid; kept within [0, maxNoteRowOffset()].
    private int noteRowOffset = 12;
    private int zoomLevel;
    private float volume = 1.f;
    boolean helpOn;
    int helpScrollOffset;
    private int helpPanelX;
    private int helpPanelY;
    private int helpPanelW;
    private int helpPanelBottom;
    private int helpTabY;
    private final int[] helpTabX = new int[7];
    private final int[] helpTabW = new int[7];
    int selectedHelpSection;
    String helpSearch = "";
    boolean helpSearchFocused;
    private int helpSearchX;
    private int helpSearchY;
    private int helpSearchW;
    private int helpCloseX;
    private int helpCloseY;
    // The title and help search are drawn by hand, so the sheet tells Minecraft itself when one takes typing, or the IME stays off
    boolean textInputFocused;
    @Nullable IMEPreeditOverlay preeditOverlay;
    private static final String[][] HELP_SECTIONS = {
        {"note.helpSection.mouse",
         "note.helpMouse1a", "note.helpMouse1b",
         "note.helpMouse2a", "note.helpMouse2b",
         "note.helpMouse3a", "note.helpMouse3b",
                "note.helpMouse7a", "note.helpMouse7b",
                "note.helpMouse8a", "note.helpMouse8b",
                "note.helpMouse4a", "note.helpMouse4b",
                "note.helpMouse5a", "note.helpMouse5b",
                "note.helpMouse6a", "note.helpMouse6b"},
        {"note.helpSection.navigation",
         "note.helpNav1a", "note.helpNav1b",
         "note.helpNav2a", "note.helpNav2b",
         "note.helpNav3a", "note.helpNav3b",
         "note.helpNav4a", "note.helpNav4b",
                "note.helpNav6a", "note.helpNav6b",
                "note.helpNav7a", "note.helpNav7b"},
        {"note.helpSection.playback",
         "note.helpPlay1a", "note.helpPlay1b",
         "note.helpPlay2a", "note.helpPlay2b",
         "note.helpPlay3a", "note.helpPlay3b"},
        {"note.helpSection.editing",
         "note.helpEdit1a", "note.helpEdit1b",
         "note.helpEdit2a", "note.helpEdit2b",
         "note.helpEdit3a", "note.helpEdit3b",
                "note.helpEdit11a", "note.helpEdit11b",
                "note.helpEdit12a", "note.helpEdit12b",
         "note.helpEdit5a", "note.helpEdit5b",
         "note.helpEdit6a", "note.helpEdit6b",
         "note.helpEdit7a", "note.helpEdit7b",
         "note.helpEdit8a", "note.helpEdit8b",
                "note.helpEdit9a", "note.helpEdit9b",
                "note.helpEdit13a", "note.helpEdit13b"},
        {"note.helpSection.effects",
         "note.helpFx1a", "note.helpFx1b",
         "note.helpFx2a", "note.helpFx2b",
                "note.helpFx3a", "note.helpFx3b",
                "note.helpFx4a", "note.helpFx4b"},
        {"note.helpSection.tempo",
         "note.helpTempo1a", "note.helpTempo1b",
         "note.helpTempo2a", "note.helpTempo2b"},
        {"note.helpSection.misc",
         "note.helpMisc1a", "note.helpMisc1b",
         "note.helpMisc2a", "note.helpMisc2b"}
    };
    boolean rectSelection;  // Whether current selection is rectangular (note-bounded)
    byte rectSelectNoteTop;          // Highest note in rectangular selection
    byte rectSelectNoteBottom;       // Lowest note in rectangular selection
    byte rectSelectNoteStart;        // The note where rect selection started (for drag direction)

    // Track currently playing sounds for dynamic volume updates during preview
    private record PreviewActiveSound(NoteSound sound, NoteEvent event, VolumeMarker marker, float sheetVolume) {
    }
    private final ArrayList<PreviewActiveSound> previewActiveSounds = new ArrayList<>();

    // A note heard on its own follows its marker's volume too, timed from when it started since no preview is running
    private record Audition(PreviewActiveSound active, long startMillis) {
    }

    private final ArrayList<Audition> auditions = new ArrayList<>();
    // Every note the preview started, so stopping it silences the ones still sounding
    private final ArrayList<NoteSound> previewSounds = new ArrayList<>();
    private final SheetInputHandler inputHandler;

    GuiMusicSheet(Player player, ItemStack sheet, Component title) {
        super(title);
        this.editingPlayer = player;
        UUID sheetId = sheet.get(Items.SHEET_ID);
        this.version = sheet.getOrDefault(Items.SHEET_VERSION, -1);
        if (sheetId != null && this.version >= 0) {
            // Read notes from cache or server using id
            MusicManager.MusicData data = MusicManagerClient.getMusicData(sheetId, version);
            if (data != null) {
                notes.addAll(data.notes());
                if (data.volumeMarkers() != null) {
                    volumeMarkers.addAll(data.volumeMarkers());
                }
            }

            this.lengthBeats = (short) (int) sheet.getOrDefault(Items.SHEET_LENGTH, 0);
            this.generation = sheet.getOrDefault(Items.SHEET_GENERATION, 0);
            this.isSigned = generation > 0;
            this.noteTitle = sheet.getOrDefault(Items.SHEET_TITLE, "");
            String authorName = sheet.getOrDefault(Items.SHEET_AUTHOR, "");

            if (authorName.equals(player.getName().getString())) {
                this.selfSigned = true;
            }
        } else {
            this.isSigned = false;
            sheetId = UUID.randomUUID();
            this.version = 0;
            dirtyFlag.hasId = true;
            dirtyFlag.hasVersion = true;
        }

        // Read for blank sheets too, which can have settings saved on them before they have notes
        this.bps = sheet.getOrDefault(Items.SHEET_BPS, (byte) 8);
        this.volume = sheet.getOrDefault(Items.SHEET_VOLUME, 1.f);
        this.prevInsLocked = sheet.getOrDefault(Items.SHEET_PREV_INSTRUMENT_LOCKED, false);
        Byte prevIns = sheet.get(Items.SHEET_PREV_INSTRUMENT);
        if (prevIns != null) {
            this.previewInstrument = prevIns;
        }
        this.highlightInterval = sheet.getOrDefault(Items.SHEET_HIGHLIGHT_INTERVAL, (byte) 12);

        this.id = sheetId;
        this.newSheet = dirtyFlag.hasId;
        // Only rewrite notes on unsigned sheets, since signed music is shared by every copy and stays as it was signed
        if (!isSigned && sanitizeLoadedNotes()) {
            updateLength(false);
        }
        if (this.notes.isEmpty()) {
            this.lengthBeats = 0;
        }
        this.bpm = bps * 60;
        this.tickCount = 0;

        if (!prevInsLocked) {
            int index = getCurrentOffhandInsIndex();
            if (index != previewInstrument) {
                previewInstrument = index;
                if (!isSigned || selfSigned || generation > 1) {
                    dirtyFlag.hasPrevIns = true;
                }
            }
        }

        // Neighbor sheets
        int currentSlot = player.getInventory().getSelectedSlot();
        boolean added = addNeighborSheet(getStackInSlot(currentSlot - 1));
        if (added) {
            addNeighborSheet(getStackInSlot(currentSlot - 2));
        }
        added = addNeighborSheet(getStackInSlot(currentSlot + 1));
        if (added) {
            addNeighborSheet(getStackInSlot(currentSlot + 2));
        }

        this.midiHandler = new MidiHandler(this::startSound, this::endSound, this::midiControlCommand);
        midiHandler.setCurrentOctave(currentOctave);
        this.notePlaySounds = new NoteSound[IItemInstrument.TOTAL_NOTES];
        this.inputHandler = new SheetInputHandler(this);
    }

    static byte clampNoteToEditableRange(int note) {
        return (byte) Math.max(IItemInstrument.MIN_NOTE, Math.min(IItemInstrument.MAX_NOTE, note));
    }

    private static byte clampNoteLength(byte length) {
        int unsignedLength = length & 0xFF;
        return (byte) Math.max(1, Math.min(MAX_NOTE_LENGTH, unsignedLength));
    }

    private boolean sanitizeLoadedNotes() {
        boolean changed = false;
        for (NoteEvent event : notes) {
            byte clampedNote = clampNoteToEditableRange(event.note);
            byte clampedLength = clampNoteLength(event.length);
            if (event.note != clampedNote || event.length != clampedLength) {
                event.note = clampedNote;
                event.length = clampedLength;
                changed = true;
            }
        }

        if (changed) {
            NoteEvent.sortNotes(notes);
            NoteEvent.removeDuplicates(notes);
            dirtyFlag.hasNotes = true;
            dirtyFlag.hasLength = true;
        }
        return changed;
    }

    // ---- Super call wrappers for SheetInputHandler ----

    // A widget takes every press on it, even with a button it ignores, so the press never reaches the grid below
    boolean callSuperMouseClicked(double x, double y, int btn) {
        return super.mouseClicked(new MouseButtonEvent(x, y, new MouseButtonInfo(btn, 0)), false) || getChildAt(x, y).isPresent();
    }

    boolean callSuperMouseDragged(double x, double y, int btn, double dx, double dy) {
        return super.mouseDragged(new MouseButtonEvent(x, y, new MouseButtonInfo(btn, 0)), dx, dy);
    }

    void callSuperKeyPressed(int key, int scan, int mods) {
        super.keyPressed(new KeyEvent(key, scan, mods, false));
    }

    void callSuperKeyReleased(int key, int scan, int mods) {
        super.keyReleased(new KeyEvent(key, scan, mods, false));
    }

    void callSuperCharTyped(int codePoint) {
        super.charTyped(new CharacterEvent(codePoint));
    }

    boolean callSuperMouseScrolled(double x, double y, double sx, double sy) {
        return super.mouseScrolled(x, y, sx, sy);
    }

    private int getCurrentOffhandInsIndex() {
        Item offhand = editingPlayer.getOffhandItem().getItem();
        if (offhand instanceof IItemInstrument ins) {
            return Items.INSTRUMENTS.indexOf(ins);
        }
        return -1;
    }

    boolean isNoteHeld(int noteId) {
        return noteId >= 0 && noteId < buttonPushStates.length && buttonPushStates[noteId];
    }

    private void startSound(MidiHandler.MidiData data) {
        int noteId = data.noteId();
        startSound(noteId, (byte) (data.volume() * 128.f));
    }

    @SuppressWarnings({"PMD.AvoidCatchingGenericException", "DataFlowIssue"})
    void startSound(int noteId, byte volume) {
        //TEMP
        if (noteId >= 0 && noteId < buttonPushStates.length && buttonPushStates[noteId]) {
            Mod.LOGGER.warn("Key pushed twice noteId: {} vol: {}", noteId, volume);
        }
        if (noteId >= 0 && noteId < buttonPushStates.length && !buttonPushStates[noteId]) {
            buttonPushStates[noteId] = true;
            int note = IItemInstrument.idToNote(noteId);
            for (NoteEvent noteEvent : recordingNotes) {
                if (noteEvent.note == note) {
                    Mod.LOGGER.warn("Existing note pushed? {} vol: {}", noteId, volume);
                    return;
                }
            }

            IItemInstrument.InsSound noteSound;
            if (previewInstrument >= 0 && previewInstrument < Items.INSTRUMENTS.size()) {
                IItemInstrument ins = Items.INSTRUMENTS.get(previewInstrument);
                noteSound = ins.getSound(note);
            } else {
                noteSound = ((IItemInstrument) Items.HARP_MC).getSound(note);
            }
            if (noteSound == null) {
                Mod.LOGGER.warn("noteSound not found - noteId: {} vol: {}", noteId, volume);
                return;
            }
            try {
                notePlaySounds[noteId] = onlyCallOnClient(() -> () -> ModClient.playNote(noteSound.sound(), editingPlayer.getX(), editingPlayer.getY(), editingPlayer.getZ(), volume / 128.f, noteSound.pitch()));
            } catch (Exception e) {
                Mod.LOGGER.error("Error playing sound", e);
            }
            if (recording) {
                NoteEvent newNote = new NoteEvent((byte) note, (short) Math.max(0, previewCursor - 1), volume, (byte) 1);
                addRecordingNote(newNote);
                dirtyFlag.hasNotes = true;
                dirtyFlag.hasLength = true;
            }
        }
    }

    @SuppressWarnings({"ConstantValue", "DataFlowIssue"})
    void endSound(int noteId) {
        if (noteId >= 0 && noteId < buttonPushStates.length && buttonPushStates[noteId]) {
            buttonPushStates[noteId] = false;
            NoteSound sound = notePlaySounds[noteId];
            if (sound != null) {
                sound.stopSound();
                notePlaySounds[noteId] = null;
            }
            if (recording) {
                int note = IItemInstrument.idToNote(noteId);
                for (int i = 0; i < recordingNotes.size(); i++) {
                    if (recordingNotes.get(i).note == note) {
                        recordingNotes.remove(i);
                        break;
                    }
                }
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private boolean addNeighborSheet(ItemStack neighbor) {
        if (!neighbor.isEmpty() && neighbor.getItem() instanceof ItemMusicSheet) {
            byte neighborBPS = ItemMusicSheet.getBPS(neighbor);
            if (neighborBPS == bps) {
                UUID uuid = neighbor.get(Items.SHEET_ID);
                int ver = neighbor.getOrDefault(Items.SHEET_VERSION, -1);
                if (uuid != null && ver >= 0) {
                    MusicManagerClient.checkMusicDataAndRun(uuid, ver, () -> {
                        MusicManager.MusicData data = MusicManagerClient.getMusicData(uuid, ver);
                        if (data != null) {
                            neighborNotes.add(new ArrayList<>(data.notes()));
                            neighborMarkers.add(data.volumeMarkers() != null ? List.copyOf(data.volumeMarkers()) : List.of());
                            neighborPrevInstruments.add(ItemMusicSheet.getPrevInstrument(neighbor));
                            neighborPreviewNextNoteIDs.add(-1);
                            neighborVolumes.add(ItemMusicSheet.getVolume(neighbor));
                        }
                    });
                }
                return true;
            }
        }
        return false;
    }

    private ItemStack getStackInSlot(int slot) {
        if (slot >= 0 && slot < editingPlayer.getInventory().getContainerSize()) {
            return editingPlayer.getInventory().getItem(slot);
        }
        return ItemStack.EMPTY;
    }

    /**
     * Adds the buttons (and other controls) to the screen in question. Called when the GUI is displayed and when the
     * window resizes, the buttonList is cleared beforehand.
     */
    @Override
    public void init() {
        noteImageX = ((this.width - (NOTE_IMAGE_WIDTH + NOTE_IMAGE_LEFT_WIDTH)) / 2) + NOTE_IMAGE_LEFT_WIDTH;
        noteImageLeftX = noteImageX - NOTE_IMAGE_LEFT_WIDTH;
        noteImageY = 2;
        if (!this.isSigned) {
            this.buttonSign = this.addRenderableWidget(Button.builder(Component.translatable("note.signButton"), button -> {
                if (!isSigned) {
                    gettingSigned = true;
                    updateButtons();
                }
            }).bounds(noteImageLeftX + 112, noteImageY + NOTE_IMAGE_HEIGHT, 98, 20).build());
            this.buttonFinalize = this.addRenderableWidget(Button.builder(Component.translatable("note.finalizeButton"), button -> {
                if (!isSigned) {
                    dirtyFlag.hasSigned = true;
                    dirtyFlag.hasTitle = true;
                    isSigned = true;
                    minecraft.gui.setScreen(null);
                }
            }).bounds(noteImageLeftX + 112, 145, 98, 20).build());
            this.buttonCancel = this.addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> {
                if (!isSigned) {
                    gettingSigned = false;
                    updateButtons();
                }
            }).bounds(noteImageLeftX + 112, 170, 98, 20).build());
        }
        this.buttonPreview = this.addRenderableWidget(new ChangeableImageButton(noteImageLeftX + 50, 16, 16, 16, 224, 0, 16, NOTE_GUI_TEXTURES, button -> previewButton()));

        this.buttonRecord = this.addRenderableWidget(new ChangeableImageButton(noteImageLeftX + 70, 16, 16, 16, 176, 0, 16, NOTE_GUI_TEXTURES, button -> recordButton()));

        this.buttonHideNeighbors = this.addRenderableWidget(new ChangeableImageButton(noteImageLeftX + 90, 16, 16, 16, 192, 0, 16, NOTE_GUI_TEXTURES, button -> {
            neighborsHidden = !neighborsHidden;
            if (neighborsHidden) {
                ((ChangeableImageButton) button).setTexStarts(208, 0);
            } else {
                ((ChangeableImageButton) button).setTexStarts(192, 0);
            }
        }));

        this.buttonLockPrevIns = this.addRenderableWidget(new InstrumentItemButton(noteImageLeftX + 110, 16, button -> {
            if (!isSigned || selfSigned || generation > 1) {
                prevInsLocked = !prevInsLocked;
                dirtyFlag.hasPrevInsLocked = true;
                if (!prevInsLocked) {
                    int index = getCurrentOffhandInsIndex();
                    if (index != previewInstrument) {
                        previewInstrument = index;
                        requireWidget(this.buttonLockPrevIns, "buttonLockPrevIns").setInstrument(previewInstrument);
                        dirtyFlag.hasPrevIns = true;
                    }
                }
            }
        }));
        requireWidget(this.buttonLockPrevIns, "buttonLockPrevIns").setInstrument(previewInstrument);

        this.bpmUp = this.addRenderableWidget(Button.builder(Component.translatable("note.upButton"), button -> {
            if (!isSigned || selfSigned || generation > 1) {
                // Stretching rewrites the notes, which a signed sheet shares with all its copies, so it only changes their tempo
                if (!isSigned && minecraft.hasShiftDown()) {
                    int mult = minecraft.hasControlDown() ? 3 : 2;
                    if (bps * mult <= 50 && fitsAfterStretch(mult)) {
                        pushUndo(bps);

                        bps *= (byte) mult;
                        dirtyFlag.hasBps = true;
                        dirtyFlag.hasNotes = true;
                        dirtyFlag.hasLength = true;
                        stopRescaledPreview();
                        for (NoteEvent note : notes) {
                            note.time *= (short) mult;
                            note.length = (byte) Math.clamp((long) note.length * mult, 0, MAX_NOTE_LENGTH);
                        }
                        for (VolumeMarker marker : volumeMarkers) {
                            marker.startTime *= (short) mult;
                            marker.endTime *= (short) mult;
                        }
                        updateLength();
                    }
                } else {
                    if (bps < 50) {
                        bps++;
                        dirtyFlag.hasBps = true;
                        // A plain tempo change skips the undo stack, so a redo would overwrite it
                        redoStack.clear();
                        cumMillis = (long) (cumMillis * (float) (bps - 1) / bps);
                    }
                }
                bpm = 60 * bps;
            }
        }).bounds(noteImageLeftX + BPM_BUT_X, noteImageY + BPM_BUT_Y, BPM_BUT_W, BPM_BUT_H).build());
        this.bpmDown = this.addRenderableWidget(Button.builder(Component.translatable("note.downButton"), button -> {
            if (!isSigned || selfSigned || generation > 1) {
                if (!isSigned && minecraft.hasShiftDown()) {
                    float mult = minecraft.hasControlDown() ? 1.0f / 3.0f : 0.5f;
                    if (Math.round(bps * mult) >= 1) {
                        pushUndo(bps);

                        bps = (byte) Math.round(bps * mult);
                        dirtyFlag.hasBps = true;
                        dirtyFlag.hasNotes = true;
                        dirtyFlag.hasLength = true;
                        stopRescaledPreview();
                        for (NoteEvent note : notes) {
                            note.time = (short) Math.round(note.time * mult);
                            note.length = (byte) Math.max(Math.round(note.length * mult), 1);
                        }
                        // Rounding keeps markers in order, so they cannot overlap, but a short one can vanish
                        for (VolumeMarker marker : volumeMarkers) {
                            marker.startTime = (short) Math.round(marker.startTime * mult);
                            marker.endTime = (short) Math.round(marker.endTime * mult);
                        }
                        volumeMarkers.removeIf(marker -> !marker.isValid());
                        updateLength();
                        NoteEvent.removeDuplicates(notes);
                    }
                } else {
                    if (bps > 1) {
                        bps--;
                        dirtyFlag.hasBps = true;
                        redoStack.clear();
                        cumMillis = (long) (cumMillis * (float) (bps + 1) / bps);
                    }
                }
                bpm = 60 * bps;
            }
        }).bounds(noteImageLeftX + BPM_BUT_X, noteImageY + BPM_BUT_Y + 1 + BPM_BUT_H, BPM_BUT_W, BPM_BUT_H).build());

        // Octave paging snaps to the next octave boundary, since panning can leave the view between them.
        this.octaveUp = this.addRenderableWidget(Button.builder(Component.translatable("note.upButton"),
                        button -> setNoteRowOffset((Math.floorDiv(noteRowOffset, 12) + 1) * 12))
                .bounds(noteImageLeftX + 15, noteImageY + 30, BPM_BUT_W, BPM_BUT_H).build());

        this.octaveDown = this.addRenderableWidget(Button.builder(Component.translatable("note.downButton"),
                        button -> setNoteRowOffset(Math.floorDiv(noteRowOffset - 1, 12) * 12))
                .bounds(noteImageLeftX + 15, noteImageY + NOTE_REGION_BOTTOM, BPM_BUT_W, BPM_BUT_H).build());

        this.sliderTime = this.addRenderableWidget(new BetterSlider(noteImageLeftX + NOTE_REGION_LEFT, noteImageY + NOTE_REGION_BOTTOM + 4, NOTE_REGION_RIGHT - NOTE_REGION_LEFT, 10,
                Component.empty(), Component.empty(), 0, 1, 0, 0.001, false) {
            @Override
            public void applyValue() {
                sliderPosition = (int) (value * maxSliderPosition);
            }
        });

        this.sliderSheetVolume = this.addRenderableWidget(new BetterSlider(noteImageLeftX + NOTE_REGION_RIGHT - 55, noteImageY + 12, 54, 10,
                Component.literal("S Vol "), Component.empty(), 0, 100, volume * 100.f, true) {
            @Override
            public void applyValue() {
                if (!isSigned || selfSigned || generation > 1) {
                    volume = ((float) value);
                    dirtyFlag.hasVolume = true;
                }
            }
        });

        this.sliderNoteVolume = this.addRenderableWidget(new BetterSlider(noteImageLeftX + 130, noteImageY + 12, 54, 10,
                Component.literal("N Vol "), Component.empty(), 0, 100, brushVolume * 100.f, true) {
            @Override
            public void applyValue() {
                if (!isSigned) {
                    brushVolume = ((float) value);
                }
            }
        });

        this.buttonBrushEffect = this.addRenderableWidget(Button.builder(brushEffectLabel(), button ->
                        requireWidget(brushEffectBox, "brushEffectBox").appear(button.getX(), button.getY() + button.getHeight() + 1))
                .bounds(noteImageLeftX + 130, noteImageY + 23, 54, 10).build());

        this.hlDown = this.addRenderableWidget(Button.builder(Component.translatable(NOTE_LEFT_STR_KEY), button -> {
            if ((!isSigned || selfSigned || generation > 1) && highlightInterval > 1) {
                highlightInterval--;
                dirtyFlag.hasHlInterval = true;
            }
        }).bounds(noteImageLeftX + HL_BUT_X, noteImageY + HL_BUT_Y, BPM_BUT_W, BPM_BUT_H).build());
        this.hlUp = this.addRenderableWidget(Button.builder(Component.translatable(NOTE_RIGHT_STR_KEY), button -> {
            if ((!isSigned || selfSigned || generation > 1) && highlightInterval < 24) {
                highlightInterval++;
                dirtyFlag.hasHlInterval = true;
            }
        }).bounds(noteImageLeftX + HL_BUT_X + 44, noteImageY + HL_BUT_Y, BPM_BUT_W, BPM_BUT_H).build());

        // Rendered by render() after every other widget, so the edit boxes stay on top.
        this.noteEditBox = this.addWidget(new NoteEditBox(0, 0, 104, 79, Component.empty()));
        this.markerEditBox = this.addWidget(new MarkerEditBox(0, 0, 90, 75, Component.empty()));
        this.brushEffectBox = this.addWidget(new BrushEffectBox());
        this.selectionEditBox = this.addWidget(new SelectionEditBox());
        this.buttonEditSelection = this.addRenderableWidget(new SelectionEditButton(button ->
                requireWidget(selectionEditBox, "selectionEditBox").appear(button.getX(), button.getY() + button.getHeight() + 1)));
        // Not a child, since SheetInputHandler handles the presses that drag the selection from it; drawn by extractSheetWidgets
        this.buttonMoveSelection = new SelectionMoveHandle();

        this.buttonHelp = this.addRenderableWidget(Button.builder(Component.literal("?"), button -> toggleHelp()).
                bounds(noteImageLeftX + NOTE_REGION_RIGHT + 30, noteImageY + BPM_BUT_Y, 20, 20).build());
        this.buttonControls = this.addRenderableWidget(new ControlsButton(
                noteImageLeftX + NOTE_REGION_RIGHT + 32, noteImageY + BPM_BUT_Y + 22, button -> openControls()));
        this.buttonResetZoom = this.addRenderableWidget(new ZoomResetButton(
                noteImageLeftX + NOTE_REGION_RIGHT + 32, noteImageY + BPM_BUT_Y + 40, button -> resetZoom()));
        this.buttonZoomIn = this.addRenderableWidget(new ZoomStepButton(
                noteImageLeftX + NOTE_REGION_RIGHT + 32, noteImageY + BPM_BUT_Y + 58, true, button -> changeZoom(1)));
        this.buttonZoomOut = this.addRenderableWidget(new ZoomStepButton(
                noteImageLeftX + NOTE_REGION_RIGHT + 32, noteImageY + BPM_BUT_Y + 76, false, button -> changeZoom(-1)));

        updateButtons();

        updateLength();
        // The rebuilt slider starts at the left, so it is moved back to where the sheet was scrolled
        setSliderPos(sliderPosition);
    }

    // The button is disabled while recording, and its shortcuts follow it
    boolean isPreviewButtonActive() {
        return requireWidget(buttonPreview, "buttonPreview").active;
    }

    void previewButton() {
        if (!previewing) {
            startPreview();
        } else {
            silencePreview();
            stopPreview();
        }
    }

    void recordButton() {
        if (!recording && !preRecording) {
            startPreRecording();
        } else {
            stopRecording();
        }
    }

    void updateButtons() {
        boolean notRecording = !this.recording && !this.preRecording;
        boolean editable = !this.isSigned || this.selfSigned || this.generation > 1;
        boolean hideForHelp = helpOn;
        boolean hideForGlissando = glissandoMode;
        boolean showNormal = !hideForHelp && !hideForGlissando && !this.gettingSigned;
        var bpmDown = requireWidget(this.bpmDown, "bpmDown");
        var bpmUp = requireWidget(this.bpmUp, "bpmUp");
        var buttonPreview = requireWidget(this.buttonPreview, "buttonPreview");
        var buttonLockPrevIns = requireWidget(this.buttonLockPrevIns, "buttonLockPrevIns");
        var sliderSheetVolume = requireWidget(this.sliderSheetVolume, "sliderSheetVolume");
        var noteEditBox = requireWidget(this.noteEditBox, "noteEditBox");
        var markerEditBox = requireWidget(this.markerEditBox, "markerEditBox");
        var octaveDown = requireWidget(this.octaveDown, "octaveDown");
        var octaveUp = requireWidget(this.octaveUp, "octaveUp");
        var sliderTime = requireWidget(this.sliderTime, "sliderTime");
        var hlUp = requireWidget(this.hlUp, "hlUp");
        var hlDown = requireWidget(this.hlDown, "hlDown");
        var sliderNoteVolume = requireWidget(this.sliderNoteVolume, "sliderNoteVolume");
        var buttonBrushEffect = requireWidget(this.buttonBrushEffect, "buttonBrushEffect");
        var brushEffectBox = requireWidget(this.brushEffectBox, "brushEffectBox");
        var selectionEditBox = requireWidget(this.selectionEditBox, "selectionEditBox");
        var buttonHelp = requireWidget(this.buttonHelp, "buttonHelp");
        var buttonResetZoom = requireWidget(this.buttonResetZoom, "buttonResetZoom");
        var buttonZoomIn = requireWidget(this.buttonZoomIn, "buttonZoomIn");
        var buttonZoomOut = requireWidget(this.buttonZoomOut, "buttonZoomOut");
        var buttonControls = requireWidget(this.buttonControls, "buttonControls");
        var buttonHideNeighbors = requireWidget(this.buttonHideNeighbors, "buttonHideNeighbors");
        var buttonRecord = requireWidget(this.buttonRecord, "buttonRecord");

        if (!this.isSigned) {
            var buttonSign = requireWidget(this.buttonSign, "buttonSign");
            var buttonCancel = requireWidget(this.buttonCancel, "buttonCancel");
            var buttonFinalize = requireWidget(this.buttonFinalize, "buttonFinalize");
            buttonSign.setVisible(!this.gettingSigned);
            buttonSign.active = !this.helpOn && notRecording;
            buttonCancel.setVisible(this.gettingSigned);
            buttonFinalize.setVisible(this.gettingSigned);
            buttonFinalize.active = !this.noteTitle.isBlank();
        }
        bpmUp.setVisible(showNormal && editable);
        bpmDown.setVisible(bpmUp.isVisible());
        bpmUp.active = notRecording;
        bpmDown.active = bpmUp.active;
        buttonPreview.setVisible(showNormal);
        buttonPreview.active = notRecording;
        buttonLockPrevIns.setVisible(showNormal);
        buttonLockPrevIns.active = editable && notRecording;
        sliderSheetVolume.setVisible(showNormal);
        sliderSheetVolume.active = editable && notRecording;
        noteEditBox.setVisible(false);
        noteEditBox.active = false;
        markerEditBox.setVisible(false);
        markerEditBox.active = false;
        brushEffectBox.setVisible(false);
        brushEffectBox.active = false;
        selectionEditBox.setVisible(false);
        selectionEditBox.active = false;
        octaveDown.setVisible(showNormal);
        octaveUp.setVisible(showNormal);
        sliderTime.setVisible(showNormal);
        sliderTime.active = notRecording;
        hlUp.setVisible(showNormal && editable);
        hlUp.active = editable && notRecording;
        hlDown.setVisible(showNormal && editable);
        hlDown.active = editable && notRecording;
        sliderNoteVolume.setVisible(!hideForHelp && !hideForGlissando && !this.isSigned && !this.gettingSigned);
        sliderNoteVolume.active = sliderNoteVolume.isVisible() && notRecording;
        buttonBrushEffect.setVisible(sliderNoteVolume.isVisible());
        buttonBrushEffect.active = sliderNoteVolume.active;
        buttonHelp.setVisible(!this.isSigned && !this.gettingSigned && !helpOn);
        buttonHelp.active = buttonHelp.isVisible() && notRecording;
        buttonResetZoom.setVisible(buttonHelp.isVisible());
        buttonResetZoom.active = buttonResetZoom.isVisible() && notRecording && zoomLevel != 0;
        buttonZoomIn.setVisible(buttonResetZoom.isVisible());
        buttonZoomOut.setVisible(buttonResetZoom.isVisible());
        buttonZoomIn.active = buttonZoomIn.isVisible() && notRecording && zoomLevel < MAX_ZOOM_LEVEL;
        buttonZoomOut.active = buttonZoomOut.isVisible() && notRecording && zoomLevel > 0;
        buttonControls.setVisible(buttonHelp.isVisible());
        buttonControls.active = buttonControls.isVisible() && notRecording;
        buttonHideNeighbors.setVisible(showNormal && !this.neighborNotes.isEmpty());
        buttonHideNeighbors.active = notRecording;
        buttonRecord.setVisible(showNormal && !this.isSigned);
        buttonRecord.active = buttonRecord.isVisible() && (this.recording || this.preRecording || !this.previewing);
    }

    // Enters glissando placement with the source note already picked, awaiting its target points
    void startGlissandoFrom(NoteEvent source) {
        glissandoMode = true;
        glissandoSourceNote = source;
        glissandoPendingWaypoints = new ArrayList<>();
        glissandoPendingPositions = new ArrayList<>();
        updateButtons();
    }

    static byte glissandoInterval(NoteEvent source, int targetNote) {
        return (byte) Math.clamp(targetNote - source.note, -MAX_GLISSANDO_INTERVAL, MAX_GLISSANDO_INTERVAL);
    }

    boolean isEditBoxUnderMouse(double mouseX, double mouseY) {
        return (noteEditBox != null && noteEditBox.isVisible() && noteEditBox.isMouseOver(mouseX, mouseY))
                || (markerEditBox != null && markerEditBox.isVisible() && markerEditBox.isMouseOver(mouseX, mouseY))
                || (brushEffectBox != null && brushEffectBox.isVisible() && brushEffectBox.isMouseOver(mouseX, mouseY))
                || (selectionEditBox != null && selectionEditBox.isVisible() && selectionEditBox.isMouseOver(mouseX, mouseY));
    }

    // A note is selected when it lies wholly inside the selection's beats, and for a rectangle also inside its pitch range
    boolean isSelected(NoteEvent event) {
        return editCursor != editCursorEnd && event.time >= editCursor && event.endTime() <= editCursorEnd
                && (!rectSelection || (event.note >= rectSelectNoteBottom && event.note <= rectSelectNoteTop));
    }

    // Selected by the same rule as notes; a marker's end is exclusive
    boolean isSelected(VolumeMarker marker) {
        return editCursor != editCursorEnd && marker.startTime >= editCursor && marker.endTime <= editCursorEnd + 1
                && (!rectSelection || (marker.lowNote >= rectSelectNoteBottom && marker.highNote <= rectSelectNoteTop));
    }

    List<NoteEvent> selectedNotes() {
        List<NoteEvent> selected = new ArrayList<>();
        for (NoteEvent event : notes) {
            if (isSelected(event)) {
                selected.add(event);
            }
        }
        return selected;
    }

    // Where notes now share a beat and pitch only one stays, and a shifted note wins over one that was already there
    void removeStackedNotes(List<NoteEvent> shifted) {
        Set<NoteEvent> shiftedSet = Collections.newSetFromMap(new IdentityHashMap<>());
        shiftedSet.addAll(shifted);
        notes.sort(Comparator.comparingInt(NoteEvent::startTime).thenComparing(event -> !shiftedSet.contains(event)));
        NoteEvent.removeDuplicates(notes);
    }

    // Where markers now overlap only one stays, and a shifted marker wins over one that was already there
    void removeOverlappedMarkers(List<VolumeMarker> shifted) {
        List<VolumeMarker> kept = new ArrayList<>();
        for (VolumeMarker marker : shifted) {
            if (kept.stream().noneMatch(marker::overlaps)) {
                kept.add(marker);
            }
        }
        volumeMarkers.removeIf(marker -> !kept.contains(marker) && kept.stream().anyMatch(marker::overlaps));
    }

    // Puts the edit button above the selection's top right corner, and a rectangle's move handle above its top centre, inside the grid
    void layoutSelectionButtons() {
        var edit = requireWidget(buttonEditSelection, "buttonEditSelection");
        var move = requireWidget(buttonMoveSelection, "buttonMoveSelection");
        boolean show = !isSigned && !gettingSigned && !helpOn && !glissandoMode && editCursor != editCursorEnd;
        edit.setVisible(show);
        edit.active = show;
        move.setVisible(show && rectSelection);
        move.active = move.isVisible();
        if (!show) {
            return;
        }
        int size = SELECTION_BUTTON_SIZE;
        int gridLeft = noteImageLeftX + NOTE_REGION_LEFT;
        int gridRight = noteImageLeftX + NOTE_REGION_RIGHT;
        int gridTop = noteImageY + NOTE_REGION_TOP;
        // The same edges drawSelectionRect fills between
        int left = noteToPixelX(editCursor - sliderPosition) + 1;
        int right = noteToPixelX(editCursorEnd - sliderPosition) + 2;
        int top = rectSelection ? noteToPixelY(rectSelectNoteTop) : gridTop;
        int y = Math.clamp(top - size, gridTop, noteImageY + NOTE_REGION_BOTTOM - size);
        int editX = right - size;
        if (move.isVisible()) {
            // Leaves room right of the handle for the edit button, so the two never overlap
            int moveX = Math.clamp((left + right - size) / 2, gridLeft, gridRight - 2 * size - 1);
            move.setPosition(moveX, y);
            editX = Math.clamp(editX, moveX + size + 1, gridRight - size);
        } else {
            editX = Math.clamp(editX, gridLeft, gridRight - size);
        }
        edit.setPosition(editX, y);
    }

    boolean isOverSelectionMoveHandle(double mouseX, double mouseY) {
        return requireWidget(buttonMoveSelection, "buttonMoveSelection").isMouseOver(mouseX, mouseY);
    }

    // The sheet is not saved and closed while the controls screen is over it, only once that screen goes
    void openControls() {
        if (previewing) {
            silencePreview();
            stopPreview();
        }
        inputHandler.releaseHeldKeys();
        controlsOpen = true;
        minecraft.gui.setScreen(new MusicControlsScreen(this, () -> {
            controlsOpen = false;
            removed();
        }, Stream.concat(MusicControl.SHEET_CONTROLS.stream(), NoteKey.SHEET.stream()).toList()));
    }

    @Override
    public void added() {
        controlsOpen = false;
    }

    void toggleHelp() {
        helpOn = !helpOn;
        helpScrollOffset = 0;
        helpSearchFocused = false;
        updateButtons();
    }

    void changeZoom(int direction, int anchorX, int anchorY) {
        applyZoom(Math.clamp(zoomLevel + direction, 0, MAX_ZOOM_LEVEL), anchorX, anchorY);
    }

    void changeZoom(int direction) {
        changeZoom(direction, GRID_CENTER_X, GRID_CENTER_Y);
    }

    void resetZoom() {
        applyZoom(0, GRID_CENTER_X, GRID_CENTER_Y);
    }

    // Zooms around the grid position (anchorX, anchorY), keeping the beat and note under it in place.
    private void applyZoom(int newZoomLevel, int anchorX, int anchorY) {
        if (newZoomLevel == zoomLevel) return;

        int x = Math.clamp(anchorX, 0, NOTE_REGION_RIGHT - NOTE_REGION_LEFT);
        int y = Math.clamp(anchorY, 0, 143);
        int anchorBeat = sliderPosition + x / pixelsPerBeat();
        int anchorNote = noteFromPixelY(y);

        zoomLevel = newZoomLevel;
        setNoteRowOffset(anchorNote - IItemInstrument.MIN_NOTE - visibleNoteRows() + 1
                + Math.floorDiv(y * visibleNoteRows(), 144));
        updateLength(true);
        setSliderPos(anchorBeat - x / pixelsPerBeat());
        updateButtons();
    }

    int visibleNoteRows() {
        return 144 / pixelsPerBeat();
    }

    int visibleOctaves() {
        return Math.ceilDiv(hiddenOctaveRows() + visibleNoteRows(), 12);
    }

    int maxNoteRowOffset() {
        return IItemInstrument.TOTAL_NOTES - visibleNoteRows();
    }

    int noteRowOffset() {
        return noteRowOffset;
    }

    void setNoteRowOffset(int rows) {
        noteRowOffset = Math.clamp(rows, 0, maxNoteRowOffset());
    }

    int lowestVisibleNote() {
        return IItemInstrument.MIN_NOTE + noteRowOffset();
    }

    int firstVisibleOctave() {
        return noteRowOffset() / 12;
    }

    int hiddenOctaveRows() {
        return noteRowOffset() % 12;
    }

    int pixelsPerBeat() {
        return ZOOM_CELL_SIZES[zoomLevel];
    }

    int beatsInScreen() {
        return (NOTE_REGION_RIGHT - NOTE_REGION_LEFT + 1) / pixelsPerBeat();
    }

    int noteToPixelX(int relativeTime) {
        return noteImageLeftX + NOTE_REGION_LEFT + relativeTime * pixelsPerBeat();
    }

    int noteToPixelY(int note) {
        int row = visibleNoteRows() - 1 - note + lowestVisibleNote();
        return noteImageY + NOTE_REGION_TOP + Math.floorDiv(row * 144, visibleNoteRows());
    }

    int notePixelHeight(int note) {
        return noteToPixelY(note - 1) - noteToPixelY(note);
    }

    int noteCenterY(int note) {
        return noteToPixelY(note) + (notePixelHeight(note) - 1) / 2;
    }

    int noteFromPixelY(int relativeY) {
        int row = Math.min(visibleNoteRows() - 1, Math.max(0, Math.floorDiv(relativeY * visibleNoteRows(), 144)));
        return visibleNoteRows() - 1 - row + lowestVisibleNote();
    }

    int pixelFromBottomRows(int rows) {
        return noteImageY + NOTE_REGION_BOTTOM - Math.floorDiv(rows * 144, visibleNoteRows());
    }

    int octaveLowerRows(int index) {
        return Math.max(0, index * 12 - hiddenOctaveRows());
    }

    int octaveUpperRows(int index) {
        return Math.min((index + 1) * 12 - hiddenOctaveRows(), visibleNoteRows());
    }

    int octaveLabelY(int index) {
        int center = (pixelFromBottomRows(octaveLowerRows(index)) + pixelFromBottomRows(octaveUpperRows(index))) / 2 - 3;
        return Math.clamp(center, noteImageY + NOTE_REGION_TOP + 4, noteImageY + NOTE_REGION_BOTTOM - 13);
    }

    boolean isNoteVisible(int note) {
        int lowestNote = lowestVisibleNote();
        return note >= lowestNote && note < lowestNote + visibleNoteRows();
    }

    boolean handleHelpClick(int mouseX, int mouseY) {
        if (mouseX >= helpCloseX && mouseX < helpCloseX + 20
                && mouseY >= helpCloseY && mouseY < helpCloseY + 16) {
            helpOn = false;
            helpSearchFocused = false;
            updateButtons();
            return true;
        }
        if (mouseX >= helpSearchX && mouseX < helpSearchX + helpSearchW
                && mouseY >= helpSearchY && mouseY < helpSearchY + 15) {
            helpSearchFocused = true;
            return true;
        }
        for (int i = 0; i < HELP_SECTIONS.length; i++) {
            int tabY = helpTabY + 5 + i * 16;
            if (mouseX >= helpTabX[i] && mouseX < helpTabX[i] + helpTabW[i]
                    && mouseY >= tabY && mouseY < tabY + 15) {
                selectedHelpSection = i;
                helpScrollOffset = 0;
                helpSearchFocused = false;
                return true;
            }
        }
        // Click inside panel absorbs the click (keep help open)
        return mouseX >= helpPanelX && mouseX < helpPanelX + helpPanelW
                && mouseY >= helpPanelY && mouseY < helpPanelBottom;
    }

    /**
     * Called from the main game loop to update the screen.
     */
    @Override
    public void tick() {
        super.tick();
        ++this.tickCount;
        updateTextInputFocus();
    }

    // SDL only sends typed characters while text input is on, so input events update it rather than wait for a tick
    private void updateTextInputFocus() {
        if (minecraft.gui.screen() == this) {
            setTextInputFocused(helpOn ? helpSearchFocused : gettingSigned && !isSigned);
        }
    }

    private void setTextInputFocused(boolean focused) {
        if (focused != textInputFocused) {
            textInputFocused = focused;
            minecraft.onTextInputFocusChange(this, focused);
        }
    }

    @Override
    public boolean preeditUpdated(@Nullable PreeditEvent event) {
        if (!textInputFocused) {
            preeditOverlay = null;
            return super.preeditUpdated(event);
        }
        preeditOverlay = event == null ? null : new IMEPreeditOverlay(event, font, font.lineHeight + 1);
        return true;
    }

    private void extractPreedit(GuiGraphicsExtractor guiGraphics, int cursorX, int textY) {
        if (preeditOverlay != null) {
            preeditOverlay.updateInputPosition(cursorX, textY);
            guiGraphics.setPreeditOverlay(preeditOverlay);
        }
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void playMetronomeTick() {
        try {
            onlyCallOnClient(() -> () ->
                    ModClient.playNote(SoundEvents.TICK, editingPlayer.getX(), editingPlayer.getY(), editingPlayer.getZ(), SoundSource.PLAYERS, 1.0f, 0.975f + editingPlayer.level().getRandom().nextFloat() * 0.05f, (byte) -1));
        } catch (Exception e) {
            Mod.LOGGER.error("Exception in playMetronomeTick", e);
        }
    }

    @Nullable NoteSound playSound(NoteEvent event, int previewInstrument) {
        return playSound(event, previewInstrument, volume, volumeMarkers);
    }

    // Plays a single note so it can be heard while editing, its volume following the marker it lies under
    @Nullable NoteSound auditionNote(NoteEvent event) {
        NoteSound sound = playSound(event, previewInstrument);
        if (sound != null && event.length > 1) {
            for (VolumeMarker marker : volumeMarkers) {
                if (marker.fullyContains(event.time, event.length, event.note)) {
                    auditions.add(new Audition(new PreviewActiveSound(sound, event, marker, volume), System.currentTimeMillis()));
                    break;
                }
            }
        }
        return sound;
    }

    private void updateAuditions() {
        long now = System.currentTimeMillis();
        auditions.removeIf(audition -> {
            PreviewActiveSound active = audition.active();
            int beat = active.event().time + (int) ((now - audition.startMillis()) * bps / 1000);
            if (beat >= active.event().time + active.event().length || active.sound().isStopped()) {
                return true;
            }
            float markerVolume = active.marker().getVolumeAt((short) beat);
            if (markerVolume >= 0) {
                active.sound().setDynamicVolume(active.sheetVolume() * markerVolume);
            }
            return false;
        });
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private @Nullable NoteSound playSound(NoteEvent event, int previewInstrument, float sheetVolume, List<VolumeMarker> markers) {
        if (event.note < IItemInstrument.MIN_NOTE || event.note > IItemInstrument.MAX_NOTE) {
            Mod.LOGGER.warn("Note is invalid: {}", event.note);
            return null;
        }

        IItemInstrument.InsSound insSound;
        if (previewInstrument >= 0 && previewInstrument < Items.INSTRUMENTS.size()) {
            IItemInstrument ins = Items.INSTRUMENTS.get(previewInstrument);
            insSound = ins.getSound(event.note);
        } else {
            insSound = ((IItemInstrument) Items.HARP_MC).getSound(event.note);
        }
        if (insSound == null) {
            return null;
        }

        // Check if any volume marker fully contains this note
        float noteVolume = event.floatVolume();
        for (VolumeMarker marker : markers) {
            if (marker.fullyContains(event.time, event.length, event.note)) {
                noteVolume = marker.getVolumeAt(event.time);
                break;  // First matching marker wins
            }
        }
        final float effectiveVolume = noteVolume;

        NoteSound sound;
        try {
            sound = onlyCallOnClient(() -> () ->
                    ModClient.playNote(insSound.sound(), editingPlayer.getX(), editingPlayer.getY(), editingPlayer.getZ(),
                            sheetVolume * effectiveVolume, insSound.pitch(), beatsToTicks(event.length)));
        } catch (Exception e) {
            Mod.LOGGER.error("Error playing preview sound", e);
            return null;
        }

        if (sound != null) {
            sound.applyEffects(event, insSound.pitch(), beatsToTicks(event.length));
        }

        return sound;
    }

    private int beatsToTicks(int beats) {
        return Math.max(1, Math.round(beats * 20.0f / bps));
    }

    // The first note starting at or after time, found by time since notes can be added or removed while previewing
    private int firstNoteFrom(int time) {
        int lo = 0;
        int hi = notes.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (notes.get(mid).time < time) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private void playPreviewSound(int curStart, int curEnd) {
        for (int i = firstNoteFrom(curStart); i < notes.size() && notes.get(i).time < curEnd; i++) {
            NoteEvent event = notes.get(i);
            if (!recordingNotes.contains(event)) {
                trackPreviewSound(playSound(event, previewInstrument), event, volumeMarkers, volume);
            }
        }

        // Play neighbors too; hidden ones still advance, so showing them again resumes at the current beat
        for (int i = 0; i < neighborNotes.size(); i++) {
            ArrayList<NoteEvent> nn = neighborNotes.get(i);
            int next = neighborPreviewNextNoteIDs.get(i);
            if (next < 0) {
                continue;
            }
            int ins = neighborPrevInstruments.get(i);
            while (next < nn.size() && nn.get(next).time < curEnd) {
                NoteEvent n = nn.get(next);
                if (!neighborsHidden && n.time >= curStart) {
                    trackPreviewSound(playSound(n, ins, neighborVolumes.get(i), neighborMarkers.get(i)), n, neighborMarkers.get(i), neighborVolumes.get(i));
                }
                next++;
            }
            neighborPreviewNextNoteIDs.set(i, next);
        }
    }

    // Keeps the sound so stopping the preview can end it, and lets a sustained note under a marker follow its volume
    private void trackPreviewSound(@Nullable NoteSound sound, NoteEvent event, List<VolumeMarker> markers, float sheetVolume) {
        if (sound == null) {
            return;
        }
        SoundManager soundManager = Minecraft.getInstance().getSoundManager();
        previewSounds.removeIf(previewSound -> previewSound.isStopped() || !soundManager.isActive(previewSound));
        previewSounds.add(sound);
        if (event.length > 1) {
            for (VolumeMarker marker : markers) {
                if (marker.fullyContains(event.time, event.length, event.note)) {
                    previewActiveSounds.add(new PreviewActiveSound(sound, event, marker, sheetVolume));
                    break;
                }
            }
        }
    }

    // Stopping a preview by hand silences it, while one that reaches its end lets its last notes ring out
    private void silencePreview() {
        for (NoteSound sound : previewSounds) {
            if (!sound.isStopped()) {
                sound.stopSound();
            }
        }
    }

    private void drawSigning(GuiGraphicsExtractor guiGraphics) {
        int i = noteImageLeftX;
        int j = noteImageY;

        final int left = i + 100;
        final int top = j + 40;
        final int width = 120;
        final int height = 100;
        guiGraphics.fill(left, top, left + width, top + height, 0xFFFFFFFF);
        String titleStr = this.noteTitle;

        if (!this.isSigned) {
            if (this.tickCount / 6 % 2 == 0) {
                titleStr = titleStr + ChatFormatting.BLACK + "_";
            } else {
                titleStr = titleStr + ChatFormatting.GRAY + "_";
            }
        }
        String writeTitleStr = I18n.get("note.editTitle");
        int k = this.font.width(writeTitleStr);
        guiGraphics.text(font, writeTitleStr, (int) (left + (width - k) / 2.0f), top + 16, 0xFF000000, false);
        int l = this.font.width(titleStr);
        int titleX = (int) (left + (width - l) / 2.0f);
        guiGraphics.text(font, titleStr, titleX, top + 30, 0xFF000000, false);
        if (!helpOn) {
            extractPreedit(guiGraphics, titleX + font.width(noteTitle), top + 30);
        }
        String authorStr = I18n.get("note.byAuthor", this.editingPlayer.getName().getString());
        int i1 = this.font.width(authorStr);
        guiGraphics.text(font, ChatFormatting.DARK_GRAY + authorStr, (int) (left + (116 - i1) / 2.0f), top + 42, 0xFF000000, false);
        guiGraphics.textWithWordWrap(font, Component.translatable("note.finalizeWarning"), left + 10, top + 60, 116, 0xFF000000, false);
    }

    private void drawCursor(GuiGraphicsExtractor guiGraphics, int cursorX, int color) {
        if (inScreen(cursorX)) {
            int x = noteToPixelX(cursorX - sliderPosition);
            int y = noteImageY + NOTE_REGION_TOP;

            guiGraphics.fill(x + 1, y, x + 2, y + 144, color);
        }
    }

    public void midiControlCommand(MidiControl controlType) {
        // Playback only advances while the sheet is drawn, so the hidden sheet beneath the controls screen ignores the controller
        if (controlsOpen) {
            return;
        }
        boolean canEditCursor = !previewing && !recording && !preRecording;
        switch (controlType) {
            case BEGINNING -> {
                if (canEditCursor) {
                    editCursor = 0;
                    editCursorEnd = 0;
                    if (!inScreen(editCursor)) {
                        setSliderPos(editCursor);
                    }
                }
            }
            case END -> {
                if (canEditCursor) {
                    editCursor = Math.max(0, lengthBeats - 1);
                    editCursorEnd = editCursor;
                    if (!inScreen(editCursor)) {
                        setSliderPos(editCursor);
                    }
                }
            }
            case STOP -> {
                if (recording || preRecording) {
                    stopRecording();
                } else if (previewing) {
                    silencePreview();
                    stopPreview();
                }
            }
            case PREVIEW -> {
                if (isPreviewButtonActive()) {
                    previewButton();
                }
            }
            case RECORD -> {
                // Inactive while hidden, so a controller cannot record into a signed sheet
                if (requireWidget(buttonRecord, "buttonRecord").active) {
                    recordButton();
                }
            }
        }
    }

    private void extractSheetWidgets(GuiGraphicsExtractor guiGraphics) {
        super.extractRenderState(guiGraphics);
        requireWidget(this.buttonMoveSelection, "buttonMoveSelection").extractRenderState(guiGraphics);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor guiGraphics) {
        // Rendering is handled in render()
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics) {
        int mouseX = guiGraphics.mouseX();
        int mouseY = guiGraphics.mouseY();
        Matrix3x2fStack stack = guiGraphics.pose();
        renderMouseX = mouseX;
        renderMouseY = mouseY;
        updateAuditions();
        if (previewing || recording || preRecording) {
            long currentMillis = System.currentTimeMillis();

            long delta = currentMillis - lastMillis;
            lastMillis = currentMillis;
            cumMillis += delta;
            int currentBeat = (int) (cumMillis * bps) / 1000;
            if (preRecording) {
                if (currentBeat > oldPreRecordBeat) {
                    for (int i = 0; i < currentBeat - oldPreRecordBeat; i++) {
                        if (preRecordPlayTick) {
                            preRecordPlayTick = false;
                            playMetronomeTick();
                        } else {
                            preRecordPlayTick = true;
                        }
                    }
                    if ((currentBeat % 8 == 0 && cumMillis > 1500) || (currentBeat % 4 == 0 && cumMillis > 1950)) {
                        startRecording();
                    }
                    oldPreRecordBeat = currentBeat;
                }
            } else {
                // Previewing or recording
                int oldPreviewCursor = previewCursor;
                previewCursor = previewCursorStart + currentBeat;

                if (previewCursor > sliderPosition + beatsInScreen() - 12 && (lengthBeats > sliderPosition + beatsInScreen() || recording)) {
                    // Zoomed in, the grid can show fewer beats than the usual lead, which would leave the cursor off screen
                    setSliderPos(previewCursor - Math.min(24, beatsInScreen() / 2));
                }

                if (oldPreviewCursor != previewCursor) {
                    if (!recording && (previewCursor > lengthBeats || (editCursorEnd != editCursor && previewCursor > editCursorEnd + 1))) {
                        // A slow frame can cross the last notes and the end at once, so those notes still play
                        int previewEnd = editCursorEnd != editCursor ? Math.min(lengthBeats, editCursorEnd + 1) : lengthBeats;
                        if (oldPreviewCursor < previewEnd) {
                            playPreviewSound(oldPreviewCursor, previewEnd);
                        }
                        stopPreview();
                    } else {
                        previewStarted = true;
                        playPreviewSound(oldPreviewCursor, previewCursor);
                        // The frame played up to the beat before the cursor, which the volumes follow
                        updatePreviewActiveSounds(previewCursor - 1);
                    }

                    if (recording) {
                        for (NoteEvent note : recordingNotes) {
                            if (previewCursor - note.time > 1) {
                                int maxLength = Math.min(MAX_NOTE_LENGTH, MAX_LENGTH_BEATS - note.time);
                                note.length = (byte) Math.min(note.length + previewCursor - oldPreviewCursor, maxLength);
                            }
                        }
                        // Nothing can be recorded past the sheet's last beat
                        if (previewCursor >= MAX_LENGTH_BEATS) {
                            stopRecording();
                        }
                    }
                }
            }
        }

        guiGraphics.blit(GuiPipeline.TEXTURED, NOTE_GUI_LEFT_TEXTURE, noteImageLeftX, noteImageY + 7, NOTE_IMAGE_LEFT_TEX_X, NOTE_IMAGE_LEFT_TEX_Y, NOTE_IMAGE_LEFT_WIDTH, NOTE_IMAGE_LEFT_HEIGHT, 256, 256);
        guiGraphics.blit(GuiPipeline.TEXTURED, NOTE_GUI_TEXTURES, noteImageX, noteImageY, NOTE_IMAGE_TEX_X, NOTE_IMAGE_TEX_Y, NOTE_IMAGE_WIDTH, NOTE_IMAGE_HEIGHT, 256, 256);
        if (gettingSigned) {
            drawSigning(guiGraphics);
        } else if (!helpOn) {
            // Draw octave tints
            int x1 = noteImageLeftX + NOTE_REGION_LEFT;
            int x2 = noteImageLeftX + NOTE_REGION_RIGHT;
            if (zoomLevel > 0) {
                // Cover the texture's normal-zoom grid, including its ticks below the region, with the zoomed grid.
                guiGraphics.fill(x1, noteImageY + NOTE_REGION_TOP, x2, noteImageY + GRID_TICKS_BOTTOM, 0xFFFFF3DE);
                for (int x = x1; x < x2; x += pixelsPerBeat()) {
                    guiGraphics.fill(x, noteImageY + NOTE_REGION_TOP, x + 1, noteImageY + GRID_TICKS_BOTTOM, 0xFFCCBFA8);
                }
            }
            for (int i = 0; i < visibleOctaves(); i++) {
                int y1 = pixelFromBottomRows(octaveUpperRows(i));
                int y2 = pixelFromBottomRows(octaveLowerRows(i));
                guiGraphics.fill(x1, y1, x2, y2, OCTAVE_COLORS_TRANS[i + firstVisibleOctave()]);
            }

            // Draw octave lines
            for (int i = 0; i < visibleOctaves(); i++) {
                for (int j = 0; j < 6; j++) {
                    int row = i * 12 + j * 2 - hiddenOctaveRows();
                    if (row >= visibleNoteRows()) break;
                    if (row < 0) continue;
                    int y = noteCenterY(lowestVisibleNote() + row);
                    guiGraphics.fill(x1, y, x2 + 1, y + 1, OCTAVE_COLORS[i + firstVisibleOctave()]);
                }
            }

            // Draw octave names
            for (int i = 0; i < visibleOctaves(); i++) {
                final int x = x1 - 24;
                final int y = octaveLabelY(i);
                if (currentOctave == i + firstVisibleOctave()) {
                    // Prominent active octave indicator: 50% transparent border + filled background
                    int color = OCTAVE_COLORS[i + firstVisibleOctave()];
                    int halfAlpha = (color & 0x00FFFFFF) | 0x80000000; // 50% transparent
                    int bgColor = (color & 0x00FFFFFF) | 0x30000000;  // Light background fill
                    guiGraphics.fill(x - 11, y - 5, x + 11, y + 13, halfAlpha);        // Outer border
                    guiGraphics.fill(x - 10, y - 4, x + 10, y + 12, bgColor);          // Filled background
                    guiGraphics.fill(x - 10, y - 4, x + 10, y - 3, halfAlpha);         // Top edge
                    guiGraphics.fill(x - 10, y + 11, x + 10, y + 12, halfAlpha);       // Bottom edge
                    guiGraphics.fill(x - 10, y - 4, x - 9, y + 12, halfAlpha);         // Left edge
                    guiGraphics.fill(x + 9, y - 4, x + 10, y + 12, halfAlpha);         // Right edge
                    // Draw a small triangle/arrow indicator
                    guiGraphics.fill(x + 11, y + 1, x + 13, y + 7, halfAlpha);
                    guiGraphics.fill(x + 13, y + 2, x + 14, y + 6, halfAlpha);
                }
                guiGraphics.centeredText(font, OCTAVE_NAMES[i + firstVisibleOctave()], x, y, OCTAVE_COLORS[i + firstVisibleOctave()]);
            }

            // Draw measure lines
            if (highlightInterval > 1) {
                for (int i = sliderPosition; i < sliderPosition + beatsInScreen(); i++) {
                    int x = noteToPixelX(i - sliderPosition) + 1;
                    if (i % highlightInterval == 0) {
                        guiGraphics.fill(x, noteImageY + NOTE_REGION_TOP - 1, x + 1, noteImageY + NOTE_REGION_BOTTOM + 3, 0xFF88796A);
                    }
                }

                // Draw measure numbers
                stack.pushMatrix();
                stack.scale(0.5f, 0.5f);
                for (int i = sliderPosition; i < sliderPosition + beatsInScreen(); i++) {
                    if (i % highlightInterval == 0) {
                        final int x = noteToPixelX(i - sliderPosition);
                        final int y = noteImageY + NOTE_REGION_TOP - 5;
                        final String name = Integer.toString((i / highlightInterval) + 1);
                        final int w = font.width(name);
                        guiGraphics.text(font, name, (int) ((x - (w - 6.0f) / 4.0f) * 2.f), y * 2, 0xFF444400, false);
                    }
                }
                stack.popMatrix();
            }

            guiGraphics.text(font, "M:", noteImageLeftX + HL_BUT_X + 14, noteImageY + HL_BUT_Y + 2, 0xFF000000, false);
            guiGraphics.text(font, "" + (highlightInterval > 1 ? highlightInterval : "-"), noteImageLeftX + HL_BUT_X + 22, noteImageY + HL_BUT_Y + 2, 0xFF000000, false);

            guiGraphics.text(font, "Tempo", noteImageLeftX + BPM_BUT_X - 30, noteImageY + BPM_BUT_Y, 0xFF000000, false);
            guiGraphics.text(font, Integer.toString(bpm), noteImageLeftX + BPM_BUT_X - 30, noteImageY + BPM_BUT_Y + 10, 0xFF000000, false);
            drawCursor(guiGraphics, editCursor, 0xFFAA2222);
            if (!this.isSigned) {
                if (editCursor != editCursorEnd) {
                    drawCursor(guiGraphics, editCursorEnd, 0xFFAA2222);
                    drawSelectionRect(guiGraphics);
                }
            } else {
                int k = this.font.width(noteTitle);
                guiGraphics.text(font, noteTitle, (int) (noteImageLeftX + (NOTE_IMAGE_WIDTH + NOTE_IMAGE_LEFT_WIDTH - k) / 2.0f), noteImageY + 14, 0xFF990000, false);

                if (this.selfSigned) {
                    drawCursor(guiGraphics, editCursor, 0xFFAA2222);

                    if (editCursor != editCursorEnd) {
                        drawCursor(guiGraphics, editCursorEnd, 0xFFAA2222);
                        drawSelectionRect(guiGraphics);
                    }
                }
            }

            // Drawn over the selection's tint, like the notes, so a selected marker's outline keeps its colour
            for (VolumeMarker marker : volumeMarkers) {
                drawVolumeMarker(guiGraphics, marker, false);
            }
            if (currentlyAddedMarker != null) {
                drawVolumeMarker(guiGraphics, currentlyAddedMarker, true);
            }

            // Neighbor notes
            if (!neighborsHidden) {
                for (ArrayList<NoteEvent> nn : neighborNotes) {
                    for (NoteEvent event : nn) {
                        drawNote(guiGraphics, event, true);
                    }
                }
            }

            // The notes
            for (NoteEvent note : notes) {
                drawNote(guiGraphics, note, false);
            }
        }
        if (previewStarted) {
            int i = previewCursor - 1;

            drawCursor(guiGraphics, i, 0xFFAA8822);
        }

        layoutSelectionButtons();
        // Widgets under an open edit box must not show hover, since clicks there go to the box.
        if (isEditBoxUnderMouse(mouseX, mouseY)) {
            guiGraphics.extractWithoutMouse(() -> extractSheetWidgets(guiGraphics));
        } else {
            extractSheetWidgets(guiGraphics);
        }
        requireWidget(this.noteEditBox, "noteEditBox").extractRenderState(guiGraphics);
        requireWidget(this.markerEditBox, "markerEditBox").extractRenderState(guiGraphics);
        requireWidget(this.brushEffectBox, "brushEffectBox").extractRenderState(guiGraphics);
        requireWidget(this.selectionEditBox, "selectionEditBox").extractRenderState(guiGraphics);

        if (!helpOn && requireWidget(this.buttonHelp, "buttonHelp").isHovered()) {
            guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.helpTooltip"), mouseX, mouseY);
        }

        if (helpOn) {
            int panelW = 420;
            helpPanelX = (this.width - panelW) / 2;
            helpPanelY = 5;
            helpPanelBottom = this.height - 5;
            helpPanelW = panelW;
            guiGraphics.fill(helpPanelX, helpPanelY, helpPanelX + panelW, helpPanelBottom, 0xF0222222);
            guiGraphics.fill(helpPanelX, helpPanelY, helpPanelX + panelW, helpPanelY + 1, 0xFF777777);
            guiGraphics.fill(helpPanelX, helpPanelBottom - 1, helpPanelX + panelW, helpPanelBottom, 0xFF111111);
            guiGraphics.fill(helpPanelX, helpPanelY, helpPanelX + 1, helpPanelBottom, 0xFF777777);
            guiGraphics.fill(helpPanelX + panelW - 1, helpPanelY, helpPanelX + panelW, helpPanelBottom, 0xFF111111);

            guiGraphics.text(font, "§l" + I18n.get("note.helpTitle"), helpPanelX + 10, helpPanelY + 6, 0xFFFFCC00, false);
            int searchX = helpPanelX + 176;
            int searchY = helpPanelY + 4;
            int searchW = panelW - 216;
            helpSearchX = searchX;
            helpSearchY = searchY;
            helpSearchW = searchW;
            guiGraphics.fill(searchX, searchY, searchX + searchW, searchY + 15, 0xFF111111);
            guiGraphics.fill(searchX, searchY, searchX + searchW, searchY + 1, 0xFF777777);
            String searchLabel = helpSearch.isEmpty() ? I18n.get("note.searchSection") : helpSearch;
            guiGraphics.text(font, searchLabel, searchX + 4, searchY + 4,
                    helpSearch.isEmpty() ? 0xFF888888 : 0xFFFFFFFF, false);
            if (helpSearchFocused && (tickCount / 6) % 2 == 0) {
                int cursorX = searchX + 4 + font.width(helpSearch);
                if (cursorX < searchX + searchW - 3) {
                    guiGraphics.fill(cursorX, searchY + 3, cursorX + 1, searchY + 13, 0xFFFFFFFF);
                }
            }
            if (helpSearchFocused) {
                extractPreedit(guiGraphics, searchX + 4 + font.width(helpSearch), searchY + 4);
            }
            helpCloseX = helpPanelX + panelW - 25;
            helpCloseY = helpPanelY + 4;
            int closeBackground = (mouseX >= helpCloseX && mouseX < helpCloseX + 20
                    && mouseY >= helpCloseY && mouseY < helpCloseY + 16) ? 0xFF666666 : 0xFF444444;
            guiGraphics.fill(helpCloseX, helpCloseY, helpCloseX + 20, helpCloseY + 16, closeBackground);
            guiGraphics.fill(helpCloseX, helpCloseY, helpCloseX + 20, helpCloseY + 1, 0xFF777777);
            guiGraphics.fill(helpCloseX, helpCloseY + 15, helpCloseX + 20, helpCloseY + 16, 0xFF111111);
            guiGraphics.centeredText(font, "X", helpCloseX + 10, helpCloseY + 4, 0xFFFFFFFF);

            helpTabY = helpPanelY + 25;
            int sidebarW = 105;
            guiGraphics.fill(helpPanelX + 2, helpTabY, helpPanelX + sidebarW, helpPanelBottom - 2, 0xFF181818);
            guiGraphics.fill(helpPanelX + sidebarW, helpTabY, helpPanelX + sidebarW + 1, helpPanelBottom - 2, 0xFF555555);
            int tabX = helpPanelX + 7;
            int tabY = helpTabY + 7;
            for (int i = 0; i < HELP_SECTIONS.length; i++) {
                String tabLabel = I18n.get(HELP_SECTIONS[i][0]);
                helpTabX[i] = helpPanelX + 3;
                helpTabW[i] = sidebarW - 5;
                if (i == selectedHelpSection) {
                    guiGraphics.fill(helpTabX[i], tabY - 2, helpTabX[i] + helpTabW[i], tabY + 10, 0xFF514525);
                }
                guiGraphics.text(font, tabLabel, tabX, tabY,
                        i == selectedHelpSection ? 0xFFFFCC00 : 0xFFBBBBBB, false);
                tabY += 16;
            }

            int helpContentTop = helpTabY + 7;
            int helpContentBottomY = helpPanelBottom - 2;
            int contentX = helpPanelX + sidebarW + 12;
            int lineH = 10;
            int scrollAreaH = helpContentBottomY - helpContentTop - 4;
            String query = helpSearch.toLowerCase(Locale.ROOT);
            boolean[] sectionHasMatches = new boolean[HELP_SECTIONS.length];
            int matchingEntries = 0;
            for (int s = 0; s < HELP_SECTIONS.length; s++) {
                String[] section = HELP_SECTIONS[s];
                for (int i = 1; i < section.length; i += 2) {
                    if (query.isEmpty() && s != selectedHelpSection) {
                        continue;
                    }
                    if (query.isEmpty() || (helpKeyText(section[i]) + " " + I18n.get(section[i + 1])).toLowerCase(Locale.ROOT).contains(query)) {
                        sectionHasMatches[s] = true;
                        matchingEntries++;
                    }
                }
            }
            int sectionCount = 0;
            for (boolean hasMatches : sectionHasMatches) {
                if (hasMatches) {
                    sectionCount++;
                }
            }
            int contentHeight = sectionCount * 20 + matchingEntries * (lineH + 7);
            int maxScroll = Math.max(0, contentHeight - scrollAreaH);
            helpScrollOffset = Math.clamp(helpScrollOffset, 0, maxScroll);
            guiGraphics.enableScissor(helpPanelX + sidebarW + 2, helpContentTop, helpPanelX + panelW - 5, helpContentBottomY);
            int cy = helpContentTop + 2 - helpScrollOffset;
            for (int s = 0; s < HELP_SECTIONS.length; s++) {
                if (!sectionHasMatches[s]) {
                    continue;
                }
                String[] section = HELP_SECTIONS[s];
                guiGraphics.text(font, "§l" + I18n.get(section[0]), contentX, cy, 0xFFFFCC00, false);
                cy += 18;
                for (int i = 1; i < section.length; i += 2) {
                    String key = helpKeyText(section[i]);
                    String desc = I18n.get(section[i + 1]);
                    if (!query.isEmpty() && !(key + " " + desc).toLowerCase(Locale.ROOT).contains(query)) continue;
                    drawHelpLine(guiGraphics, contentX, cy, key, desc);
                    cy += lineH + 7;
                }
                cy += 2;
            }
            guiGraphics.disableScissor();
            if (contentHeight > scrollAreaH) {
                int sbX = helpPanelX + panelW - 5;
                float frac = (float) helpScrollOffset / Math.max(1, contentHeight - scrollAreaH);
                int thumbH = Math.max(8, scrollAreaH * scrollAreaH / contentHeight);
                int thumbY = helpContentTop + (int) ((scrollAreaH - thumbH) * frac);
                guiGraphics.fill(sbX, helpContentTop, sbX + 3, helpContentBottomY, 0xFF333333);
                guiGraphics.fill(sbX, thumbY, sbX + 3, thumbY + thumbH, 0xFF888888);
            }
        } else {
            if (requireWidget(this.buttonHideNeighbors, "buttonHideNeighbors").isHovered()) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.toggleTooltip"), mouseX, mouseY);
            } else if (requireWidget(this.buttonLockPrevIns, "buttonLockPrevIns").isHovered()) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.lockTooltip"), mouseX, mouseY);
            } else if (requireWidget(this.buttonPreview, "buttonPreview").isHovered()) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.previewTooltip"), mouseX, mouseY);
            } else if (requireWidget(this.buttonRecord, "buttonRecord").isHovered()) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.recordTooltip"), mouseX, mouseY);
            } else if (requireWidget(this.bpmDown, "bpmDown").isHovered() || requireWidget(this.bpmUp, "bpmUp").isHovered()) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.tempoTooltip"), mouseX, mouseY);
            } else if (requireWidget(this.hlDown, "hlDown").isHovered() || requireWidget(this.hlUp, "hlUp").isHovered()) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.measureTooltip"), mouseX, mouseY);
            } else if (requireWidget(this.sliderSheetVolume, "sliderSheetVolume").isHovered()) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.sheetVolumeTooltip"), mouseX, mouseY);
            } else if (requireWidget(this.sliderNoteVolume, "sliderNoteVolume").isHovered()) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.noteVolumeTooltip"), mouseX, mouseY);
            } else if (requireWidget(this.buttonBrushEffect, "buttonBrushEffect").isHovered()) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.brushEffectTooltip"), mouseX, mouseY);
            } else if (isShownAndHovered(requireWidget(this.buttonEditSelection, "buttonEditSelection"))) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.selectionEdit.tooltip"), mouseX, mouseY);
            } else if (isShownAndHovered(requireWidget(this.buttonMoveSelection, "buttonMoveSelection"))) {
                guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.selectionMove.tooltip"), mouseX, mouseY);
            }
        }

        // Glissando mode header swap - replace control bar with glissando indicator
        if (glissandoMode) {
            String modeText;
            if (glissandoSourceNote == null) {
                modeText = I18n.get("note.glissando.start");
            } else if (glissandoPendingWaypoints == null || glissandoPendingWaypoints.isEmpty()) {
                modeText = I18n.get("note.glissando.target");
            } else {
                modeText = I18n.get("note.glissando.points", glissandoPendingWaypoints.size());
            }

            // Draw glissando bar with text wrapping and centering
            int barLeft = noteImageLeftX + 45;
            int barRight = noteImageLeftX + NOTE_IMAGE_WIDTH + NOTE_IMAGE_LEFT_WIDTH - 20;
            int maxBarWidth = barRight - barLeft;
            int barTop = noteImageY + 7;

            // Wrap text to two lines if needed
            String[] textLines = wrapGlissandoText(modeText, maxBarWidth - 8);
            int barHeight = textLines.length == 1 ? 18 : 28;  // 28px for two lines
            int barBottom = barTop + barHeight;

            // Background and borders
            guiGraphics.fill(barLeft, barTop, barRight, barBottom, 0xEE1144AA);
            guiGraphics.fill(barLeft, barTop, barRight, barTop + 1, 0xFF7733FF);
            guiGraphics.fill(barLeft, barBottom - 1, barRight, barBottom, 0xFF0033AA);
            guiGraphics.fill(barLeft, barTop, barLeft + 1, barBottom, 0xFF4433BB);
            guiGraphics.fill(barRight - 1, barTop, barRight, barBottom, 0xFF4433BB);

            // Centered text - supports single or double line
            if (textLines.length == 1) {
                int textWidth = font.width(textLines[0]);
                int textX = barLeft + (maxBarWidth - textWidth) / 2;
                int textY = barTop + (barHeight - 8) / 2 + 1;
                guiGraphics.text(font, textLines[0], textX, textY, 0xFFFFFFFF, true);
            } else {
                // Two lines: center each vertically with spacing
                int line1Width = font.width(textLines[0]);
                int line2Width = font.width(textLines[1]);
                int textX1 = barLeft + (maxBarWidth - line1Width) / 2;
                int textX2 = barLeft + (maxBarWidth - line2Width) / 2;
                int textY1 = barTop + 3;
                int textY2 = barTop + 12;
                guiGraphics.text(font, textLines[0], textX1, textY1, 0xFFFFFFFF, true);
                guiGraphics.text(font, textLines[1], textX2, textY2, 0xFFFFFFFF, true);
            }
        }
    }

    private String[] wrapGlissandoText(String text, int maxWidth) {
        // Check if text fits in one line
        if (font.width(text) <= maxWidth) {
            return new String[]{text};
        }

        // Split by spaces and find the best break point
        List<String> words = splitByLiteralSpace(text);
        StringBuilder line1 = new StringBuilder();
        StringBuilder line2 = new StringBuilder();
        boolean firstLine = true;

        for (String word : words) {
            String testLine = (firstLine ? line1 : line2).toString();
            if (!testLine.isEmpty()) {
                testLine += " ";
            }
            testLine += word;

            if (font.width(testLine) <= maxWidth) {
                // Word fits on current line
                if (firstLine) {
                    if (!line1.isEmpty()) line1.append(" ");
                    line1.append(word);
                } else {
                    if (!line2.isEmpty()) line2.append(" ");
                    line2.append(word);
                }
            } else if (firstLine && !line1.isEmpty()) {
                // Start second line
                firstLine = false;
                line2.append(word);
            } else {
                // Word is too long, force it to the current line anyway
                if (firstLine) {
                    line1.append(word);
                } else {
                    if (!line2.isEmpty()) line2.append(" ");
                    line2.append(word);
                }
            }
        }

        if (line2.isEmpty()) {
            return new String[]{line1.toString()};
        }
        return new String[]{line1.toString(), line2.toString()};
    }

    private static List<String> splitByLiteralSpace(String text) {
        ArrayList<String> parts = new ArrayList<>();
        int start = 0;
        while (start <= text.length()) {
            int next = text.indexOf(' ', start);
            if (next < 0) {
                parts.add(text.substring(start));
                break;
            }
            parts.add(text.substring(start, next));
            start = next + 1;
        }
        while (!parts.isEmpty() && parts.getLast().isEmpty()) {
            parts.removeLast();
        }
        if (parts.isEmpty()) {
            parts.add("");
        }
        return parts;
    }

    // The keys of rebindable controls show their current bindings
    private static String helpKeyText(String key) {
        return switch (key) {
            case "note.helpMouse1a", "note.helpMouse2a" -> MusicControl.names(true, MusicControl.EDIT_NOTES);
            case "note.helpMouse3a" -> MusicControl.names(true, MusicControl.RECT_SELECT);
            case "note.helpMouse4a", "note.helpFx4a" -> MusicControl.names(true, MusicControl.PAN);
            case "note.helpMouse5a" -> MusicControl.names(false, MusicControl.EDIT_NOTES);
            case "note.helpMouse6a" -> MusicControl.names(false, MusicControl.COPY_NOTE);
            case "note.helpMouse7a" -> MusicControl.names(false, MusicControl.RECT_SELECT);
            case "note.helpMouse8a" -> MusicControl.names(false, MusicControl.RANGE_SELECT);
            case "note.helpNav3a" -> MusicControl.names(false, MusicControl.CURSOR_LEFT, MusicControl.CURSOR_RIGHT);
            case "note.helpNav4a", "note.helpEdit11a" ->
                    MusicControl.names(false, MusicControl.OCTAVE_DOWN, MusicControl.OCTAVE_UP);
            case "note.helpNav7a" -> MusicControl.names(false, MusicControl.PAN);
            case "note.helpPlay1a" -> MusicControl.names(false, MusicControl.PREVIEW);
            case "note.helpPlay2a" -> MusicControl.names(false, MusicControl.RECORD);
            case "note.helpPlay3a" -> noteKeysText();
            case "note.helpMisc1a" -> MusicControl.names(false, MusicControl.HELP, MusicControl.HELP_ALT);
            case "note.helpEdit1a" -> MusicControl.names(false, MusicControl.INSERT_SPACE);
            case "note.helpEdit2a" -> MusicControl.names(false, MusicControl.DELETE);
            case "note.helpEdit3a" -> MusicControl.names(false, MusicControl.BACKSPACE);
            case "note.helpEdit5a" -> MusicControl.names(false, MusicControl.SELECT_ALL);
            case "note.helpEdit6a" -> MusicControl.names(false, MusicControl.COPY);
            case "note.helpEdit7a" -> MusicControl.names(false, MusicControl.PASTE);
            case "note.helpEdit8a" -> MusicControl.names(false, MusicControl.PASTE_OVERLAY);
            case "note.helpEdit9a" -> MusicControl.names(false, MusicControl.UNDO);
            case "note.helpEdit12a" -> MusicControl.names(false, MusicControl.SEMITONE_DOWN, MusicControl.SEMITONE_UP);
            case "note.helpEdit13a" -> MusicControl.names(false, MusicControl.REDO, MusicControl.REDO_ALT);
            case "note.helpFx1a" -> MusicControl.names(false, MusicControl.CRESCENDO);
            case "note.helpFx2a" -> MusicControl.names(false, MusicControl.DECRESCENDO);
            case "note.helpFx3a" -> MusicControl.names(false, MusicControl.GLISSANDO);
            default -> I18n.get(key);
        };
    }

    // The default note keys read as a range, and rebound ones are each listed so the help shows and finds them
    private static String noteKeysText() {
        if (NoteKey.SHEET.stream().allMatch(key -> key.binding().equals(key.defaultBinding()))) {
            return NoteKey.SHEET.getFirst().binding().displayName(false).getString() + "-" + NoteKey.SHEET.getLast().binding().displayName(false).getString();
        }
        return NoteKey.SHEET.stream().map(NoteKey::binding).filter(binding -> !binding.isUnbound())
                .map(binding -> binding.displayName(false).getString()).collect(Collectors.joining(" "));
    }

    private void drawHelpLine(GuiGraphicsExtractor guiGraphics, int x, int y, String key, String desc) {
        guiGraphics.text(font, key + ": ", x, y, 0xFFDDDD44, false);
        guiGraphics.text(font, desc, x + font.width(key + ": "), y, 0xFFCCCCCC, false);
    }

    boolean handleHelpCharacter(int codePoint) {
        if (helpOn && helpSearchFocused && StringUtil.isAllowedChatCharacter(codePoint) && helpSearch.length() + Character.charCount(codePoint) <= 32) {
            helpSearch += Character.toString(codePoint);
            helpScrollOffset = 0;
            return true;
        }
        return false;
    }

    private void drawSelectionRect(GuiGraphicsExtractor guiGraphics) {
        if (inScreen(editCursor) || inScreen(editCursorEnd) || (editCursor < sliderPosition && editCursorEnd >= sliderPosition + beatsInScreen())) {
            final int selectionColor = 0x882222AA;
            int timeDrawBeginning = Math.max(editCursor - sliderPosition, 0);
            int timeDrawEnd = Math.clamp((long) editCursorEnd - sliderPosition, 0, beatsInScreen());

            int x1 = noteToPixelX(timeDrawBeginning);
            int x2 = noteToPixelX(timeDrawEnd);
            int y1;
            int y2;
            if (rectSelection) {
                // Rectangular selection: only cover the selected note range
                y1 = noteToPixelY(rectSelectNoteTop);
                y2 = noteToPixelY(rectSelectNoteBottom) + notePixelHeight(rectSelectNoteBottom);
                // Clamp to note region bounds
                y1 = Math.max(y1, noteImageY + NOTE_REGION_TOP);
                y2 = Math.min(y2, noteImageY + NOTE_REGION_BOTTOM);
                if (y2 <= y1) {
                    // Every selected pitch is scrolled out of view
                    return;
                }
            } else {
                y1 = noteImageY + NOTE_REGION_TOP;
                y2 = noteImageY + NOTE_REGION_BOTTOM;
            }

            guiGraphics.fill(x1 + 1, y1, x2 + 2, y2, selectionColor);
        }
    }

    private boolean inScreen(int time) {
        return time >= sliderPosition && time < sliderPosition + beatsInScreen();
    }

    // Note body colour by volume, without alpha: green when quiet, through yellow, to red when loud
    static int noteFillRgb(byte volume) {
        int red = volume >= 64 ? 255 : volume * 4;
        int green = volume < 64 ? 255 : 255 - (volume - 64) * 4;
        return red << 16 | green << 8;
    }

    private void drawNote(GuiGraphicsExtractor guiGraphics, NoteEvent event, boolean isNeighbor) {
        boolean noteOverlapsScreen = event.time < sliderPosition + beatsInScreen()
                && event.time + event.length > sliderPosition;
        if (noteOverlapsScreen) {
            int timeDrawBeginning = Math.max(event.time - sliderPosition, 0);
            int timeDrawEnd = Math.min(event.time - sliderPosition + event.length, beatsInScreen());

            int xBegin = noteToPixelX(timeDrawBeginning);
            int xEnd = noteToPixelX(timeDrawEnd);
            if (xBegin == xEnd) {
                return;
            }
            int xFillBegin = timeDrawBeginning == event.time - sliderPosition ? xBegin + 1 : xBegin;
            int xFillEnd = timeDrawEnd == event.time - sliderPosition + event.length ? xEnd - 1 : xEnd;
            // Unclipped extent, so glissando shapes stay anchored to the whole note when it is scrolled partly off-screen
            int noteStartX = noteToPixelX(event.time - sliderPosition);
            int noteEndX = noteToPixelX(event.time - sliderPosition + event.length);

            boolean noteVisible = isNoteVisible(event.note);
            int y = noteToPixelY(event.note);
            int noteHeight = notePixelHeight(event.note);
            if (noteVisible) {
                final int outlineRgb = !isNeighbor && isSelected(event) ? SELECTED_OUTLINE_RGB : 0;
                final int outlineColor = ((event == currentlyAddedNote || isNeighbor) ? 0x77000000 : 0xFF000000) | outlineRgb;
                final int fillColor = ((event == currentlyAddedNote || isNeighbor) ? 0x77000000 : 0xFF000000) | noteFillRgb(event.volume);

                guiGraphics.fill(xBegin, y, xEnd, y + noteHeight, outlineColor);
                guiGraphics.fill(xFillBegin, y + 1, xFillEnd, y + noteHeight - 1, fillColor);
            }

            // Draw glissando indicator (lines showing pitch path through waypoints)
            if (!isNeighbor && event.hasGlissando()) {
                byte[] wps = event.getEffectiveWaypoints();
                byte[] positions = event.getEffectivePositions();
                if (wps != null && wps.length > 0) {
                    int notePixelWidth = noteEndX - noteStartX;
                    int numSegments = wps.length;
                    int startY = noteCenterY(event.note);
                    int prevSegY = startY;
                    enableNoteRegionScissor(guiGraphics);
                    for (int seg = 0; seg < numSegments; seg++) {
                        int targetY = noteCenterY(event.note + wps[seg]);
                        // Calculate x range for this segment
                        int segStartX;
                        int segEndX;
                        if (positions != null && positions.length == numSegments) {
                            segStartX = noteStartX + (seg == 0 ? 0 : (positions[seg - 1] & 0xFF) * notePixelWidth / 100);
                            segEndX = noteStartX + (positions[seg] & 0xFF) * notePixelWidth / 100;
                        } else {
                            segStartX = noteStartX + (seg * notePixelWidth) / numSegments;
                            segEndX = noteStartX + ((seg + 1) * notePixelWidth) / numSegments;
                        }
                        int segWidth = segEndX - segStartX;
                        if (segWidth < 1) segWidth = 1;
                        // Draw line from previous pitch to this waypoint's pitch
                        int fromY = seg == 0 ? startY : prevSegY;
                        int dy = targetY - fromY;
                        for (int step = 0; step < segWidth; step++) {
                            int px = segStartX + step;
                            int py = fromY + (step * dy) / segWidth;
                            guiGraphics.fill(px, py, px + 1, py + 1, 0xFF4488FF);
                        }
                        prevSegY = targetY;
                    }
                    guiGraphics.disableScissor();
                }
            }

            // Draw a compact waveform so vibrato notes are visible on the sheet.
            if (noteVisible && !isNeighbor && event.hasVibrato()) {
                int waveCenterY = noteCenterY(event.note);
                for (int px = xFillBegin; px < xFillEnd; px++) {
                    int waveIndex = ((px - xBegin) / 2) & 3;
                    int py = waveCenterY + VIBRATO_WAVE[waveIndex];
                    guiGraphics.fill(px, py, px + 1, py + 1, VIBRATO_WAVE_COLOR);
                }
            }

            // Draw pending waypoints preview during glissando placement, including the live cursor waypoint.
            if (glissandoMode && event == glissandoSourceNote) {
                drawPendingGlissandoPreview(guiGraphics, event, noteStartX, noteEndX);
            }

            // Highlight source note in glissando mode
            if (noteVisible && glissandoMode && event == glissandoSourceNote) {
                guiGraphics.fill(xBegin - 1, y - 1, xEnd + 1, y + noteHeight + 1, 0x664488FF);
            }
        }
    }

    private void enableNoteRegionScissor(GuiGraphicsExtractor guiGraphics) {
        int top = noteImageY + NOTE_REGION_TOP;
        guiGraphics.enableScissor(noteToPixelX(0), top, noteToPixelX(beatsInScreen()), top + 144);
    }

    private void drawVolumeMarker(GuiGraphicsExtractor guiGraphics, VolumeMarker marker, boolean isBeingAdded) {
        // Check if any part of the marker is visible in the current octave range
        // Check if marker is visible horizontally and vertically
        boolean verticallyVisible = isNoteVisible(marker.lowNote) || isNoteVisible(marker.highNote)
                || (marker.lowNote < lowestVisibleNote()
                && marker.highNote >= lowestVisibleNote() + visibleNoteRows() - 1);
        boolean horizontallyVisible = marker.startTime < sliderPosition + beatsInScreen()
                && marker.endTime > sliderPosition;

        if (!verticallyVisible || !horizontallyVisible) {
            return;
        }

        // Calculate horizontal bounds
        int timeDrawBeginning = Math.max(marker.startTime - sliderPosition, 0);
        int timeDrawEnd = Math.min(marker.endTime - sliderPosition, beatsInScreen());

        int xBegin = noteToPixelX(timeDrawBeginning);
        int xEnd = noteToPixelX(timeDrawEnd);

        if (xBegin >= xEnd) {
            return;
        }

        // Calculate vertical bounds (clipped to visible octave range)
        int visibleLowNote = Math.max(marker.lowNote, (byte) lowestVisibleNote());
        int visibleHighNote = Math.min(marker.highNote, (byte) (lowestVisibleNote() + visibleNoteRows() - 1));

        int yTop = noteToPixelY(visibleHighNote);
        int yBottom = noteToPixelY(visibleLowNote) + notePixelHeight(visibleLowNote);

        // Choose color based on crescendo (red) or decrescendo (green)
        // Use semi-transparent colors so notes are still visible
        int alpha = isBeingAdded ? 0x66 : 0x55;
        int color;
        if (marker.isCrescendo()) {
            // Red for crescendo (getting louder)
            color = (alpha << 24) | 0xFF4444;
        } else {
            // Green for decrescendo (getting softer)
            color = (alpha << 24) | 0x44FF44;
        }

        guiGraphics.fill(xBegin, yTop, xEnd, yBottom, color);

        // Draw a thin border to make the marker more visible
        int borderAlpha = isBeingAdded ? 0xAA : 0x88;
        int borderColor = marker.isCrescendo() ? ((borderAlpha << 24) | 0xAA2222) : ((borderAlpha << 24) | 0x22AA22);
        if (!isBeingAdded && isSelected(marker)) {
            borderColor = 0xFF000000 | SELECTED_OUTLINE_RGB;
        }

        // Top and bottom borders
        guiGraphics.fill(xBegin, yTop, xEnd, yTop + 1, borderColor);
        guiGraphics.fill(xBegin, yBottom - 1, xEnd, yBottom, borderColor);

        // Left and right borders (only if visible)
        if (timeDrawBeginning == marker.startTime - sliderPosition) {
            guiGraphics.fill(xBegin, yTop, xBegin + 1, yBottom, borderColor);
        }
        if (timeDrawEnd == marker.endTime - sliderPosition) {
            guiGraphics.fill(xEnd - 1, yTop, xEnd, yBottom, borderColor);
        }
    }

    private void drawPendingGlissandoPreview(GuiGraphicsExtractor guiGraphics, NoteEvent event, int noteStartX, int noteEndX) {
        int noteLength = event.length & 0xFF;
        if (noteLength <= 0) {
            return;
        }

        ArrayList<Byte> previewWaypoints = glissandoPendingWaypoints == null
                ? new ArrayList<>()
                : new ArrayList<>(glissandoPendingWaypoints);
        ArrayList<Byte> previewPositions = glissandoPendingPositions == null
                ? new ArrayList<>()
                : new ArrayList<>(glissandoPendingPositions);
        if (previewPositions.size() != previewWaypoints.size()) {
            previewWaypoints.clear();
            previewPositions.clear();
        }

        int hoverIndex = -1;
        GlissandoPreviewPoint hoverPoint = getHoveredGlissandoPreviewPoint(event);
        if (hoverPoint != null) {
            hoverIndex = upsertPreviewWaypoint(previewWaypoints, previewPositions, hoverPoint.interval(), hoverPoint.beatIndex());
        }

        if (previewWaypoints.isEmpty()) {
            return;
        }

        int notePixelWidth = noteEndX - noteStartX;
        int startY = noteCenterY(event.note);
        int prevY = startY;
        enableNoteRegionScissor(guiGraphics);
        for (int seg = 0; seg < previewWaypoints.size(); seg++) {
            int targetNote = event.note + previewWaypoints.get(seg);
            int beatIndex = previewPositions.get(seg) & 0xFF;
            int prevBeatIndex = seg == 0 ? 0 : (previewPositions.get(seg - 1) & 0xFF);
            int targetY = noteCenterY(targetNote);
            int segStartX = noteStartX + prevBeatIndex * notePixelWidth / noteLength;
            int segEndX = noteStartX + beatIndex * notePixelWidth / noteLength;
            int segWidth = Math.max(segEndX - segStartX, 1);
            int fromY = seg == 0 ? startY : prevY;
            int dy = targetY - fromY;
            int lineColor = seg == hoverIndex ? 0xCC66BBFF : 0x994488FF;

            for (int step = 0; step < segWidth; step++) {
                int px = segStartX + step;
                int py = fromY + (step * dy) / segWidth;
                guiGraphics.fill(px, py, px + 1, py + 1, lineColor);
            }

            int dotX = Math.clamp(segEndX - 1L, noteStartX, noteEndX - 1);
            int dotColor = seg == hoverIndex ? 0xFF99D6FF : 0xCC66BBFF;
            guiGraphics.fill(dotX - 1, targetY - 1, dotX + 2, targetY + 2, dotColor);
            prevY = targetY;
        }
        guiGraphics.disableScissor();
    }

    private @Nullable GlissandoPreviewPoint getHoveredGlissandoPreviewPoint(NoteEvent event) {
        int mouseRelX = renderMouseX - noteImageLeftX;
        int mouseRelY = renderMouseY - noteImageY;
        if (mouseRelX < NOTE_REGION_LEFT || mouseRelX > NOTE_REGION_RIGHT
                || mouseRelY < NOTE_REGION_TOP || mouseRelY > NOTE_REGION_BOTTOM) {
            return null;
        }

        int noteLength = event.length & 0xFF;
        if (noteLength <= 0) {
            return null;
        }

        int noteRegionX = mouseRelX - NOTE_REGION_LEFT;
        float exactTime = noteRegionX / (float) pixelsPerBeat() + sliderPosition;
        int relativeBeat = (int) Math.floor(exactTime - event.time);
        int beatIndex = Math.clamp(relativeBeat + 1L, 1, noteLength);
        return new GlissandoPreviewPoint(beatIndex, glissandoInterval(event, noteFromPixelY(mouseRelY - NOTE_REGION_TOP)));
    }

    private int upsertPreviewWaypoint(List<Byte> previewWaypoints, List<Byte> previewPositions, byte interval, int beatIndex) {
        int existingIndex = previewPositions.indexOf((byte) beatIndex);
        if (existingIndex >= 0) {
            previewWaypoints.set(existingIndex, interval);
            return existingIndex;
        }

        int insertIndex = 0;
        while (insertIndex < previewPositions.size() && (previewPositions.get(insertIndex) & 0xFF) < beatIndex) {
            insertIndex++;
        }
        previewPositions.add(insertIndex, (byte) beatIndex);
        previewWaypoints.add(insertIndex, interval);
        return insertIndex;
    }

    private void setNeighborNextNodeIDs() {
        // Set even for hidden neighbors, which can be shown again during the preview
        for (int i = 0; i < neighborNotes.size(); i++) {
            ArrayList<NoteEvent> nn = neighborNotes.get(i);
            int next = 0;
            while (next < nn.size() && nn.get(next).time < previewCursor) {
                next++;
            }
            neighborPreviewNextNoteIDs.set(i, next);
        }

        this.previewCursorStart = editCursor;
        this.previewStarted = false;
    }

    void startPreview() {
        this.previewCursor = editCursor;
        // Only start preview if you find a note to play next
        if (firstNoteFrom(previewCursor) < notes.size()) {
            setNeighborNextNodeIDs();
            this.previewing = true;
            this.cumMillis = 0;
            this.lastMillis = System.currentTimeMillis();
            requireWidget(this.buttonPreview, "buttonPreview").setTexStarts(240, 0);

            if (!inScreen(previewCursorStart)) {
                setSliderPos(previewCursorStart);
            }
        }
        updateButtons();
    }

    void startPreRecording() {
        preRecording = true;
        this.previewCursor = editCursor;
        setNeighborNextNodeIDs();
        this.cumMillis = 0;
        this.oldPreRecordBeat = 0;
        this.lastMillis = System.currentTimeMillis();
        requireWidget(this.buttonRecord, "buttonRecord").setTexStarts(240, 0);

        if (!inScreen(previewCursorStart)) {
            setSliderPos(previewCursorStart);
        }
        updateButtons();
    }

    private void startRecording() {
        // The take is one undo step, which also keeps it from undoing along with the edit before it
        pushUndo();
        this.preRecording = false;
        this.previewing = true;
        this.recording = true;
        this.cumMillis = 0;
        this.lastMillis = System.currentTimeMillis();
        requireWidget(this.buttonRecord, "buttonRecord").setTexStarts(240, 0);

        if (!inScreen(previewCursorStart)) {
            setSliderPos(previewCursorStart);
        }
        updateButtons();
    }

    void stopRecording() {
        this.preRecording = false;
        this.previewing = false;
        this.recording = false;
        this.previewStarted = false;
        requireWidget(this.buttonRecord, "buttonRecord").setTexStarts(176, 0);
        updateLength();
        recordingNotes.clear();
        updateButtons();
    }

    void setSliderPos(int time) {
        time = Math.clamp(time, 0, this.maxSliderPosition);

        var sliderTime = requireWidget(this.sliderTime, "sliderTime");
        sliderTime.setSliderValue((float) time / (float) this.maxSliderPosition);
        sliderTime.applyValue();
        // applyValue snaps to the slider's 0.001 step, which is coarser than a beat.
        sliderPosition = time;
    }

    // Rescaling the beats leaves the playing notes and the preview's place behind, so the preview stops with its sounds
    private void stopRescaledPreview() {
        if (previewing) {
            silencePreview();
            stopPreview();
        }
        previewCursor = previewCursorStart;
    }

    void stopPreview() {
        this.previewing = false;
        this.previewStarted = false;
        requireWidget(this.buttonPreview, "buttonPreview").setTexStarts(224, 0);
        this.previewActiveSounds.clear();
        this.previewSounds.clear();
        updateButtons();
    }

    /**
     * Update volumes of all currently playing sustained notes based on volume markers.
     */
    private void updatePreviewActiveSounds(int currentBeat) {
        Iterator<PreviewActiveSound> it = previewActiveSounds.iterator();
        while (it.hasNext()) {
            PreviewActiveSound active = it.next();
            int noteEndBeatExclusive = active.event.time + active.event.length;
            if (currentBeat >= noteEndBeatExclusive || active.sound.isStopped()) {
                it.remove();
                continue;
            }
            float markerVolume = active.marker.getVolumeAt((short) currentBeat);
            if (markerVolume >= 0) {
                active.sound.setDynamicVolume(active.sheetVolume * markerVolume);
            }
        }
    }

    void updateLength() {
        updateLength(true);
    }

    void updateLength(boolean updateSliderPos) {
        lengthBeats = 0;
        if (!notes.isEmpty()) {
            // Notes are sorted by time, so scan from the end to find max endTime quickly
            for (int i = notes.size() - 1; i >= 0; i--) {
                NoteEvent event = notes.get(i);
                short endTime = (short) (event.time + event.length);
                if (endTime > lengthBeats) lengthBeats = endTime;
                // Once we're far enough from the tail that no earlier note can beat current max, stop
                if (event.time + 127 < lengthBeats) break; // 127 = max possible note length (byte)
            }
        }
        // Markers past the last note are saved too, so the scroll range reaches them
        if (updateSliderPos && (!notes.isEmpty() || !volumeMarkers.isEmpty())) {
            int oldMaxSliderPos = maxSliderPosition;
            maxSliderPosition = Math.clamp((long) contentEnd() + beatsInScreen(), 680, MAX_LENGTH_BEATS);
            if (maxSliderPosition > oldMaxSliderPos) {
                setSliderPos(sliderPosition);
            } else if (maxSliderPosition < oldMaxSliderPos) {
                setSliderPos(maxSliderPosition - beatsInScreen());
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        boolean handled = inputHandler.handleMouseClicked(event.x(), event.y(), event.button());
        updateTextInputFocus();
        return handled;
    }

    void pushUndo() {
        pushUndo((byte) 0);
    }

    // Saves the notes and markers, with the tempo they had when the edit also changes it
    void pushUndo(byte tempoBefore) {
        pushBounded(undoStack, snapshot(tempoBefore));
        redoStack.clear();
    }

    void undo() {
        UndoState state = undoStack.poll();
        if (state != null) {
            pushBounded(redoStack, snapshot(state.bps() > 0 ? bps : 0));
            applyUndo(state);
        }
    }

    void redo() {
        UndoState state = redoStack.poll();
        if (state != null) {
            pushBounded(undoStack, snapshot(state.bps() > 0 ? bps : 0));
            applyUndo(state);
        }
    }

    private static void pushBounded(Deque<UndoState> stack, UndoState state) {
        if (stack.size() >= MAX_UNDO_LENGTH) {
            stack.removeLast();
        }
        stack.push(state);
    }

    // A tempo of 0 leaves the tempo as it is when the state is applied
    private UndoState snapshot(byte tempo) {
        ArrayList<NoteEvent> stackNotes = new ArrayList<>(notes.size());
        for (NoteEvent note : notes) {
            stackNotes.add(new NoteEvent(note));
        }
        ArrayList<VolumeMarker> stackMarkers = new ArrayList<>(volumeMarkers.size());
        for (VolumeMarker marker : volumeMarkers) {
            stackMarkers.add(new VolumeMarker(marker.startTime, marker.endTime,
                    marker.startVolume, marker.endVolume, marker.lowNote, marker.highNote));
        }
        return new UndoState(stackNotes, stackMarkers, tempo);
    }

    private void applyUndo(UndoState state) {
        notes = state.notes();
        volumeMarkers = state.volumeMarkers();
        if (state.bps() > 0) {
            bps = state.bps();
            bpm = 60 * bps;
            dirtyFlag.hasBps = true;
            // Only a stretch saves a tempo, and its beats were rescaled, so the preview stops as it does for a stretch
            stopRescaledPreview();
        }
        updateLength(false);
        // Restored notes can end past the scroll range, which grows here without moving the view
        int neededMaxSliderPosition = Math.clamp((long) contentEnd() + beatsInScreen(), 680, MAX_LENGTH_BEATS);
        if (neededMaxSliderPosition > maxSliderPosition) {
            maxSliderPosition = neededMaxSliderPosition;
            setSliderPos(sliderPosition);
        }
    }

    // Whether every note and marker still fits on the sheet once its times are multiplied by mult
    private boolean fitsAfterStretch(int mult) {
        for (NoteEvent note : notes) {
            // A note that cannot grow by mult would be cut short
            if ((note.time + note.length) * mult > MAX_LENGTH_BEATS || note.length * mult > MAX_NOTE_LENGTH) {
                return false;
            }
        }
        for (VolumeMarker marker : volumeMarkers) {
            if (marker.endTime * mult > MAX_LENGTH_BEATS) {
                return false;
            }
        }
        return true;
    }

    // The beat after the last note or marker, where select all ends
    int contentEnd() {
        int end = lengthBeats;
        for (VolumeMarker marker : volumeMarkers) {
            end = Math.max(end, marker.endTime);
        }
        return end;
    }

    void insertNoteSorted(NoteEvent newEvent) {
        int lo = 0;
        int hi = notes.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (notes.get(mid).time <= newEvent.time) lo = mid + 1;
            else hi = mid;
        }
        notes.add(lo, newEvent);
    }

    boolean hasOtherNoteStartingAt(NoteEvent event, int time, int note) {
        for (NoteEvent other : notes) {
            if (other != event && other.time == time && other.note == note) {
                return true;
            }
        }
        return false;
    }

    private void addRecordingNote(NoteEvent noteEvent) {
        // Recorded notes share the take's undo step, so a redo would overwrite them
        redoStack.clear();
        // The server keeps one note per pitch and beat, so the recorded note replaces one already there
        notes.removeIf(other -> other.time == noteEvent.time && other.note == noteEvent.note);
        insertNoteSorted(noteEvent);
        recordingNotes.add(noteEvent);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        return inputHandler.handleMouseDragged(event.x(), event.y(), event.button(), deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return inputHandler.handleMouseReleased(event.x(), event.y(), event.button());
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        return inputHandler.handleKeyReleased(event.key(), event.keycode(), event.modifiers());
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        boolean handled = inputHandler.handleKeyPressed(event.key(), event.keycode(), event.modifiers());
        updateTextInputFocus();
        return handled;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return inputHandler.handleCharTyped(event.codepoint());
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return inputHandler.handleMouseScrolled(x, y, scrollX, scrollY);
    }

    /**
     * Called when the screen is unloaded. Used to disable keyboard repeat events
     */
    @Override
    public void removed() {
        setTextInputFocused(false);
        if (controlsOpen) {
            return;
        }
        if (recording) {
            stopRecording();
        }
        // A drag still held when the sheet closes has changed the notes without its release updating the length
        updateLength(false);
        if (newSheet && notes.isEmpty() && volumeMarkers.isEmpty() && !dirtyFlag.hasSigned) {
            // Nothing was composed, so the sheet stays blank and can still be copied onto or imported into
            dirtyFlag.hasId = false;
            dirtyFlag.hasVersion = false;
            dirtyFlag.hasNotes = false;
            dirtyFlag.hasLength = false;
        } else if (dirtyFlag.hasAny()) {
            // Lets the server tell whether the save still belongs to the held sheet
            dirtyFlag.hasId = true;
        }
        if (dirtyFlag.hasAny()) {
            if (dirtyFlag.hasNotes || dirtyFlag.hasLength) {
                version++;
                dirtyFlag.hasVersion = true;
                dirtyFlag.hasVolumeMarkers = true;
                MusicManagerClient.setMusicData(id, version, notes, volumeMarkers);
            }

            try {
                // Notes only go out when they changed, so a settings save of a long sheet does not upload them in parts
                MusicUpdatePacket pack = MusicUpdatePacket.create(dirtyFlag, dirtyFlag.hasNotes ? notes : null, dirtyFlag.hasVolumeMarkers ? volumeMarkers : null, lengthBeats, bps, volume, isSigned,
                        noteTitle, (byte) previewInstrument, prevInsLocked, id, version, highlightInterval);
                sendToServer(pack);
            } catch (ImportMusicSendPacket.NotesTooLargeException e) {
                int partsCount = (int) Math.ceil((double) notes.size() / (double) MAX_NOTES_IN_PACKET);

                try {
                    MusicUpdatePacket pack = MusicUpdatePacket.create(dirtyFlag, null, dirtyFlag.hasVolumeMarkers ? volumeMarkers : null, lengthBeats, bps, volume, isSigned,
                            noteTitle, (byte) previewInstrument, prevInsLocked, id, version, highlightInterval);
                    for (int i = 0; i < partsCount; i++) {
                        SendNotesPartToServerPacket partPack = new SendNotesPartToServerPacket(id, partsCount, i, notes.subList(i * MAX_NOTES_IN_PACKET, Math.clamp((long) (i + 1) * MAX_NOTES_IN_PACKET, 0, notes.size())));
                        sendToServer(partPack);
                    }
                    // The server handles a player's packets in order, so the save finds its parts without waiting, while the sheet is still held
                    sendToServer(pack);
                } catch (ImportMusicSendPacket.NotesTooLargeException ex) {
                    Mod.LOGGER.error("Could not send partial notes to server:", ex);
                }
            }
        }

        midiHandler.closeDevices();
        editingPlayer.playSound(SoundEvents.CLOSE_SCROLL, 1.0f, 0.8f + editingPlayer.level().getRandom().nextFloat() * 0.4f);
    }

    static <T> T requireWidget(@Nullable T widget, String name) {
        if (widget == null) {
            throw new IllegalStateException(name + " is not initialized");
        }
        return widget;
    }

    // A hidden widget keeps the hover it had when it was last drawn
    private static boolean isShownAndHovered(AbstractWidget widget) {
        return widget.isVisible() && widget.isHovered();
    }

    private record GlissandoPreviewPoint(int beatIndex, byte interval) {
    }

    public enum MidiControl {
        BEGINNING, END, STOP, PREVIEW, RECORD
    }

    public static class ChangeableImageButton extends Button {
        protected final Identifier resourceLocation;
        protected final int yDiffText;
        protected final int texWidth;
        protected final int texHeight;
        protected int xTexStart;
        protected int yTexStart;

        public ChangeableImageButton(int x, int y, int width, int height, int xTexStart, int yTexStart, int yDiffText, Identifier texture, OnPress onClick) {
            this(x, y, width, height, xTexStart, yTexStart, yDiffText, texture, 256, 256, onClick);
        }

        public ChangeableImageButton(int x, int y, int width, int height, int xTexStart, int yTexStart, int yDiffText, Identifier texture, int texWidth, int texHeight, OnPress onClick) {
            this(x, y, width, height, xTexStart, yTexStart, yDiffText, texture, texWidth, texHeight, onClick, Component.empty());
        }

        public ChangeableImageButton(int x, int y, int width, int height, int xTexStart, int yTexStart, int yDiffText, Identifier texture, int texWidth, int texHeight, OnPress onClick, Component message) {
            super(x, y, width, height, message, onClick, DEFAULT_NARRATION);
            this.texWidth = texWidth;
            this.texHeight = texHeight;
            this.xTexStart = xTexStart;
            this.yTexStart = yTexStart;
            this.yDiffText = yDiffText;
            this.resourceLocation = texture;
        }

        public void setTexStarts(int x, int y) {
            this.xTexStart = x;
            this.yTexStart = y;
        }

        protected int preRender() {
            int yTexStartNew = this.yTexStart;
            if (this.isHovered && this.active) {
                yTexStartNew += this.yDiffText;
            }
            return yTexStartNew;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor guiGraphics) {
            int yTexStartNew = preRender();
            guiGraphics.blit(GuiPipeline.TEXTURED, resourceLocation, this.getX(), this.getY(), this.xTexStart, yTexStartNew, this.width, this.height, this.texWidth, this.texHeight);
        }
    }

    /**
     * A compact square framed button whose icon is drawn with fills, inset by a quarter of its size.
     */
    public abstract static class FlatIconButton extends Button {
        protected FlatIconButton(int x, int y, Component message, OnPress onClick) {
            this(x, y, 16, message, onClick);
        }

        protected FlatIconButton(int x, int y, int size, Component message, OnPress onClick) {
            super(x, y, size, size, message, onClick, DEFAULT_NARRATION);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor guiGraphics) {
            int x = getX();
            int y = getY();
            int border = (active && isHovered) ? 0xFFFFFFFF : 0xFF000000;
            int background = active ? (isHovered ? 0xFF6B6B6B : 0xFF555555) : 0xFF2B2B2B;
            int color = active ? 0xFFFFFFFF : 0xFF999999;
            guiGraphics.fill(x, y, x + width, y + height, background);
            guiGraphics.fill(x, y, x + width, y + 1, border);
            guiGraphics.fill(x, y + height - 1, x + width, y + height, border);
            guiGraphics.fill(x, y, x + 1, y + height, border);
            guiGraphics.fill(x + width - 1, y, x + width, y + height, border);

            int inset = width / 4;
            renderIcon(guiGraphics, x + inset, y + inset, x + width - inset, y + height - inset, color);
        }

        protected abstract void renderIcon(GuiGraphicsExtractor guiGraphics, int innerX1, int innerY1, int innerX2, int innerY2, int color);
    }

    /**
     * A compact reset-to-fit icon: four stepped corners around a small screen.
     */
    public static class ZoomResetButton extends FlatIconButton {
        public ZoomResetButton(int x, int y, OnPress onClick) {
            super(x, y, Component.translatable("note.resetZoom"), onClick);
        }

        @Override
        protected void renderIcon(GuiGraphicsExtractor guiGraphics, int innerX1, int innerY1, int innerX2, int innerY2, int color) {
            guiGraphics.fill(innerX1, innerY1, innerX1 + 3, innerY1 + 1, color);
            guiGraphics.fill(innerX1, innerY1, innerX1 + 1, innerY1 + 3, color);
            guiGraphics.fill(innerX2 - 3, innerY1, innerX2, innerY1 + 1, color);
            guiGraphics.fill(innerX2 - 1, innerY1, innerX2, innerY1 + 3, color);
            guiGraphics.fill(innerX1, innerY2 - 1, innerX1 + 3, innerY2, color);
            guiGraphics.fill(innerX1, innerY2 - 3, innerX1 + 1, innerY2, color);
            guiGraphics.fill(innerX2 - 3, innerY2 - 1, innerX2, innerY2, color);
            guiGraphics.fill(innerX2 - 1, innerY2 - 3, innerX2, innerY2, color);
        }
    }

    /**
     * A plus (zoom in) or minus (zoom out) sign.
     */
    public static class ZoomStepButton extends FlatIconButton {
        private final boolean zoomIn;

        public ZoomStepButton(int x, int y, boolean zoomIn, OnPress onClick) {
            super(x, y, Component.translatable(zoomIn ? "note.zoomIn" : "note.zoomOut"), onClick);
            this.zoomIn = zoomIn;
        }

        @Override
        protected void renderIcon(GuiGraphicsExtractor guiGraphics, int innerX1, int innerY1, int innerX2, int innerY2, int color) {
            int midX = (innerX1 + innerX2) / 2;
            int midY = (innerY1 + innerY2) / 2;
            guiGraphics.fill(innerX1, midY - 1, innerX2, midY + 1, color);
            if (zoomIn) {
                guiGraphics.fill(midX - 1, innerY1, midX + 1, innerY2, color);
            }
        }
    }

    /**
     * Opens the controls screen: a keypad of two rows of keys over a space bar.
     */
    public static class ControlsButton extends FlatIconButton {
        ControlsButton(int x, int y, OnPress onClick) {
            super(x, y, Component.translatable("note.controls.title"), onClick);
            setTooltip(Tooltip.create(Component.translatable("note.controls.title")));
        }

        @Override
        protected void renderIcon(GuiGraphicsExtractor guiGraphics, int innerX1, int innerY1, int innerX2, int innerY2, int color) {
            for (int row = 0; row < 2; row++) {
                for (int key = 0; key < 3; key++) {
                    int keyX = innerX1 + key * 3;
                    int keyY = innerY1 + row * 3;
                    guiGraphics.fill(keyX, keyY, keyX + 2, keyY + 2, color);
                }
            }
            guiGraphics.fill(innerX1 + 1, innerY2 - 2, innerX2 - 1, innerY2, color);
        }
    }

    /**
     * The selection's edit button: two slider knobs on their tracks.
     */
    public static class SelectionEditButton extends FlatIconButton {
        SelectionEditButton(OnPress onClick) {
            super(0, 0, SELECTION_BUTTON_SIZE, Component.translatable("note.selectionEdit.tooltip"), onClick);
        }

        @Override
        protected void renderIcon(GuiGraphicsExtractor guiGraphics, int innerX1, int innerY1, int innerX2, int innerY2, int color) {
            guiGraphics.fill(innerX1, innerY1 + 1, innerX2, innerY1 + 2, color);
            guiGraphics.fill(innerX1 + 1, innerY1, innerX1 + 3, innerY1 + 3, color);
            guiGraphics.fill(innerX1, innerY2 - 2, innerX2, innerY2 - 1, color);
            guiGraphics.fill(innerX2 - 3, innerY2 - 3, innerX2 - 1, innerY2, color);
        }
    }

    /**
     * The rectangular selection's move handle: a four-way arrow.
     */
    public static class SelectionMoveHandle extends FlatIconButton {
        SelectionMoveHandle() {
            super(0, 0, SELECTION_BUTTON_SIZE, Component.translatable("note.selectionMove.tooltip"), button -> {
                // Never pressed, since SheetInputHandler handles the drags that start on it
            });
        }

        @Override
        protected void handleCursor(GuiGraphicsExtractor guiGraphics) {
            if (isHovered()) {
                guiGraphics.requestCursor(CursorTypes.RESIZE_ALL);
            }
        }

        @Override
        protected void renderIcon(GuiGraphicsExtractor guiGraphics, int innerX1, int innerY1, int innerX2, int innerY2, int color) {
            int midX = (innerX1 + innerX2) / 2;
            int midY = (innerY1 + innerY2) / 2;
            guiGraphics.fill(innerX1, midY, innerX2, midY + 1, color);
            guiGraphics.fill(midX, innerY1, midX + 1, innerY2, color);
            guiGraphics.fill(midX - 1, innerY1 + 1, midX + 2, innerY1 + 2, color);
            guiGraphics.fill(midX - 1, innerY2 - 2, midX + 2, innerY2 - 1, color);
            guiGraphics.fill(innerX1 + 1, midY - 1, innerX1 + 2, midY + 2, color);
            guiGraphics.fill(innerX2 - 2, midY - 1, innerX2 - 1, midY + 2, color);
        }
    }

    public class InstrumentItemButton extends Button {
        private ItemStack instrumentStack = ItemStack.EMPTY;

        public InstrumentItemButton(int x, int y, OnPress onClick) {
            super(x, y, 16, 16, Component.empty(), onClick, DEFAULT_NARRATION);
        }

        public void setInstrument(int instrumentIndex) {
            if (instrumentIndex >= 0 && instrumentIndex < Items.INSTRUMENTS.size()) {
                IItemInstrument instrument = Items.INSTRUMENTS.get(instrumentIndex);
                if (instrument instanceof Item item) {
                    instrumentStack = new ItemStack(item);
                    return;
                }
            }
            instrumentStack = ItemStack.EMPTY;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor guiGraphics) {
            if (!instrumentStack.isEmpty()) {
                guiGraphics.item(instrumentStack, getX(), getY());
            }

            if (isHovered && active) {
                guiGraphics.fill(getX(), getY(), getX() + width, getY() + height, INSTRUMENT_HOVER_COLOR);
            }

            if (prevInsLocked) {
                guiGraphics.blit(GuiPipeline.TEXTURED, LOCK_TEXTURE, getX() + 1, getY(), 0, 0, 5, 7, 5, 7);
            }
        }
    }

    // Presses an edit box control without the vanilla click sound, which would play on every edit.
    private static void pressSilently(AbstractWidget widget, MouseButtonEvent event, boolean isDoubleClick) {
        if (widget.isActive() && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            widget.onClick(event, isDoubleClick);
        }
    }

    public class NoteEditBox extends AbstractWidget {
        public final Button buttonNoteDown;
        public final Button buttonNoteUp;
        public final Button buttonLengthDown;
        public final Button buttonLengthUp;
        public final Button buttonClearGlissando;
        public final Button buttonAddGlissando;
        public final Button buttonExit;
        public final Button buttonPrev;
        public final BetterSlider sliderVelocity;
        final VibratoControls vibrato;
        private static final int NOTE_Y = 18;
        private static final int LENGTH_Y = 29;
        private static final int VOLUME_Y = 41;
        private static final int VIBRATO_BUTTON_Y = 53;
        // The glissando row, or the add glissando button in its place, takes the vibrato button's slot and pushes the vibrato controls down.
        private static final int GLISSANDO_Y = VIBRATO_BUTTON_Y;
        private static final int GLISSANDO_ROW_HEIGHT = 12;
        private static final int GLISSANDO_TEXT_X = 5;
        private static final int GLISSANDO_COLOR = 0xFF4488FF;
        private static final int OUT_OF_RANGE_COLOR = 0xE02020;
        private static final String GLISSANDO_ARROW = " → ";
        private final AbstractWidget[] children = new AbstractWidget[14];
        private static final String[] noteNamesSolfege = {"La", "La#", "Si", "Do", "Do#", "Re", "Re#", "Mi", "Fa", "Fa#", "Sol", "Sol#"};
        private @Nullable NoteEvent event;
        private @Nullable NoteSound previewSound;
        private @Nullable BetterSlider draggedSlider;
        private boolean changed;
        private boolean refreshPreviewOnRelease;

        public NoteEditBox(int x, int y, int w, int h, Component msg) {
            super(x, y, w, h, msg);
            sliderVelocity = new BetterSlider(10, 0, 50, 10, Component.literal("Vol "), Component.empty(), 0, 100, 50, true) {
                @Override
                public void applyValue() {
                    setChanged();
                    requireEvent().volume = (byte) Math.round(value * 127.0f);
                }
            };
            vibrato = new VibratoControls() {
                @Override
                NoteEvent target() {
                    return requireEvent();
                }

                @Override
                void beforeEdit() {
                    setChanged();
                }

                @Override
                void afterSliderEdit() {
                    refreshPreviewOnRelease = true;
                }

                @Override
                void afterToggle() {
                    updateControls();
                    playPrev();
                }
            };
            buttonNoteDown = Button.builder(Component.translatable(NOTE_LEFT_STR_KEY), button -> shiftNote(-1))
                    .bounds(0, 0, 10, 8).build();
            buttonNoteUp = Button.builder(Component.translatable(NOTE_RIGHT_STR_KEY), button -> shiftNote(1))
                    .bounds(0, 0, 10, 8).build();
            buttonLengthDown = Button.builder(Component.translatable(NOTE_LEFT_STR_KEY), button -> {
                NoteEvent event = requireEvent();
                if (event.length > 1) {
                    setChanged();
                    event.length--;
                    updateLength();
                    playPrev();
                }
            }).bounds(0, 0, 10, 8).build();
            buttonLengthUp = Button.builder(Component.translatable(NOTE_RIGHT_STR_KEY), button -> {
                NoteEvent event = requireEvent();
                if (event.length < MAX_NOTE_LENGTH && event.time + event.length < MAX_LENGTH_BEATS) {
                    setChanged();
                    event.length++;
                    updateLength();
                    playPrev();
                }
            }).bounds(0, 0, 10, 8).build();
            buttonClearGlissando = Button.builder(Component.translatable("note.glissando.clearButton"), button -> {
                setChanged();
                requireEvent().setGlissando(false, (byte) 0);
                updateControls();
                playPrev();
            }).bounds(0, 0, 10, 8).build();
            buttonAddGlissando = Button.builder(Component.translatable("note.glissando.addButton"), button -> {
                NoteEvent source = requireEvent();
                close();
                startGlissandoFrom(source);
            }).bounds(0, 0, VibratoControls.WIDTH, 10).build();
            buttonExit = Button.builder(Component.translatable("note.exitButton"), button -> close()).bounds(0, 0, 10, 10).build();
            buttonPrev = Button.builder(Component.translatable("note.startPreviewButton"), button -> playPrev()).
                    bounds(0, 0, 10, 10).build();

            children[0] = sliderVelocity;
            children[1] = buttonNoteDown;
            children[2] = buttonNoteUp;
            children[3] = buttonLengthDown;
            children[4] = buttonLengthUp;
            AbstractWidget[] vibratoWidgets = vibrato.widgets();
            System.arraycopy(vibratoWidgets, 0, children, 5, vibratoWidgets.length);
            children[10] = buttonExit;
            children[11] = buttonPrev;
            children[12] = buttonClearGlissando;
            children[13] = buttonAddGlissando;
        }

        private void sanitizeEditedEvent() {
            NoteEvent event = requireEvent();
            byte clampedNote = clampNoteToEditableRange(event.note);
            byte clampedLength = clampNoteLength(event.length);
            if (event.note != clampedNote || event.length != clampedLength) {
                setChanged();
                event.note = clampedNote;
                event.length = clampedLength;
            }
        }

        private void setChanged() {
            if (!changed) {
                changed = true;
                dirtyFlag.hasNotes = true;
                dirtyFlag.hasLength = true;
                pushUndo();
            }
        }

        // Moves the pitch by step, jumping over pitches where another note starts on the same beat
        private void shiftNote(int step) {
            NoteEvent event = requireEvent();
            int note = event.note + step;
            while (note >= IItemInstrument.MIN_NOTE && note <= IItemInstrument.MAX_NOTE && hasOtherNoteStartingAt(event, event.time, note)) {
                note += step;
            }
            if (note >= IItemInstrument.MIN_NOTE && note <= IItemInstrument.MAX_NOTE) {
                setChanged();
                event.note = (byte) note;
                playPrev();
            }
        }

        private void playPrev() {
            if (previewSound != null && !previewSound.isStopped()) {
                previewSound.stopSound();
            }
            previewSound = auditionNote(requireEvent());
        }

        private void updateControls() {
            vibrato.refresh();
            boolean glissando = hasGlissandoRow();
            buttonClearGlissando.setVisible(glissando);
            buttonClearGlissando.active = glissando;
            buttonAddGlissando.setVisible(!glissando);
            buttonAddGlissando.active = !glissando;
            this.height = boxHeight();
            this.setY(Math.max(0, Math.min(getY(), GuiMusicSheet.this.height - height)));
            layoutControls();
        }

        private int boxHeight() {
            return VIBRATO_BUTTON_Y + GLISSANDO_ROW_HEIGHT + vibrato.height();
        }

        private boolean hasGlissandoRow() {
            return event != null && event.getEffectiveWaypoints() != null;
        }

        private boolean isOverGlissandoRow(int mouseX, int mouseY) {
            return hasGlissandoRow()
                    && mouseX >= getX() + GLISSANDO_TEXT_X && mouseX < buttonClearGlissando.getX()
                    && mouseY >= getY() + GLISSANDO_Y && mouseY < getY() + GLISSANDO_Y + 9;
        }

        // Start and every target pitch, or just the start and final pitch when the full path does not fit.
        Component glissandoSummary(Font font) {
            NoteEvent event = requireEvent();
            byte[] waypoints = Objects.requireNonNull(event.getEffectiveWaypoints(), "note has no glissando");
            MutableComponent path = Component.literal(noteName(event.note));
            for (byte waypoint : waypoints) {
                path.append(GLISSANDO_ARROW).append(glissandoTarget(event, waypoint));
            }
            if (font.width(path) <= width - 15 - GLISSANDO_TEXT_X) {
                return path;
            }
            return Component.literal(noteName(event.note) + GLISSANDO_ARROW + "…" + GLISSANDO_ARROW)
                    .append(glissandoTarget(event, waypoints[waypoints.length - 1]));
        }

        List<Component> glissandoTooltip() {
            NoteEvent event = requireEvent();
            byte[] waypoints = Objects.requireNonNull(event.getEffectiveWaypoints(), "note has no glissando");
            byte[] positions = event.getEffectivePositions();
            int length = event.length;
            List<Component> lines = new ArrayList<>(waypoints.length + 1);
            lines.add(Component.translatable("note.glissando.title"));
            for (int i = 0; i < waypoints.length; i++) {
                double beat = positions != null
                        ? (positions[i] & 0xFF) * length / 100.0
                        : (i + 1) * (double) length / waypoints.length;
                lines.add(Component.translatable("note.glissando.point", formatBeat(beat, length),
                        glissandoTarget(event, waypoints[i]), String.format(Locale.ROOT, "%+d", waypoints[i])));
            }
            return lines;
        }

        private static Component glissandoTarget(NoteEvent event, byte waypoint) {
            int target = event.note + waypoint;
            MutableComponent name = Component.literal(noteName(target));
            return target >= IItemInstrument.MIN_NOTE && target <= IItemInstrument.MAX_NOTE
                    ? name : name.withColor(OUT_OF_RANGE_COLOR);
        }

        // Positions are stored as whole percents of the length, so a beat within that rounding shows as whole.
        private static String formatBeat(double beat, int length) {
            long whole = Math.round(beat);
            return Math.abs(beat - whole) <= length / 200.0 + 1e-9
                    ? Long.toString(whole)
                    : String.format(Locale.ROOT, "%.1f", beat);
        }

        private static String noteName(int note) {
            return NoteNames.name(IItemInstrument.noteToId(note));
        }

        private void layoutControls() {
            int x = getX();
            int y = getY();
            sliderVelocity.setX(x + 10);
            sliderVelocity.setY(y + VOLUME_Y);

            buttonNoteDown.setX(x + 3);
            buttonNoteDown.setY(y + NOTE_Y);
            buttonNoteUp.setX(x + width - 13);
            buttonNoteUp.setY(y + NOTE_Y);

            buttonLengthDown.setX(x + 3);
            buttonLengthDown.setY(y + LENGTH_Y);
            buttonLengthUp.setX(x + width - 13);
            buttonLengthUp.setY(y + LENGTH_Y);

            buttonClearGlissando.setX(x + width - 13);
            buttonClearGlissando.setY(y + GLISSANDO_Y);
            buttonAddGlissando.setPosition(x + 5, y + GLISSANDO_Y);

            vibrato.layout(x + 5, y + GLISSANDO_ROW_HEIGHT + VIBRATO_BUTTON_Y);

            buttonExit.setX(x + width - 13);
            buttonExit.setY(y + 2);
            buttonPrev.setX(x + 3);
            buttonPrev.setY(y + 2);
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor guiGraphics) {
            int mouseX = guiGraphics.mouseX();
            int mouseY = guiGraphics.mouseY();
            if (this.visible && event != null) {
                guiGraphics.fill(getX(), getY(), getX() + width, getY() + height, 0xFFEEEEEE);
                Minecraft minecraft = Minecraft.getInstance();
                Font font = minecraft.font;
                int noteId = IItemInstrument.noteToId(event.note);
                guiGraphics.text(font, noteName(event.note), getX() + 15, getY() + NOTE_Y, 0xFFD3C200, false);
                guiGraphics.text(font, noteNamesSolfege[noteId % 12], getX() + 35, getY() + NOTE_Y, 0xFFD3C200, false);
                guiGraphics.text(font, event.length + (event.length == 1 ? " Beat" : " Beats"), getX() + 15, getY() + LENGTH_Y, 0xFF495EE5, false);
                if (hasGlissandoRow()) {
                    guiGraphics.text(font, glissandoSummary(font), getX() + GLISSANDO_TEXT_X, getY() + GLISSANDO_Y, GLISSANDO_COLOR, false);
                }
                vibrato.renderPreview(guiGraphics, event.volume);

                for (AbstractWidget widget : children) {
                    widget.extractRenderState(guiGraphics);
                }

                if (buttonPrev.isHovered()) {
                    guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.previewNoteTooltip"), mouseX, mouseY);
                } else if (buttonExit.isHovered()) {
                    guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.closeNoteTooltip"), mouseX, mouseY);
                } else if (buttonClearGlissando.isVisible() && buttonClearGlissando.isHovered()) {
                    guiGraphics.setTooltipForNextFrame(font, Component.translatable("note.glissando.clearTooltip"), mouseX, mouseY);
                } else if (isOverGlissandoRow(mouseX, mouseY)) {
                    guiGraphics.setComponentTooltipForNextFrame(font, glissandoTooltip(), mouseX, mouseY);
                } else {
                    Component vibratoTooltip = vibrato.hoveredTooltip();
                    if (vibratoTooltip != null) {
                        guiGraphics.setTooltipForNextFrame(font, vibratoTooltip, mouseX, mouseY);
                    }
                }
            }
        }

        public void appear(int x, int y, NoteEvent event) {
            if (markerEditBox != null) {
                markerEditBox.close();
            }
            if (brushEffectBox != null) {
                brushEffectBox.close();
            }
            if (selectionEditBox != null) {
                selectionEditBox.close();
            }
            changed = false;
            this.event = event;
            sanitizeEditedEvent();
            this.draggedSlider = null;
            this.refreshPreviewOnRelease = false;
            this.height = boxHeight();
            x = Math.max(0, Math.min(x, GuiMusicSheet.this.width - width));
            y = Math.max(0, Math.min(y, GuiMusicSheet.this.height - height));
            this.setX(x);
            this.setY(y);
            this.visible = true;
            this.active = true;
            sliderVelocity.setSliderValue(event.floatVolume() * 100.0f);
            vibrato.loadFromTarget();

            updateControls();
            playPrev();
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
            double mouseX = event.x();
            double mouseY = event.y();
            if (this.active && this.visible) {
                if (event.button() == InputConstants.MOUSE_BUTTON_MIDDLE) {
                    close();
                }

                for (AbstractWidget widget : children) {
                    if (widget.isVisible()
                            && mouseX >= widget.getX() && mouseX < widget.getX() + widget.getWidth() &&
                            mouseY >= widget.getY() && mouseY < widget.getY() + widget.getHeight()) {
                        if (widget instanceof BetterSlider slider) {
                            draggedSlider = slider;
                        }
                        pressSilently(widget, event, isDoubleClick);
                        return true;
                    }
                }

                boolean flag = this.active && this.visible && this.isMouseOver(mouseX, mouseY);
                if (flag) {
                    this.onClick(event, isDoubleClick);
                } else {
                    close();
                }
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
            // The drag stays with the slider that was pressed, so slipping onto a neighboring one does not move it
            if (draggedSlider != null && draggedSlider.active && draggedSlider.isVisible()) {
                draggedSlider.mouseDragged(event, deltaX, deltaY);
            }
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput pNarrationElementOutput) {
            defaultButtonNarrationText(pNarrationElementOutput);
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            draggedSlider = null;
            if (refreshPreviewOnRelease) {
                refreshPreviewOnRelease = false;
                playPrev();
            }
            return true;
        }

        private void close() {
            this.visible = false;
            this.active = false;
            if (previewSound != null && !previewSound.isStopped()) {
                previewSound.stopSound();
            }
        }

        private NoteEvent requireEvent() {
            return Objects.requireNonNull(event, "note edit event is not initialized");
        }
    }

    /**
     * Edit box widget for adjusting volume marker (crescendo/decrescendo) properties.
     */
    public class MarkerEditBox extends AbstractWidget {
        public final BetterSlider sliderStartVolume;
        public final BetterSlider sliderEndVolume;
        public final Button buttonDelete;
        public final Button buttonExit;
        private @Nullable VolumeMarker marker;
        private @Nullable BetterSlider draggedSlider;
        private final AbstractWidget[] children = new AbstractWidget[4];
        private boolean changed;

        public MarkerEditBox(int x, int y, int w, int h, Component msg) {
            super(x, y, w, h, msg);
            sliderStartVolume = new BetterSlider(10, 0, 70, 10, Component.literal("Start "), Component.literal(" Vol"), 0, 100, 50, true) {
                @Override
                public void applyValue() {
                    setChanged();
                    requireMarker().startVolume = (byte) Math.round(value * 127.0f);
                }
            };
            sliderEndVolume = new BetterSlider(10, 0, 70, 10, Component.literal("End "), Component.literal(" Vol"), 0, 100, 50, true) {
                @Override
                public void applyValue() {
                    setChanged();
                    requireMarker().endVolume = (byte) Math.round(value * 127.0f);
                }
            };
            buttonDelete = Button.builder(Component.literal("Del"), button -> {
                setChanged();
                volumeMarkers.remove(requireMarker());
                close();
            }).bounds(0, 0, 25, 12).build();
            buttonExit = Button.builder(Component.translatable("note.exitButton"), button -> close()).bounds(0, 0, 10, 10).build();

            children[0] = sliderStartVolume;
            children[1] = sliderEndVolume;
            children[2] = buttonDelete;
            children[3] = buttonExit;
        }

        private void setChanged() {
            if (!changed) {
                changed = true;
                dirtyFlag.hasNotes = true;
                pushUndo();
            }
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor guiGraphics) {
            if (this.visible && marker != null) {
                guiGraphics.fill(getX(), getY(), getX() + width, getY() + height, 0xFFEEEEEE);
                Minecraft minecraft = Minecraft.getInstance();
                Font font = minecraft.font;

                // Draw marker type label
                String typeLabel = marker.isCrescendo() ? "Crescendo" : "Decrescendo";
                int typeColor = marker.isCrescendo() ? 0xFFAA2222 : 0xFF22AA22;
                guiGraphics.text(font, typeLabel, getX() + 5, getY() + 5, typeColor, false);

                // Draw duration info
                int duration = marker.endTime - marker.startTime;
                guiGraphics.text(font, duration + " beats", getX() + 5, getY() + 18, 0xFF333333, false);

                for (AbstractWidget widget : children) {
                    widget.extractRenderState(guiGraphics);
                }
            }
        }

        public void appear(int x, int y, VolumeMarker marker) {
            if (noteEditBox != null) {
                noteEditBox.close();
            }
            if (brushEffectBox != null) {
                brushEffectBox.close();
            }
            if (selectionEditBox != null) {
                selectionEditBox.close();
            }
            changed = false;
            this.draggedSlider = null;
            x = Math.max(0, Math.min(x, GuiMusicSheet.this.width - width));
            y = Math.max(0, Math.min(y, GuiMusicSheet.this.height - height));
            this.setX(x);
            this.setY(y);
            this.visible = true;
            this.active = true;
            this.marker = marker;

            sliderStartVolume.setX(x + 10);
            sliderStartVolume.setY(y + 30);
            sliderStartVolume.setSliderValue(marker.startVolume / 127.0f * 100.0f);

            sliderEndVolume.setX(x + 10);
            sliderEndVolume.setY(y + 45);
            sliderEndVolume.setSliderValue(marker.endVolume / 127.0f * 100.0f);

            buttonDelete.setX(x + 5);
            buttonDelete.setY(y + 60);

            buttonExit.setX(x + width - 15);
            buttonExit.setY(y + 2);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
            double mouseX = event.x();
            double mouseY = event.y();
            if (this.active && this.visible) {
                if (event.button() == InputConstants.MOUSE_BUTTON_MIDDLE) {
                    close();
                }

                for (AbstractWidget widget : children) {
                    if (mouseX >= widget.getX() && mouseX < widget.getX() + widget.getWidth() &&
                            mouseY >= widget.getY() && mouseY < widget.getY() + widget.getHeight()) {
                        if (widget instanceof BetterSlider slider) {
                            draggedSlider = slider;
                        }
                        pressSilently(widget, event, isDoubleClick);
                        return true;
                    }
                }

                boolean flag = this.active && this.visible && this.isMouseOver(mouseX, mouseY);
                if (!flag) {
                    close();
                }
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
            // The drag stays with the slider that was pressed, so slipping onto the other one does not move it
            if (draggedSlider != null && draggedSlider.active && draggedSlider.isVisible()) {
                draggedSlider.mouseDragged(event, deltaX, deltaY);
            }
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput pNarrationElementOutput) {
            defaultButtonNarrationText(pNarrationElementOutput);
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            draggedSlider = null;
            return true;
        }

        private void close() {
            this.visible = false;
            this.active = false;
        }

        private VolumeMarker requireMarker() {
            return Objects.requireNonNull(marker, "marker edit target is not initialized");
        }
    }

    /**
     * Box opened from the brush effect button that sets up the vibrato every newly placed note gets.
     */
    public class BrushEffectBox extends AbstractWidget {
        private static final int TITLE_Y = 4;
        private static final int VIBRATO_Y = 15;
        public final Button buttonExit;
        final VibratoControls vibrato;
        private final AbstractWidget[] children;
        private @Nullable BetterSlider draggedSlider;

        BrushEffectBox() {
            super(0, 0, 104, VIBRATO_Y + VibratoControls.COLLAPSED_HEIGHT, Component.translatable("note.brushEffect.title"));
            vibrato = new VibratoControls() {
                @Override
                NoteEvent target() {
                    return brushEffect;
                }

                @Override
                void afterToggle() {
                    updateControls();
                }
            };
            buttonExit = Button.builder(Component.translatable("note.exitButton"), button -> close()).bounds(0, 0, 10, 10).build();
            AbstractWidget[] vibratoWidgets = vibrato.widgets();
            children = Arrays.copyOf(vibratoWidgets, vibratoWidgets.length + 1);
            children[vibratoWidgets.length] = buttonExit;
        }

        void appear(int x, int y) {
            if (noteEditBox != null) {
                noteEditBox.close();
            }
            if (markerEditBox != null) {
                markerEditBox.close();
            }
            if (selectionEditBox != null) {
                selectionEditBox.close();
            }
            draggedSlider = null;
            setPosition(Math.max(0, Math.min(x, GuiMusicSheet.this.width - width)), y);
            visible = true;
            active = true;
            vibrato.loadFromTarget();
            updateControls();
        }

        private void updateControls() {
            vibrato.refresh();
            requireWidget(buttonBrushEffect, "buttonBrushEffect").setMessage(brushEffectLabel());
            height = VIBRATO_Y + vibrato.height();
            setY(Math.max(0, Math.min(getY(), GuiMusicSheet.this.height - height)));
            vibrato.layout(getX() + 5, getY() + VIBRATO_Y);
            buttonExit.setPosition(getX() + width - 13, getY() + 2);
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor guiGraphics) {
            int mouseX = guiGraphics.mouseX();
            int mouseY = guiGraphics.mouseY();
            guiGraphics.fill(getX(), getY(), getX() + width, getY() + height, 0xFFEEEEEE);
            Font font = Minecraft.getInstance().font;
            guiGraphics.text(font, getMessage(), getX() + 5, getY() + TITLE_Y, 0xFF333333, false);
            vibrato.renderPreview(guiGraphics, brushNoteVolume());
            for (AbstractWidget widget : children) {
                widget.extractRenderState(guiGraphics);
            }

            Component tooltip = buttonExit.isHovered() ? Component.translatable("note.closeNoteTooltip") : vibrato.hoveredTooltip();
            if (tooltip != null) {
                guiGraphics.setTooltipForNextFrame(font, tooltip, mouseX, mouseY);
            }
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
            if (!active || !visible) {
                return false;
            }
            if (event.button() == InputConstants.MOUSE_BUTTON_MIDDLE) {
                close();
            }
            for (AbstractWidget widget : children) {
                if (widget.isMouseOver(event.x(), event.y())) {
                    if (widget instanceof BetterSlider slider) {
                        draggedSlider = slider;
                    }
                    pressSilently(widget, event, isDoubleClick);
                    return true;
                }
            }
            if (!isMouseOver(event.x(), event.y())) {
                close();
            }
            return true;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
            // The drag stays with the slider that was pressed, so slipping onto a neighboring one does not move it
            if (draggedSlider != null && draggedSlider.active && draggedSlider.isVisible()) {
                draggedSlider.mouseDragged(event, deltaX, deltaY);
            }
            return true;
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            draggedSlider = null;
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {
            defaultButtonNarrationText(narrationElementOutput);
        }

        private void close() {
            visible = false;
            active = false;
        }
    }

    /**
     * Box opened from the selection's edit button that changes the volume, pitch and vibrato of every selected note at once.
     */
    public class SelectionEditBox extends AbstractWidget {
        static final int MAX_PITCH_SHIFT = 48;
        private static final int TITLE_Y = 4;
        private static final int FIRST_ROW_Y = 15;
        private static final int ROW_HEIGHT = 12;
        private static final int STEP_BUTTON_WIDTH = 10;
        private static final int ACTION_BUTTON_WIDTH = 46;
        private static final int ACTION_BUTTON_HEIGHT = 12;
        private static final int BOTTOM_PADDING = 3;
        final Button buttonSetVolume;
        final BetterSlider sliderVolume;
        final Button buttonPitchDown;
        final BetterSlider sliderPitch;
        final Button buttonPitchUp;
        final Button buttonRemoveVibrato;
        final VibratoControls vibrato;
        final Button buttonApply;
        final Button buttonCancel;
        // The vibrato that applying gives every selected note while it is on; its settings are kept between openings
        final NoteEvent vibratoTemplate = new NoteEvent();
        private final AbstractWidget[] children;
        boolean setVolume;
        boolean removeVibrato;
        private @Nullable BetterSlider draggedSlider;

        SelectionEditBox() {
            super(0, 0, VibratoControls.WIDTH + 10, 0, Component.empty());
            int rowWidth = VibratoControls.WIDTH;
            buttonSetVolume = Button.builder(Component.empty(), button -> {
                setVolume = !setVolume;
                updateControls();
            }).bounds(0, 0, rowWidth, 10).build();
            sliderVolume = new BetterSlider(0, 0, rowWidth, 10, Component.literal("Vol "), Component.empty(), 0, 100, 50, true) {
                @Override
                public void applyValue() {
                    // Read when the changes are applied
                }
            };
            buttonPitchDown = Button.builder(Component.translatable(NOTE_LEFT_STR_KEY), button -> stepPitch(-1))
                    .bounds(0, 0, STEP_BUTTON_WIDTH, 10).build();
            sliderPitch = new BetterSlider(0, 0, rowWidth - 2 * (STEP_BUTTON_WIDTH + 2), 10,
                    Component.translatable("note.selectionEdit.pitch"), Component.empty(), -MAX_PITCH_SHIFT, MAX_PITCH_SHIFT, 0, true) {
                @Override
                public void applyValue() {
                    // Read when the changes are applied
                }
            };
            buttonPitchUp = Button.builder(Component.translatable(NOTE_RIGHT_STR_KEY), button -> stepPitch(1))
                    .bounds(0, 0, STEP_BUTTON_WIDTH, 10).build();
            buttonRemoveVibrato = Button.builder(Component.empty(), button -> {
                removeVibrato = !removeVibrato;
                if (removeVibrato) {
                    vibratoTemplate.setVibratoEnabled(false);
                }
                updateControls();
            }).bounds(0, 0, rowWidth, 10).build();
            vibrato = new VibratoControls() {
                @Override
                NoteEvent target() {
                    return vibratoTemplate;
                }

                @Override
                void afterToggle() {
                    if (vibratoTemplate.hasVibrato()) {
                        removeVibrato = false;
                    }
                    updateControls();
                }

                @Override
                Component buttonLabel(boolean on) {
                    return toggleLabel("note.selectionEdit.setVibrato", on);
                }
            };
            buttonApply = Button.builder(Component.translatable("note.selectionEdit.apply"), button -> apply())
                    .bounds(0, 0, ACTION_BUTTON_WIDTH, ACTION_BUTTON_HEIGHT).build();
            buttonCancel = Button.builder(Component.translatable("gui.cancel"), button -> close())
                    .bounds(0, 0, ACTION_BUTTON_WIDTH, ACTION_BUTTON_HEIGHT).build();

            List<AbstractWidget> widgets = new ArrayList<>(List.of(buttonSetVolume, sliderVolume, buttonPitchDown, sliderPitch,
                    buttonPitchUp, buttonRemoveVibrato));
            widgets.addAll(Arrays.asList(vibrato.widgets()));
            widgets.add(buttonApply);
            widgets.add(buttonCancel);
            children = widgets.toArray(new AbstractWidget[0]);
        }

        void appear(int x, int y) {
            if (noteEditBox != null) {
                noteEditBox.close();
            }
            if (markerEditBox != null) {
                markerEditBox.close();
            }
            if (brushEffectBox != null) {
                brushEffectBox.close();
            }
            draggedSlider = null;
            setVolume = false;
            removeVibrato = false;
            vibratoTemplate.setVibratoEnabled(false);
            vibrato.loadFromTarget();
            sliderPitch.setSliderValue(0);
            List<NoteEvent> selected = selectedNotes();
            if (!selected.isEmpty()) {
                double averageVolume = selected.stream().mapToInt(event -> event.volume).average().orElse(0);
                sliderVolume.setSliderValue(averageVolume / 127.0 * 100.0);
            }
            setPosition(Math.max(0, Math.min(x, GuiMusicSheet.this.width - width)), y);
            visible = true;
            active = true;
            updateControls();
        }

        private void stepPitch(int step) {
            sliderPitch.setSliderValue(sliderPitch.getValue() + step);
        }

        private byte chosenVolume() {
            return (byte) Math.round(sliderVolume.getValue() / 100.0 * 127.0);
        }

        private void updateControls() {
            vibrato.refresh();
            buttonSetVolume.setMessage(toggleLabel("note.selectionEdit.setVolume", setVolume));
            buttonRemoveVibrato.setMessage(toggleLabel("note.selectionEdit.removeVibrato", removeVibrato));
            sliderVolume.setVisible(setVolume);
            sliderVolume.active = setVolume;
            int rows = setVolume ? 4 : 3;
            height = FIRST_ROW_Y + rows * ROW_HEIGHT + vibrato.height() + ACTION_BUTTON_HEIGHT + BOTTOM_PADDING;
            setY(Math.max(0, Math.min(getY(), GuiMusicSheet.this.height - height)));

            int x = getX() + 5;
            int y = getY() + FIRST_ROW_Y;
            buttonSetVolume.setPosition(x, y);
            if (setVolume) {
                y += ROW_HEIGHT;
                sliderVolume.setPosition(x, y);
            }
            y += ROW_HEIGHT;
            buttonPitchDown.setPosition(x, y);
            sliderPitch.setPosition(x + STEP_BUTTON_WIDTH + 2, y);
            buttonPitchUp.setPosition(x + VibratoControls.WIDTH - STEP_BUTTON_WIDTH, y);
            y += ROW_HEIGHT;
            buttonRemoveVibrato.setPosition(x, y);
            y += ROW_HEIGHT;
            vibrato.layout(x, y);
            y += vibrato.height();
            buttonApply.setPosition(x, y);
            buttonCancel.setPosition(x + VibratoControls.WIDTH - ACTION_BUTTON_WIDTH, y);
        }

        // Undoable in one step; a pitch shift moves the selected notes and markers, clamped to the instrument range
        void apply() {
            List<NoteEvent> selected = selectedNotes();
            List<VolumeMarker> selectedMarkers = volumeMarkers.stream().filter(GuiMusicSheet.this::isSelected).toList();
            int shift = (int) Math.round(sliderPitch.getValue());
            boolean setVibrato = vibratoTemplate.hasVibrato();
            boolean changesNotes = !selected.isEmpty() && (setVolume || shift != 0 || setVibrato || removeVibrato);
            if (changesNotes || (shift != 0 && !selectedMarkers.isEmpty())) {
                pushUndo();
                dirtyFlag.hasNotes = true;
                dirtyFlag.hasLength = true;
                byte volume = chosenVolume();
                for (NoteEvent event : selected) {
                    if (setVolume) {
                        event.volume = volume;
                    }
                    if (setVibrato) {
                        event.copyVibratoFrom(vibratoTemplate);
                    } else if (removeVibrato) {
                        event.setVibratoEnabled(false);
                    }
                    event.note = clampNoteToEditableRange(event.note + shift);
                }
                if (shift != 0) {
                    removeStackedNotes(selected);
                    for (VolumeMarker marker : selectedMarkers) {
                        marker.lowNote = clampNoteToEditableRange(marker.lowNote + shift);
                        marker.highNote = clampNoteToEditableRange(marker.highNote + shift);
                    }
                    removeOverlappedMarkers(selectedMarkers);
                    if (rectSelection) {
                        rectSelectNoteTop = clampNoteToEditableRange(rectSelectNoteTop + shift);
                        rectSelectNoteBottom = clampNoteToEditableRange(rectSelectNoteBottom + shift);
                        rectSelectNoteStart = clampNoteToEditableRange(rectSelectNoteStart + shift);
                    }
                    updateLength();
                }
            }
            close();
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor guiGraphics) {
            int mouseX = guiGraphics.mouseX();
            int mouseY = guiGraphics.mouseY();
            guiGraphics.fill(getX(), getY(), getX() + width, getY() + height, 0xFFEEEEEE);
            Font font = Minecraft.getInstance().font;
            guiGraphics.text(font, Component.translatable("note.selectionEdit.title", selectedNotes().size()),
                    getX() + 5, getY() + TITLE_Y, 0xFF333333, false);
            vibrato.renderPreview(guiGraphics, chosenVolume());
            for (AbstractWidget widget : children) {
                widget.extractRenderState(guiGraphics);
            }

            Component tooltip = sliderPitch.isHovered() ? Component.translatable("note.selectionEdit.pitchTooltip") : vibrato.hoveredTooltip();
            if (tooltip != null) {
                guiGraphics.setTooltipForNextFrame(font, tooltip, mouseX, mouseY);
            }
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
            if (!active || !visible) {
                return false;
            }
            if (event.button() == InputConstants.MOUSE_BUTTON_MIDDLE) {
                close();
            }
            for (AbstractWidget widget : children) {
                if (widget.isMouseOver(event.x(), event.y())) {
                    if (widget instanceof BetterSlider slider) {
                        draggedSlider = slider;
                    }
                    pressSilently(widget, event, isDoubleClick);
                    return true;
                }
            }
            if (!isMouseOver(event.x(), event.y())) {
                close();
            }
            return true;
        }

        @Override
        public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
            // The drag stays with the slider that was pressed, so slipping onto a neighboring one does not move it
            if (draggedSlider != null && draggedSlider.active && draggedSlider.isVisible()) {
                draggedSlider.mouseDragged(event, deltaX, deltaY);
            }
            return true;
        }

        @Override
        public boolean mouseReleased(MouseButtonEvent event) {
            draggedSlider = null;
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narrationElementOutput) {
            defaultButtonNarrationText(narrationElementOutput);
        }

        void close() {
            visible = false;
            active = false;
        }
    }

    // A toggle button's label, ticked and green while the toggle is on
    private static Component toggleLabel(String key, boolean on) {
        MutableComponent label = Component.translatable(key);
        return on ? Component.literal("✔ ").append(label).withStyle(ChatFormatting.GREEN) : label;
    }

    // The volume, out of 127, that the brush gives each note it places
    static byte brushNoteVolume() {
        return (byte) (127.f * brushVolume);
    }

    // The brush effect button's label, tinted in the vibrato colour while the brush adds vibrato
    private static Component brushEffectLabel() {
        MutableComponent label = Component.literal("N Effect");
        return brushEffect.hasVibrato() ? label.withColor(VIBRATO_WAVE_COLOR & 0xFFFFFF) : label;
    }

    static int getCurrentOctave() {
        return currentOctave;
    }

    static void setCurrentOctave(int currentOctave) {
        GuiMusicSheet.currentOctave = currentOctave;
    }
}

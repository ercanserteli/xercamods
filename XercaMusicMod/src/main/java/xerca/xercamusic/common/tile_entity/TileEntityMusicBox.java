package xerca.xercamusic.common.tile_entity;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Clearable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import xerca.xercamusic.client.MusicManagerClient;
import xerca.xercamusic.client.SoundController;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.VolumeMarker;
import xerca.xercamusic.common.block.BlockMusicBox;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.ItemMusicSheet;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.packets.clientbound.MusicBoxUpdatePacket;

import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;

import static xerca.xercamusic.common.Mod.sendToClient;

public class TileEntityMusicBox extends BlockEntity implements Clearable {
    private final ArrayList<NoteEvent> notes = new ArrayList<>();
    private final ArrayList<VolumeMarker> volumeMarkers = new ArrayList<>();
    private @Nullable UUID warnedMissingSheetId;
    private int warnedMissingSheetVersion = -1;
    private boolean isPlaying;
    // Set once the client asked for the sheet's song, so a slow or missing reply is not requested again every tick
    private boolean musicRequested;
    private boolean oldPoweredState;
    private boolean isPowering;
    private boolean firstBlockUpdate = true;
    private ItemStack sheetStack = ItemStack.EMPTY;
    private ItemStack instrumentStack = ItemStack.EMPTY;
    private byte bps;
    private float volume;
    private int poweringAge;
    private int playingAge;
    private int length;
    private @Nullable SoundController soundController;
    private static final String KEY_NOTE = "note";
    private static final String KEY_INS_ID = "instrument_id";
    private static final String KEY_INSTRUMENT = "instrument";
    // Only in the update tag, so a client that starts tracking a playing box joins the song where it is
    private static final String KEY_PLAYING_AGE = "playing_age";

    private static byte sanitizeBps(int bps) {
        return (byte) Math.clamp(bps, 1, 50);
    }

    private static float sanitizeVolume(float volume) {
        return Math.clamp(volume, 0.0f, 1.0f);
    }

    public TileEntityMusicBox(BlockPos blockPos, BlockState blockState) {
        super(BlockEntities.MUSIC_BOX, blockPos, blockState);
        boolean powered = blockState.getValue(BlockMusicBox.POWERED);
        if (powered) {
            oldPoweredState = true;
        }
        // The pulse timer is not saved, so a box loaded mid pulse restarts it to end the pulse
        if (blockState.getValue(BlockMusicBox.POWERING)) {
            isPowering = true;
        }
    }

    public static void tick(Level level, BlockPos blockPos, BlockState state, TileEntityMusicBox t) {
        t.loadMusicData(level);
        if (t.finishPoweringPulseIfExpired()) {
            return;
        }
        if (!t.hasPlaybackItems()) {
            t.stopPlayback();
            // Power changes still count, so inserting the last item into a powered box does not start it on only some clients
            t.oldPoweredState = state.getValue(BlockMusicBox.POWERED);
            return;
        }
        t.handlePowerChange(state, blockPos);
        t.advancePlayback(state);
    }

    private void loadMusicData(Level level) {
        if (sheetStack.isEmpty() || !notes.isEmpty() || ItemMusicSheet.isEmptySheet(sheetStack)) {
            return;
        }

        UUID id = sheetStack.get(Items.SHEET_ID);
        int version = sheetStack.getOrDefault(Items.SHEET_VERSION, -1);
        byte sheetBps = sheetStack.getOrDefault(Items.SHEET_BPS, (byte) 0);
        int sheetLength = sheetStack.getOrDefault(Items.SHEET_LENGTH, 0);
        if (id == null || version < 0 || sheetBps <= 0 || sheetLength <= 0) {
            return;
        }

        if (level.isClientSide()) {
            if (musicRequested) {
                return;
            }
            musicRequested = true;
            MusicManagerClient.checkMusicDataAndRun(id, version, () -> {
                // The sheet may have been swapped while its music was downloading
                if (!id.equals(sheetStack.get(Items.SHEET_ID)) || version != sheetStack.getOrDefault(Items.SHEET_VERSION, -1)) {
                    return;
                }
                MusicManager.MusicData data = MusicManagerClient.getMusicData(id, version);
                if (data != null) {
                    applyMusicData(data);
                }
            });
            return;
        }

        MinecraftServer server = level.getServer();
        if (server == null) {
            return;
        }
        MusicManager.MusicData data = MusicManager.getMusicData(id, version, server);
        if (data == null) {
            warnMissingSheetOnce(id, version);
            return;
        }
        applyMusicData(data);
        clearWarnedMissingSheet();
    }

    private void applyMusicData(MusicManager.MusicData data) {
        notes.clear();
        notes.addAll(data.notes());
        volumeMarkers.clear();
        if (data.volumeMarkers() != null) {
            volumeMarkers.addAll(data.volumeMarkers());
        }
        // A client that was still fetching the song when the box got powered starts playing once it arrives
        if (isPlaying && !isRemoved()) {
            musicStart(this, worldPosition);
        }
    }

    private boolean finishPoweringPulseIfExpired() {
        if (!isPowering) {
            return false;
        }
        if (poweringAge < 10) {
            poweringAge++;
            return false;
        }
        stopPowering();
        return true;
    }

    private boolean hasPlaybackItems() {
        return !sheetStack.isEmpty() && getInstrument() != null;
    }

    private void stopPlayback() {
        stopSoundController();
        isPlaying = false;
    }

    private void handlePowerChange(BlockState state, BlockPos blockPos) {
        boolean powered = state.getValue(BlockMusicBox.POWERED);
        if (powered == oldPoweredState) {
            return;
        }
        oldPoweredState = powered;
        if (!powered) {
            return;
        }

        isPlaying = !isPlaying;
        poweringAge = 0;
        playingAge = 0;
        if (isPlaying) {
            musicStart(this, blockPos);
        } else {
            stopSoundController();
        }
    }

    private void advancePlayback(BlockState state) {
        if (!isPlaying) {
            return;
        }
        playingAge++;
        if (playingAge >= beatsToTicks(length)) {
            musicOver(this, state);
        }
    }

    private void stopSoundController() {
        if (soundController != null) {
            soundController.setStop();
        }
    }

    public static void musicOver(TileEntityMusicBox t, BlockState state) {
        t.poweringAge = 0;
        t.isPlaying = false;
        t.isPowering = true;

        Level level = t.level;
        if (level != null) {
            Direction rightSide = state.getValue(HorizontalDirectionalBlock.FACING).getClockWise();
            level.setBlockAndUpdate(t.worldPosition, state.setValue(BlockMusicBox.POWERING, true));

            BlockPos neighbor = t.worldPosition.relative(rightSide);
            level.neighborChanged(neighbor, t.getBlockState().getBlock(), t.worldPosition);
            level.updateNeighborsAtExceptFromFacing(neighbor, t.getBlockState().getBlock(), rightSide.getOpposite());
        }
    }

    public static void musicStart(TileEntityMusicBox t, BlockPos blockPos) {
        IItemInstrument instrument = t.getInstrument();
        if (t.level != null && t.level.isClientSide() && instrument != null) {
            if (t.soundController != null) {
                t.soundController.setStop();
            }
            // Copies, since loading the block entity again clears these lists while the controller reads them
            t.soundController = new SoundController(new ArrayList<>(t.notes), new ArrayList<>(t.volumeMarkers),
                    blockPos.getX(), blockPos.getY(), blockPos.getZ(), instrument, t.bps, t.volume, t, t.playingAge);
            t.soundController.start();
        }
    }

    @Override
    public void saveAdditional(CompoundTag parent, HolderLookup.@NotNull Provider levelRegistry) {
        super.saveAdditional(parent, levelRegistry);

        if (!this.sheetStack.isEmpty()) {
            parent.put(KEY_NOTE, sheetStack.save(levelRegistry));
        }
        if (!this.instrumentStack.isEmpty()) {
            parent.put(KEY_INSTRUMENT, instrumentStack.save(levelRegistry));
        }
    }

    @Override
    public void loadAdditional(CompoundTag parent, HolderLookup.@NotNull Provider levelRegistry) {
        super.loadAdditional(parent, levelRegistry);
        if (parent.contains(KEY_NOTE, Tag.TAG_COMPOUND)) {
            ItemStack.parse(levelRegistry, parent.getCompound(KEY_NOTE)).ifPresent(sheet -> setSheetStack(sheet, false));
        }
        Optional<ItemStack> instrument = parent.contains(KEY_INSTRUMENT, Tag.TAG_COMPOUND)
                ? ItemStack.parse(levelRegistry, parent.getCompound(KEY_INSTRUMENT)) : Optional.empty();
        if (instrument.isPresent()) {
            this.setInstrument(instrument.get());
        } else if (parent.contains(KEY_INS_ID, Tag.TAG_STRING)) {
            this.setInstrument(new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(parent.getString(KEY_INS_ID)))));
        }
        if (parent.contains(KEY_PLAYING_AGE, Tag.TAG_INT)) {
            isPlaying = true;
            playingAge = parent.getInt(KEY_PLAYING_AGE);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.@NotNull Provider registries) {
        CompoundTag tag = this.saveWithFullMetadata(registries);
        if (isPlaying) {
            tag.putInt(KEY_PLAYING_AGE, playingAge);
        }
        return tag;
    }

    private void stopPowering() {
        BlockState state = this.getBlockState();
        if (level != null) {
            level.setBlockAndUpdate(worldPosition, state.setValue(BlockMusicBox.POWERING, false));
        }
        isPowering = false;
        poweringAge = 0;
    }

    private int beatsToTicks(int beats) {
        return Math.max(1, Math.round(beats * 20.0f / Math.max(1, bps)));
    }

    public ItemStack getSheetStack() {
        return sheetStack;
    }

    private void warnMissingSheetOnce(UUID id, int version) {
        if (!id.equals(warnedMissingSheetId) || warnedMissingSheetVersion != version) {
            Mod.LOGGER.warn("Unknown music sheet (id: {}, version: {})", id, version);
            warnedMissingSheetId = id;
            warnedMissingSheetVersion = version;
        }
    }

    private void clearWarnedMissingSheet() {
        warnedMissingSheetId = null;
        warnedMissingSheetVersion = -1;
    }

    public void setSheetStack(ItemStack sheetStack, boolean updateClient) {
        if (sheetStack.getItem() instanceof ItemMusicSheet) {
            if (updateClient && level != null && !level.isClientSide()) {
                updateClient(sheetStack, instrumentStack);
            }

            this.sheetStack = sheetStack;
            clearWarnedMissingSheet();
            musicRequested = false;
            this.notes.clear();
            this.volumeMarkers.clear();
            if (!ItemMusicSheet.isEmptySheet(sheetStack)) {
                bps = sanitizeBps(sheetStack.getOrDefault(Items.SHEET_BPS, (byte) 8));
                volume = sanitizeVolume(sheetStack.getOrDefault(Items.SHEET_VOLUME, 1.f));
                length = sheetStack.getOrDefault(Items.SHEET_LENGTH, 0);
            }
            setChanged();
        }
    }

    public void removeSheetStack() {
        if (!this.sheetStack.isEmpty()) {
            if (level != null && !level.isClientSide()) {
                updateClient(ItemStack.EMPTY, instrumentStack);
            }

            this.sheetStack = ItemStack.EMPTY;
            clearWarnedMissingSheet();
            musicRequested = false;
            this.notes.clear();
            this.volumeMarkers.clear();
            setChanged();
        }
    }

    @Nullable
    public IItemInstrument getInstrument() {
        return instrumentStack.getItem() instanceof IItemInstrument instrument ? instrument : null;
    }

    public ItemStack getInstrumentStack() {
        return instrumentStack;
    }

    public void setInstrument(ItemStack instrument) {
        if (instrument.getItem() instanceof IItemInstrument) {
            if (level != null && !level.isClientSide()) {
                updateClient(null, instrument);
            }

            this.instrumentStack = instrument.copyWithCount(1);
            setChanged();
        }
    }

    // Commands such as /setblock and /clone clear the box before replacing it, so its contents are neither dropped nor duplicated
    @Override
    public void clearContent() {
        sheetStack = ItemStack.EMPTY;
        instrumentStack = ItemStack.EMPTY;
    }

    public void removeInstrument() {
        if (!this.instrumentStack.isEmpty()) {
            if (level != null && !level.isClientSide()) {
                updateClient(null, ItemStack.EMPTY);
            }

            this.instrumentStack = ItemStack.EMPTY;
            setChanged();
        }
    }

    // Send update to clients
    private void updateClient(@Nullable ItemStack sheetStack, ItemStack instrument) {
        MusicBoxUpdatePacket packet = MusicBoxUpdatePacket.create(worldPosition, sheetStack, instrument);
        for (ServerPlayer player : PlayerLookup.tracking(this)) {
            sendToClient(player, packet);
        }
    }

    // fix to sync client state after the block was moved
    @Override
    public @Nullable ClientboundBlockEntityDataPacket getUpdatePacket() {
        // send update only on the first block update to not send more packets than needed as updateClient() already does most of the functionality
        if (firstBlockUpdate) {
            firstBlockUpdate = false;
            if (level != null && getBlockState().getValue(BlockMusicBox.POWERING)) {
                stopPowering();
            }
            return ClientboundBlockEntityDataPacket.create(this);
        } else return null;
    }

    @Override
    public void setRemoved() {
        if (soundController != null) {
            soundController.setStop();
        }
        super.setRemoved();
    }
}

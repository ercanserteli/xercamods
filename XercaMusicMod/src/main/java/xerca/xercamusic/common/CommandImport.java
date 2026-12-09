package xerca.xercamusic.common;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import xerca.xercamusic.common.item.ItemMusicSheet;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.packets.clientbound.ImportMusicPacket;
import xerca.xercamusic.common.packets.clientbound.MusicDataResponsePacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static net.minecraft.network.chat.Component.translatable;
import static xerca.xercamusic.common.Mod.sendToClient;
import static xerca.xercamusic.common.item.ItemMusicSheet.*;

public final class CommandImport {
    private CommandImport() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("musicimport")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(p -> musicImport(p.getSource(), StringArgumentType.getString(p, "name"))))
        );
    }

    private static int musicImport(CommandSourceStack stack, String name) {
        Mod.LOGGER.debug("Music import called. name: {}", name);
        if (name.length() > ImportMusicPacket.MAX_NAME_LENGTH) {
            stack.sendFailure(translatable("xercamusic.import.fail.4", name));
            return 0;
        }

        ImportMusicPacket pack = new ImportMusicPacket(name);
        try {
            ServerPlayer player = stack.getPlayerOrException();
            sendToClient(player, pack);
        } catch (CommandSyntaxException e) {
            Mod.LOGGER.warn("Command source is not a player", e);
            return 0;
        }

        return 1;
    }

    public static void doImport(@Nullable CompoundTag tag, @Nullable List<NoteEvent> notes, @Nullable UUID importBufferId, Player player) {
        if (tag == null) {
            player.displayClientMessage(translatable("xercamusic.import.fail.5").withStyle(ChatFormatting.RED), false);
            Mod.LOGGER.warn("Broken sheet file: missing tag");
            return;
        }

        if (!sanitizeTag(tag, player)) {
            return;
        }

        // Checked before the music is stored, so a failed import leaves the saved songs as they were
        if (!canReceiveImportedSheet(player)) {
            discardUploadedNotes(tag, notes, importBufferId, player);
            return;
        }

        if (!loadAndSendMusicData(tag, notes, importBufferId, player)) {
            // load failed / broken / partial
            return;
        }

        giveImportedSheetToPlayer(tag, player);

        player.displayClientMessage(translatable("xercamusic.import.success").withStyle(ChatFormatting.GREEN), false);
    }

    private static boolean sanitizeTag(CompoundTag tag, Player player) {
        boolean hasAuthor = tag.getString(KEY_AUTHOR).isPresent();
        boolean hasTitle = tag.getString(KEY_TITLE).isPresent();
        boolean hasLegacyMusic = tag.contains(KEY_MUSIC_OLD);

        // only one of them is present -> broken
        if (hasAuthor ^ hasTitle) {
            player.displayClientMessage(translatable("xercamusic.import.fail.5").withStyle(ChatFormatting.RED), false);
            Mod.LOGGER.warn("Broken sheet file");
            return false;
        }

        if (hasTitle) {
            String title = tag.getStringOr(KEY_TITLE, "");
            if (title.length() > 16) {
                tag.putString(KEY_TITLE, title.substring(0, 16));
            }
        }

        if (hasAuthor) {
            String author = tag.getStringOr(KEY_AUTHOR, "");
            if (author.length() > 16) {
                tag.putString(KEY_AUTHOR, author.substring(0, 16));
            }
        }

        if (!hasLegacyMusic) {
            if (hasTitle) {
                if (tag.getInt(KEY_VERSION).isEmpty()) {
                    tag.putInt(KEY_VERSION, 1);
                }
            } else {
                tag.store(KEY_ID, UUIDUtil.CODEC, UUID.randomUUID());
                tag.putInt(KEY_VERSION, 1);
                tag.putInt(KEY_GENERATION, 0);
            }
        }

        int generation = tag.getIntOr(KEY_GENERATION, 0);
        // The sheet's generation component cannot hold a negative value, so the item could not be saved
        if (generation < 0) {
            player.displayClientMessage(translatable("xercamusic.import.fail.5").withStyle(ChatFormatting.RED), false);
            Mod.LOGGER.warn("Broken sheet file: invalid generation {}", generation);
            return false;
        }
        if (generation > 0 && generation < 3) {
            tag.putInt(KEY_GENERATION, generation + 1);
        }

        List<VolumeMarker> volumeMarkers = readVolumeMarkers(tag);
        if (volumeMarkers != null && !validateVolumeMarkers(volumeMarkers)) {
            player.displayClientMessage(translatable("xercamusic.import.fail.5").withStyle(ChatFormatting.RED), false);
            Mod.LOGGER.warn("Broken sheet file: overlapping or invalid volume markers");
            return false;
        }

        return true;
    }

    private static boolean loadAndSendMusicData(CompoundTag tag, @Nullable List<NoteEvent> notes, @Nullable UUID importBufferId, Player player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) {
            Mod.LOGGER.warn("Cannot import music data without a server");
            return false;
        }

        UUID tagId = tag.read(KEY_ID, UUIDUtil.CODEC).orElse(null);
        if (tagId != null && tag.contains(KEY_VERSION)) {
            int ver = tag.getIntOr(KEY_VERSION, 0);
            List<VolumeMarker> volumeMarkers = readVolumeMarkers(tag);

            if (notes == null) {
                // maybe it was sent in parts
                UUID bufferId = importBufferId != null ? importBufferId : tagId;
                notes = MusicManager.getFinishedNotesFromBuffer(player.getUUID(), bufferId);
                if (notes.isEmpty()) {
                    return false;
                }
            }

            // A signed song already on the server keeps its music, so an old or edited file cannot replace every copy of it
            MusicManager.MusicData existing = tag.getString(KEY_TITLE).isPresent() ? MusicManager.getMusicData(tagId, 0, server) : null;
            if (existing != null) {
                notes = existing.notes();
                volumeMarkers = existing.volumeMarkers();
                ver = existing.version();
                tag.putInt(KEY_VERSION, ver);
                tag.putInt(KEY_LENGTH, lengthOf(notes));
            } else {
                if (!validateNotes(notes, player)) {
                    return false;
                }
                if (!MusicDataResponsePacket.fitsInPayload(tagId, ver, notes, volumeMarkers)) {
                    player.displayClientMessage(translatable("xercamusic.import.fail.5").withStyle(ChatFormatting.RED), false);
                    Mod.LOGGER.warn("Sheet file is too large to send to clients");
                    return false;
                }
                MusicManager.setMusicData(tagId, ver, notes, volumeMarkers, server);
            }
            if (player instanceof ServerPlayer serverPlayer) {
                sendToClient(serverPlayer, new MusicDataResponsePacket(tagId, ver, notes, volumeMarkers));
            }
            return true;
        }

        if (tag.contains(KEY_MUSIC_OLD)) {
            // old version
            Mod.LOGGER.info("Old music file version");
            List<NoteEvent> converted = convertFromOld(tag, server);
            if (!validateNotes(converted, player)) {
                return false;
            }
            UUID id = tag.read(KEY_ID, UUIDUtil.CODEC).orElseThrow();
            int ver = tag.getIntOr(KEY_VERSION, 0);
            if (player instanceof ServerPlayer serverPlayer) {
                sendToClient(serverPlayer, new MusicDataResponsePacket(id, ver, converted, null));
            }
            return true;
        }

        Mod.LOGGER.warn("Broken music file");
        return false;
    }

    private static @Nullable List<VolumeMarker> readVolumeMarkers(CompoundTag tag) {
        ArrayList<VolumeMarker> volumeMarkers = new ArrayList<>();
        VolumeMarker.fillArrayFromNBT(volumeMarkers, tag);
        return volumeMarkers.isEmpty() ? null : volumeMarkers;
    }

    private static boolean validateNotes(List<NoteEvent> notes, Player player) {
        for (NoteEvent note : notes) {
            // Shortening a note in the editor keeps its waypoints, so only the format limits their count
            byte[] glissandoWaypoints = note.getEffectiveWaypoints();
            if (glissandoWaypoints != null && glissandoWaypoints.length > NoteEvent.MAX_GLISSANDO_WAYPOINTS) {
                player.displayClientMessage(translatable("xercamusic.import.fail.5").withStyle(ChatFormatting.RED), false);
                Mod.LOGGER.warn("Broken sheet file: note at time {} has {} glissando points, more than {}",
                        note.time, glissandoWaypoints.length, NoteEvent.MAX_GLISSANDO_WAYPOINTS);
                return false;
            }
        }
        return true;
    }

    private static boolean validateVolumeMarkers(List<VolumeMarker> volumeMarkers) {
        for (int i = 0; i < volumeMarkers.size(); i++) {
            VolumeMarker marker = volumeMarkers.get(i);
            if (!marker.isValid()) {
                return false;
            }
            for (int j = i + 1; j < volumeMarkers.size(); j++) {
                if (marker.overlaps(volumeMarkers.get(j))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int lengthOf(List<NoteEvent> notes) {
        int length = 0;
        for (NoteEvent note : notes) {
            length = Math.max(length, note.time + note.length);
        }
        return length;
    }

    private static boolean canReceiveImportedSheet(Player player) {
        if (player.isCreative()) {
            return true;
        }
        ItemStack mainHandItem = player.getMainHandItem();
        if (!(mainHandItem.getItem() instanceof ItemMusicSheet) || !isEmptySheet(mainHandItem)) {
            player.displayClientMessage(translatable("xercamusic.import.fail.1").withStyle(ChatFormatting.RED), false);
            return false;
        }
        return true;
    }

    private static void discardUploadedNotes(CompoundTag tag, @Nullable List<NoteEvent> notes, @Nullable UUID importBufferId, Player player) {
        UUID bufferId = importBufferId != null ? importBufferId : tag.read(KEY_ID, UUIDUtil.CODEC).orElse(null);
        if (notes == null && bufferId != null) {
            MusicManager.getFinishedNotesFromBuffer(player.getUUID(), bufferId);
        }
    }

    private static void giveImportedSheetToPlayer(CompoundTag tag, Player player) {
        if (player.isCreative()) {
            ItemStack itemStack = new ItemStack(Items.MUSIC_SHEET);
            importIntoStack(itemStack, tag);
            // A creative inventory with no room deletes what it is given, so the sheet is dropped instead
            if (player.getInventory().getFreeSlot() < 0 || !player.addItem(itemStack)) {
                player.drop(itemStack, false);
            }
            return;
        }

        importIntoStack(player.getMainHandItem(), tag);
    }


    private static void importIntoStack(ItemStack sheet, CompoundTag tag) {
        tag.read(KEY_ID, UUIDUtil.CODEC).ifPresent(id -> sheet.set(Items.SHEET_ID, id));
        sheet.set(Items.SHEET_GENERATION, tag.getIntOr(KEY_GENERATION, 0));
        sheet.set(Items.SHEET_VERSION, tag.getIntOr(KEY_VERSION, 0));
        sheet.set(Items.SHEET_LENGTH, tag.getIntOr(KEY_LENGTH, 0));
        tag.getByte(KEY_BPS).ifPresent(bps -> sheet.set(Items.SHEET_BPS, bps));
        tag.getByte(KEY_PREV_INSTRUMENT_LOCKED).ifPresent(locked -> sheet.set(Items.SHEET_PREV_INSTRUMENT_LOCKED, locked != 0));
        tag.getByte(KEY_PREV_INSTRUMENT).ifPresent(prev -> sheet.set(Items.SHEET_PREV_INSTRUMENT, prev));
        Optional<String> title = tag.getString(KEY_TITLE);
        Optional<String> author = tag.getString(KEY_AUTHOR);
        if (title.isPresent() && author.isPresent()) {
            sheet.set(Items.SHEET_TITLE, title.get());
            sheet.set(Items.SHEET_AUTHOR, author.get());
        }
        tag.getByte(KEY_HIGHLIGHT_INTERVAL).ifPresent(interval -> sheet.set(Items.SHEET_HIGHLIGHT_INTERVAL, interval));
        tag.getFloat(KEY_VOLUME).ifPresent(volume -> sheet.set(Items.SHEET_VOLUME, volume));
        updateStackSize(sheet);
    }
}

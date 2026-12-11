package xerca.xercamusic.tests;

import com.google.gson.JsonParser;
import com.mojang.serialization.Dynamic;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.client.MusicManagerClient;
import xerca.xercamusic.common.CommandExport;
import xerca.xercamusic.common.CommandImport;
import xerca.xercamusic.common.Mod;
import xerca.xercamusic.common.MusicClipboard;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;
import xerca.xercamusic.common.VolumeMarker;
import xerca.xercamusic.common.block.BlockInstrument;
import xerca.xercamusic.common.block.BlockMetronome;
import xerca.xercamusic.common.block.BlockMusicBox;
import xerca.xercamusic.common.block.BlockSteelpan;
import xerca.xercamusic.common.block.Blocks;
import xerca.xercamusic.common.entity.EntityMusicSpirit;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.ItemBlockInstrument;
import xerca.xercamusic.common.item.ItemMusicSheet;
import xerca.xercamusic.common.item.Items;
import xerca.xercamusic.common.item.RecipeNoteCloning;
import xerca.xercamusic.common.packets.clientbound.MusicBoxUpdatePacket;
import xerca.xercamusic.common.packets.clientbound.MusicDataResponsePacket;
import xerca.xercamusic.common.packets.clientbound.SingleNoteClientPacket;
import xerca.xercamusic.common.packets.clientbound.TripleNoteClientPacket;
import xerca.xercamusic.common.packets.serverbound.ImportMusicSendPacket;
import xerca.xercamusic.common.packets.serverbound.MusicEndedPacket;
import xerca.xercamusic.common.packets.serverbound.MusicEndedPacketHandler;
import xerca.xercamusic.common.packets.serverbound.MusicUpdatePacket;
import xerca.xercamusic.common.packets.serverbound.MusicUpdatePacketHandler;
import xerca.xercamusic.common.packets.serverbound.SendNotesPartToServerPacket;
import xerca.xercamusic.common.tile_entity.TileEntityMetronome;
import xerca.xercamusic.common.tile_entity.TileEntityMusicBox;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static xerca.xercamusic.tests.TestAsserts.assertTrue;

@SuppressWarnings({"unused", "PMD.AvoidAccessibilityAlteration"})
@GameTestHolder(Mod.MODID)
@PrefixGameTestTemplate(false)
public final class MusicRegressionGameTests {
    private static final String BASIC_TEMPLATE = "basic_test";
    private static final Field MUSIC_BOX_IS_PLAYING_FIELD;
    private static final Field MUSIC_BOX_BPS_FIELD;
    private static final Field MUSIC_BOX_VOLUME_FIELD;
    private static final Field MUSIC_BOX_WARNED_MISSING_SHEET_ID_FIELD;
    private static final Field MUSIC_BOX_WARNED_MISSING_SHEET_VERSION_FIELD;
    private static final Field METRONOME_AGE_FIELD;
    private static final Field METRONOME_OLD_POWERED_STATE_FIELD;
    // The oboe's top note is the widest stretch shipped, so no instrument may exceed it.
    private static final int MAX_SAMPLE_SHIFT_SEMITONES = 9;
    private static final Field METRONOME_COUNTDOWN_FIELD;
    private static final String PRE_GLISSANDO_CLIPBOARD_SAMPLE = "MgAAAD8AAAAEKAAAQBApABBAECgAIEAQKwAwQBA=";
    private static final String VERY_OLD_CLIPBOARD_SAMPLE = "JCAiGwAAGyIkIA==";

    static {
        try {
            MUSIC_BOX_IS_PLAYING_FIELD = TileEntityMusicBox.class.getDeclaredField("isPlaying");
            MUSIC_BOX_IS_PLAYING_FIELD.setAccessible(true);
            MUSIC_BOX_BPS_FIELD = TileEntityMusicBox.class.getDeclaredField("bps");
            MUSIC_BOX_BPS_FIELD.setAccessible(true);
            MUSIC_BOX_VOLUME_FIELD = TileEntityMusicBox.class.getDeclaredField("volume");
            MUSIC_BOX_VOLUME_FIELD.setAccessible(true);
            MUSIC_BOX_WARNED_MISSING_SHEET_ID_FIELD = TileEntityMusicBox.class.getDeclaredField("warnedMissingSheetId");
            MUSIC_BOX_WARNED_MISSING_SHEET_ID_FIELD.setAccessible(true);
            MUSIC_BOX_WARNED_MISSING_SHEET_VERSION_FIELD = TileEntityMusicBox.class.getDeclaredField("warnedMissingSheetVersion");
            MUSIC_BOX_WARNED_MISSING_SHEET_VERSION_FIELD.setAccessible(true);
            METRONOME_AGE_FIELD = TileEntityMetronome.class.getDeclaredField("age");
            METRONOME_AGE_FIELD.setAccessible(true);
            METRONOME_OLD_POWERED_STATE_FIELD = TileEntityMetronome.class.getDeclaredField("oldPoweredState");
            METRONOME_OLD_POWERED_STATE_FIELD.setAccessible(true);
            METRONOME_COUNTDOWN_FIELD = TileEntityMetronome.class.getDeclaredField("countDown");
            METRONOME_COUNTDOWN_FIELD.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static CompoundTag noteTag(int note, int time, int volume, int length) {
        CompoundTag tag = new CompoundTag();
        tag.putByte("n", (byte) note);
        tag.putShort("d", (short) time);
        tag.putByte("v", (byte) volume);
        tag.putByte("l", (byte) length);
        return tag;
    }

    private static TileEntityMusicBox requireMusicBox(GameTestHelper helper, BlockPos relativePos) {
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockEntity blockEntity = helper.getLevel().getBlockEntity(absolutePos);
        assertTrue(helper, blockEntity instanceof TileEntityMusicBox,
                "Expected music box block entity at " + relativePos);
        if (blockEntity instanceof TileEntityMusicBox musicBox) {
            return musicBox;
        }
        throw new IllegalStateException("Expected music box block entity at " + relativePos);
    }

    private static TileEntityMetronome requireMetronome(GameTestHelper helper, BlockPos relativePos) {
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockEntity blockEntity = helper.getLevel().getBlockEntity(absolutePos);
        assertTrue(helper, blockEntity instanceof TileEntityMetronome,
                "Expected metronome block entity at " + relativePos);
        if (blockEntity instanceof TileEntityMetronome metronome) {
            return metronome;
        }
        throw new IllegalStateException("Expected metronome block entity at " + relativePos);
    }

    private static EntityMusicSpirit requireSingleSpiritNear(GameTestHelper helper, BlockPos relativePos, String message) {
        AABB searchBox = new AABB(helper.absolutePos(relativePos)).inflate(2.5D, 2.5D, 2.5D);
        List<EntityMusicSpirit> spirits = helper.getLevel().getEntitiesOfClass(EntityMusicSpirit.class, searchBox, Entity::isAlive);
        assertTrue(helper, !spirits.isEmpty(), message);
        if (!spirits.isEmpty()) {
            return spirits.getFirst();
        }
        throw new IllegalStateException(message);
    }

    private static ItemEntity requireSingleDroppedItemNear(GameTestHelper helper, BlockPos relativePos, Item item, String message) {
        AABB searchBox = new AABB(helper.absolutePos(relativePos)).inflate(2.5D, 2.5D, 2.5D);
        List<ItemEntity> items = helper.getLevel().getEntitiesOfClass(ItemEntity.class, searchBox, it -> it.getItem().is(item));
        assertTrue(helper, !items.isEmpty(), message);
        if (!items.isEmpty()) {
            return items.getFirst();
        }
        throw new IllegalStateException(message);
    }

    private static int countSpiritsNear(GameTestHelper helper, BlockPos relativePos) {
        AABB searchBox = new AABB(helper.absolutePos(relativePos)).inflate(2.5D, 2.5D, 2.5D);
        return helper.getLevel().getEntitiesOfClass(EntityMusicSpirit.class, searchBox, Entity::isAlive).size();
    }

    private static int countDroppedItemsNear(GameTestHelper helper, BlockPos relativePos, Item item) {
        AABB searchBox = new AABB(helper.absolutePos(relativePos)).inflate(2.5D, 2.5D, 2.5D);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, searchBox, it -> it.getItem().is(item)).size();
    }

    private static void placeMusicBox(GameTestHelper helper, BlockPos relativePos, Direction facing) {
        BlockState state = Blocks.MUSIC_BOX.defaultBlockState()
                .setValue(BlockMusicBox.FACING, facing)
                .setValue(BlockMusicBox.POWERED, false)
                .setValue(BlockMusicBox.POWERING, false)
                .setValue(BlockMusicBox.HAS_MUSIC, false)
                .setValue(BlockMusicBox.HAS_INSTRUMENT, false);
        helper.getLevel().setBlockAndUpdate(helper.absolutePos(relativePos), state);
    }

    private static void placeMetronome(GameTestHelper helper, BlockPos relativePos, Direction facing, int bps, boolean powered) {
        BlockState state = Blocks.BLOCK_METRONOME.defaultBlockState()
                .setValue(BlockMetronome.FACING, facing)
                .setValue(BlockMetronome.BPS, bps)
                .setValue(BlockMetronome.POWERED, powered);
        helper.getLevel().setBlockAndUpdate(helper.absolutePos(relativePos), state);
    }

    private static void placePiano(GameTestHelper helper, BlockPos relativePos, Direction facing) {
        BlockState state = Blocks.PIANO.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing);
        helper.getLevel().setBlockAndUpdate(helper.absolutePos(relativePos), state);
    }

    private static UseResult useHeldItemOnBlock(GameTestHelper helper, Player player, ItemStack stack, BlockPos relativePos, Direction face) {
        player.setItemSlot(EquipmentSlot.MAINHAND, stack);
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolutePos), face, absolutePos, false);
        stack.useOn(new net.minecraft.world.item.context.UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        return new UseResult(player.getMainHandItem(), helper.getLevel().getBlockState(absolutePos));
    }

    private static ItemInteractionResult useBlockWithItem(GameTestHelper helper, Player player, ItemStack stack, BlockPos relativePos, Direction face) {
        player.setItemSlot(EquipmentSlot.MAINHAND, stack);
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockState state = helper.getLevel().getBlockState(absolutePos);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolutePos), face, absolutePos, false);
        if (state.getBlock() instanceof BlockMusicBox musicBox) {
            return musicBox.useItemOn(stack, state, helper.getLevel(), absolutePos, player, InteractionHand.MAIN_HAND, hit);
        }
        if (state.getBlock() instanceof BlockMetronome metronome) {
            return metronome.useItemOn(stack, state, helper.getLevel(), absolutePos, player, InteractionHand.MAIN_HAND, hit);
        }
        if (state.getBlock() instanceof xerca.xercamusic.common.block.BlockInstrument instrumentBlock) {
            return instrumentBlock.useItemOn(stack, state, helper.getLevel(), absolutePos, player, InteractionHand.MAIN_HAND, hit);
        }
        assertTrue(helper, false, "Unsupported block for useBlockWithItem: " + state.getBlock());
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    private static ItemInteractionResult useBlockFace(GameTestHelper helper, Player player, BlockPos relativePos, Direction face) {
        player.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockState state = helper.getLevel().getBlockState(absolutePos);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolutePos), face, absolutePos, false);
        if (state.getBlock() instanceof BlockMusicBox musicBox) {
            return musicBox.useItemOn(ItemStack.EMPTY, state, helper.getLevel(), absolutePos, player, InteractionHand.MAIN_HAND, hit);
        }
        if (state.getBlock() instanceof BlockMetronome metronome) {
            return metronome.useItemOn(ItemStack.EMPTY, state, helper.getLevel(), absolutePos, player, InteractionHand.MAIN_HAND, hit);
        }
        if (state.getBlock() instanceof xerca.xercamusic.common.block.BlockInstrument instrumentBlock) {
            return instrumentBlock.useItemOn(ItemStack.EMPTY, state, helper.getLevel(), absolutePos, player, InteractionHand.MAIN_HAND, hit);
        }
        assertTrue(helper, false, "Unsupported block for useBlockFace: " + state.getBlock());
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    private static InteractionResult useBlockWithoutItem(GameTestHelper helper, Player player, BlockPos relativePos, Direction face) {
        player.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockState state = helper.getLevel().getBlockState(absolutePos);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolutePos), face, absolutePos, false);
        if (state.getBlock() instanceof BlockMetronome metronome) {
            return metronome.useWithoutItem(state, helper.getLevel(), absolutePos, player, hit);
        }
        if (state.getBlock() instanceof xerca.xercamusic.common.block.BlockInstrument instrumentBlock) {
            return instrumentBlock.useWithoutItem(state, helper.getLevel(), absolutePos, player, hit);
        }
        assertTrue(helper, false, "Unsupported block for useBlockWithoutItem: " + state.getBlock());
        return InteractionResult.PASS;
    }

    // Tries the held item, empty hand, and item placement in vanilla server order.
    private static InteractionResult simulateServerUseItemOn(GameTestHelper helper, Player player, ItemStack stack, BlockPos relativePos, Direction face) {
        player.setItemSlot(EquipmentSlot.MAINHAND, stack);
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockState state = helper.getLevel().getBlockState(absolutePos);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(absolutePos), face, absolutePos, false);
        ItemInteractionResult itemResult = state.useItemOn(stack, helper.getLevel(), player, InteractionHand.MAIN_HAND, hit);
        if (itemResult.consumesAction()) {
            return itemResult.result();
        }
        if (itemResult == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            InteractionResult blockResult = state.useWithoutItem(helper.getLevel(), player, hit);
            if (blockResult.consumesAction()) {
                return blockResult;
            }
        }
        if (!stack.isEmpty()) {
            return stack.useOn(new net.minecraft.world.item.context.UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        }
        return InteractionResult.PASS;
    }

    private static ItemStack createSheetStack(GameTestHelper helper, int lengthBeats, int bps) {
        UUID id = UUID.randomUUID();
        ArrayList<NoteEvent> notes = new ArrayList<>();
        notes.add(new NoteEvent((byte) 64, (short) 0, (byte) 100, (byte) 1));
        MusicManager.setMusicData(id, 1, notes, null, helper.getLevel().getServer());

        ItemStack stack = new ItemStack(Items.MUSIC_SHEET);
        stack.set(Items.SHEET_ID, id);
        stack.set(Items.SHEET_VERSION, 1);
        stack.set(Items.SHEET_LENGTH, lengthBeats);
        stack.set(Items.SHEET_BPS, (byte) bps);
        stack.set(Items.SHEET_VOLUME, 1.0f);
        stack.set(Items.SHEET_TITLE, "test");
        return stack;
    }

    private static ItemStack createSheetStack(UUID id, int version, int generation, int lengthBeats, int bps, float volume,
                                              @Nullable String title,
                                              @Nullable String author) {
        ItemStack stack = new ItemStack(Items.MUSIC_SHEET);
        stack.set(Items.SHEET_ID, id);
        stack.set(Items.SHEET_VERSION, version);
        stack.set(Items.SHEET_GENERATION, generation);
        stack.set(Items.SHEET_LENGTH, lengthBeats);
        stack.set(Items.SHEET_BPS, (byte) bps);
        stack.set(Items.SHEET_VOLUME, volume);
        if (title != null) {
            stack.set(Items.SHEET_TITLE, title);
        }
        if (author != null) {
            stack.set(Items.SHEET_AUTHOR, author);
        }
        return stack;
    }

    private static Player makeMockSurvivalPlayer(GameTestHelper helper) {
        return helper.makeMockPlayer(GameType.SURVIVAL);
    }

    private static Path exportPath(String filename) {
        return Path.of("music_sheets", filename + ".sheet");
    }

    private static void deleteIfExists(GameTestHelper helper, Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            assertTrue(helper, false, "Failed to delete test export file " + path + ": " + e);
        }
    }

    private static CompoundTag readExportedTag(GameTestHelper helper, Path path) {
        assertTrue(helper, Files.exists(path), "Expected exported music sheet file at " + path);
        try {
            CompoundTag tag = NbtIo.read(path);
            assertTrue(helper, tag != null, "Expected exported music sheet NBT at " + path);
            if (tag != null) {
                return tag;
            }
            throw new IllegalStateException("Expected exported music sheet NBT at " + path);
        } catch (IOException e) {
            assertTrue(helper, false, "Failed to read exported music sheet " + path + ": " + e);
            return new CompoundTag();
        }
    }

    private static UUID requireSheetId(GameTestHelper helper, ItemStack stack, String message) {
        UUID id = stack.get(Items.SHEET_ID);
        assertTrue(helper, id != null, message);
        if (id != null) {
            return id;
        }
        throw new IllegalStateException(message);
    }

    private static MusicManager.MusicData requireMusicData(GameTestHelper helper, UUID id, int version, String message) {
        MusicManager.MusicData data = MusicManager.getMusicData(id, version, helper.getLevel().getServer());
        assertTrue(helper, data != null, message);
        if (data != null) {
            return data;
        }
        throw new IllegalStateException(message);
    }

    private static List<NoteEvent> notesFromTag(CompoundTag tag) {
        ArrayList<NoteEvent> notes = new ArrayList<>();
        NoteEvent.fillArrayFromNBT(notes, tag);
        return notes;
    }

    private static List<VolumeMarker> volumeMarkersFromTag(CompoundTag tag) {
        ArrayList<VolumeMarker> markers = new ArrayList<>();
        VolumeMarker.fillArrayFromNBT(markers, tag);
        return markers;
    }

    private static byte[] copyWrittenBytes(FriendlyByteBuf buf) {
        byte[] bytes = new byte[buf.writerIndex()];
        buf.getBytes(0, bytes);
        return bytes;
    }

    private static ItemStack findImportedSheet(Player player) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(Items.MUSIC_SHEET) && stack.get(Items.SHEET_ID) != null) {
                return stack;
            }
        }
        if (player.getMainHandItem().is(Items.MUSIC_SHEET) && player.getMainHandItem().get(Items.SHEET_ID) != null) {
            return player.getMainHandItem();
        }
        if (player.getOffhandItem().is(Items.MUSIC_SHEET) && player.getOffhandItem().get(Items.SHEET_ID) != null) {
            return player.getOffhandItem();
        }
        return ItemStack.EMPTY;
    }

    private static boolean isMusicBoxPlaying(GameTestHelper helper, TileEntityMusicBox musicBox) {
        try {
            return MUSIC_BOX_IS_PLAYING_FIELD.getBoolean(musicBox);
        } catch (IllegalAccessException e) {
            assertTrue(helper, false, "Failed to read music box isPlaying field: " + e);
            return false;
        }
    }

    private static byte getMusicBoxBps(GameTestHelper helper, TileEntityMusicBox musicBox) {
        try {
            return MUSIC_BOX_BPS_FIELD.getByte(musicBox);
        } catch (IllegalAccessException e) {
            assertTrue(helper, false, "Failed to read music box bps field: " + e);
            return 0;
        }
    }

    private static float getMusicBoxVolume(GameTestHelper helper, TileEntityMusicBox musicBox) {
        try {
            return MUSIC_BOX_VOLUME_FIELD.getFloat(musicBox);
        } catch (IllegalAccessException e) {
            assertTrue(helper, false, "Failed to read music box volume field: " + e);
            return 0.0f;
        }
    }

    private static @Nullable UUID getWarnedMissingSheetId(GameTestHelper helper, TileEntityMusicBox musicBox) {
        try {
            return (UUID) MUSIC_BOX_WARNED_MISSING_SHEET_ID_FIELD.get(musicBox);
        } catch (IllegalAccessException e) {
            assertTrue(helper, false, "Failed to read music box warnedMissingSheetId field: " + e);
            return null;
        }
    }

    private static int getWarnedMissingSheetVersion(GameTestHelper helper, TileEntityMusicBox musicBox) {
        try {
            return MUSIC_BOX_WARNED_MISSING_SHEET_VERSION_FIELD.getInt(musicBox);
        } catch (IllegalAccessException e) {
            assertTrue(helper, false, "Failed to read music box warnedMissingSheetVersion field: " + e);
            return -2;
        }
    }

    private static int getMetronomeAge(GameTestHelper helper, TileEntityMetronome metronome) {
        try {
            return METRONOME_AGE_FIELD.getInt(metronome);
        } catch (IllegalAccessException e) {
            assertTrue(helper, false, "Failed to read metronome age field: " + e);
            return -1;
        }
    }

    private static boolean getMetronomeOldPoweredState(GameTestHelper helper, TileEntityMetronome metronome) {
        try {
            return METRONOME_OLD_POWERED_STATE_FIELD.getBoolean(metronome);
        } catch (IllegalAccessException e) {
            assertTrue(helper, false, "Failed to read metronome oldPoweredState field: " + e);
            return false;
        }
    }

    private static int getMetronomeCountDown(GameTestHelper helper, TileEntityMetronome metronome) {
        try {
            return METRONOME_COUNTDOWN_FIELD.getInt(metronome);
        } catch (IllegalAccessException e) {
            assertTrue(helper, false, "Failed to read metronome countDown field: " + e);
            return -1;
        }
    }

    private static void tickMusicBox(GameTestHelper helper, BlockPos relativePos) {
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockState state = helper.getLevel().getBlockState(absolutePos);
        TileEntityMusicBox musicBox = requireMusicBox(helper, relativePos);
        TileEntityMusicBox.tick(helper.getLevel(), absolutePos, state, musicBox);
    }

    private static void setMusicBoxPowered(GameTestHelper helper, BlockPos relativePos, boolean powered) {
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockState state = helper.getLevel().getBlockState(absolutePos);
        helper.getLevel().setBlockAndUpdate(absolutePos, state.setValue(BlockMusicBox.POWERED, powered));
    }

    private static void tickMetronome(GameTestHelper helper, BlockPos relativePos) {
        TileEntityMetronome.tick(helper.getLevel(), requireMetronome(helper, relativePos));
    }

    private static void setMetronomePowered(GameTestHelper helper, BlockPos relativePos, boolean powered) {
        BlockPos absolutePos = helper.absolutePos(relativePos);
        BlockState state = helper.getLevel().getBlockState(absolutePos);
        helper.getLevel().setBlockAndUpdate(absolutePos, state.setValue(BlockMetronome.POWERED, powered));
    }

    private static void runMetronomeUntilPlayersStart(GameTestHelper helper, BlockPos relativePos) {
        TileEntityMetronome metronome = requireMetronome(helper, relativePos);
        setMetronomePowered(helper, relativePos, false);
        tickMetronome(helper, relativePos);
        setMetronomePowered(helper, relativePos, true);
        tickMetronome(helper, relativePos);
        for (int i = 0; i < 200 && getMetronomeCountDown(helper, metronome) <= 3; i++) {
            tickMetronome(helper, relativePos);
        }
        assertTrue(helper, getMetronomeCountDown(helper, metronome) > 3, "Expected the metronome to reach its player start beat");
    }

    private static ServerPlayer makeServerPlayerAt(GameTestHelper helper, Vec3 relativePos) {
        //noinspection removal
        ServerPlayer player = helper.makeMockServerPlayerInLevel();  // NOSONAR
        player.moveTo(helper.absoluteVec(relativePos));
        return player;
    }

    private static List<EntityMusicSpirit> spiritsNear(GameTestHelper helper, BlockPos relativePos) {
        AABB searchBox = new AABB(helper.absolutePos(relativePos)).inflate(2.5D, 2.5D, 2.5D);
        return helper.getLevel().getEntitiesOfClass(EntityMusicSpirit.class, searchBox, Entity::isAlive);
    }

    private record UseResult(ItemStack handStack, BlockState state) {
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void fillArrayFromNbtSortsAndRemovesOverlaps(GameTestHelper helper) {
        CompoundTag sheetTag = new CompoundTag();
        ListTag notesTag = new ListTag();
        notesTag.add(noteTag(64, 5, 100, 4));
        notesTag.add(noteTag(65, 2, 100, 1));
        notesTag.add(noteTag(64, 5, 100, 1));
        notesTag.add(noteTag(10, 3, 100, 1));
        notesTag.add(noteTag(120, 4, 100, 1));
        sheetTag.put(ItemMusicSheet.KEY_NOTES, notesTag);

        ArrayList<NoteEvent> loaded = new ArrayList<>();
        NoteEvent.fillArrayFromNBT(loaded, sheetTag);

        assertTrue(helper, loaded.size() == 2, "Expected only two valid unique notes after load sanitization");
        assertTrue(helper, loaded.get(0).time == 2 && loaded.get(0).note == 65, "Expected earliest note to be first after sorting");
        assertTrue(helper, loaded.get(1).time == 5 && loaded.get(1).note == 64, "Expected duplicate note/time to be removed");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void finishedTempBufferIsConsumedOnce(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        ArrayList<NoteEvent> part0 = new ArrayList<>();
        ArrayList<NoteEvent> part1 = new ArrayList<>();
        part0.add(new NoteEvent((byte) 64, (short) 1, (byte) 80, (byte) 1));
        part1.add(new NoteEvent((byte) 66, (short) 2, (byte) 90, (byte) 1));

        UUID uploader = UUID.randomUUID();
        boolean doneAfterFirst = MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 0, part0), uploader);
        boolean doneAfterSecond = MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 1, part1), uploader);

        assertTrue(helper, !doneAfterFirst, "Expected first notes part to be incomplete");
        assertTrue(helper, doneAfterSecond, "Expected second notes part to complete the buffer");

        List<NoteEvent> joined = MusicManager.getFinishedNotesFromBuffer(uploader, id);
        assertTrue(helper, joined.size() == 2, "Expected joined notes from finished temp buffer");

        List<NoteEvent> secondRead = MusicManager.getFinishedNotesFromBuffer(uploader, id);
        assertTrue(helper, secondRead.isEmpty(), "Expected finished temp buffer to be consumed and removed");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxSheetValuesAreSanitizedOnInsert(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        TileEntityMusicBox musicBox = requireMusicBox(helper, boxPos);

        ItemStack sheet = createSheetStack(helper, 8, 8);
        sheet.set(Items.SHEET_BPS, (byte) 0);
        sheet.set(Items.SHEET_VOLUME, 2.5f);
        musicBox.setSheetStack(sheet, false);

        assertTrue(helper, getMusicBoxBps(helper, musicBox) == 1, "Expected music box bps to clamp to minimum of 1");
        assertTrue(helper, getMusicBoxVolume(helper, musicBox) == 1.0f, "Expected music box volume to clamp to maximum of 1.0");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxInstrumentStackIsDataFixedOnWorldUpgrade(GameTestHelper helper) {
        int dataVersion1204 = 3700;
        CompoundTag display = new CompoundTag();
        display.putString("Name", "{\"text\":\"My Guitar\"}");
        CompoundTag stackTag = new CompoundTag();
        stackTag.put("display", display);
        CompoundTag instrument = new CompoundTag();
        instrument.putString("id", "xercamusic:guitar");
        instrument.putByte("Count", (byte) 1);
        instrument.put("tag", stackTag);
        CompoundTag boxTag = new CompoundTag();
        boxTag.putString("id", "xercamusic:music_box");
        boxTag.put("instrument", instrument);

        int currentVersion = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        CompoundTag fixed = (CompoundTag) DataFixers.getDataFixer().update(References.BLOCK_ENTITY,
                new Dynamic<>(NbtOps.INSTANCE, boxTag), dataVersion1204, currentVersion).getValue();
        BlockEntity loaded = BlockEntity.loadStatic(BlockPos.ZERO, Blocks.MUSIC_BOX.defaultBlockState(), fixed,
                helper.getLevel().registryAccess());

        assertTrue(helper, loaded instanceof TileEntityMusicBox, "Expected the fixed tag to load as a music box, got " + fixed);
        if (loaded instanceof TileEntityMusicBox musicBox) {
            ItemStack stack = musicBox.getInstrumentStack();
            assertTrue(helper, stack.is(Items.GUITAR), "Expected the guitar to survive the upgrade, got " + fixed);
            assertTrue(helper, "My Guitar".equals(stack.getHoverName().getString()),
                    "Expected the guitar's custom name to be data fixed, got " + fixed);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxUnknownSheetWarningStateIsDeduplicatedAndReset(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        TileEntityMusicBox musicBox = requireMusicBox(helper, boxPos);

        UUID missingId = UUID.randomUUID();
        int missingVersion = 7;
        musicBox.setSheetStack(createSheetStack(missingId, missingVersion, 0, 8, 8, 1.0f, "missing", null), false);

        tickMusicBox(helper, boxPos);
        assertTrue(helper, missingId.equals(getWarnedMissingSheetId(helper, musicBox)),
                "Expected music box to remember the missing sheet id after first failed lookup");
        assertTrue(helper, getWarnedMissingSheetVersion(helper, musicBox) == missingVersion,
                "Expected music box to remember the missing sheet version after first failed lookup");

        tickMusicBox(helper, boxPos);
        assertTrue(helper, missingId.equals(getWarnedMissingSheetId(helper, musicBox)),
                "Expected repeated failed lookups for the same sheet to keep the same warning state");
        assertTrue(helper, getWarnedMissingSheetVersion(helper, musicBox) == missingVersion,
                "Expected repeated failed lookups for the same sheet to keep the same warning version");

        musicBox.removeSheetStack();
        assertTrue(helper, getWarnedMissingSheetId(helper, musicBox) == null,
                "Expected removing the sheet to clear the missing-sheet warning state");
        assertTrue(helper, getWarnedMissingSheetVersion(helper, musicBox) == -1,
                "Expected removing the sheet to reset the missing-sheet warning version");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicSpiritSpawnDataHandlesInvalidBlockInstrument(GameTestHelper helper) {
        EntityMusicSpirit spirit = new EntityMusicSpirit(helper.getLevel());
        spirit.buildFromSpawnData(0, -1, 0, -1, -1);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void singleNoteClientDecodeKeepsPlayerIdWithoutLevelLookup(GameTestHelper helper) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(64);
        buf.writeInt(0);
        buf.writeInt(12345);
        buf.writeBoolean(false);
        buf.writeFloat(0.8f);

        SingleNoteClientPacket packet = SingleNoteClientPacket.decode(buf);
        assertTrue(helper, packet.playerId() == 12345, "Expected player id to be preserved in decoded packet");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void tripleNoteClientDecodeKeepsEntityIdWithoutLevelLookup(GameTestHelper helper) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(60);
        buf.writeInt(64);
        buf.writeInt(67);
        buf.writeInt(0);
        buf.writeInt(54321);

        TripleNoteClientPacket packet = TripleNoteClientPacket.decode(buf);
        assertTrue(helper, packet.entityId() == 54321, "Expected entity id to be preserved in decoded packet");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxUpdatePacketRoundTripsSheetTitle(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 2, 3);
        ItemStack titled = createSheetStack(UUID.randomUUID(), 2, 0, 16, 8, 0.5f, "Song Title", "author");
        MusicBoxUpdatePacket titledPacket = roundTrip(MusicBoxUpdatePacket.create(pos, titled, new ItemStack(Items.GUITAR)));
        assertTrue(helper, "Song Title".equals(titledPacket.title()), "Expected the sheet title to survive encoding");
        assertTrue(helper, titledPacket.version() == 2 && titledPacket.length() == 16 && titledPacket.bps() == 8,
                "Expected the sheet values to survive encoding alongside the title");

        ItemStack untitled = createSheetStack(UUID.randomUUID(), 2, 0, 16, 8, 0.5f, null, null);
        MusicBoxUpdatePacket untitledPacket = roundTrip(MusicBoxUpdatePacket.create(pos, untitled, new ItemStack(Items.GUITAR)));
        assertTrue(helper, untitledPacket.sheetSent() && !untitledPacket.noSheet() && untitledPacket.title() == null,
                "Expected an unsigned sheet to decode without a title");
        helper.succeed();
    }

    private static MusicBoxUpdatePacket roundTrip(MusicBoxUpdatePacket packet) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        packet.encode(buf);
        return MusicBoxUpdatePacket.decode(buf);
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void clipboardDecodeAcceptsCurrentCopyFormat(GameTestHelper helper) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeByte(MusicClipboard.COPY_BEGIN_BYTE);
        buf.writeInt(7);
        buf.writeInt(2);

        NoteEvent glissando = new NoteEvent((byte) 64, (short) 0, (byte) 96, (byte) 4);
        glissando.setGlissandoWaypoints(new byte[]{2, 5}, new byte[]{25, 75});
        glissando.encodeToBuffer(buf);
        new NoteEvent((byte) 67, (short) 5, (byte) 110, (byte) 2).encodeToBuffer(buf);

        buf.writeInt(1);
        new VolumeMarker((short) 0, (short) 8, (byte) 32, (byte) 96, (byte) 60, (byte) 72).encodeToBuffer(buf);

        MusicClipboard.ParsedMusic parsed = MusicClipboard.decode(Base64.getEncoder().encodeToString(copyWrittenBytes(buf)));
        assertTrue(helper, parsed != null, "Expected current clipboard payload to parse");
        assert parsed != null;
        assertTrue(helper, parsed.length() == 8, "Expected current clipboard length to be preserved");
        assertTrue(helper, parsed.notes().size() == 2, "Expected current clipboard notes to be preserved");
        assertTrue(helper, parsed.notes().getFirst().hasGlissando(), "Expected current clipboard glissando data to be preserved");
        assertTrue(helper, parsed.volumeMarkers().size() == 1, "Expected current clipboard volume markers to be preserved");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void clipboardDecodePreservesVibratoNotes(GameTestHelper helper) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeByte(MusicClipboard.COPY_BEGIN_BYTE);
        buf.writeInt(7);
        buf.writeInt(2);

        NoteEvent vibrato = new NoteEvent((byte) 64, (short) 0, (byte) 96, (byte) 4);
        vibrato.setVibratoEnabled(true);
        vibrato.setVibratoDepthCents(75);
        vibrato.setVibratoRateTenthsHz(65);
        vibrato.setVibratoDelayPercent(30);
        vibrato.setVibratoFadePercent(45);
        vibrato.encodeToBuffer(buf);
        new NoteEvent((byte) 67, (short) 5, (byte) 110, (byte) 2).encodeToBuffer(buf);

        buf.writeInt(0);

        MusicClipboard.ParsedMusic parsed = MusicClipboard.decode(Base64.getEncoder().encodeToString(copyWrittenBytes(buf)));
        assertTrue(helper, parsed != null, "Expected clipboard payload with vibrato notes to parse");
        assert parsed != null;
        assertTrue(helper, parsed.notes().size() == 2, "Expected both notes to survive the vibrato clipboard round trip");
        NoteEvent decoded = parsed.notes().getFirst();
        assertTrue(helper, decoded.hasVibrato(), "Expected clipboard vibrato flag to be preserved");
        assertTrue(helper, decoded.vibratoDepthCents() == 75, "Expected clipboard vibrato depth to be preserved");
        assertTrue(helper, Math.abs(decoded.vibratoRateHz() - 6.5f) < 0.001f, "Expected clipboard vibrato rate to be preserved");
        assertTrue(helper, decoded.vibratoDelayPercent() == 30, "Expected clipboard vibrato delay to be preserved");
        assertTrue(helper, decoded.vibratoFadePercent() == 45, "Expected clipboard vibrato fade to be preserved");
        assertTrue(helper, !parsed.notes().get(1).hasVibrato(), "Expected the note after a vibrato note to stay aligned");
        helper.succeed();
    }

    // Regression: dragging a glissando note near the top of the range made the whole copied selection fail to paste
    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void clipboardDecodeKeepsGlissandoTargetsOutsideNoteRange(GameTestHelper helper) {
        NoteEvent slide = new NoteEvent((byte) (IItemInstrument.MAX_NOTE - 1), (short) 0, (byte) 96, (byte) 4);
        slide.setGlissandoWaypoints(new byte[]{4}, null);
        NoteEvent plain = new NoteEvent((byte) 67, (short) 5, (byte) 110, (byte) 2);

        MusicClipboard.ParsedMusic parsed = MusicClipboard.decodeBytes(clipboardBytes(slide, plain));
        assertTrue(helper, parsed != null && parsed.notes().size() == 2,
                "Expected a selection with a glissando past the highest note to paste whole");
        assert parsed != null;
        byte[] waypoints = parsed.notes().getFirst().getEffectiveWaypoints();
        assertTrue(helper, waypoints != null && waypoints.length == 1 && waypoints[0] == 4,
                "Expected the out-of-range glissando target to be kept");

        NoteEvent badPosition = new NoteEvent((byte) 64, (short) 0, (byte) 96, (byte) 4);
        badPosition.setGlissandoWaypoints(new byte[]{2}, new byte[]{0});
        assertTrue(helper, MusicClipboard.decodeBytes(clipboardBytes(badPosition)) == null,
                "Expected glissando positions outside 1-100 to still be rejected");
        helper.succeed();
    }

    private static byte[] clipboardBytes(NoteEvent... notes) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeByte(MusicClipboard.COPY_BEGIN_BYTE);
        buf.writeInt(7);
        buf.writeInt(notes.length);
        for (NoteEvent note : notes) {
            note.encodeToBuffer(buf);
        }
        buf.writeInt(0);
        return copyWrittenBytes(buf);
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void clipboardDecodeAcceptsPreGlissandoCopyFormat(GameTestHelper helper) {
        MusicClipboard.ParsedMusic parsed = MusicClipboard.decode(PRE_GLISSANDO_CLIPBOARD_SAMPLE);
        assertTrue(helper, parsed != null, "Expected pre-glissando clipboard sample to parse");
        assert parsed != null;
        assertTrue(helper, parsed.length() == 64, "Expected pre-glissando clipboard length to be preserved");
        assertTrue(helper, parsed.notes().size() == 4, "Expected pre-glissando clipboard notes to be preserved");
        assertTrue(helper, parsed.volumeMarkers().isEmpty(), "Expected pre-glissando clipboard sample to have no volume markers");
        assertTrue(helper, MusicClipboard.decode(PRE_GLISSANDO_CLIPBOARD_SAMPLE + "\n") != null,
                "Expected copied sample text with trailing newline to parse");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void clipboardDecodeAcceptsVeryOldMusicFormat(GameTestHelper helper) {
        MusicClipboard.ParsedMusic parsed = MusicClipboard.decode(VERY_OLD_CLIPBOARD_SAMPLE);
        assertTrue(helper, parsed != null, "Expected very old clipboard sample to parse");
        assert parsed != null;
        assertTrue(helper, parsed.length() == 17, "Expected very old clipboard length to be inferred from notes");
        assertTrue(helper, parsed.notes().size() == 8, "Expected very old clipboard notes to be preserved");
        assertTrue(helper, parsed.volumeMarkers().isEmpty(), "Expected very old clipboard sample to have no volume markers");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void clipboardDecodeRejectsNonsenseWithoutThrowing(GameTestHelper helper) {
        assertTrue(helper, MusicClipboard.decode("this is not base64") == null,
                "Expected non-base64 clipboard data to be ignored");
        assertTrue(helper, MusicClipboard.decodeBytes(new byte[0]) == null,
                "Expected empty clipboard data to be ignored");
        assertTrue(helper, MusicClipboard.decodeBytes(new byte[]{MusicClipboard.COPY_BEGIN_BYTE}) == null,
                "Expected truncated current clipboard data to be ignored");

        FriendlyByteBuf truncated = new FriendlyByteBuf(Unpooled.buffer());
        truncated.writeByte(MusicClipboard.COPY_BEGIN_BYTE);
        truncated.writeInt(3);
        truncated.writeInt(1);
        truncated.writeByte(64);
        assertTrue(helper, MusicClipboard.decodeBytes(copyWrittenBytes(truncated)) == null,
                "Expected truncated note data to be ignored");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_import_export")
    public static void signedSheetExportAndImportPreserveIdentityAndMarkers(GameTestHelper helper) {
        String exportName = "signed_sheet_roundtrip";
        Path path = exportPath(exportName);
        deleteIfExists(helper, path);

        UUID id = UUID.randomUUID();
        int version = 4;
        ArrayList<NoteEvent> notes = new ArrayList<>();
        NoteEvent lead = new NoteEvent((byte) 64, (short) 0, (byte) 96, (byte) 4);
        lead.setGlissandoWaypoints(new byte[]{2, 5}, new byte[]{25, 75});
        notes.add(lead);
        notes.add(new NoteEvent((byte) 67, (short) 5, (byte) 110, (byte) 2));
        ArrayList<VolumeMarker> markers = new ArrayList<>();
        markers.add(new VolumeMarker((short) 0, (short) 6, (byte) 40, (byte) 100, (byte) 60, (byte) 72));
        MusicManagerClient.setMusicData(id, version, notes, markers);

        Player exporter = makeMockSurvivalPlayer(helper);
        exporter.setItemSlot(EquipmentSlot.MAINHAND,
                createSheetStack(id, version, 1, 12, 8, 0.75f, "signed_export", "tester"));

        assertTrue(helper, CommandExport.doExport(exporter, exportName),
                "Expected signed music sheet export to find a sheet in hand");

        CompoundTag exportedTag = readExportedTag(helper, path);
        assertTrue(helper, exportedTag.contains(ItemMusicSheet.KEY_ID), "Expected signed export to store the sheet id");
        assertTrue(helper, id.equals(exportedTag.getUUID(ItemMusicSheet.KEY_ID)),
                "Expected signed export to preserve the original sheet id");
        assertTrue(helper, exportedTag.getInt(ItemMusicSheet.KEY_VERSION) == version,
                "Expected signed export to preserve the original sheet version");
        assertTrue(helper, "signed_export".equals(exportedTag.getString(ItemMusicSheet.KEY_TITLE)),
                "Expected signed export to include the title");
        assertTrue(helper, "tester".equals(exportedTag.getString(ItemMusicSheet.KEY_AUTHOR)),
                "Expected signed export to include the author");

        List<NoteEvent> exportedNotes = notesFromTag(exportedTag);
        List<VolumeMarker> exportedMarkers = volumeMarkersFromTag(exportedTag);
        assertTrue(helper, exportedNotes.size() == notes.size(),
                "Expected signed export to write all sheet notes");
        assertTrue(helper, exportedMarkers.size() == markers.size(),
                "Expected signed export to write all volume markers");

        Player importer = makeMockSurvivalPlayer(helper);
        importer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
        CommandImport.doImport(exportedTag, exportedNotes, id, importer);

        ItemStack importedSheet = findImportedSheet(importer);
        assertTrue(helper, !importedSheet.isEmpty(), "Expected signed import to produce a populated music sheet");
        assertTrue(helper, id.equals(importedSheet.get(Items.SHEET_ID)),
                "Expected signed import to keep the exported sheet id");
        assertTrue(helper, importedSheet.getOrDefault(Items.SHEET_VERSION, -1) == version,
                "Expected signed import to keep the exported sheet version");
        assertTrue(helper, importedSheet.getOrDefault(Items.SHEET_GENERATION, 0) == 2,
                "Expected signed import to advance generation from original to copy");
        assertTrue(helper, "signed_export".equals(importedSheet.get(Items.SHEET_TITLE)),
                "Expected signed import to keep the title");
        assertTrue(helper, "tester".equals(importedSheet.get(Items.SHEET_AUTHOR)),
                "Expected signed import to keep the author");

        MusicManager.MusicData importedData = requireMusicData(helper, id, version,
                "Expected signed import to register music data on the server");
        assertTrue(helper, importedData.notes().size() == notes.size(),
                "Expected signed import to restore the exported note count");
        assertTrue(helper, importedData.volumeMarkers() != null && importedData.volumeMarkers().size() == markers.size(),
                "Expected signed import to restore exported volume markers");

        deleteIfExists(helper, path);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_import_export")
    public static void unsignedMultipartImportFromExportGetsFreshIdentityAndConsumesBuffer(GameTestHelper helper) {
        String exportName = "unsigned_sheet_roundtrip";
        Path path = exportPath(exportName);
        deleteIfExists(helper, path);

        UUID originalId = UUID.randomUUID();
        int originalVersion = 9;
        ArrayList<NoteEvent> notes = new ArrayList<>();
        notes.add(new NoteEvent((byte) 60, (short) 0, (byte) 90, (byte) 1));
        notes.add(new NoteEvent((byte) 64, (short) 3, (byte) 100, (byte) 2));
        notes.add(new NoteEvent((byte) 67, (short) 7, (byte) 110, (byte) 1));
        ArrayList<VolumeMarker> markers = new ArrayList<>();
        markers.add(new VolumeMarker((short) 0, (short) 8, (byte) 32, (byte) 96, (byte) 58, (byte) 69));
        MusicManagerClient.setMusicData(originalId, originalVersion, notes, markers);

        Player exporter = makeMockSurvivalPlayer(helper);
        exporter.setItemSlot(EquipmentSlot.MAINHAND,
                createSheetStack(originalId, originalVersion, 0, 16, 12, 1.0f, null, null));

        assertTrue(helper, CommandExport.doExport(exporter, exportName),
                "Expected unsigned music sheet export to find a sheet in hand");

        CompoundTag exportedTag = readExportedTag(helper, path);
        assertTrue(helper, !exportedTag.contains(ItemMusicSheet.KEY_TITLE),
                "Expected unsigned export to omit the title");
        assertTrue(helper, !exportedTag.contains(ItemMusicSheet.KEY_AUTHOR),
                "Expected unsigned export to omit the author");

        List<NoteEvent> exportedNotes = notesFromTag(exportedTag);
        List<VolumeMarker> exportedMarkers = volumeMarkersFromTag(exportedTag);
        assertTrue(helper, exportedNotes.size() == notes.size(),
                "Expected unsigned export to write the sheet notes");
        assertTrue(helper, exportedMarkers.size() == markers.size(),
                "Expected unsigned export to write the sheet volume markers");

        Player importer = makeMockSurvivalPlayer(helper);
        assertTrue(helper, !MusicManager.addNotesPart(new SendNotesPartToServerPacket(originalId, 2, 0,
                        new ArrayList<>(exportedNotes.subList(0, 1))), importer.getUUID()),
                "Expected the first multipart note payload to leave the import buffer incomplete");
        assertTrue(helper, MusicManager.addNotesPart(new SendNotesPartToServerPacket(originalId, 2, 1,
                        new ArrayList<>(exportedNotes.subList(1, exportedNotes.size()))), importer.getUUID()),
                "Expected the second multipart note payload to complete the import buffer");

        importer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
        CommandImport.doImport(exportedTag, null, originalId, importer);

        ItemStack importedSheet = findImportedSheet(importer);
        assertTrue(helper, !importedSheet.isEmpty(), "Expected unsigned import to produce a populated music sheet");
        UUID importedId = requireSheetId(helper, importedSheet,
                "Expected unsigned import to assign a new sheet id");
        assertTrue(helper, !originalId.equals(importedId),
                "Expected unsigned import to regenerate the sheet id instead of reusing the exported one");
        assertTrue(helper, importedSheet.getOrDefault(Items.SHEET_VERSION, -1) == 1,
                "Expected unsigned import to reset the version to 1");
        assertTrue(helper, importedSheet.getOrDefault(Items.SHEET_GENERATION, -1) == 0,
                "Expected unsigned import to stay unsigned after import");
        assertTrue(helper, importedSheet.get(Items.SHEET_TITLE) == null,
                "Expected unsigned import to keep the sheet title empty");
        assertTrue(helper, importedSheet.get(Items.SHEET_AUTHOR) == null,
                "Expected unsigned import to keep the sheet author empty");

        MusicManager.MusicData importedData = requireMusicData(helper, importedId, 1,
                "Expected unsigned import to store music data under the new id");
        assertTrue(helper, importedData.notes().size() == notes.size(),
                "Expected unsigned import to restore the multipart note payload");
        assertTrue(helper, importedData.volumeMarkers() != null && importedData.volumeMarkers().size() == markers.size(),
                "Expected unsigned import to restore exported volume markers");
        assertTrue(helper, MusicManager.getFinishedNotesFromBuffer(importer.getUUID(), originalId).isEmpty(),
                "Expected unsigned import to consume and clear the multipart note buffer");

        deleteIfExists(helper, path);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_box")
    public static void musicBoxInsertsAndEjectsMusicSheet(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placeMusicBox(helper, boxPos, Direction.NORTH);

        ItemStack sheet = createSheetStack(helper, 8, 8);
        UseResult insert = useHeldItemOnBlock(helper, player, sheet, boxPos, Direction.UP);
        assertTrue(helper, insert.handStack().isEmpty(), "Expected music sheet stack to be consumed on insert");
        assertTrue(helper, insert.state().getValue(BlockMusicBox.HAS_MUSIC), "Expected music box to report inserted music sheet");
        assertTrue(helper, !requireMusicBox(helper, boxPos).getSheetStack().isEmpty(), "Expected tile entity to store inserted music sheet");

        ItemInteractionResult ejectResult = useBlockFace(helper, player, boxPos, Direction.UP);
        assertTrue(helper, ejectResult.consumesAction(), "Expected top-face ejection to consume interaction");
        BlockState ejectedState = helper.getLevel().getBlockState(helper.absolutePos(boxPos));
        assertTrue(helper, !ejectedState.getValue(BlockMusicBox.HAS_MUSIC), "Expected music sheet slot to be empty after ejection");
        assertTrue(helper, requireMusicBox(helper, boxPos).getSheetStack().isEmpty(), "Expected tile entity music sheet to be cleared after ejection");
        assertTrue(helper, requireSingleDroppedItemNear(helper, boxPos, Items.MUSIC_SHEET, "Expected ejected music sheet item").getItem().get(Items.SHEET_ID) != null,
                "Expected dropped music sheet to keep its music data components");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_box")
    public static void musicBoxInsertsAndEjectsInstrument(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placeMusicBox(helper, boxPos, Direction.NORTH);

        ItemStack guitar = new ItemStack(Items.GUITAR);
        UseResult insert = useHeldItemOnBlock(helper, player, guitar, boxPos, Direction.SOUTH);
        assertTrue(helper, insert.handStack().isEmpty(), "Expected instrument stack to be consumed on insert");
        assertTrue(helper, insert.state().getValue(BlockMusicBox.HAS_INSTRUMENT), "Expected music box to report inserted instrument");
        assertTrue(helper, requireMusicBox(helper, boxPos).getInstrument() == Items.GUITAR, "Expected tile entity to store inserted instrument");

        ItemInteractionResult ejectResult = useBlockFace(helper, player, boxPos, Direction.SOUTH);
        assertTrue(helper, ejectResult.consumesAction(), "Expected back-face instrument ejection to consume interaction");
        BlockState ejectedState = helper.getLevel().getBlockState(helper.absolutePos(boxPos));
        assertTrue(helper, !ejectedState.getValue(BlockMusicBox.HAS_INSTRUMENT), "Expected instrument slot to be empty after ejection");
        assertTrue(helper, requireMusicBox(helper, boxPos).getInstrument() == null, "Expected tile entity instrument to be cleared after ejection");
        requireSingleDroppedItemNear(helper, boxPos, Items.GUITAR, "Expected ejected instrument item");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_box")
    public static void musicBoxStartsAndStopsOnRedstonePulses(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        TileEntityMusicBox musicBox = requireMusicBox(helper, boxPos);
        musicBox.setInstrument(new ItemStack(Items.GUITAR));
        musicBox.setSheetStack(createSheetStack(helper, 20, 1), false);

        BlockPos absolutePos = helper.absolutePos(boxPos);
        helper.getLevel().setBlockAndUpdate(absolutePos, helper.getLevel().getBlockState(absolutePos)
                .setValue(BlockMusicBox.HAS_INSTRUMENT, true)
                .setValue(BlockMusicBox.HAS_MUSIC, true));

        tickMusicBox(helper, boxPos);
        setMusicBoxPowered(helper, boxPos, true);
        tickMusicBox(helper, boxPos);
        assertTrue(helper, isMusicBoxPlaying(helper, musicBox), "Expected music box to start playing on first redstone pulse");
        assertTrue(helper, !helper.getLevel().getBlockState(absolutePos).getValue(BlockMusicBox.POWERING),
                "Expected music box to not emit redstone while only playing");

        setMusicBoxPowered(helper, boxPos, false);
        tickMusicBox(helper, boxPos);
        setMusicBoxPowered(helper, boxPos, true);
        tickMusicBox(helper, boxPos);
        assertTrue(helper, !isMusicBoxPlaying(helper, musicBox), "Expected second redstone pulse to stop playback");
        assertTrue(helper, !helper.getLevel().getBlockState(absolutePos).getValue(BlockMusicBox.POWERING),
                "Expected stopped music box to not emit redstone");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_box")
    public static void musicBoxEndsPlaybackAndEmitsTimedRedstone(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        TileEntityMusicBox musicBox = requireMusicBox(helper, boxPos);
        musicBox.setInstrument(new ItemStack(Items.GUITAR));
        musicBox.setSheetStack(createSheetStack(helper, 3, 20), false);

        BlockPos absolutePos = helper.absolutePos(boxPos);
        helper.getLevel().setBlockAndUpdate(absolutePos, helper.getLevel().getBlockState(absolutePos)
                .setValue(BlockMusicBox.HAS_INSTRUMENT, true)
                .setValue(BlockMusicBox.HAS_MUSIC, true));

        tickMusicBox(helper, boxPos);
        setMusicBoxPowered(helper, boxPos, true);
        tickMusicBox(helper, boxPos);
        setMusicBoxPowered(helper, boxPos, false);

        tickMusicBox(helper, boxPos);
        tickMusicBox(helper, boxPos);

        BlockState endedState = helper.getLevel().getBlockState(absolutePos);
        assertTrue(helper, endedState.getValue(BlockMusicBox.POWERING), "Expected music box to emit redstone when playback ends");
        assertTrue(helper, !isMusicBoxPlaying(helper, musicBox), "Expected music box playback to end");
        assertTrue(helper, endedState.getSignal(helper.getLevel(), absolutePos, Direction.WEST) == 15,
                "Expected full redstone output on the music box output side");
        assertTrue(helper, endedState.getSignal(helper.getLevel(), absolutePos, Direction.EAST) == 0,
                "Expected no redstone output on non-output sides");

        for (int i = 0; i < 11; i++) {
            tickMusicBox(helper, boxPos);
        }

        BlockState finalState = helper.getLevel().getBlockState(absolutePos);
        assertTrue(helper, !finalState.getValue(BlockMusicBox.POWERING), "Expected timed redstone output to clear after 10 ticks");
        assertTrue(helper, finalState.getSignal(helper.getLevel(), absolutePos, Direction.WEST) == 0,
                "Expected redstone output to drop to zero after the pulse window");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_box")
    public static void musicBoxDoesNotStartWithoutSheet(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        TileEntityMusicBox musicBox = requireMusicBox(helper, boxPos);
        musicBox.setInstrument(new ItemStack(Items.GUITAR));

        BlockPos absolutePos = helper.absolutePos(boxPos);
        helper.getLevel().setBlockAndUpdate(absolutePos, helper.getLevel().getBlockState(absolutePos)
                .setValue(BlockMusicBox.HAS_INSTRUMENT, true)
                .setValue(BlockMusicBox.HAS_MUSIC, false));

        setMusicBoxPowered(helper, boxPos, true);
        tickMusicBox(helper, boxPos);
        tickMusicBox(helper, boxPos);

        BlockState state = helper.getLevel().getBlockState(absolutePos);
        assertTrue(helper, !isMusicBoxPlaying(helper, musicBox), "Expected music box to stay stopped when no sheet is inserted");
        assertTrue(helper, !state.getValue(BlockMusicBox.POWERING), "Expected no redstone output when no sheet is inserted");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_box")
    public static void musicBoxDoesNotStartWithoutInstrument(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        TileEntityMusicBox musicBox = requireMusicBox(helper, boxPos);
        musicBox.setSheetStack(createSheetStack(helper, 8, 8), false);

        BlockPos absolutePos = helper.absolutePos(boxPos);
        helper.getLevel().setBlockAndUpdate(absolutePos, helper.getLevel().getBlockState(absolutePos)
                .setValue(BlockMusicBox.HAS_INSTRUMENT, false)
                .setValue(BlockMusicBox.HAS_MUSIC, true));

        setMusicBoxPowered(helper, boxPos, true);
        tickMusicBox(helper, boxPos);
        tickMusicBox(helper, boxPos);

        BlockState state = helper.getLevel().getBlockState(absolutePos);
        assertTrue(helper, !isMusicBoxPlaying(helper, musicBox), "Expected music box to stay stopped when no instrument is inserted");
        assertTrue(helper, !state.getValue(BlockMusicBox.POWERING), "Expected no redstone output when no instrument is inserted");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_box")
    public static void musicBoxEmptySlotsDoNotEjectAnything(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placeMusicBox(helper, boxPos, Direction.NORTH);

        ItemInteractionResult topResult = useBlockFace(helper, player, boxPos, Direction.UP);
        ItemInteractionResult backResult = useBlockFace(helper, player, boxPos, Direction.SOUTH);

        BlockState state = helper.getLevel().getBlockState(helper.absolutePos(boxPos));
        assertTrue(helper, !topResult.consumesAction(), "Expected top interaction on empty slot to be ignored");
        assertTrue(helper, !backResult.consumesAction(), "Expected back interaction on empty slot to be ignored");
        assertTrue(helper, !state.getValue(BlockMusicBox.HAS_MUSIC), "Expected top interaction on empty music slot to leave box unchanged");
        assertTrue(helper, !state.getValue(BlockMusicBox.HAS_INSTRUMENT), "Expected back interaction on empty instrument slot to leave box unchanged");
        assertTrue(helper, countDroppedItemsNear(helper, boxPos, Items.MUSIC_SHEET) == 0, "Expected no sheet drops from empty music slot");
        assertTrue(helper, countDroppedItemsNear(helper, boxPos, Items.GUITAR) == 0, "Expected no instrument drops from empty instrument slot");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "metronome")
    public static void metronomeCyclesBpsAndCopiesTempoFromSheet(GameTestHelper helper) {
        BlockPos metronomePos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placeMetronome(helper, metronomePos, Direction.NORTH, 6, false);

        InteractionResult cycleResult = useBlockWithoutItem(helper, player, metronomePos, Direction.UP);
        BlockState cycled = helper.getLevel().getBlockState(helper.absolutePos(metronomePos));
        assertTrue(helper, cycleResult.consumesAction(), "Expected metronome to consume empty-hand use");
        assertTrue(helper, cycled.getValue(BlockMetronome.BPS) == 7, "Expected metronome to cycle tempo when used without a sheet");

        ItemStack sheet = createSheetStack(helper, 8, 12);
        ItemInteractionResult copyResult = useBlockWithItem(helper, player, sheet, metronomePos, Direction.UP);
        BlockState copied = helper.getLevel().getBlockState(helper.absolutePos(metronomePos));
        assertTrue(helper, copyResult.consumesAction(), "Expected metronome to consume sheet tempo copy use");
        assertTrue(helper, copied.getValue(BlockMetronome.BPS) == 12, "Expected metronome to copy tempo from held music sheet");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "metronome")
    public static void metronomePoweredTicksAdvanceCountdownAndResetOnRepower(GameTestHelper helper) {
        BlockPos metronomePos = new BlockPos(1, 2, 1);
        placeMetronome(helper, metronomePos, Direction.NORTH, 20, false);
        TileEntityMetronome metronome = requireMetronome(helper, metronomePos);

        assertTrue(helper, getMetronomeAge(helper, metronome) == 0, "Expected new metronome age to start at zero");
        assertTrue(helper, getMetronomeCountDown(helper, metronome) == 0, "Expected new metronome countdown to start at zero");
        assertTrue(helper, !getMetronomeOldPoweredState(helper, metronome), "Expected new metronome to start unpowered");

        setMetronomePowered(helper, metronomePos, true);
        tickMetronome(helper, metronomePos);
        assertTrue(helper, getMetronomeAge(helper, metronome) == 1, "Expected first powered tick to advance metronome age");
        assertTrue(helper, getMetronomeCountDown(helper, metronome) == 1, "Expected first powered tick to start countdown");
        assertTrue(helper, getMetronomeOldPoweredState(helper, metronome), "Expected powered tick to latch prior power state");

        tickMetronome(helper, metronomePos);
        assertTrue(helper, getMetronomeAge(helper, metronome) == 2, "Expected second powered tick to keep advancing age");
        assertTrue(helper, getMetronomeCountDown(helper, metronome) == 1, "Expected countdown to wait for the next pause interval at 20 bps");

        tickMetronome(helper, metronomePos);
        assertTrue(helper, getMetronomeAge(helper, metronome) == 3, "Expected third powered tick to keep advancing age");
        assertTrue(helper, getMetronomeCountDown(helper, metronome) == 2, "Expected countdown to increment again every two ticks at 20 bps");

        setMetronomePowered(helper, metronomePos, false);
        tickMetronome(helper, metronomePos);
        assertTrue(helper, !getMetronomeOldPoweredState(helper, metronome), "Expected unpowered tick to clear metronome power latch");

        setMetronomePowered(helper, metronomePos, true);
        tickMetronome(helper, metronomePos);
        assertTrue(helper, getMetronomeAge(helper, metronome) == 1, "Expected repowering to reset metronome age before ticking");
        assertTrue(helper, getMetronomeCountDown(helper, metronome) == 1, "Expected repowering to reset countdown before the next beat");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "metronome")
    public static void metronomeSheetWithoutTempoFallsBackToCycle(GameTestHelper helper) {
        BlockPos metronomePos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placeMetronome(helper, metronomePos, Direction.NORTH, 9, false);

        ItemStack sheet = new ItemStack(Items.MUSIC_SHEET);
        sheet.set(Items.SHEET_TITLE, "missing_bps");
        ItemInteractionResult itemResult = useBlockWithItem(helper, player, sheet, metronomePos, Direction.UP);
        assertTrue(helper, itemResult == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION,
                "Expected sheet without tempo to continue to the empty-hand interaction");
        InteractionResult fallbackResult = simulateServerUseItemOn(helper, player, sheet, metronomePos, Direction.UP);
        BlockState updated = helper.getLevel().getBlockState(helper.absolutePos(metronomePos));
        assertTrue(helper, fallbackResult.consumesAction(), "Expected fallback block interaction to cycle the metronome");
        assertTrue(helper, updated.getValue(BlockMetronome.BPS) == 10, "Expected sheet without tempo tag to fall back to normal metronome cycling");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void metronomeUseWithHeldItemCyclesTempoThroughVanillaDispatch(GameTestHelper helper) {
        BlockPos metronomePos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placeMetronome(helper, metronomePos, Direction.NORTH, 9, false);

        ItemStack heldItem = new ItemStack(net.minecraft.world.item.Items.STICK);
        ItemInteractionResult itemResult = useBlockWithItem(helper, player, heldItem, metronomePos, Direction.UP);
        assertTrue(helper, itemResult == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION,
                "Expected held non-sheet items to continue to metronome tempo adjustment");

        InteractionResult result = simulateServerUseItemOn(helper, player, heldItem, metronomePos, Direction.UP);
        BlockState updated = helper.getLevel().getBlockState(helper.absolutePos(metronomePos));
        assertTrue(helper, result.consumesAction(), "Expected metronome tempo adjustment to consume the interaction");
        assertTrue(helper, updated.getValue(BlockMetronome.BPS) == 10,
                "Expected right-clicking a metronome with a held item to increment its tempo");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void metronomeStartsClosestBlockInstrumentForSheetHolder(GameTestHelper helper) {
        BlockPos metronomePos = new BlockPos(1, 2, 1);
        BlockPos pianoPos = new BlockPos(4, 2, 4);
        BlockPos organPos = new BlockPos(6, 2, 4);
        placeMetronome(helper, metronomePos, Direction.NORTH, 20, false);
        placePiano(helper, pianoPos, Direction.NORTH);
        helper.getLevel().setBlockAndUpdate(helper.absolutePos(organPos), Blocks.ORGAN.defaultBlockState());

        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(5.2D, 2.0D, 4.5D));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(helper, 8, 20));
            runMetronomeUntilPlayersStart(helper, metronomePos);

            List<EntityMusicSpirit> spirits = spiritsNear(helper, new BlockPos(5, 2, 4));
            assertTrue(helper, spirits.size() == 1, "Expected the metronome to start one block instrument spirit, found " + spirits.size());
            Vec3 pianoAnchor = Vec3.atBottomCenterOf(helper.absolutePos(pianoPos)).subtract(0.0D, 0.5D, 0.0D);
            assertTrue(helper, spirits.getFirst().position().distanceToSqr(pianoAnchor) < 1.0E-6D,
                    "Expected the metronome to play the closest block instrument, spirit is at " + spirits.getFirst().position());
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void metronomeIgnoresSheetHoldersWithOffhandInstrumentOrOutOfBlockInstrumentRange(GameTestHelper helper) {
        BlockPos metronomePos = new BlockPos(1, 2, 1);
        BlockPos pianoPos = new BlockPos(4, 2, 4);
        placeMetronome(helper, metronomePos, Direction.NORTH, 20, false);
        placePiano(helper, pianoPos, Direction.NORTH);

        Vec3 nearPiano = new Vec3(5.5D, 2.0D, 4.5D);
        ServerPlayer player = makeServerPlayerAt(helper, nearPiano);
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(helper, 8, 20));
            player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.GUITAR));
            runMetronomeUntilPlayersStart(helper, metronomePos);
            assertTrue(helper, countSpiritsNear(helper, pianoPos) == 0, "Expected an offhand instrument to prevent metronome block instrument playback");

            player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            player.moveTo(helper.absoluteVec(new Vec3(6.6D, 2.0D, 4.5D)));
            runMetronomeUntilPlayersStart(helper, metronomePos);
            assertTrue(helper, countSpiritsNear(helper, pianoPos) == 0, "Expected players over two blocks from a block instrument to be ignored");

            player.moveTo(helper.absoluteVec(nearPiano));
            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(helper, 8, 12));
            runMetronomeUntilPlayersStart(helper, metronomePos);
            assertTrue(helper, countSpiritsNear(helper, pianoPos) == 0, "Expected sheets with a different tempo than the metronome to be ignored");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void metronomeStartsHeldInstrumentNextToBlockInstrument(GameTestHelper helper) {
        BlockPos metronomePos = new BlockPos(1, 2, 1);
        BlockPos pianoPos = new BlockPos(4, 2, 4);
        placeMetronome(helper, metronomePos, Direction.NORTH, 20, false);
        placePiano(helper, pianoPos, Direction.NORTH);

        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(5.5D, 2.0D, 4.5D));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GUITAR));
            player.setItemSlot(EquipmentSlot.OFFHAND, createSheetStack(helper, 8, 20));
            runMetronomeUntilPlayersStart(helper, metronomePos);

            List<EntityMusicSpirit> spirits = spiritsNear(helper, pianoPos);
            assertTrue(helper, spirits.size() == 1, "Expected the metronome to start one held instrument spirit, found " + spirits.size());
            assertTrue(helper, spirits.getFirst().position().distanceToSqr(player.position()) < 1.0E-6D,
                    "Expected the held instrument spirit to follow the player instead of the block instrument");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "piano")
    public static void pianoUseWithSheetStartsAndStopsBlockInstrumentPlayback(GameTestHelper helper) {
        BlockPos pianoPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placePiano(helper, pianoPos, Direction.NORTH);

        BlockPos absolutePos = helper.absolutePos(pianoPos);
        player.moveTo(Vec3.atCenterOf(absolutePos).add(1.0D, 0.0D, 0.0D));
        ItemStack sheet = createSheetStack(helper, 8, 8);
        ItemInteractionResult firstUse = useBlockWithItem(helper, player, sheet, pianoPos, Direction.UP);
        assertTrue(helper, firstUse.consumesAction(), "Expected piano use with sheet to consume interaction");
        EntityMusicSpirit spirit = requireSingleSpiritNear(helper, pianoPos, "Expected piano use with sheet to spawn music spirit");

        ItemInteractionResult secondUse = useBlockWithItem(helper, player, player.getMainHandItem(), pianoPos, Direction.UP);
        assertTrue(helper, secondUse.consumesAction(), "Expected second piano use with sheet to consume interaction");
        spirit.tick();

        AABB searchBox = new AABB(absolutePos).inflate(2.5D, 2.5D, 2.5D);
        List<EntityMusicSpirit> spirits = helper.getLevel().getEntitiesOfClass(EntityMusicSpirit.class, searchBox, Entity::isAlive);
        assertTrue(helper, spirits.isEmpty(), "Expected second piano use with sheet to stop existing playback spirit");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "piano")
    public static void pianoUseWithoutSheetDoesNotStartPlayback(GameTestHelper helper) {
        BlockPos pianoPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placePiano(helper, pianoPos, Direction.NORTH);

        BlockPos absolutePos = helper.absolutePos(pianoPos);
        player.moveTo(Vec3.atCenterOf(absolutePos).add(1.0D, 0.0D, 0.0D));
        player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);

        InteractionResult result = useBlockWithoutItem(helper, player, pianoPos, Direction.UP);
        assertTrue(helper, result.consumesAction(),
                "Expected empty-hand piano use to consume the interaction on the server so a held block item cannot also place a block");
        assertTrue(helper, countSpiritsNear(helper, pianoPos) == 0, "Expected piano use without a sheet to not start playback");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "piano")
    public static void pianoUseWithBlockInstrumentOpensGuiWithoutPlacingBlock(GameTestHelper helper) {
        BlockPos pianoPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placePiano(helper, pianoPos, Direction.NORTH);

        BlockPos absolutePos = helper.absolutePos(pianoPos);
        player.moveTo(Vec3.atCenterOf(absolutePos).add(1.0D, 0.0D, 0.0D));

        ItemStack blockInstrument = new ItemStack(Items.PIANO);
        int initialCount = blockInstrument.getCount();
        ItemInteractionResult itemResult = useBlockWithItem(helper, player, blockInstrument, pianoPos, Direction.UP);
        assertTrue(helper, itemResult == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION,
                "Expected held non-sheet items to continue to the instrument's empty-hand interaction");
        InteractionResult result = simulateServerUseItemOn(helper, player, blockInstrument, pianoPos, Direction.UP);

        assertTrue(helper, result.consumesAction(),
                "Expected using a block instrument on an existing instrument to be consumed by the GUI interaction");
        assertTrue(helper, helper.getLevel().getBlockState(helper.absolutePos(pianoPos.above())).isAir(),
                "Expected no instrument block to be placed on top of the existing instrument");
        assertTrue(helper, player.getMainHandItem().getCount() == initialCount,
                "Expected the held block instrument to not be consumed by a block placement");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_stacking")
    public static void signedMusicSheetsStackToSixteenBySameGeneration(GameTestHelper helper) {
        RecipeNoteCloning recipe = new RecipeNoteCloning(CraftingBookCategory.MISC);
        UUID id = UUID.randomUUID();
        ItemStack original = createSheetStack(id, 1, 1, 8, 8, 1.0f, "song", "composer");

        List<ItemStack> items = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
        items.set(0, original.copy());
        items.set(1, new ItemStack(Items.MUSIC_SHEET));
        CraftingInput grid = CraftingInput.of(3, 3, items);

        ItemStack clone = recipe.assemble(grid, helper.getLevel().registryAccess());
        assertTrue(helper, !clone.isEmpty(), "Expected the clone recipe to produce a signed sheet");
        assertTrue(helper, clone.getMaxStackSize() == ItemMusicSheet.SIGNED_STACK_SIZE,
                "Expected a cloned (signed) music sheet to stack up to 16");

        ItemStack cloneAgain = recipe.assemble(grid, helper.getLevel().registryAccess());
        assertTrue(helper, ItemStack.isSameItemSameComponents(clone, cloneAgain),
                "Expected two identical signed sheets of the same generation to be stackable");

        ItemStack signedOriginal = createSheetStack(id, 1, 1, 8, 8, 1.0f, "song", "composer");
        ItemMusicSheet.updateStackSize(signedOriginal);
        assertTrue(helper, signedOriginal.getMaxStackSize() == ItemMusicSheet.SIGNED_STACK_SIZE,
                "Expected a signed original sheet to stack up to 16");
        assertTrue(helper, !ItemStack.isSameItemSameComponents(clone, signedOriginal),
                "Expected signed sheets of different generations to not stack together");

        ItemStack empty1 = new ItemStack(Items.MUSIC_SHEET);
        ItemStack empty2 = new ItemStack(Items.MUSIC_SHEET);
        assertTrue(helper, empty1.getMaxStackSize() == 1, "Expected an empty music sheet to keep stack size 1");
        assertTrue(helper, ItemStack.isSameItemSameComponents(empty1, empty2),
                "Expected empty music sheets to remain stackable with each other");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "piano")
    public static void pianoUseOutOfRangeDoesNotStartPlayback(GameTestHelper helper) {
        BlockPos pianoPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placePiano(helper, pianoPos, Direction.NORTH);

        BlockPos absolutePos = helper.absolutePos(pianoPos);
        player.moveTo(Vec3.atCenterOf(absolutePos).add(5.0D, 0.0D, 0.0D));
        ItemStack sheet = createSheetStack(helper, 8, 8);
        ItemInteractionResult result = useBlockWithItem(helper, player, sheet, pianoPos, Direction.UP);

        assertTrue(helper, !result.consumesAction(), "Expected distant piano use to be ignored");
        assertTrue(helper, countSpiritsNear(helper, pianoPos) == 0, "Expected distant piano use to not start playback");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void woodenBlocksAreMineableWithAnAxe(GameTestHelper helper) {
        for (Block block : new Block[]{Blocks.BLOCK_METRONOME, Blocks.MUSIC_BOX, Blocks.DRUM_KIT, Blocks.PIANO, Blocks.ORGAN, Blocks.HARPSICHORD, Blocks.CELESTA}) {
            assertTrue(helper, block.defaultBlockState().is(BlockTags.MINEABLE_WITH_AXE),
                    "Expected " + BuiltInRegistries.BLOCK.getKey(block) + " to be in minecraft:mineable/axe");
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void steelpanIsMineableWithAPickaxeOnly(GameTestHelper helper) {
        BlockState steelpan = Blocks.STEELPAN.defaultBlockState();
        assertTrue(helper, steelpan.is(BlockTags.MINEABLE_WITH_PICKAXE),
                "Expected steelpan to be in minecraft:mineable/pickaxe");
        assertTrue(helper, !steelpan.is(BlockTags.MINEABLE_WITH_AXE),
                "Expected steelpan to stay out of minecraft:mineable/axe");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void steelpanOutlineFollowsItsModelInEveryFacing(GameTestHelper helper) {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            VoxelShape shape = Blocks.STEELPAN.defaultBlockState().setValue(BlockSteelpan.FACING, facing)
                    .getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            assertTrue(helper, steelpanShapeContains(shape, facing, 8, 16.5, 3.5),
                    "Expected the " + facing + " steelpan outline to reach the pan's raised back edge");
            assertTrue(helper, !steelpanShapeContains(shape, facing, 8, 15.5, 13.5),
                    "Expected the " + facing + " steelpan outline to dip with the pan's low front edge");
            assertTrue(helper, steelpanShapeContains(shape, facing, 1, 8, 8),
                    "Expected the " + facing + " steelpan outline to cover the stand's posts");
        }
        helper.succeed();
    }

    // Checks a point given in the steelpan model's own space (facing south) after the facing's blockstate rotation.
    private static boolean steelpanShapeContains(VoxelShape shape, Direction facing, double x, double y, double z) {
        double[] rotated = switch (facing) {
            case WEST -> new double[]{16 - z, x};
            case NORTH -> new double[]{16 - x, 16 - z};
            case EAST -> new double[]{z, 16 - x};
            default -> new double[]{x, z};
        };
        return shape.toAabbs().stream().anyMatch(box -> box.contains(rotated[0] / 16, y / 16, rotated[1] / 16));
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void everyLocaleNamesEveryItemAndBlock(GameTestHelper helper) {
        Set<String> nameKeys = new TreeSet<>();
        BuiltInRegistries.ITEM.stream()
                .filter(item -> Mod.MODID.equals(BuiltInRegistries.ITEM.getKey(item).getNamespace()))
                .forEach(item -> nameKeys.add(item.getDescriptionId()));
        BuiltInRegistries.BLOCK.stream()
                .filter(block -> Mod.MODID.equals(BuiltInRegistries.BLOCK.getKey(block).getNamespace()))
                .forEach(block -> nameKeys.add(block.getDescriptionId()));
        // harp_mc backs the default note block preview sound and is never shown to a player.
        nameKeys.remove(Items.HARP_MC.getDescriptionId());
        assertTrue(helper, nameKeys.size() > 40, "Expected the mod registries to yield item and block name keys");

        for (Path file : localeFiles()) {
            Set<String> present = readJsonKeys(file);
            List<String> missing = nameKeys.stream().filter(key -> !present.contains(key)).toList();
            assertTrue(helper, missing.isEmpty(),
                    file.getFileName() + " is missing " + missing.size() + " name(s): " + missing);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void everyPlayableNoteIsWithinNineSemitonesOfASample(GameTestHelper helper) {
        for (IItemInstrument instrument : Items.INSTRUMENTS) {
            for (int note = firstPlayableNote(instrument); note <= lastPlayableNote(instrument); note++) {
                IItemInstrument.InsSound sound = instrument.getSound(note);
                assertTrue(helper, sound != null, instrumentName(instrument) + " is silent on playable note " + note);
                double semitones = 12 * Math.log(Objects.requireNonNull(sound).pitch()) / Math.log(2);
                assertTrue(helper, Math.abs(semitones) < MAX_SAMPLE_SHIFT_SEMITONES + 0.01,
                        instrumentName(instrument) + " stretches a sample " + Math.round(semitones)
                                + " semitones to reach note " + note);
            }
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void everyInstrumentSampleIsReachableFromItsRange(GameTestHelper helper) {
        for (IItemInstrument instrument : Items.INSTRUMENTS) {
            String name = instrumentName(instrument);
            Pattern samplePath = Pattern.compile(Pattern.quote(name) + "\\d+");
            Set<ResourceLocation> registered = new TreeSet<>();
            BuiltInRegistries.SOUND_EVENT.keySet().stream()
                    .filter(id -> Mod.MODID.equals(id.getNamespace()) && samplePath.matcher(id.getPath()).matches())
                    .forEach(registered::add);
            assertTrue(helper, !registered.isEmpty(), "Expected registered samples for " + name);

            Set<ResourceLocation> reachable = new TreeSet<>();
            for (int note = firstPlayableNote(instrument); note <= lastPlayableNote(instrument); note++) {
                IItemInstrument.InsSound sound = instrument.getSound(note);
                if (sound != null) {
                    reachable.add(sound.sound().getLocation());
                }
            }
            registered.removeAll(reachable);
            assertTrue(helper, registered.isEmpty(), name + " ships samples no playable note uses: " + registered);
        }
        helper.succeed();
    }

    private static int firstPlayableNote(IItemInstrument instrument) {
        return IItemInstrument.MIN_NOTE + instrument.getMinOctave() * 12;
    }

    private static int lastPlayableNote(IItemInstrument instrument) {
        return IItemInstrument.MIN_NOTE + (instrument.getMaxOctave() + 1) * 12 - 1;
    }

    private static String instrumentName(IItemInstrument instrument) {
        return BuiltInRegistries.ITEM.getKey((Item) instrument).getPath();
    }

    private static List<Path> localeFiles() {
        Path langDir = ModList.get().getModFileById(Mod.MODID).getFile().findResource("assets", Mod.MODID, "lang");
        try (Stream<Path> files = Files.list(langDir)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".json")).sorted().toList();
        } catch (IOException e) {
            throw new AssertionError("Could not list the lang directory", e);
        }
    }

    private static Set<String> readJsonKeys(Path file) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject().keySet();
        } catch (IOException e) {
            throw new AssertionError("Could not read " + file, e);
        }
    }

    // Sky access drops the barrier ceiling just above the template floor, where the blocks are placed
    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions", skyAccess = true)
    public static void keyboardItemsPlaceTheirBlockFacingThePlayer(GameTestHelper helper) {
        int x = 1;
        for (Item item : new Item[]{Items.ORGAN, Items.HARPSICHORD, Items.CELESTA}) {
            BlockPos floorPos = new BlockPos(x, 1, 1);
            x += 2;
            helper.setBlock(floorPos, net.minecraft.world.level.block.Blocks.STONE);
            Player player = helper.makeMockPlayer(GameType.SURVIVAL);
            player.setYRot(90.0F);
            String name = BuiltInRegistries.ITEM.getKey(item).toString();

            UseResult placement = useHeldItemOnBlock(helper, player, new ItemStack(item), floorPos, Direction.UP);
            BlockState placed = helper.getLevel().getBlockState(helper.absolutePos(floorPos.above()));

            assertTrue(helper, placement.handStack().isEmpty(), "Expected " + name + " to be consumed by placement");
            assertTrue(helper, placed.getBlock() instanceof xerca.xercamusic.common.block.BlockInstrument instrument
                            && instrument.getItemInstrument() == item,
                    "Expected " + name + " to place a block that plays the same instrument");
            assertTrue(helper, placed.getValue(HorizontalDirectionalBlock.FACING) == Direction.EAST,
                    "Expected the " + name + " keyboard to face the player who placed it");
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void keyboardBlocksDropThemselvesWhenBroken(GameTestHelper helper) {
        int x = 1;
        for (Item item : new Item[]{Items.ORGAN, Items.HARPSICHORD, Items.CELESTA}) {
            BlockPos pos = new BlockPos(x, 2, 1);
            x += 3;
            helper.setBlock(pos, ((ItemBlockInstrument) item).getBlock().defaultBlockState());

            helper.getLevel().destroyBlock(helper.absolutePos(pos), true);

            requireSingleDroppedItemNear(helper, pos, item,
                    "Expected a broken " + BuiltInRegistries.ITEM.getKey(item) + " block to drop itself");
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void keyboardOutlinesAreTheNorthOutlineRotatedForEveryFacing(GameTestHelper helper) {
        for (Block block : new Block[]{Blocks.PIANO, Blocks.ORGAN, Blocks.HARPSICHORD, Blocks.CELESTA}) {
            Map<Direction, VoxelShape> rotated = rotateHorizontal(facingShape(block, Direction.NORTH));
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                assertTrue(helper, !Shapes.joinIsNotEmpty(rotated.get(facing), facingShape(block, facing), BooleanOp.NOT_SAME),
                        "Expected the " + facing + " outline of " + BuiltInRegistries.BLOCK.getKey(block)
                                + " to be its north outline rotated");
            }
        }
        helper.succeed();
    }

    // Turns the north shape clockwise seen from above a quarter turn at a time, like a blockstate y rotation
    private static Map<Direction, VoxelShape> rotateHorizontal(VoxelShape north) {
        Map<Direction, VoxelShape> rotated = new EnumMap<>(Direction.class);
        VoxelShape shape = north;
        for (Direction facing : new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            rotated.put(facing, shape);
            VoxelShape turned = Shapes.empty();
            for (AABB box : shape.toAabbs()) {
                turned = Shapes.or(turned, Shapes.create(1.0D - box.maxZ, box.minY, box.minX, 1.0D - box.minZ, box.maxY, box.maxX));
            }
            shape = turned;
        }
        return rotated;
    }

    private static VoxelShape facingShape(Block block, Direction facing) {
        return block.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, facing)
                .getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void legacyImportsWithTheSameTitleAndAuthorKeepTheirOwnNotes(GameTestHelper helper) {
        ItemStack first = importLegacySheet(helper, new byte[]{1, 2});
        ItemStack second = importLegacySheet(helper, new byte[]{8, 9});
        UUID firstId = requireSheetId(helper, first, "Expected the first legacy import to produce a sheet");
        UUID secondId = requireSheetId(helper, second, "Expected the second legacy import to produce a sheet");

        MusicManager.MusicData firstData = requireMusicData(helper, firstId, first.getOrDefault(Items.SHEET_VERSION, 0),
                "Expected the first legacy import to store its notes on the server");
        MusicManager.MusicData secondData = requireMusicData(helper, secondId, second.getOrDefault(Items.SHEET_VERSION, 0),
                "Expected the second legacy import to store its notes on the server");
        assertTrue(helper, firstData.notes().getFirst().note == 33,
                "Expected the first legacy sheet to play its own melody");
        assertTrue(helper, secondData.notes().getFirst().note == 40,
                "Expected the second legacy sheet to play its own melody, got note " + secondData.notes().getFirst().note);
        helper.succeed();
    }

    private static ItemStack importLegacySheet(GameTestHelper helper, byte[] music) {
        CompoundTag tag = new CompoundTag();
        tag.putString(ItemMusicSheet.KEY_TITLE, "Duet");
        tag.putString(ItemMusicSheet.KEY_AUTHOR, "Alex");
        tag.putInt(ItemMusicSheet.KEY_LENGTH_OLD, music.length);
        tag.putByte(ItemMusicSheet.KEY_PAUSE_OLD, (byte) 2);
        tag.putByteArray(ItemMusicSheet.KEY_MUSIC_OLD, music);
        Player importer = makeMockSurvivalPlayer(helper);
        importer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
        CommandImport.doImport(tag, null, null, importer);
        return findImportedSheet(importer);
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void savingASheetWithoutNotesKeepsItsVolumeMarkers(GameTestHelper helper) throws ReflectiveOperationException {
        MinecraftServer server = helper.getLevel().getServer();
        UUID id = UUID.randomUUID();
        ArrayList<NoteEvent> oldNotes = new ArrayList<>();
        oldNotes.add(new NoteEvent((byte) 64, (short) 0, (byte) 100, (byte) 1));
        MusicManager.setMusicData(id, 1, oldNotes, null, server);
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(id, 1, 0, 1, 8, 1.0f, null, null));

        MusicUpdatePacket.FieldFlag flag = new MusicUpdatePacket.FieldFlag();
        flag.hasNotes = true;
        flag.hasLength = true;
        flag.hasVersion = true;
        flag.hasVolumeMarkers = true;
        ArrayList<VolumeMarker> markers = new ArrayList<>();
        markers.add(new VolumeMarker((short) 4, (short) 7, (byte) 40, (byte) 100, (byte) 60, (byte) 72));
        MusicUpdatePacket sent;
        try {
            sent = MusicUpdatePacket.create(flag, new ArrayList<>(), markers, (short) 0, (byte) 8, 1.0f,
                    false, null, (byte) 0, false, id, 2, (byte) 12);
        } catch (ImportMusicSendPacket.NotesTooLargeException e) {
            throw new IllegalStateException(e);
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        sent.encode(buf);
        Method process = MusicUpdatePacketHandler.class.getDeclaredMethod("processMessage",
                MusicUpdatePacket.class, ServerPlayer.class, MinecraftServer.class);
        process.setAccessible(true);
        process.invoke(null, MusicUpdatePacket.decode(buf), player, server);

        assertTrue(helper, player.getMainHandItem().getOrDefault(Items.SHEET_VERSION, -1) == 2,
                "Expected the save to advance the sheet version");
        MusicManager.MusicData saved = requireMusicData(helper, id, 2,
                "Expected deleting the last note to store the new version on the server");
        assertTrue(helper, saved.notes().isEmpty(), "Expected the saved sheet to have no notes");
        assertTrue(helper, saved.volumeMarkers() != null && saved.volumeMarkers().size() == 1,
                "Expected the saved sheet to keep its volume marker");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void noteCloningRejectsUnrelatedIngredients(GameTestHelper helper) {
        RecipeNoteCloning recipe = new RecipeNoteCloning(CraftingBookCategory.MISC);
        List<ItemStack> items = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
        items.set(0, createSheetStack(UUID.randomUUID(), 1, 1, 8, 8, 1.0f, "song", "composer"));
        items.set(1, new ItemStack(Items.MUSIC_SHEET));
        items.set(2, new ItemStack(net.minecraft.world.item.Items.DIAMOND));
        CraftingInput grid = CraftingInput.of(3, 3, items);

        assertTrue(helper, !recipe.matches(grid, helper.getLevel()),
                "Expected note cloning not to match a grid with an unrelated ingredient, which crafting would consume");
        assertTrue(helper, recipe.assemble(grid, helper.getLevel().registryAccess()).isEmpty(),
                "Expected note cloning to produce nothing with an unrelated ingredient");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void shortenedGlissandoNoteSurvivesExportAndImport(GameTestHelper helper) {
        String exportName = "shortened_glissando_roundtrip";
        Path path = exportPath(exportName);
        deleteIfExists(helper, path);

        UUID id = UUID.randomUUID();
        ArrayList<NoteEvent> notes = new ArrayList<>();
        // Drawn with one waypoint per beat over four beats, then shortened to three in the note edit box.
        NoteEvent shortened = new NoteEvent((byte) 64, (short) 0, (byte) 96, (byte) 3);
        shortened.setGlissandoWaypoints(new byte[]{1, 2, 3, 4}, new byte[]{25, 50, 75, 100});
        notes.add(shortened);
        MusicManagerClient.setMusicData(id, 1, notes, null);

        Player exporter = makeMockSurvivalPlayer(helper);
        exporter.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(id, 1, 0, 3, 8, 1.0f, null, null));
        assertTrue(helper, CommandExport.doExport(exporter, exportName), "Expected the sheet to export");
        CompoundTag exportedTag = readExportedTag(helper, path);
        deleteIfExists(helper, path);

        Player importer = makeMockSurvivalPlayer(helper);
        importer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
        CommandImport.doImport(exportedTag.copy(), notesFromTag(exportedTag), id, importer);
        assertTrue(helper, !findImportedSheet(importer).isEmpty(),
                "Expected a sheet exported from the editor to import again");

        NoteEvent tooManyWaypoints = new NoteEvent((byte) 64, (short) 0, (byte) 96, (byte) 3);
        tooManyWaypoints.setGlissandoWaypoints(new byte[128], null);
        Player rejected = makeMockSurvivalPlayer(helper);
        rejected.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
        CommandImport.doImport(exportedTag.copy(), new ArrayList<>(List.of(tooManyWaypoints)), id, rejected);
        assertTrue(helper, findImportedSheet(rejected).isEmpty(),
                "Expected a note with more waypoints than the network format holds to be rejected");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void metronomeClicksKeepTheirAverageTempo(GameTestHelper helper) {
        BlockPos metronomePos = new BlockPos(1, 2, 1);
        placeMetronome(helper, metronomePos, Direction.NORTH, 6, true);
        TileEntityMetronome metronome = requireMetronome(helper, metronomePos);
        for (int i = 0; i < 40; i++) {
            tickMetronome(helper, metronomePos);
        }
        // 40 ticks at 6 beats per second span 12 beats, and the metronome clicks every other beat.
        int clicks = getMetronomeCountDown(helper, metronome);
        assertTrue(helper, clicks == 6, "Expected 6 metronome clicks in 40 ticks at 6 bps, got " + clicks);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxKeepsInstrumentItemData(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        ItemStack guitar = new ItemStack(Items.GUITAR);
        guitar.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Stage Guitar"));
        useHeldItemOnBlock(helper, player, guitar, boxPos, Direction.SOUTH);

        BlockPos absolutePos = helper.absolutePos(boxPos);
        BlockState state = helper.getLevel().getBlockState(absolutePos);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        CompoundTag saved = requireMusicBox(helper, boxPos).saveWithFullMetadata(registries);
        BlockEntity reloaded = BlockEntity.loadStatic(absolutePos, state, saved, registries);
        assertTrue(helper, reloaded instanceof TileEntityMusicBox, "Expected the saved music box to load again");
        if (reloaded != null) {
            helper.getLevel().setBlockEntity(reloaded);
        }

        useBlockFace(helper, player, boxPos, Direction.SOUTH);
        ItemEntity ejected = requireSingleDroppedItemNear(helper, boxPos, Items.GUITAR, "Expected the guitar to be ejected");
        String name = ejected.getItem().getHoverName().getString();
        assertTrue(helper, "Stage Guitar".equals(name), "Expected the ejected guitar to keep its name, got " + name);
        helper.succeed();
    }

    private static void processUpdate(MusicUpdatePacket packet, ServerPlayer player) throws ReflectiveOperationException {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        packet.encode(buf);
        Method process = MusicUpdatePacketHandler.class.getDeclaredMethod("processMessage",
                MusicUpdatePacket.class, ServerPlayer.class, MinecraftServer.class);
        process.setAccessible(true);
        process.invoke(null, MusicUpdatePacket.decode(buf), player, player.level().getServer());
    }

    private static MusicUpdatePacket updatePacket(MusicUpdatePacket.FieldFlag flag, @Nullable List<NoteEvent> notes, byte bps,
                                                  @Nullable String title, UUID id, int version) {
        try {
            return MusicUpdatePacket.create(flag, notes, null, (short) 9, bps, 1.0f, title != null, title,
                    (byte) 0, false, id, version, (byte) 12);
        } catch (ImportMusicSendPacket.NotesTooLargeException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ArrayList<NoteEvent> singleNote(int note, int time) {
        return new ArrayList<>(List.of(new NoteEvent((byte) note, (short) time, (byte) 100, (byte) 1)));
    }

    private static CompoundTag signedSheetTag(UUID id, int version) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID(ItemMusicSheet.KEY_ID, id);
        tag.putInt(ItemMusicSheet.KEY_VERSION, version);
        tag.putInt(ItemMusicSheet.KEY_GENERATION, 1);
        tag.putInt(ItemMusicSheet.KEY_LENGTH, 9);
        tag.putByte(ItemMusicSheet.KEY_BPS, (byte) 8);
        tag.putString(ItemMusicSheet.KEY_TITLE, "song");
        tag.putString(ItemMusicSheet.KEY_AUTHOR, "composer");
        return tag;
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void signedCopyKeepsItsMusicButTakesPlaybackSettings(GameTestHelper helper) throws ReflectiveOperationException {
        UUID id = UUID.randomUUID();
        MusicManager.setMusicData(id, 1, singleNote(64, 0), null, helper.getLevel().getServer());
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(id, 1, 2, 1, 8, 1.0f, "song", "composer"));
            MusicUpdatePacket.FieldFlag flag = new MusicUpdatePacket.FieldFlag();
            flag.hasNotes = true;
            flag.hasLength = true;
            flag.hasVersion = true;
            flag.hasId = true;
            flag.hasBps = true;
            processUpdate(updatePacket(flag, singleNote(70, 8), (byte) 16, null, id, 2), player);

            ItemStack held = player.getMainHandItem();
            assertTrue(helper, held.getOrDefault(Items.SHEET_VERSION, -1) == 1, "Expected a signed copy to keep its version");
            assertTrue(helper, held.getOrDefault(Items.SHEET_BPS, (byte) 0) == 16, "Expected a signed copy to still take a new tempo");
            MusicManager.MusicData data = requireMusicData(helper, id, 1, "Expected the signed music to stay on the server");
            assertTrue(helper, data.version() == 1 && data.notes().size() == 1 && data.notes().getFirst().note == 64,
                    "Expected a save from a copy not to replace the music every copy of the signed sheet shares");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void saveForAnotherSheetDoesNotLandOnTheHeldSheet(GameTestHelper helper) throws ReflectiveOperationException {
        UUID heldId = UUID.randomUUID();
        UUID editedId = UUID.randomUUID();
        MusicManager.setMusicData(heldId, 1, singleNote(64, 0), null, helper.getLevel().getServer());
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(heldId, 1, 0, 1, 8, 1.0f, null, null));
            MusicUpdatePacket.FieldFlag flag = new MusicUpdatePacket.FieldFlag();
            flag.hasNotes = true;
            flag.hasLength = true;
            flag.hasVersion = true;
            flag.hasId = true;
            processUpdate(updatePacket(flag, singleNote(70, 8), (byte) 8, null, editedId, 5), player);

            ItemStack held = player.getMainHandItem();
            assertTrue(helper, heldId.equals(held.get(Items.SHEET_ID)) && held.getOrDefault(Items.SHEET_VERSION, -1) == 1
                            && held.getOrDefault(Items.SHEET_LENGTH, -1) == 1,
                    "Expected a late save of another sheet to leave the held sheet as it was");
            assertTrue(helper, MusicManager.getMusicData(editedId, 0, helper.getLevel().getServer()) == null,
                    "Expected the late save to be dropped rather than stored");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void signingWithABlankTitleIsRejected(GameTestHelper helper) throws ReflectiveOperationException {
        UUID id = UUID.randomUUID();
        MusicManager.setMusicData(id, 1, singleNote(64, 0), null, helper.getLevel().getServer());
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(id, 1, 0, 1, 8, 1.0f, null, null));
            MusicUpdatePacket.FieldFlag flag = new MusicUpdatePacket.FieldFlag();
            flag.hasSigned = true;
            flag.hasTitle = true;
            flag.hasId = true;
            processUpdate(updatePacket(flag, null, (byte) 8, "   ", id, 1), player);

            ItemStack held = player.getMainHandItem();
            assertTrue(helper, held.getOrDefault(Items.SHEET_GENERATION, 0) == 0 && held.get(Items.SHEET_TITLE) == null,
                    "Expected a title of only spaces not to sign the sheet");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void signedImportKeepsTheMusicAlreadyOnTheServer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        MusicManager.setMusicData(id, 2, singleNote(64, 0), null, helper.getLevel().getServer());
        Player importer = makeMockSurvivalPlayer(helper);
        importer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
        CommandImport.doImport(signedSheetTag(id, 1), singleNote(70, 8), null, importer);

        ItemStack imported = findImportedSheet(importer);
        assertTrue(helper, id.equals(imported.get(Items.SHEET_ID)) && imported.getOrDefault(Items.SHEET_VERSION, -1) == 2,
                "Expected the imported copy to point at the version already saved for that song");
        MusicManager.MusicData data = requireMusicData(helper, id, 2, "Expected the saved song to remain");
        assertTrue(helper, data.version() == 2 && data.notes().size() == 1 && data.notes().getFirst().note == 64,
                "Expected an older or edited export not to replace a signed song already on the server");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void importWithoutABlankSheetStoresNoMusic(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        Player importer = makeMockSurvivalPlayer(helper);
        importer.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(helper, 4, 8));
        CommandImport.doImport(signedSheetTag(id, 1), singleNote(70, 8), null, importer);

        assertTrue(helper, MusicManager.getMusicData(id, 0, helper.getLevel().getServer()) == null,
                "Expected a failed import not to store its music on the server");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void creativeImportWithAFullInventoryDropsTheSheet(GameTestHelper helper) {
        // A server player, since only it adds the items it drops to the level
        ServerPlayer importer = helper.makeMockServerPlayerInLevel();
        NetworkRegistry.configureMockConnection(importer.connection.getConnection());
        importer.setGameMode(GameType.CREATIVE);
        importer.moveTo(helper.absoluteVec(new Vec3(1, 2, 1)));
        for (int slot = 0; slot < importer.getInventory().items.size(); slot++) {
            importer.getInventory().setItem(slot, new ItemStack(net.minecraft.world.item.Items.STONE));
        }
        CompoundTag tag = new CompoundTag();
        NoteEvent.fillNBTFromArray(singleNote(64, 0), tag);
        tag.putInt(ItemMusicSheet.KEY_LENGTH, 1);
        CommandImport.doImport(tag, singleNote(64, 0), null, importer);

        List<ItemEntity> dropped = helper.getLevel().getEntitiesOfClass(ItemEntity.class, importer.getBoundingBox().inflate(4.0D),
                item -> item.getItem().is(Items.MUSIC_SHEET));
        assertTrue(helper, dropped.size() == 1, "Expected the imported sheet to drop when the creative inventory is full, found " + dropped.size());
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicEndsOnlyWhenThePerformerSaysSo(GameTestHelper helper) throws ReflectiveOperationException {
        ServerPlayer performer = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        ServerPlayer listener = makeServerPlayerAt(helper, new Vec3(3, 2, 1));
        try {
            performer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GUITAR));
            performer.setItemSlot(EquipmentSlot.OFFHAND, createSheetStack(helper, 8, 8));
            EntityMusicSpirit spirit = new EntityMusicSpirit(helper.getLevel(), performer, (IItemInstrument) Items.GUITAR);
            helper.getLevel().addFreshEntity(spirit);
            Method process = MusicEndedPacketHandler.class.getDeclaredMethod("processMessage", MusicEndedPacket.class, ServerPlayer.class);
            process.setAccessible(true);

            process.invoke(null, new MusicEndedPacket(spirit.getId()), listener);
            spirit.tick();
            assertTrue(helper, !spirit.isRemoved(), "Expected a listener finishing the song first not to end the performance");

            process.invoke(null, new MusicEndedPacket(spirit.getId()), performer);
            spirit.tick();
            assertTrue(helper, spirit.isRemoved(), "Expected the performer finishing the song to end the performance");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(performer);
            helper.getLevel().getServer().getPlayerList().remove(listener);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void blockInstrumentStopsWhenThePlayerSwitchesToAnotherSheet(GameTestHelper helper) {
        BlockPos pianoPos = new BlockPos(2, 2, 2);
        placePiano(helper, pianoPos, Direction.NORTH);
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(3.5D, 2.0D, 2.5D));
        try {
            ItemStack played = createSheetStack(helper, 8, 8);
            player.setItemSlot(EquipmentSlot.MAINHAND, played);
            BlockInstrument piano = (BlockInstrument) helper.getLevel().getBlockState(helper.absolutePos(pianoPos)).getBlock();
            piano.playMusic(helper.getLevel(), player, helper.absolutePos(pianoPos), true);
            EntityMusicSpirit spirit = requireSingleSpiritNear(helper, pianoPos, "Expected the piano to start playing");

            player.setItemSlot(EquipmentSlot.MAINHAND, played.copy());
            spirit.tick();
            assertTrue(helper, !spirit.isRemoved(), "Expected a copy of the same song to keep the performance going");

            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(helper, 8, 8));
            spirit.tick();
            assertTrue(helper, spirit.isRemoved(), "Expected switching to another song to stop the performance");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void blockInstrumentSecondUseStopsPlaybackFromTheEdgeOfItsRange(GameTestHelper helper) {
        BlockPos pianoPos = new BlockPos(1, 2, 1);
        placePiano(helper, pianoPos, Direction.NORTH);
        // 3.8 blocks from the piano's centre, within its four block range but beyond three blocks of the player's box
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(5.3D, 2.0D, 1.5D));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(helper, 8, 8));
            BlockInstrument piano = (BlockInstrument) helper.getLevel().getBlockState(helper.absolutePos(pianoPos)).getBlock();
            piano.playMusic(helper.getLevel(), player, helper.absolutePos(pianoPos), true);
            piano.playMusic(helper.getLevel(), player, helper.absolutePos(pianoPos), true);

            List<EntityMusicSpirit> spirits = spiritsNear(helper, pianoPos);
            assertTrue(helper, spirits.size() == 1, "Expected the second use to stop the song rather than start another, found " + spirits.size());
            spirits.getFirst().tick();
            assertTrue(helper, spirits.getFirst().isRemoved(), "Expected the second use to stop the performance");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxLoadedMidPulseEndsThePulse(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        BlockPos absolutePos = helper.absolutePos(boxPos);
        BlockState pulsing = helper.getLevel().getBlockState(absolutePos).setValue(BlockMusicBox.POWERING, true);
        helper.getLevel().setBlockAndUpdate(absolutePos, pulsing);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        BlockEntity reloaded = BlockEntity.loadStatic(absolutePos, pulsing,
                requireMusicBox(helper, boxPos).saveWithFullMetadata(registries), registries);
        assertTrue(helper, reloaded instanceof TileEntityMusicBox, "Expected the saved music box to load again");
        if (reloaded != null) {
            helper.getLevel().setBlockEntity(reloaded);
        }

        for (int i = 0; i < 11; i++) {
            tickMusicBox(helper, boxPos);
        }
        assertTrue(helper, !helper.getLevel().getBlockState(absolutePos).getValue(BlockMusicBox.POWERING),
                "Expected a music box saved during its output pulse to end the pulse after loading");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxUpdateTagLetsALateClientJoinPlayback(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        TileEntityMusicBox musicBox = requireMusicBox(helper, boxPos);
        musicBox.setInstrument(new ItemStack(Items.GUITAR));
        musicBox.setSheetStack(createSheetStack(helper, 200, 8), false);
        BlockPos absolutePos = helper.absolutePos(boxPos);
        helper.getLevel().setBlockAndUpdate(absolutePos, helper.getLevel().getBlockState(absolutePos)
                .setValue(BlockMusicBox.HAS_INSTRUMENT, true)
                .setValue(BlockMusicBox.HAS_MUSIC, true));
        tickMusicBox(helper, boxPos);
        setMusicBoxPowered(helper, boxPos, true);
        for (int i = 0; i < 5; i++) {
            tickMusicBox(helper, boxPos);
        }
        assertTrue(helper, isMusicBoxPlaying(helper, musicBox), "Expected the music box to be playing");

        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        assertTrue(helper, !musicBox.saveWithFullMetadata(registries).contains("playing_age"),
                "Expected playback progress to stay out of the saved block entity");
        BlockEntity joined = BlockEntity.loadStatic(absolutePos, helper.getLevel().getBlockState(absolutePos),
                musicBox.getUpdateTag(registries), registries);
        assertTrue(helper, joined instanceof TileEntityMusicBox box && isMusicBoxPlaying(helper, box),
                "Expected a client loading a playing box from its update tag to be playing too");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void abandonedUploadsAreDroppedWhenTheirPlayerLeaves(GameTestHelper helper) {
        UUID uploader = UUID.randomUUID();
        UUID otherUploader = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 0, singleNote(64, 0)), uploader);
        MusicManager.addNotesPart(new SendNotesPartToServerPacket(otherId, 2, 0, singleNote(64, 0)), otherUploader);

        MusicManager.clearTransfersFrom(uploader);
        assertTrue(helper, !MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 1, singleNote(65, 1)), uploader),
                "Expected the leaving player's unfinished upload to be dropped");
        assertTrue(helper, MusicManager.addNotesPart(new SendNotesPartToServerPacket(otherId, 2, 1, singleNote(65, 1)), otherUploader),
                "Expected other players' uploads to be kept");
        MusicManager.clearTransfersFrom(uploader);
        MusicManager.getFinishedNotesFromBuffer(otherUploader, otherId);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void clipboardDecodeAcceptsMoreNotesThanOnePacketCarries(GameTestHelper helper) {
        NoteEvent[] notes = new NoteEvent[Mod.MAX_NOTES_IN_PACKET + 1];
        for (int i = 0; i < notes.length; i++) {
            notes[i] = new NoteEvent((byte) (IItemInstrument.MIN_NOTE + i % 48), (short) (i / 48), (byte) 100, (byte) 1);
        }
        MusicClipboard.ParsedMusic parsed = MusicClipboard.decodeBytes(clipboardBytes(notes));
        assertTrue(helper, parsed != null && parsed.notes().size() == notes.length,
                "Expected a copied selection larger than one network packet to paste");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void noteCloningKeepsThePreviewLockAndMeasureInterval(GameTestHelper helper) {
        RecipeNoteCloning recipe = new RecipeNoteCloning(CraftingBookCategory.MISC);
        ItemStack original = createSheetStack(UUID.randomUUID(), 1, 1, 8, 8, 1.0f, "song", "composer");
        original.set(Items.SHEET_PREV_INSTRUMENT_LOCKED, true);
        original.set(Items.SHEET_HIGHLIGHT_INTERVAL, (byte) 7);
        List<ItemStack> items = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
        items.set(0, original);
        items.set(1, new ItemStack(Items.MUSIC_SHEET));
        ItemStack copy = recipe.assemble(CraftingInput.of(3, 3, items), helper.getLevel().registryAccess());

        assertTrue(helper, Boolean.TRUE.equals(copy.get(Items.SHEET_PREV_INSTRUMENT_LOCKED)),
                "Expected a copy to keep the original's preview instrument lock");
        assertTrue(helper, copy.getOrDefault(Items.SHEET_HIGHLIGHT_INTERVAL, (byte) 12) == 7,
                "Expected a copy to keep the original's measure interval");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void exportFallsBackToTheOffhandWhenTheMainHandSheetIsBlank(GameTestHelper helper) {
        String exportName = "offhand_fallback_export";
        Path path = exportPath(exportName);
        deleteIfExists(helper, path);
        UUID id = UUID.randomUUID();
        MusicManagerClient.setMusicData(id, 1, singleNote(64, 0), null);
        Player exporter = makeMockSurvivalPlayer(helper);
        exporter.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
        exporter.setItemSlot(EquipmentSlot.OFFHAND, createSheetStack(id, 1, 0, 1, 8, 1.0f, null, null));

        assertTrue(helper, CommandExport.doExport(exporter, exportName), "Expected the export to report success");
        assertTrue(helper, Files.exists(path), "Expected the offhand sheet to be written when the main hand sheet is blank");
        deleteIfExists(helper, path);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void blankSheetCannotTakeOverAnExistingSong(GameTestHelper helper) throws ReflectiveOperationException {
        UUID existingId = UUID.randomUUID();
        MusicManager.setMusicData(existingId, 1, singleNote(64, 0), null, helper.getLevel().getServer());
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
            MusicUpdatePacket.FieldFlag flag = new MusicUpdatePacket.FieldFlag();
            flag.hasNotes = true;
            flag.hasLength = true;
            flag.hasVersion = true;
            flag.hasId = true;
            processUpdate(updatePacket(flag, singleNote(70, 8), (byte) 8, null, existingId, 2), player);

            assertTrue(helper, player.getMainHandItem().get(Items.SHEET_ID) == null,
                    "Expected a blank sheet not to take the id of a song that already exists");
            MusicManager.MusicData data = requireMusicData(helper, existingId, 1, "Expected the existing song to stay");
            assertTrue(helper, data.version() == 1 && data.notes().getFirst().note == 64,
                    "Expected the existing song's notes not to be replaced from a blank sheet");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void multipartSaveSentRightAfterItsPartsLandsOnTheHeldSheet(GameTestHelper helper) throws ReflectiveOperationException {
        UUID id = UUID.randomUUID();
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
            MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 0, singleNote(64, 0)), player.getUUID());
            MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 1, singleNote(65, 1)), player.getUUID());
            MusicUpdatePacket.FieldFlag flag = new MusicUpdatePacket.FieldFlag();
            flag.hasNotes = true;
            flag.hasLength = true;
            flag.hasVersion = true;
            flag.hasId = true;
            processUpdate(updatePacket(flag, null, (byte) 8, null, id, 1), player);

            assertTrue(helper, id.equals(player.getMainHandItem().get(Items.SHEET_ID)),
                    "Expected the multipart save to land on the sheet held when it was sent");
            MusicManager.MusicData data = requireMusicData(helper, id, 1, "Expected the multipart notes to be stored");
            assertTrue(helper, data.notes().size() == 2, "Expected both uploaded parts in the saved song");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void multipartSaveWithoutItsPartsLeavesTheSheetUnchanged(GameTestHelper helper) throws ReflectiveOperationException {
        UUID id = UUID.randomUUID();
        MusicManager.setMusicData(id, 1, singleNote(64, 0), null, helper.getLevel().getServer());
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(id, 1, 0, 1, 8, 1.0f, null, null));
            MusicUpdatePacket.FieldFlag flag = new MusicUpdatePacket.FieldFlag();
            flag.hasNotes = true;
            flag.hasLength = true;
            flag.hasVersion = true;
            flag.hasId = true;
            flag.hasSigned = true;
            flag.hasTitle = true;
            processUpdate(updatePacket(flag, null, (byte) 8, "song", id, 2), player);

            ItemStack held = player.getMainHandItem();
            assertTrue(helper, held.getOrDefault(Items.SHEET_VERSION, -1) == 1 && held.getOrDefault(Items.SHEET_LENGTH, -1) == 1,
                    "Expected a save whose parts never arrived not to point the sheet at a version that was never stored");
            assertTrue(helper, held.getOrDefault(Items.SHEET_GENERATION, 0) == 0,
                    "Expected a save whose parts never arrived not to sign the sheet with its old notes");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void uploadsFromTwoPlayersForTheSameSongStayApart(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 0, singleNote(64, 0)), first);
        MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 0, singleNote(70, 0)), second);
        MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 1, singleNote(65, 1)), first);
        MusicManager.addNotesPart(new SendNotesPartToServerPacket(id, 2, 1, singleNote(71, 1)), second);

        List<NoteEvent> firstNotes = MusicManager.getFinishedNotesFromBuffer(first, id);
        List<NoteEvent> secondNotes = MusicManager.getFinishedNotesFromBuffer(second, id);
        assertTrue(helper, firstNotes.size() == 2 && firstNotes.getFirst().note == 64 && firstNotes.get(1).note == 65,
                "Expected the first player's upload to keep only its own parts");
        assertTrue(helper, secondNotes.size() == 2 && secondNotes.getFirst().note == 70 && secondNotes.get(1).note == 71,
                "Expected the second player's upload to survive the first one finishing");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void signedOriginalKeepsItsAuthorsPlaybackSettings(GameTestHelper helper) throws ReflectiveOperationException {
        UUID id = UUID.randomUUID();
        MusicManager.setMusicData(id, 1, singleNote(64, 0), null, helper.getLevel().getServer());
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(id, 1, 1, 1, 8, 1.0f, "song", "composer"));
            MusicUpdatePacket.FieldFlag flag = new MusicUpdatePacket.FieldFlag();
            flag.hasBps = true;
            processUpdate(updatePacket(flag, null, (byte) 16, null, id, 1), player);

            assertTrue(helper, player.getMainHandItem().getOrDefault(Items.SHEET_BPS, (byte) 0) == 8,
                    "Expected someone else's signed original to keep its author's tempo");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void importWithANegativeGenerationIsRejected(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        Player importer = makeMockSurvivalPlayer(helper);
        importer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
        CompoundTag tag = signedSheetTag(id, 1);
        tag.putInt(ItemMusicSheet.KEY_GENERATION, -1);
        CommandImport.doImport(tag, singleNote(70, 8), null, importer);

        assertTrue(helper, importer.getMainHandItem().get(Items.SHEET_ID) == null
                        && !importer.getMainHandItem().has(Items.SHEET_GENERATION),
                "Expected a sheet file with a negative generation not to be imported");
        assertTrue(helper, MusicManager.getMusicData(id, 0, helper.getLevel().getServer()) == null,
                "Expected a rejected import not to store its music");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void sheetFileNamesStayInsideTheSheetFolder(GameTestHelper helper) {
        assertTrue(helper, CommandExport.isValidSheetName("my_song-2.v+1"), "Expected a name the commands accept to be valid");
        assertTrue(helper, !CommandExport.isValidSheetName("../escape") && !CommandExport.isValidSheetName("dir\\song")
                        && !CommandExport.isValidSheetName("C:song") && !CommandExport.isValidSheetName(""),
                "Expected names with path separators or drive letters to be rejected");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicDataResponseRejectsANoteCountLargerThanItsPayload(GameTestHelper helper) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeUUID(UUID.randomUUID());
        buf.writeInt(1);
        buf.writeInt(Integer.MAX_VALUE - 8);
        MusicDataResponsePacket packet = MusicDataResponsePacket.decode(buf);
        assertTrue(helper, packet.notes().isEmpty(), "Expected a count the payload cannot hold to decode as no notes");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void metronomeKeepsTempoAboveFortyBeatsPerSecond(GameTestHelper helper) {
        BlockPos metronomePos = new BlockPos(1, 2, 1);
        placeMetronome(helper, metronomePos, Direction.NORTH, 50, false);
        TileEntityMetronome metronome = requireMetronome(helper, metronomePos);
        setMetronomePowered(helper, metronomePos, true);
        for (int i = 0; i < 20; i++) {
            tickMetronome(helper, metronomePos);
        }
        // One click every other beat: the first at power on, then 50 beats over the next 19 ticks give 23 more
        int countDown = getMetronomeCountDown(helper, metronome);
        assertTrue(helper, countDown == 24, "Expected 24 clicks in the first second at 50 bps, got " + countDown);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxFilledWhilePoweredWaitsForTheNextPulse(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        TileEntityMusicBox musicBox = requireMusicBox(helper, boxPos);
        setMusicBoxPowered(helper, boxPos, true);
        tickMusicBox(helper, boxPos);

        musicBox.setInstrument(new ItemStack(Items.GUITAR));
        musicBox.setSheetStack(createSheetStack(helper, 20, 1), false);
        tickMusicBox(helper, boxPos);
        assertTrue(helper, !isMusicBoxPlaying(helper, musicBox),
                "Expected a box that was already powered not to start when it is filled, as a client loading it would not");

        setMusicBoxPowered(helper, boxPos, false);
        tickMusicBox(helper, boxPos);
        setMusicBoxPowered(helper, boxPos, true);
        tickMusicBox(helper, boxPos);
        assertTrue(helper, isMusicBoxPlaying(helper, musicBox), "Expected the next pulse to start the box");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicSpiritEndsWhenItsPerformerLeaves(GameTestHelper helper) {
        ServerPlayer player = makeServerPlayerAt(helper, new Vec3(1, 2, 1));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GUITAR));
        player.setItemSlot(EquipmentSlot.OFFHAND, createSheetStack(helper, 20, 8));
        EntityMusicSpirit spirit = new EntityMusicSpirit(helper.getLevel(), player, (IItemInstrument) Items.GUITAR);
        helper.getLevel().addFreshEntity(spirit);
        spirit.tick();
        assertTrue(helper, !spirit.isRemoved(), "Expected the performance to go on while its performer is there");

        helper.getLevel().getServer().getPlayerList().remove(player);
        spirit.tick();
        assertTrue(helper, spirit.isRemoved(), "Expected the performance to end once its performer left");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void signedSheetStackSizeIsDataFixedOnWorldUpgrade(GameTestHelper helper) {
        int dataVersion1204 = 3700;
        CompoundTag sheetTag = new CompoundTag();
        sheetTag.putUUID(ItemMusicSheet.KEY_ID, UUID.randomUUID());
        sheetTag.putInt(ItemMusicSheet.KEY_GENERATION, 1);
        sheetTag.putInt(ItemMusicSheet.KEY_VERSION, 1);
        CompoundTag stackTag = new CompoundTag();
        stackTag.putString("id", "xercamusic:music_sheet");
        stackTag.putByte("Count", (byte) 1);
        stackTag.put("tag", sheetTag);

        int currentVersion = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        Tag fixed = DataFixers.getDataFixer().update(References.ITEM_STACK,
                new Dynamic<>(NbtOps.INSTANCE, (Tag) stackTag), dataVersion1204, currentVersion).getValue();
        // Loading a sheet also sets its stack size, so the data fix is checked before the stack is decoded
        boolean fixedStackSize = fixed instanceof CompoundTag fixedTag
                && fixedTag.getCompound("components").getInt("minecraft:max_stack_size") == ItemMusicSheet.SIGNED_STACK_SIZE;
        assertTrue(helper, fixedStackSize, "Expected the upgrade to give a signed sheet its stack size, got " + fixed);
        ItemStack stack = ItemStack.CODEC.parse(helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE), fixed)
                .getOrThrow();
        assertTrue(helper, stack.getMaxStackSize() == ItemMusicSheet.SIGNED_STACK_SIZE,
                "Expected an upgraded signed sheet to stack like a newly signed one, got " + fixed);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxMovedByCloneKeepsItsContentsWithoutDroppingThem(GameTestHelper helper) {
        BlockPos boxPos = new BlockPos(1, 2, 1);
        BlockPos targetPos = new BlockPos(4, 2, 4);
        placeMusicBox(helper, boxPos, Direction.NORTH);
        TileEntityMusicBox musicBox = requireMusicBox(helper, boxPos);
        musicBox.setInstrument(new ItemStack(Items.GUITAR));
        musicBox.setSheetStack(createSheetStack(helper, 4, 8), false);

        BlockPos from = helper.absolutePos(boxPos);
        BlockPos to = helper.absolutePos(targetPos);
        MinecraftServer server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                "clone " + from.getX() + " " + from.getY() + " " + from.getZ() + " " + from.getX() + " " + from.getY() + " " + from.getZ()
                        + " " + to.getX() + " " + to.getY() + " " + to.getZ() + " replace move");

        TileEntityMusicBox moved = requireMusicBox(helper, targetPos);
        assertTrue(helper, moved.getInstrumentStack().is(Items.GUITAR) && moved.getSheetStack().is(Items.MUSIC_SHEET),
                "Expected the moved music box to keep its instrument and sheet");
        assertTrue(helper, countDroppedItemsNear(helper, boxPos, Items.GUITAR) == 0 && countDroppedItemsNear(helper, boxPos, Items.MUSIC_SHEET) == 0,
                "Expected moving a music box not to drop copies of its contents");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxFallsBackToTheLegacyInstrumentIdWhenItsStackIsUnreadable(GameTestHelper helper) {
        CompoundTag boxTag = new CompoundTag();
        boxTag.putString("id", "xercamusic:music_box");
        boxTag.put("instrument", new CompoundTag());
        boxTag.putString("instrument_id", "xercamusic:guitar");
        BlockEntity loaded = BlockEntity.loadStatic(BlockPos.ZERO, Blocks.MUSIC_BOX.defaultBlockState(), boxTag,
                helper.getLevel().registryAccess());
        assertTrue(helper, loaded instanceof TileEntityMusicBox musicBox && musicBox.getInstrumentStack().is(Items.GUITAR),
                "Expected an unreadable instrument stack to fall back to the legacy instrument id");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void malformedSongIdsAreSkippedWithoutLosingTheOtherSongs(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CompoundTag broken = new CompoundTag();
        broken.putString(ItemMusicSheet.KEY_ID, "not a uuid");
        broken.putInt(ItemMusicSheet.KEY_VERSION, 1);
        CompoundTag valid = new CompoundTag();
        valid.putUUID(ItemMusicSheet.KEY_ID, id);
        valid.putInt(ItemMusicSheet.KEY_VERSION, 1);
        ListTag songs = new ListTag();
        songs.add(broken);
        songs.add(valid);
        CompoundTag root = new CompoundTag();
        root.put("MusicDataList", songs);

        MusicManager.SavedDataMusic data = MusicManager.SavedDataMusic.load(root, helper.getLevel().registryAccess());
        assertTrue(helper, data.getMusicMap().size() == 1 && data.getMusicMap().containsKey(id),
                "Expected a song with a malformed id to be skipped and the others to load");

        CompoundTag sheetTag = new CompoundTag();
        sheetTag.putString(ItemMusicSheet.KEY_ID, "not a uuid");
        assertTrue(helper, ImportMusicSendPacket.create(sheetTag, null).uuid() == null,
                "Expected an import upload to treat a malformed sheet id as missing");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void importAcceptsSheetSettingsStoredAsOtherNumberTypes(GameTestHelper helper) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(ItemMusicSheet.KEY_BPS, 12);
        Player importer = makeMockSurvivalPlayer(helper);
        importer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.MUSIC_SHEET));
        CommandImport.doImport(tag, singleNote(70, 8), null, importer);

        Byte bps = findImportedSheet(importer).get(Items.SHEET_BPS);
        assertTrue(helper, bps != null && bps == 12, "Expected a tempo stored as an int to be imported, got " + bps);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicDataResponseLeavesOutMoreMarkersThanClientsTake(GameTestHelper helper) {
        List<VolumeMarker> markers = new ArrayList<>();
        for (int i = 0; i <= Mod.MAX_VOLUME_MARKERS_IN_PACKET; i++) {
            markers.add(new VolumeMarker((short) (i * 2), (short) (i * 2 + 2), (byte) 32, (byte) 96, (byte) 60, (byte) 70));
        }
        List<NoteEvent> notes = List.of(new NoteEvent((byte) 64, (short) 0, (byte) 100, (byte) 1));
        UUID id = UUID.randomUUID();
        assertTrue(helper, !MusicDataResponsePacket.fitsInPayload(id, 1, notes, markers),
                "Expected a song with more markers than clients take not to be stored or sent");

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        new MusicDataResponsePacket(id, 1, notes, markers).encode(buf);
        MusicDataResponsePacket decoded = MusicDataResponsePacket.decode(buf);
        assertTrue(helper, buf.readableBytes() == 0 && decoded.volumeMarkers() == null && decoded.notes().size() == 1,
                "Expected a response with too many markers to decode without them and leave no bytes unread, "
                        + buf.readableBytes() + " left");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicBoxUpdateKeepsASheetWithNoNotes(GameTestHelper helper) {
        ItemStack erased = createSheetStack(UUID.randomUUID(), 3, 1, 0, 8, 1.0f, "Erased", "author");
        MusicBoxUpdatePacket packet = roundTrip(MusicBoxUpdatePacket.create(new BlockPos(1, 2, 3), erased, new ItemStack(Items.GUITAR)));
        assertTrue(helper, packet.sheetSent() && !packet.noSheet() && "Erased".equals(packet.title()),
                "Expected a box holding a sheet whose notes were erased to still show that sheet and its title");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void musicSheetInTheOffhandPassesItsUse(GameTestHelper helper) {
        Player player = makeMockSurvivalPlayer(helper);
        ItemStack sheet = new ItemStack(Items.MUSIC_SHEET);
        player.setItemSlot(EquipmentSlot.OFFHAND, sheet);
        InteractionResult offhand = sheet.use(helper.getLevel(), player, InteractionHand.OFF_HAND).getResult();
        assertTrue(helper, offhand == InteractionResult.PASS, "Expected using a sheet from the offhand, which cannot be edited, to pass, got " + offhand);

        player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        player.setItemSlot(EquipmentSlot.MAINHAND, sheet);
        InteractionResult mainHand = sheet.use(helper.getLevel(), player, InteractionHand.MAIN_HAND).getResult();
        assertTrue(helper, mainHand.consumesAction(), "Expected using a sheet from the main hand to open it, got " + mainHand);
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void handheldInstrumentStopsAPlacedPerformanceInReach(GameTestHelper helper) {
        BlockPos pianoPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placePiano(helper, pianoPos, Direction.NORTH);
        BlockPos absolutePos = helper.absolutePos(pianoPos);
        // Within the four blocks a placed performance reaches, but more than three from its spirit under the piano
        player.moveTo(new Vec3(absolutePos.getX() + 0.5D + 3.7D, absolutePos.getY() - 0.5D, absolutePos.getZ() + 0.5D));
        useBlockWithItem(helper, player, createSheetStack(helper, 8, 8), pianoPos, Direction.UP);
        EntityMusicSpirit spirit = requireSingleSpiritNear(helper, pianoPos, "Expected the piano to start playing");

        ItemStack played = player.getMainHandItem();
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GUITAR));
        player.setItemSlot(EquipmentSlot.OFFHAND, played);
        IItemInstrument.playMusic(helper.getLevel(), player, true);
        spirit.tick();

        List<EntityMusicSpirit> spirits = helper.getLevel().getEntitiesOfClass(EntityMusicSpirit.class,
                new AABB(absolutePos).inflate(8.0D), Entity::isAlive);
        assertTrue(helper, spirits.isEmpty(),
                "Expected a handheld instrument to stop the player's placed performance in reach rather than play alongside it, "
                        + spirits.size() + " still playing");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    public static void clipboardRejectsOldMusicPastTheSheetEnd(GameTestHelper helper) {
        byte[] music = new byte[32770];
        music[32769] = 1;
        assertTrue(helper, MusicClipboard.decodeBytes(music) == null,
                "Expected old clipboard music with a note past the last beat a note can start on to be rejected");
        helper.succeed();
    }

    @GameTest(template = BASIC_TEMPLATE, batch = "music_regressions")
    @SuppressWarnings("unchecked")
    public static void blockPerformanceTellsClientsWhichHandHoldsItsSheet(GameTestHelper helper) throws ReflectiveOperationException {
        BlockPos pianoPos = new BlockPos(1, 2, 1);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        placePiano(helper, pianoPos, Direction.NORTH);
        player.moveTo(Vec3.atCenterOf(helper.absolutePos(pianoPos)).add(1.0D, 0.0D, 0.0D));
        useBlockWithItem(helper, player, createSheetStack(helper, 8, 8), pianoPos, Direction.UP);
        EntityMusicSpirit spirit = requireSingleSpiritNear(helper, pianoPos, "Expected the piano to start playing");
        Field field = EntityMusicSpirit.class.getDeclaredField("SHEET_IN_OFFHAND");
        field.setAccessible(true);
        net.minecraft.network.syncher.EntityDataAccessor<Boolean> sheetInOffhand =
                (net.minecraft.network.syncher.EntityDataAccessor<Boolean>) field.get(null);
        boolean before = spirit.getEntityData().get(sheetInOffhand);

        // The played sheet moves to the offhand and another song takes the main hand
        player.setItemSlot(EquipmentSlot.OFFHAND, player.getMainHandItem());
        player.setItemSlot(EquipmentSlot.MAINHAND, createSheetStack(helper, 8, 8));
        spirit.tick();
        boolean after = spirit.getEntityData().get(sheetInOffhand);
        assertTrue(helper, !spirit.isRemoved() && !before && after,
                "Expected a placed performance to keep playing and tell clients its sheet moved to the offhand, got "
                        + before + " then " + after);
        helper.succeed();
    }
}

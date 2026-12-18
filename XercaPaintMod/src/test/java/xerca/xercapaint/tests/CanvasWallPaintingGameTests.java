package xerca.xercapaint.tests;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraft.nbt.CompoundTag;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import xerca.xercapaint.common.CanvasSides;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.CommandImport;
import xerca.xercapaint.common.PaletteUtil;
import xerca.xercapaint.common.entity.Entities;
import xerca.xercapaint.common.entity.EntityCanvas;
import xerca.xercapaint.common.item.ItemCanvas;
import xerca.xercapaint.common.item.ItemPalette;
import xerca.xercapaint.common.item.Items;
import xerca.xercapaint.common.packets.*;

import java.util.*;
import java.util.function.Predicate;

import static xerca.xercapaint.common.XercaPaint.MODID;

/**
 * Painting a placed canvas with a palette: the paint lock, saving updates into its picture and syncing it to tracking players.
 */
@SuppressWarnings("unused")
@GameTestHolder(MODID)
public class CanvasWallPaintingGameTests {
    private static final String EMPTY_TEMPLATE = "empty";
    private static final BlockPos WALL = new BlockPos(2, 2, 1);
    private static final int AREA_SIZE = 8;
    private static final int AREA = CanvasType.getWidth(CanvasType.SMALL) * CanvasType.getHeight(CanvasType.SMALL);
    /**
     * A placed canvas checks its support on every 51st tick
     */
    private static final int SURVIVAL_CHECK_INTERVAL = 51;
    private static final int BLUE = 0xFF336699;
    private static final int RED = 0xFFB02E26;
    private static final int BLACK = 0xFF1D1D21;

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void paletteTakesThePaintLockInsteadOfRotating(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_lock_test", false);
        Player painter = playerInFront(helper, new ItemStack(Items.ITEM_PALETTE.get()));

        InteractionResult result = painter.interactOn(canvas, InteractionHand.MAIN_HAND);
        helper.assertTrue(result.consumesAction(), "Expected the palette to consume the interaction");
        helper.assertTrue(Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected the palette to take the paint lock");
        helper.assertTrue(canvas.getRotation() == 0, "Expected the palette not to rotate the canvas");

        Player other = playerInFront(helper, new ItemStack(Items.ITEM_PALETTE.get()));
        other.interactOn(canvas, InteractionHand.MAIN_HAND);
        helper.assertTrue(Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected a second painter not to take over the lock");
        painter.interactOn(canvas, InteractionHand.MAIN_HAND);
        helper.assertTrue(Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected the painter to reopen the editor");

        Player bystander = playerInFront(helper, ItemStack.EMPTY);
        bystander.interactOn(canvas, InteractionHand.MAIN_HAND);
        helper.assertTrue(canvas.getRotation() == 1, "Expected an empty hand to still rotate the canvas");

        painter.moveTo(canvas.getX(), canvas.getY(), canvas.getZ() + 20.0D);
        canvas.tick();
        helper.assertTrue(canvas.getPaintLock().getPainter() == null, "Expected the lock to drop once the painter walks away");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void rotationLockStopsRightClicksFromRotating(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_rotation_lock_test", false);
        ServerPlayer locker = serverPlayerInFront(helper);
        Player bystander = playerInFront(helper, ItemStack.EMPTY);
        canvas.getPaintLock().tryAcquire(locker);

        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), locker);
        helper.assertTrue(canvas.isRotationLocked(), "Expected a palette holder to lock the rotation");
        InteractionResult result = bystander.interactOn(canvas, InteractionHand.MAIN_HAND);
        helper.assertTrue(!result.consumesAction() && canvas.getRotation() == 0, "Expected a locked canvas to pass on right clicks without rotating");

        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), false), locker);
        bystander.interactOn(canvas, InteractionHand.MAIN_HAND);
        helper.assertTrue(!canvas.isRotationLocked() && canvas.getRotation() == 1, "Expected an unlocked canvas to rotate again");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void rotationLockNeedsAPaletteNearASquareCanvas(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_rotation_lock_reject_test", false);
        // Each player holds the paint lock while asking, so only the missing palette or the distance turns it down
        ServerPlayer emptyHanded = serverPlayerInFront(helper);
        emptyHanded.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        canvas.getPaintLock().tryAcquire(emptyHanded);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), emptyHanded);
        canvas.getPaintLock().release();
        ServerPlayer farAway = serverPlayerInFront(helper);
        farAway.setPos(canvas.position().add(0.0D, 0.0D, 20.0D));
        canvas.getPaintLock().tryAcquire(farAway);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), farAway);
        canvas.getPaintLock().release();
        helper.assertTrue(!canvas.isRotationLocked(), "Expected a player without a palette or out of reach not to lock the rotation");

        ServerPlayer offhandPalette = serverPlayerInFront(helper);
        offhandPalette.setItemSlot(EquipmentSlot.OFFHAND, offhandPalette.getMainHandItem());
        offhandPalette.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        canvas.getPaintLock().tryAcquire(offhandPalette);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), offhandPalette);
        helper.assertTrue(canvas.isRotationLocked(), "Expected a palette in the offhand to lock the rotation");

        String wideId = "wall_rotation_lock_wide_test";
        EntityCanvas.PICTURES.remove(wideId);
        CompoundTag wideTag = new CompoundTag();
        wideTag.putString(ItemCanvas.TAG_CANVAS_ID, wideId);
        ServerLevel level = helper.getLevel();
        EntityCanvas wide = new EntityCanvas(level, wideTag, helper.absolutePos(WALL.south().above()), Direction.SOUTH, CanvasType.SIZE_2X1, false, 0);
        level.addFreshEntity(wide);
        wide.getPaintLock().tryAcquire(offhandPalette);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(wide.getId(), true), offhandPalette);
        helper.assertTrue(!wide.isRotationLocked(), "Expected a canvas that cannot rotate not to take the lock");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void rotationLockOfAnUnsignedCanvasNeedsItsPaintLock(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_rotation_lock_painter_test", false);
        ServerPlayer painter = serverPlayerInFront(helper);
        ServerPlayer other = serverPlayerInFront(helper);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), other);
        helper.assertTrue(!canvas.isRotationLocked(), "Expected a palette holder without the paint lock not to lock an unsigned canvas");
        canvas.getPaintLock().tryAcquire(painter);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), other);
        helper.assertTrue(!canvas.isRotationLocked(), "Expected a player denied the editor not to lock the canvas");
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), painter);
        helper.assertTrue(canvas.isRotationLocked(), "Expected the painter to lock the canvas");

        // A signed canvas has no editor, so anyone who can open its view may change the lock
        canvas.discard();
        EntityCanvas signed = placeOnWall(helper, "wall_rotation_lock_signed_test", true);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(signed.getId(), true), other);
        helper.assertTrue(signed.isRotationLocked(), "Expected a palette holder to lock a signed canvas from its view");
        ServerPlayer spectator = serverPlayerInFront(helper, GameType.SPECTATOR);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(signed.getId(), false), spectator);
        helper.assertTrue(signed.isRotationLocked(), "Expected a spectator, who cannot open the view, not to unlock the canvas");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void rotationLockStaysWithTheCanvasAndNotItsItem(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_rotation_lock_save_test", false);
        ServerLevel level = helper.getLevel();
        ItemStack unlockedItem = canvas.getItem();
        canvas.setRotationLocked(true);

        CompoundTag output = new CompoundTag();
        canvas.addAdditionalSaveData(output);
        EntityCanvas reloaded = new EntityCanvas(Entities.CANVAS.get(), level);
        reloaded.readAdditionalSaveData(output);
        helper.assertTrue(reloaded.isRotationLocked(), "Expected the rotation lock to survive a save round-trip");

        canvas.dropItem(null);
        ItemStack dropped = droppedCanvas(helper);
        helper.assertTrue(ItemStack.isSameItemSameTags(dropped, unlockedItem), "Expected the dropped canvas not to carry the rotation lock");
        EntityCanvas rehung = new EntityCanvas(level, dropped.getOrCreateTag(), helper.absolutePos(WALL.south()), Direction.SOUTH, CanvasType.SMALL, false, 0);
        helper.assertTrue(!rehung.isRotationLocked(), "Expected a canvas hung again from its item to start unlocked");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void paletteOpensTheViewOfSignedCanvas(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_signed_test", true);
        Player player = playerInFront(helper, new ItemStack(Items.ITEM_PALETTE.get()));

        // The client cannot tell a signed canvas from an unsigned one in time, so both must consume the click
        InteractionResult result = player.interactOn(canvas, InteractionHand.MAIN_HAND);
        helper.assertTrue(result.consumesAction(), "Expected the palette to consume the interaction");
        helper.assertTrue(canvas.getPaintLock().getPainter() == null, "Expected a signed canvas not to be painted");
        helper.assertTrue(canvas.getRotation() == 0, "Expected the palette not to rotate a signed canvas");
        CompoundTag item = canvas.getItem().getOrCreateTag();
        helper.assertTrue(canvas.isSigned() && "Signed".equals(item.getString(ItemCanvas.TAG_TITLE))
                && "Someone".equals(item.getString(ItemCanvas.TAG_AUTHOR)), "Expected the canvas to keep its signature");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void paintUpdatesSaveIntoTheCanvas(GameTestHelper helper) {
        String canvasId = "wall_paint_test";
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);
        ServerPlayer painter = serverPlayerInFront(helper);
        canvas.getPaintLock().tryAcquire(painter);
        int startVersion = canvas.getCanvasVersion();

        // A version behind the canvas's own must still move it forward, or clients would keep the old picture
        int[] red = filled(RED);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(red, canvasId, 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);
        helper.assertTrue(Arrays.equals(picture(canvasId).pixels(), red), "Expected a paint update to change the picture");
        helper.assertTrue(canvas.getCanvasVersion() > startVersion, "Expected a paint update to raise the canvas version");
        helper.assertTrue(Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected the painter to keep the lock while painting");
        // Only the server advances the version, so an update claiming the largest one cannot run it into overflow
        int beforeJump = canvas.getCanvasVersion();
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(red, canvasId, Integer.MAX_VALUE, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);
        helper.assertTrue(canvas.getCanvasVersion() == beforeJump + 1, "Expected the server to advance the version by one");

        int[] black = filled(BLACK);
        int[] sides = new int[CanvasSides.count(CanvasType.SMALL)];
        Arrays.fill(sides, RED);
        PaletteUtil.CustomColor[] customColors = emptyCustomColors();
        customColors[0] = new PaletteUtil.CustomColor(255, 0, 0, 255, 1);
        int miniVersion = canvas.getCanvasVersion();
        CanvasUpdatePacketHandler.processMessage(new CanvasUpdatePacket(black, true, "Mural", canvasId, miniVersion + 1, canvas.getId(),
                customColors, CanvasType.SMALL, true, sides), painter);
        helper.assertTrue(canvas.getPaintLock().getPainter() == null, "Expected closing the editor to release the lock");
        helper.assertTrue(canvas.getCanvasVersion() > miniVersion, "Expected the final update to raise the version");
        int[] mixedCounts = painter.getMainHandItem().getOrCreateTag().getIntArray(ItemPalette.TAG_CUSTOM_COUNT);
        helper.assertTrue(mixedCounts.length > 0 && mixedCounts[0] == 1, "Expected the palette's mixed colours to be saved");

        canvas.dropItem(null);
        CompoundTag dropped = droppedCanvas(helper).getOrCreateTag();
        helper.assertTrue("Mural".equals(dropped.getString(ItemCanvas.TAG_TITLE))
                        && painter.getName().getString().equals(dropped.getString(ItemCanvas.TAG_AUTHOR))
                        && dropped.getInt(ItemCanvas.TAG_GENERATION) == 1,
                "Expected signing on the wall to sign the dropped canvas");
        helper.assertTrue(Arrays.equals(dropped.getIntArray(ItemCanvas.TAG_PIXELS), black) && dropped.getBoolean(ItemCanvas.TAG_SIDES_ACTIVE),
                "Expected the dropped canvas to carry the painting and its sides");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void paintUpdatesFromOthersOrForOtherCanvasesAreIgnored(GameTestHelper helper) {
        String canvasId = "wall_reject_test";
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);
        ServerPlayer painter = serverPlayerInFront(helper);
        ServerPlayer intruder = serverPlayerInFront(helper);
        canvas.getPaintLock().tryAcquire(painter);
        int startVersion = canvas.getCanvasVersion();

        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(filled(RED), canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), intruder);
        String otherId = "wall_reject_test_other";
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(filled(RED), otherId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);

        helper.assertTrue(Arrays.equals(picture(canvasId).pixels(), filled(BLUE)), "Expected the picture to stay unchanged");
        helper.assertTrue(canvas.getCanvasVersion() == startVersion, "Expected the canvas version to stay unchanged");
        helper.assertTrue(!EntityCanvas.PICTURES.containsKey(otherId), "Expected no picture under the other canvas id");

        // The editor only opens with a palette in hand, so strokes after putting it away are dropped
        painter.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(filled(RED), canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);
        helper.assertTrue(Arrays.equals(picture(canvasId).pixels(), filled(BLUE)) && canvas.getCanvasVersion() == startVersion,
                "Expected strokes from a painter without a palette to be ignored");

        EaselLeftPacketHandler.processMessage(new EaselLeftPacket(canvas.getId()), intruder);
        helper.assertTrue(Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected another player's leave not to free the lock");
        EaselLeftPacketHandler.processMessage(new EaselLeftPacket(canvas.getId()), painter);
        helper.assertTrue(canvas.getPaintLock().getPainter() == null, "Expected the painter's leave to free the lock");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void paintUpdatesThatDoNotFitTheCanvasAreIgnored(GameTestHelper helper) {
        String canvasId = "wall_size_test";
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);
        ServerPlayer painter = serverPlayerInFront(helper);
        canvas.getPaintLock().tryAcquire(painter);
        int startVersion = canvas.getCanvasVersion();

        int[] truncated = Arrays.copyOf(filled(RED), AREA - 1);
        int[] larger = new int[CanvasType.getWidth(CanvasType.SIZE_2X2) * CanvasType.getHeight(CanvasType.SIZE_2X2)];
        Arrays.fill(larger, RED);
        CanvasMiniUpdatePacketHandler.processMessage(rawMiniUpdate(truncated, canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(larger, canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SIZE_2X2, false, new int[0]), painter);
        CanvasMiniUpdatePacketHandler.processMessage(rawMiniUpdate(filled(RED), canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, true, new int[1]), painter);

        helper.assertTrue(Arrays.equals(picture(canvasId).pixels(), filled(BLUE)), "Expected the picture to stay unchanged");
        helper.assertTrue(canvas.getCanvasVersion() == startVersion, "Expected the canvas version to stay unchanged");
        helper.assertTrue(Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected rejected paint updates to keep the lock");

        // A closing editor's update that does not fit is dropped, yet the editor is gone, so the lock must go too
        CanvasUpdatePacketHandler.processMessage(rawUpdate(truncated, canvasId, startVersion + 1, canvas.getId()), painter);
        helper.assertTrue(Arrays.equals(picture(canvasId).pixels(), filled(BLUE)), "Expected the closing update to be ignored");
        helper.assertTrue(canvas.getPaintLock().getPainter() == null, "Expected a rejected closing update to release the lock");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void unsignedPaintingLeavesTheWallMarkedAsPainted(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_unsigned_drop_test", false);
        canvas.dropItem(null);
        // Without a generation the copy recipe would take the painting for a blank canvas and paint over it
        CompoundTag dropped = droppedCanvas(helper).getOrCreateTag();
        helper.assertTrue(dropped.contains(ItemCanvas.TAG_GENERATION) && dropped.getInt(ItemCanvas.TAG_GENERATION) == 0,
                "Expected an unsigned painting to drop with generation 0, got " + dropped.get(ItemCanvas.TAG_GENERATION));
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void breakingWaitsForThePaintersLastStrokes(GameTestHelper helper) {
        String canvasId = "wall_break_test";
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);
        ServerLevel level = helper.getLevel();
        // A joined painter, since the break closes the painter's editor over the network
        ServerPlayer painter = joinPlayer(helper, "canvas-painter").player();
        try {
            painter.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE.get()));
            canvas.getPaintLock().tryAcquire(painter);
            Player breaker = playerInFront(helper, ItemStack.EMPTY);

            canvas.hurt(level.damageSources().playerAttack(breaker), 1.0F);
            canvas.tick();
            helper.assertTrue(!canvas.isRemoved(), "Expected the canvas to wait for its painter's last strokes");
            helper.assertTrue(droppedCanvases(helper).isEmpty(), "Expected no drop before the painter's last strokes");

            CanvasUpdatePacketHandler.processMessage(new CanvasUpdatePacket(filled(RED), false, "", canvasId, canvas.getCanvasVersion() + 1,
                    canvas.getId(), emptyCustomColors(), CanvasType.SMALL, false, new int[0]), painter);
            canvas.tick();
            helper.assertTrue(canvas.isRemoved(), "Expected the canvas to break once its painter left the editor");
            helper.assertTrue(Arrays.equals(droppedCanvas(helper).getOrCreateTag().getIntArray(ItemCanvas.TAG_PIXELS), filled(RED)),
                    "Expected the dropped canvas to carry the painter's last strokes");
        } finally {
            level.getServer().getPlayerList().remove(painter);
        }
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void explosionPushWaitsForThePaintersLastStrokes(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_push_test", false);
        canvas.getPaintLock().tryAcquire(playerInFront(helper, new ItemStack(Items.ITEM_PALETTE.get())));
        ServerLevel level = helper.getLevel();

        // An explosion hurts the canvas and then pushes it, and the push breaks a hanging entity on its own
        canvas.hurt(level.damageSources().explosion(null, null), 1.0F);
        canvas.push(0.5D, 0.0D, 0.0D);
        canvas.tick();
        helper.assertTrue(!canvas.isRemoved() && droppedCanvases(helper).isEmpty(), "Expected the explosion to wait for the painter");

        canvas.getPaintLock().release();
        canvas.tick();
        helper.assertTrue(canvas.isRemoved(), "Expected the canvas to break once its painter left the editor");
        helper.assertTrue(droppedCanvases(helper).size() == 1, "Expected the canvas to drop once");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void supportLossWhilePaintedBreaksOnce(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_support_test", false);
        canvas.getPaintLock().tryAcquire(playerInFront(helper, new ItemStack(Items.ITEM_PALETTE.get())));
        helper.setBlock(WALL, Blocks.AIR);

        tickTimes(canvas, SURVIVAL_CHECK_INTERVAL);
        helper.assertTrue(!canvas.isRemoved(), "Expected the lost support to wait for the painter");

        // The painter leaves right before the next survival check, which must not break the canvas a second time
        tickTimes(canvas, SURVIVAL_CHECK_INTERVAL - 1);
        canvas.getPaintLock().release();
        canvas.tick();
        helper.assertTrue(canvas.isRemoved(), "Expected the canvas to break once its painter left the editor");
        helper.assertTrue(droppedCanvases(helper).size() == 1, "Expected the canvas to drop once, found " + droppedCanvases(helper).size());
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void importRefusesPicturesOfTheWrongSize(GameTestHelper helper) {
        // A broken paint file would otherwise hang a canvas whose picture breaks the wall editor
        ServerPlayer player = joinPlayer(helper, "canvas-importer").player();
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_CANVAS.get()));
            ItemStack palette = new ItemStack(Items.ITEM_PALETTE.get());
            byte[] basics = new byte[16];
            Arrays.fill(basics, (byte) 1);
            palette.getOrCreateTag().putByteArray(ItemPalette.TAG_BASIC_COLORS, basics);
            player.setItemSlot(EquipmentSlot.OFFHAND, palette);
            CompoundTag tag = new CompoundTag();
            tag.putByte("ct", CanvasType.SMALL.toByte());
            tag.putIntArray("pixels", new int[AREA - 1]);

            CommandImport.doImport(tag, player);
            CompoundTag held = player.getMainHandItem().getTag();
            helper.assertTrue(held == null || !held.contains(ItemCanvas.TAG_PIXELS), "Expected the import to refuse a picture of the wrong size");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)

    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void trackingPlayersGetThePictureBeforeTheNewVersion(GameTestHelper helper) {
        String canvasId = "wall_sync_test";
        ServerLevel level = helper.getLevel();
        JoinedPlayer joined = joinPlayer(helper, "canvas-watcher");
        ServerPlayer watcher = joined.player();
        EmbeddedChannel channel = joined.channel();
        level.getChunkSource().move(watcher);
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);

        channel.outboundMessages().clear();
        canvas.getPaintLock().tryAcquire(watcher);
        watcher.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE.get()));
        int[] red = filled(RED);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(red, canvasId, canvas.getCanvasVersion() + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), watcher);
        int version = canvas.getCanvasVersion();

        List<Packet<?>> sent = new ArrayList<>();
        int pictureMessage = JoinedPlayer.messageIndex(new PictureSendPacket(canvasId, version, red, false, new int[0]));
        helper.succeedWhen(() -> {
            joined.readSentPackets(sent);
            int picture = indexOf(sent, packet -> {
                PictureSendPacket payload = JoinedPlayer.payload(packet, pictureMessage, PictureSendPacket::decode);
                return payload != null && canvasId.equals(payload.getName()) && payload.getVersion() == version && Arrays.equals(payload.getPixels(), red);
            });
            int versionChange = indexOf(sent, packet -> packet instanceof ClientboundSetEntityDataPacket data && data.id() == canvas.getId()
                    && data.packedItems().stream().anyMatch(value -> Integer.valueOf(version).equals(value.value())));
            helper.assertTrue(picture >= 0, "Expected the tracking player to receive the new picture");
            helper.assertTrue(versionChange >= 0, "Expected the tracking player to receive the new version");
            helper.assertTrue(picture < versionChange, "Expected the picture to arrive before the version that redraws it");
            level.getServer().getPlayerList().remove(watcher);
        });
    }

    @PrefixGameTestTemplate(false)
    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void canvasesThatShareAPictureAdvanceToItsLatestVersion(GameTestHelper helper) {
        String canvasId = "wall_shared_test";
        EntityCanvas first = placeOnWall(helper, canvasId, false);
        BlockPos otherWall = WALL.east(2);
        helper.setBlock(otherWall, Blocks.STONE);
        ServerLevel level = helper.getLevel();
        EntityCanvas second = new EntityCanvas(level, first.getItem().getOrCreateTag(), helper.absolutePos(otherWall.south()), Direction.SOUTH, CanvasType.SMALL, false, 0);
        helper.assertTrue(second.survives(), "Expected the second canvas to hang on the wall");
        level.addFreshEntity(second);

        first.savePainting(paintedWith(first, RED));
        second.savePainting(paintedWith(second, BLACK));
        // Clients redraw a shared picture only when its version grows, so an equal version would hide the second edit
        helper.assertTrue(second.getCanvasVersion() > first.getCanvasVersion(), "Expected the second edit to advance past the first canvas's version");
        helper.assertTrue(picture(canvasId).version() == second.getCanvasVersion() && Arrays.equals(picture(canvasId).pixels(), filled(BLACK)),
                "Expected the shared picture to hold the latest edit and version");
        first.tick();
        helper.assertTrue(first.getCanvasVersion() == second.getCanvasVersion(), "Expected the other canvas to catch up, so its trackers redraw the shared picture");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(template = EMPTY_TEMPLATE, batch = "wall_painting")
    public static void wallCanvasHangsOnBlocksThatSupportItsCentre(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_snow_test", false);
        // Full snow is not solid, but Forge lets paintings hang on any block that can hold something at its face's centre
        helper.setBlock(WALL, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, SnowLayerBlock.MAX_HEIGHT));
        helper.assertTrue(canvas.survives(), "Expected a full snow block to hold the canvas");
        helper.setBlock(WALL, Blocks.SNOW.defaultBlockState());
        helper.assertTrue(!canvas.survives(), "Expected a thin snow layer not to hold the canvas");
        helper.succeed();
    }

    private static ItemStack paintedWith(EntityCanvas canvas, int color) {
        ItemStack stack = canvas.getItem();
        stack.getOrCreateTag().putIntArray(ItemCanvas.TAG_PIXELS, filled(color));
        return stack;
    }

    private static EntityCanvas placeOnWall(GameTestHelper helper, String canvasId, boolean signed) {
        TestAreas.clearEntities(helper, AREA_SIZE);
        helper.setBlock(WALL, Blocks.STONE);
        CompoundTag tag = new CompoundTag();
        tag.putString(ItemCanvas.TAG_CANVAS_ID, canvasId);
        tag.putInt(ItemCanvas.TAG_VERSION, 3);
        tag.putIntArray(ItemCanvas.TAG_PIXELS, filled(BLUE));
        if (signed) {
            tag.putString(ItemCanvas.TAG_TITLE, "Signed");
            tag.putString(ItemCanvas.TAG_AUTHOR, "Someone");
            tag.putInt(ItemCanvas.TAG_GENERATION, 1);
        }
        EntityCanvas.PICTURES.remove(canvasId);
        ServerLevel level = helper.getLevel();
        EntityCanvas canvas = new EntityCanvas(level, tag, helper.absolutePos(WALL.south()), Direction.SOUTH, CanvasType.SMALL, false, 0);
        helper.assertTrue(canvas.survives(), "Expected the canvas to hang on the wall");
        level.addFreshEntity(canvas);
        return canvas;
    }

    private static Player playerInFront(GameTestHelper helper, ItemStack mainHand) {
        Player player = helper.makeMockSurvivalPlayer();
        player.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(WALL.south(3))));
        player.setItemSlot(EquipmentSlot.MAINHAND, mainHand);
        return player;
    }

    private static ServerPlayer serverPlayerInFront(GameTestHelper helper) {
        return serverPlayerInFront(helper, GameType.SURVIVAL);
    }

    private static ServerPlayer serverPlayerInFront(GameTestHelper helper, GameType gameType) {
        // A player outside the player list, as later versions' makeMockServerPlayer makes
        ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "test-mock-player")) {
            @Override
            public boolean isSpectator() {
                return gameType == GameType.SPECTATOR;
            }
        };
        player.setPos(Vec3.atBottomCenterOf(helper.absolutePos(WALL.south(3))));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE.get()));
        return player;
    }

    /**
     * A paint update as a client could send it, with pixel arrays of any length
     */
    private static CanvasMiniUpdatePacket rawMiniUpdate(int[] pixels, String canvasId, int version, int holderId, CanvasType canvasType,
                                                        boolean sidesActive, int[] sidePixels) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeInt(holderId);
        buf.writeByte(canvasType.toByte());
        buf.writeInt(version);
        buf.writeUtf(canvasId);
        buf.writeVarIntArray(pixels);
        buf.writeBoolean(sidesActive);
        buf.writeVarIntArray(sidePixels);
        return Objects.requireNonNull(CanvasMiniUpdatePacket.decode(buf));
    }

    /**
     * A closing editor's unsigned update for a small canvas as a client could send it, with pixel arrays of any length
     */
    private static CanvasUpdatePacket rawUpdate(int[] pixels, String canvasId, int version, int holderId) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        for (PaletteUtil.CustomColor color : emptyCustomColors()) {
            color.writeToBuffer(buf);
        }
        buf.writeInt(holderId);
        buf.writeByte(CanvasType.SMALL.toByte());
        buf.writeInt(version);
        buf.writeUtf(canvasId);
        buf.writeUtf("");
        buf.writeBoolean(false);
        buf.writeVarIntArray(pixels);
        buf.writeBoolean(false);
        buf.writeVarIntArray(new int[0]);
        return Objects.requireNonNull(CanvasUpdatePacket.decode(buf));
    }

    private static int[] filled(int color) {
        int[] pixels = new int[AREA];
        Arrays.fill(pixels, color);
        return pixels;
    }

    private static EntityCanvas.Picture picture(String canvasId) {
        return Objects.requireNonNull(EntityCanvas.PICTURES.get(canvasId), "Picture of " + canvasId);
    }

    private static int indexOf(List<Packet<?>> packets, Predicate<Packet<?>> predicate) {
        for (int i = 0; i < packets.size(); i++) {
            if (predicate.test(packets.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static void tickTimes(EntityCanvas canvas, int ticks) {
        for (int i = 0; i < ticks; i++) {
            canvas.tick();
        }
    }

    private static JoinedPlayer joinPlayer(GameTestHelper helper, String name) {
        return JoinedPlayer.join(helper, name, Vec3.atBottomCenterOf(helper.absolutePos(WALL.south(3))));
    }

    private static PaletteUtil.CustomColor[] emptyCustomColors() {
        PaletteUtil.CustomColor[] customColors = new PaletteUtil.CustomColor[12];
        Arrays.setAll(customColors, i -> new PaletteUtil.CustomColor());
        return customColors;
    }

    private static List<ItemEntity> droppedCanvases(GameTestHelper helper) {
        AABB area = new AABB(helper.absolutePos(WALL)).inflate(3.0D);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, area, it -> it.getItem().is(Items.ITEM_CANVAS.get()));
    }

    private static ItemStack droppedCanvas(GameTestHelper helper) {
        List<ItemEntity> drops = droppedCanvases(helper);
        helper.assertTrue(drops.size() == 1, "Expected one dropped canvas, found " + drops.size());
        return drops.get(0).getItem();
    }
}

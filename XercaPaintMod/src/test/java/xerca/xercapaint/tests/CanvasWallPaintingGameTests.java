package xerca.xercapaint.tests;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import xerca.xercapaint.CanvasSides;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.CommandImport;
import xerca.xercapaint.PaletteUtil;
import xerca.xercapaint.entity.Entities;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.Items;
import xerca.xercapaint.packets.*;

import java.util.*;
import java.util.function.Predicate;

/**
 * Painting a placed canvas with a palette: the paint lock, saving updates into its picture and syncing it to tracking players.
 */
@SuppressWarnings("unused")
public class CanvasWallPaintingGameTests {
    private static final BlockPos WALL = new BlockPos(2, 2, 1);
    private static final int AREA = CanvasType.getWidth(CanvasType.SMALL) * CanvasType.getHeight(CanvasType.SMALL);
    /**
     * A placed canvas checks its support on every 51st tick
     */
    private static final int SURVIVAL_CHECK_INTERVAL = 51;
    private static final int BLUE = 0xFF336699;
    private static final int RED = 0xFFB02E26;
    private static final int BLACK = 0xFF1D1D21;

    @GameTest
    public void paletteTakesThePaintLockInsteadOfRotating(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_lock_test", false);
        Player painter = playerInFront(helper, new ItemStack(Items.ITEM_PALETTE));

        InteractionResult result = painter.interactOn(canvas, InteractionHand.MAIN_HAND, canvas.position());
        TestAsserts.assertTrue(helper, result.consumesAction(), "Expected the palette to consume the interaction");
        TestAsserts.assertTrue(helper, Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected the palette to take the paint lock");
        TestAsserts.assertTrue(helper, canvas.getRotation() == 0, "Expected the palette not to rotate the canvas");

        Player other = playerInFront(helper, new ItemStack(Items.ITEM_PALETTE));
        other.interactOn(canvas, InteractionHand.MAIN_HAND, canvas.position());
        TestAsserts.assertTrue(helper, Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected a second painter not to take over the lock");
        painter.interactOn(canvas, InteractionHand.MAIN_HAND, canvas.position());
        TestAsserts.assertTrue(helper, Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected the painter to reopen the editor");

        Player bystander = playerInFront(helper, ItemStack.EMPTY);
        bystander.interactOn(canvas, InteractionHand.MAIN_HAND, canvas.position());
        TestAsserts.assertTrue(helper, canvas.getRotation() == 1, "Expected an empty hand to still rotate the canvas");

        painter.snapTo(canvas.getX(), canvas.getY(), canvas.getZ() + 20.0D);
        canvas.tick();
        TestAsserts.assertTrue(helper, canvas.getPaintLock().getPainter() == null, "Expected the lock to drop once the painter walks away");
        helper.succeed();
    }

    @GameTest
    public void rotationLockStopsRightClicksFromRotating(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_rotation_lock_test", false);
        ServerPlayer locker = serverPlayerInFront(helper);
        Player bystander = playerInFront(helper, ItemStack.EMPTY);
        canvas.getPaintLock().tryAcquire(locker);

        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), locker);
        TestAsserts.assertTrue(helper, canvas.isRotationLocked(), "Expected a palette holder to lock the rotation");
        InteractionResult result = bystander.interactOn(canvas, InteractionHand.MAIN_HAND, canvas.position());
        TestAsserts.assertTrue(helper, !result.consumesAction() && canvas.getRotation() == 0, "Expected a locked canvas to pass on right clicks without rotating");

        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), false), locker);
        bystander.interactOn(canvas, InteractionHand.MAIN_HAND, canvas.position());
        TestAsserts.assertTrue(helper, !canvas.isRotationLocked() && canvas.getRotation() == 1, "Expected an unlocked canvas to rotate again");
        helper.succeed();
    }

    @GameTest
    public void rotationLockNeedsAPaletteNearASquareCanvas(GameTestHelper helper) {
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
        TestAsserts.assertTrue(helper, !canvas.isRotationLocked(), "Expected a player without a palette or out of reach not to lock the rotation");

        ServerPlayer offhandPalette = serverPlayerInFront(helper);
        offhandPalette.setItemSlot(EquipmentSlot.OFFHAND, offhandPalette.getMainHandItem());
        offhandPalette.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        canvas.getPaintLock().tryAcquire(offhandPalette);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), offhandPalette);
        TestAsserts.assertTrue(helper, canvas.isRotationLocked(), "Expected a palette in the offhand to lock the rotation");

        String wideId = "wall_rotation_lock_wide_test";
        EntityCanvas.PICTURES.remove(wideId);
        ItemStack wideStack = new ItemStack(ItemCanvas.canvasItemFor(CanvasType.SIZE_2X1, false));
        wideStack.set(Items.CANVAS_ID, wideId);
        ServerLevel level = helper.getLevel();
        EntityCanvas wide = new EntityCanvas(level, wideStack, helper.absolutePos(WALL.south().above()), Direction.SOUTH, CanvasType.SIZE_2X1, 0);
        level.addFreshEntity(wide);
        wide.getPaintLock().tryAcquire(offhandPalette);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(wide.getId(), true), offhandPalette);
        TestAsserts.assertTrue(helper, !wide.isRotationLocked(), "Expected a canvas that cannot rotate not to take the lock");
        helper.succeed();
    }

    @GameTest
    public void rotationLockOfAnUnsignedCanvasNeedsItsPaintLock(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_rotation_lock_painter_test", false);
        ServerPlayer painter = serverPlayerInFront(helper);
        ServerPlayer other = serverPlayerInFront(helper);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), other);
        TestAsserts.assertTrue(helper, !canvas.isRotationLocked(), "Expected a palette holder without the paint lock not to lock an unsigned canvas");
        canvas.getPaintLock().tryAcquire(painter);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), other);
        TestAsserts.assertTrue(helper, !canvas.isRotationLocked(), "Expected a player denied the editor not to lock the canvas");
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(canvas.getId(), true), painter);
        TestAsserts.assertTrue(helper, canvas.isRotationLocked(), "Expected the painter to lock the canvas");

        // A signed canvas has no editor, so anyone who can open its view may change the lock
        canvas.discard();
        EntityCanvas signed = placeOnWall(helper, "wall_rotation_lock_signed_test", true);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(signed.getId(), true), other);
        TestAsserts.assertTrue(helper, signed.isRotationLocked(), "Expected a palette holder to lock a signed canvas from its view");
        ServerPlayer spectator = serverPlayerInFront(helper, GameType.SPECTATOR);
        CanvasRotationLockPacketHandler.processMessage(new CanvasRotationLockPacket(signed.getId(), false), spectator);
        TestAsserts.assertTrue(helper, signed.isRotationLocked(), "Expected a spectator, who cannot open the view, not to unlock the canvas");
        helper.succeed();
    }

    @GameTest
    public void rotationLockStaysWithTheCanvasAndNotItsItem(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_rotation_lock_save_test", false);
        ServerLevel level = helper.getLevel();
        ItemStack unlockedItem = canvas.getItem();
        canvas.setRotationLocked(true);

        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        canvas.addAdditionalSaveData(output);
        EntityCanvas reloaded = new EntityCanvas(Entities.CANVAS, level);
        reloaded.readAdditionalSaveData(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
        TestAsserts.assertTrue(helper, reloaded.isRotationLocked(), "Expected the rotation lock to survive a save round-trip");

        canvas.dropItem(level, null);
        ItemStack dropped = droppedCanvas(helper);
        TestAsserts.assertTrue(helper, ItemStack.isSameItemSameComponents(dropped, unlockedItem), "Expected the dropped canvas not to carry the rotation lock");
        EntityCanvas rehung = new EntityCanvas(level, dropped, helper.absolutePos(WALL.south()), Direction.SOUTH, CanvasType.SMALL, 0);
        TestAsserts.assertTrue(helper, !rehung.isRotationLocked(), "Expected a canvas hung again from its item to start unlocked");
        helper.succeed();
    }

    @GameTest
    public void paletteOpensTheViewOfSignedCanvas(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_signed_test", true);
        Player player = playerInFront(helper, new ItemStack(Items.ITEM_PALETTE));

        // The client cannot tell a signed canvas from an unsigned one in time, so both must consume the click
        InteractionResult result = player.interactOn(canvas, InteractionHand.MAIN_HAND, canvas.position());
        TestAsserts.assertTrue(helper, result.consumesAction(), "Expected the palette to consume the interaction");
        TestAsserts.assertTrue(helper, canvas.getPaintLock().getPainter() == null, "Expected a signed canvas not to be painted");
        TestAsserts.assertTrue(helper, canvas.getRotation() == 0, "Expected the palette not to rotate a signed canvas");
        ItemStack item = canvas.getItem();
        TestAsserts.assertTrue(helper, canvas.isSigned() && "Signed".equals(item.get(Items.CANVAS_TITLE))
                && "Someone".equals(item.get(Items.CANVAS_AUTHOR)), "Expected the canvas to keep its signature");
        helper.succeed();
    }

    @GameTest
    public void paintUpdatesSaveIntoTheCanvas(GameTestHelper helper) {
        String canvasId = "wall_paint_test";
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);
        ServerPlayer painter = serverPlayerInFront(helper);
        canvas.getPaintLock().tryAcquire(painter);
        int startVersion = canvas.getVersion();

        // A version behind the canvas's own must still move it forward, or clients would keep the old picture
        int[] red = filled(RED);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(red, canvasId, 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);
        TestAsserts.assertTrue(helper, Arrays.equals(picture(canvasId).pixels(), red), "Expected a paint update to change the picture");
        TestAsserts.assertTrue(helper, canvas.getVersion() > startVersion, "Expected a paint update to raise the canvas version");
        TestAsserts.assertTrue(helper, Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected the painter to keep the lock while painting");
        // Only the server advances the version, so an update claiming the largest one cannot run it into overflow
        int beforeJump = canvas.getVersion();
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(red, canvasId, Integer.MAX_VALUE, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);
        TestAsserts.assertTrue(helper, canvas.getVersion() == beforeJump + 1, "Expected the server to advance the version by one");

        int[] black = filled(BLACK);
        int[] sides = new int[CanvasSides.count(CanvasType.SMALL)];
        Arrays.fill(sides, RED);
        PaletteUtil.CustomColor[] customColors = emptyCustomColors();
        customColors[0] = new PaletteUtil.CustomColor(255, 0, 0, 255, 1);
        int miniVersion = canvas.getVersion();
        CanvasUpdatePacketHandler.processMessage(new CanvasUpdatePacket(black, true, "Mural", canvasId, miniVersion + 1, canvas.getId(),
                customColors, CanvasType.SMALL, true, sides), painter);
        TestAsserts.assertTrue(helper, canvas.getPaintLock().getPainter() == null, "Expected closing the editor to release the lock");
        TestAsserts.assertTrue(helper, canvas.getVersion() > miniVersion, "Expected the final update to raise the version");
        ItemStack palette = painter.getMainHandItem();
        TestAsserts.assertTrue(helper, palette.get(Items.PALETTE_CUSTOM_COLORS) != null
                && palette.get(Items.PALETTE_CUSTOM_COLORS).colors[0].getNumberOfColors() == 1, "Expected the palette's mixed colours to be saved");

        canvas.dropItem(helper.getLevel(), null);
        ItemStack dropped = droppedCanvas(helper);
        TestAsserts.assertTrue(helper, "Mural".equals(dropped.get(Items.CANVAS_TITLE))
                        && painter.getName().getString().equals(dropped.get(Items.CANVAS_AUTHOR))
                        && dropped.getOrDefault(Items.CANVAS_GENERATION, 0) == 1,
                "Expected signing on the wall to sign the dropped canvas");
        List<Integer> droppedPixels = dropped.get(Items.CANVAS_PIXELS);
        TestAsserts.assertTrue(helper, droppedPixels != null && droppedPixels.stream().allMatch(p -> p == BLACK)
                        && dropped.getOrDefault(Items.CANVAS_SIDES_ACTIVE, false),
                "Expected the dropped canvas to carry the painting and its sides");
        helper.succeed();
    }

    @GameTest
    public void paintUpdatesFromOthersOrForOtherCanvasesAreIgnored(GameTestHelper helper) {
        String canvasId = "wall_reject_test";
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);
        ServerPlayer painter = serverPlayerInFront(helper);
        ServerPlayer intruder = serverPlayerInFront(helper);
        canvas.getPaintLock().tryAcquire(painter);
        int startVersion = canvas.getVersion();

        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(filled(RED), canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), intruder);
        String otherId = "wall_reject_test_other";
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(filled(RED), otherId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);

        TestAsserts.assertTrue(helper, Arrays.equals(picture(canvasId).pixels(), filled(BLUE)), "Expected the picture to stay unchanged");
        TestAsserts.assertTrue(helper, canvas.getVersion() == startVersion, "Expected the canvas version to stay unchanged");
        TestAsserts.assertTrue(helper, !EntityCanvas.PICTURES.containsKey(otherId), "Expected no picture under the other canvas id");

        // The editor only opens with a palette in hand, so strokes after putting it away are dropped
        painter.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(filled(RED), canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);
        TestAsserts.assertTrue(helper, Arrays.equals(picture(canvasId).pixels(), filled(BLUE)) && canvas.getVersion() == startVersion,
                "Expected strokes from a painter without a palette to be ignored");

        EaselLeftPacketHandler.processMessage(new EaselLeftPacket(canvas.getId()), intruder);
        TestAsserts.assertTrue(helper, Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected another player's leave not to free the lock");
        EaselLeftPacketHandler.processMessage(new EaselLeftPacket(canvas.getId()), painter);
        TestAsserts.assertTrue(helper, canvas.getPaintLock().getPainter() == null, "Expected the painter's leave to free the lock");
        helper.succeed();
    }

    @GameTest
    public void paintUpdatesThatDoNotFitTheCanvasAreIgnored(GameTestHelper helper) {
        String canvasId = "wall_size_test";
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);
        ServerPlayer painter = serverPlayerInFront(helper);
        canvas.getPaintLock().tryAcquire(painter);
        int startVersion = canvas.getVersion();

        int[] truncated = Arrays.copyOf(filled(RED), AREA - 1);
        int[] larger = new int[CanvasType.getWidth(CanvasType.SIZE_2X2) * CanvasType.getHeight(CanvasType.SIZE_2X2)];
        Arrays.fill(larger, RED);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(truncated, canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), painter);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(larger, canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SIZE_2X2, false, new int[0]), painter);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(filled(RED), canvasId, startVersion + 1, canvas.getId(),
                CanvasType.SMALL, true, new int[1]), painter);

        TestAsserts.assertTrue(helper, Arrays.equals(picture(canvasId).pixels(), filled(BLUE)), "Expected the picture to stay unchanged");
        TestAsserts.assertTrue(helper, canvas.getVersion() == startVersion, "Expected the canvas version to stay unchanged");
        TestAsserts.assertTrue(helper, Objects.equals(canvas.getPaintLock().getPainter(), painter), "Expected rejected paint updates to keep the lock");

        // A closing editor's update that does not fit is dropped, yet the editor is gone, so the lock must go too
        CanvasUpdatePacketHandler.processMessage(new CanvasUpdatePacket(truncated, false, "", canvasId, startVersion + 1, canvas.getId(),
                emptyCustomColors(), CanvasType.SMALL, false, new int[0]), painter);
        TestAsserts.assertTrue(helper, Arrays.equals(picture(canvasId).pixels(), filled(BLUE)), "Expected the closing update to be ignored");
        TestAsserts.assertTrue(helper, canvas.getPaintLock().getPainter() == null, "Expected a rejected closing update to release the lock");
        helper.succeed();
    }

    @GameTest
    public void unsignedPaintingLeavesTheWallMarkedAsPainted(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_unsigned_drop_test", false);
        canvas.dropItem(helper.getLevel(), null);
        // Without a generation the copy recipe would take the painting for a blank canvas and paint over it
        Integer generation = droppedCanvas(helper).get(Items.CANVAS_GENERATION);
        TestAsserts.assertTrue(helper, generation != null && generation == 0, "Expected an unsigned painting to drop with generation 0, got " + generation);
        helper.succeed();
    }

    @GameTest
    public void breakingWaitsForThePaintersLastStrokes(GameTestHelper helper) {
        String canvasId = "wall_break_test";
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);
        ServerLevel level = helper.getLevel();
        // A joined painter, since the break closes the painter's editor over the network
        ServerPlayer painter = joinPlayer(helper, "canvas-painter").player();
        try {
            painter.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE));
            canvas.getPaintLock().tryAcquire(painter);
            Player breaker = playerInFront(helper, ItemStack.EMPTY);

            canvas.hurtServer(level, level.damageSources().playerAttack(breaker), 1.0F);
            canvas.tick();
            TestAsserts.assertTrue(helper, !canvas.isRemoved(), "Expected the canvas to wait for its painter's last strokes");
            TestAsserts.assertTrue(helper, droppedCanvases(helper).isEmpty(), "Expected no drop before the painter's last strokes");

            CanvasUpdatePacketHandler.processMessage(new CanvasUpdatePacket(filled(RED), false, "", canvasId, canvas.getVersion() + 1,
                    canvas.getId(), emptyCustomColors(), CanvasType.SMALL, false, new int[0]), painter);
            canvas.tick();
            TestAsserts.assertTrue(helper, canvas.isRemoved(), "Expected the canvas to break once its painter left the editor");
            List<Integer> droppedPixels = droppedCanvas(helper).get(Items.CANVAS_PIXELS);
            TestAsserts.assertTrue(helper, droppedPixels != null && droppedPixels.stream().allMatch(p -> p == RED),
                    "Expected the dropped canvas to carry the painter's last strokes");
        } finally {
            level.getServer().getPlayerList().remove(painter);
        }
        helper.succeed();
    }

    @GameTest
    public void explosionPushWaitsForThePaintersLastStrokes(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_push_test", false);
        canvas.getPaintLock().tryAcquire(playerInFront(helper, new ItemStack(Items.ITEM_PALETTE)));
        ServerLevel level = helper.getLevel();

        // An explosion hurts the canvas and then pushes it, and the push breaks a hanging entity on its own
        canvas.hurtServer(level, level.damageSources().explosion(null, null), 1.0F);
        canvas.push(0.5D, 0.0D, 0.0D);
        canvas.tick();
        TestAsserts.assertTrue(helper, !canvas.isRemoved() && droppedCanvases(helper).isEmpty(), "Expected the explosion to wait for the painter");

        canvas.getPaintLock().release();
        canvas.tick();
        TestAsserts.assertTrue(helper, canvas.isRemoved(), "Expected the canvas to break once its painter left the editor");
        TestAsserts.assertTrue(helper, droppedCanvases(helper).size() == 1, "Expected the canvas to drop once");
        helper.succeed();
    }

    @GameTest
    public void mobHitsThatCannotGriefLeaveThePaintedCanvasAlone(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_mob_griefing_test", false);
        canvas.getPaintLock().tryAcquire(playerInFront(helper, new ItemStack(Items.ITEM_PALETTE)));
        ServerLevel level = helper.getLevel();
        boolean mobGriefing = level.getGameRules().get(GameRules.MOB_GRIEFING);
        try {
            level.getGameRules().set(GameRules.MOB_GRIEFING, false, level.getServer());
            // A refused hit must not count as one, or it would close the painter's editor for nothing
            boolean hurt = canvas.hurtServer(level, level.damageSources().mobAttack(new Zombie(level)), 1.0F);
            TestAsserts.assertTrue(helper, !hurt, "Expected a mob that may not grief to fail to hurt the painted canvas");
        } finally {
            level.getGameRules().set(GameRules.MOB_GRIEFING, mobGriefing, level.getServer());
        }
        canvas.getPaintLock().release();
        canvas.tick();
        TestAsserts.assertTrue(helper, !canvas.isRemoved(), "Expected the canvas to stay on the wall");
        helper.succeed();
    }

    @GameTest
    public void supportLossWhilePaintedBreaksOnce(GameTestHelper helper) {
        EntityCanvas canvas = placeOnWall(helper, "wall_support_test", false);
        canvas.getPaintLock().tryAcquire(playerInFront(helper, new ItemStack(Items.ITEM_PALETTE)));
        helper.setBlock(WALL, Blocks.AIR);

        tickTimes(canvas, SURVIVAL_CHECK_INTERVAL);
        TestAsserts.assertTrue(helper, !canvas.isRemoved(), "Expected the lost support to wait for the painter");

        // The painter leaves right before the next survival check, which must not break the canvas a second time
        tickTimes(canvas, SURVIVAL_CHECK_INTERVAL - 1);
        canvas.getPaintLock().release();
        canvas.tick();
        TestAsserts.assertTrue(helper, canvas.isRemoved(), "Expected the canvas to break once its painter left the editor");
        TestAsserts.assertTrue(helper, droppedCanvases(helper).size() == 1, "Expected the canvas to drop once, found " + droppedCanvases(helper).size());
        helper.succeed();
    }

    @GameTest
    public void importRefusesPicturesOfTheWrongSize(GameTestHelper helper) {
        // A broken paint file would otherwise hang a canvas whose picture breaks the wall editor
        ServerPlayer player = joinPlayer(helper, "canvas-importer").player();
        try {
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_CANVAS));
            ItemStack palette = new ItemStack(Items.ITEM_PALETTE);
            byte[] basics = new byte[16];
            Arrays.fill(basics, (byte) 1);
            palette.set(Items.PALETTE_BASIC_COLORS, basics);
            player.setItemSlot(EquipmentSlot.OFFHAND, palette);
            CompoundTag tag = new CompoundTag();
            tag.putByte("ct", CanvasType.SMALL.toByte());
            tag.putIntArray("pixels", new int[AREA - 1]);

            CommandImport.doImport(tag, player);
            TestAsserts.assertTrue(helper, !player.getMainHandItem().has(Items.CANVAS_PIXELS), "Expected the import to refuse a picture of the wrong size");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    @GameTest
    public void trackingPlayersGetThePictureBeforeTheNewVersion(GameTestHelper helper) {
        String canvasId = "wall_sync_test";
        ServerLevel level = helper.getLevel();
        JoinedPlayer joined = joinPlayer(helper, "canvas-watcher");
        ServerPlayer watcher = joined.player();
        EmbeddedChannel channel = joined.channel();
        level.getChunkSource().move(watcher);
        // The tracker only pairs a player with entities in chunks already sent to that player
        watcher.connection.chunkSender.sendNextChunks(watcher);
        EntityCanvas canvas = placeOnWall(helper, canvasId, false);
        TestAsserts.assertTrue(helper, PlayerLookup.tracking(canvas).contains(watcher), "Expected the player to track the canvas");

        channel.outboundMessages().clear();
        canvas.getPaintLock().tryAcquire(watcher);
        watcher.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE));
        int[] red = filled(RED);
        CanvasMiniUpdatePacketHandler.processMessage(new CanvasMiniUpdatePacket(red, canvasId, canvas.getVersion() + 1, canvas.getId(),
                CanvasType.SMALL, false, new int[0]), watcher);
        int version = canvas.getVersion();

        List<Packet<?>> sent = new ArrayList<>();
        helper.succeedWhen(() -> {
            joined.readSentPackets(sent);
            int picture = indexOf(sent, packet -> packet instanceof ClientboundCustomPayloadPacket(
                    PictureSendPacket payload
            )
                    && canvasId.equals(payload.canvasId()) && payload.version() == version && Arrays.equals(payload.pixels(), red));
            int versionChange = indexOf(sent, packet -> packet instanceof ClientboundSetEntityDataPacket(
                    int id, List<net.minecraft.network.syncher.SynchedEntityData.DataValue<?>> packedItems
            ) && id == canvas.getId()
                    && packedItems.stream().anyMatch(value -> Integer.valueOf(version).equals(value.value())));
            TestAsserts.assertTrue(helper, picture >= 0, "Expected the tracking player to receive the new picture");
            TestAsserts.assertTrue(helper, versionChange >= 0, "Expected the tracking player to receive the new version");
            TestAsserts.assertTrue(helper, picture < versionChange, "Expected the picture to arrive before the version that redraws it");
            level.getServer().getPlayerList().remove(watcher);
        });
    }

    @GameTest
    public void canvasesThatShareAPictureAdvanceToItsLatestVersion(GameTestHelper helper) {
        String canvasId = "wall_shared_test";
        EntityCanvas first = placeOnWall(helper, canvasId, false);
        BlockPos otherWall = WALL.east(2);
        helper.setBlock(otherWall, Blocks.STONE);
        ServerLevel level = helper.getLevel();
        EntityCanvas second = new EntityCanvas(level, first.getItem(), helper.absolutePos(otherWall.south()), Direction.SOUTH, CanvasType.SMALL, 0);
        TestAsserts.assertTrue(helper, second.survives(), "Expected the second canvas to hang on the wall");
        level.addFreshEntity(second);

        first.savePainting(paintedWith(first, RED));
        second.savePainting(paintedWith(second, BLACK));
        // Clients redraw a shared picture only when its version grows, so an equal version would hide the second edit
        TestAsserts.assertTrue(helper, second.getVersion() > first.getVersion(), "Expected the second edit to advance past the first canvas's version");
        TestAsserts.assertTrue(helper, picture(canvasId).version() == second.getVersion() && Arrays.equals(picture(canvasId).pixels(), filled(BLACK)),
                "Expected the shared picture to hold the latest edit and version");
        first.tick();
        TestAsserts.assertTrue(helper, first.getVersion() == second.getVersion(), "Expected the other canvas to catch up, so its trackers redraw the shared picture");
        helper.succeed();
    }

    private static ItemStack paintedWith(EntityCanvas canvas, int color) {
        ItemStack stack = canvas.getItem();
        stack.set(Items.CANVAS_PIXELS, Collections.nCopies(AREA, color));
        return stack;
    }

    private static EntityCanvas placeOnWall(GameTestHelper helper, String canvasId, boolean signed) {
        helper.setBlock(WALL, Blocks.STONE);
        ItemStack stack = new ItemStack(Items.ITEM_CANVAS);
        stack.set(Items.CANVAS_ID, canvasId);
        stack.set(Items.CANVAS_VERSION, 3);
        stack.set(Items.CANVAS_PIXELS, Collections.nCopies(AREA, BLUE));
        if (signed) {
            stack.set(Items.CANVAS_TITLE, "Signed");
            stack.set(Items.CANVAS_AUTHOR, "Someone");
            stack.set(Items.CANVAS_GENERATION, 1);
        }
        EntityCanvas.PICTURES.remove(canvasId);
        ServerLevel level = helper.getLevel();
        EntityCanvas canvas = new EntityCanvas(level, stack, helper.absolutePos(WALL.south()), Direction.SOUTH, CanvasType.SMALL, 0);
        TestAsserts.assertTrue(helper, canvas.survives(), "Expected the canvas to hang on the wall");
        level.addFreshEntity(canvas);
        return canvas;
    }

    private static Player playerInFront(GameTestHelper helper, ItemStack mainHand) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(WALL.south(3))));
        player.setItemSlot(EquipmentSlot.MAINHAND, mainHand);
        return player;
    }

    private static ServerPlayer serverPlayerInFront(GameTestHelper helper) {
        return serverPlayerInFront(helper, GameType.SURVIVAL);
    }

    private static ServerPlayer serverPlayerInFront(GameTestHelper helper, GameType gameType) {
        // A player outside the player list, as later versions' makeMockServerPlayer makes
        ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "test-mock-player"), ClientInformation.createDefault()) {
            @Override
            public GameType gameMode() {
                return gameType;
            }
        };
        player.setPos(Vec3.atBottomCenterOf(helper.absolutePos(WALL.south(3))));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE));
        return player;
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
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, area, it -> it.getItem().is(Items.ITEM_CANVAS));
    }

    private static ItemStack droppedCanvas(GameTestHelper helper) {
        List<ItemEntity> drops = droppedCanvases(helper);
        TestAsserts.assertTrue(helper, drops.size() == 1, "Expected one dropped canvas, found " + drops.size());
        return drops.getFirst().getItem();
    }
}

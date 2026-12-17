package xerca.xercapaint.tests;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import xerca.xercapaint.entity.Entities;
import xerca.xercapaint.entity.EntityEasel;
import xerca.xercapaint.item.Items;
import xerca.xercapaint.packets.CloseGuiPacket;
import xerca.xercapaint.packets.OpenGuiPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@SuppressWarnings("unused")
public class EaselTests {

    private static EntityEasel requireSingleEaselNear(GameTestHelper helper, BlockPos relativePos, String failureMessage) {
        AABB searchBox = new AABB(helper.absolutePos(relativePos)).inflate(1.5D, 2.0D, 1.5D);
        List<? extends Entity> list = helper.getLevel().getEntities(Entities.EASEL, searchBox, Entity::isAlive);
        TestAsserts.assertTrue(helper, !list.isEmpty(), failureMessage);
        return (EntityEasel) list.getFirst();
    }

    private static long countItemDropsNear(GameTestHelper helper, BlockPos relativePos, Item item) {
        AABB searchBox = new AABB(helper.absolutePos(relativePos)).inflate(2.5D, 2.5D, 2.5D);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, searchBox, it -> it.getItem().is(item)).size();
    }

    @GameTest
    public void placingEaselFacesPlayerFromAllEightDirections(GameTestHelper helper) {
        final BlockPos easelLand = new BlockPos(3, 1, 2);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        BlockPos absEaselLand = helper.absolutePos(easelLand);
        Vec3 target = Vec3.atCenterOf(absEaselLand);
        helper.setBlock(easelLand, Blocks.STONE);

        int[][] offsets = {
                {0, -1},  // north
                {1, -1},  // north-east
                {1, 0},   // east
                {1, 1},   // south-east
                {0, 1},   // south
                {-1, 1},  // south-west
                {-1, 0},  // west
                {-1, -1}  // north-west
        };

        for (int i = 0; i < offsets.length; i++) {
            int[] offset = offsets[i];
            player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_EASEL, 1));
            player.snapTo(target.x + offset[0], absEaselLand.getY(), target.z + offset[1], 0.0F, 0.0F);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, target);
            float expectedYaw = (float) Mth.floor((Mth.wrapDegrees(player.getYRot() - 180.0F) + 22.5F) / 45.0F) * 45.0F;

            helper.placeAt(player, player.getMainHandItem(), easelLand, Direction.UP);
            EntityEasel easel = requireSingleEaselNear(helper, easelLand, "Missing easel after placement in case " + i);

            float actualYaw = Mth.wrapDegrees(easel.getYRot());
            float expected = Mth.wrapDegrees(expectedYaw);
            TestAsserts.assertTrue(helper, Math.abs(Mth.wrapDegrees(actualYaw - expected)) < 0.001F,
                    "Easel yaw mismatch for case " + i + " (actual=" + actualYaw + ", expected=" + expected + ")");
            easel.kill(helper.getLevel());
        }

        helper.succeed();
    }

    @GameTest
    public void rightClickWithCanvasEmptyHandAndPaletteHasExpectedModes(GameTestHelper helper) {
        final BlockPos easelLand = new BlockPos(3, 1, 2);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        BlockPos absEaselLand = helper.absolutePos(easelLand);

        helper.setBlock(easelLand, Blocks.STONE);
        player.snapTo(Vec3.atBottomCenterOf(absEaselLand).add(1.0D, 0.0D, 0.0D));
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(absEaselLand));

        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_EASEL, 1));
        helper.placeAt(player, player.getMainHandItem(), easelLand, Direction.UP);
        EntityEasel easel = requireSingleEaselNear(helper, easelLand, "No easel was spawned near placement area");

        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_CANVAS, 1));
        InteractionResult putCanvasResult = player.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
        TestAsserts.assertTrue(helper, putCanvasResult.consumesAction(), "Expected right-click with canvas to consume interaction");
        TestAsserts.assertTrue(helper, easel.getItem().is(Items.ITEM_CANVAS), "Expected canvas to be inserted into easel");
        TestAsserts.assertTrue(helper, player.getMainHandItem().isEmpty(), "Expected canvas stack to shrink to empty after insertion");

        player.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        InteractionResult viewResult = player.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
        TestAsserts.assertTrue(helper, viewResult.consumesAction(), "Expected empty-hand interaction to consume interaction");
        TestAsserts.assertTrue(helper, easel.getPaintLock().getPainter() == null, "Expected empty-hand interaction to stay in view mode (no editor lock)");

        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE, 1));
        InteractionResult editResult = player.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
        TestAsserts.assertTrue(helper, editResult.consumesAction(), "Expected palette interaction to consume interaction");
        TestAsserts.assertTrue(helper, Objects.equals(easel.getPaintLock().getPainter(), player), "Expected palette interaction to acquire easel editor lock");

        helper.succeed();
    }

    @GameTest
    public void secondPlayerCannotStealEditLockAndCanBreakAndDropBothItems(GameTestHelper helper) {
        final BlockPos easelLand = new BlockPos(3, 1, 2);
        BlockPos absEaselLand = helper.absolutePos(easelLand);
        Vec3 target = Vec3.atCenterOf(absEaselLand);

        Player firstPlayer = helper.makeMockPlayer(GameType.SURVIVAL);
        Player secondPlayer = helper.makeMockPlayer(GameType.SURVIVAL);

        helper.setBlock(easelLand, Blocks.STONE);

        firstPlayer.snapTo(target.x + 1.0D, absEaselLand.getY(), target.z, 0.0F, 0.0F);
        firstPlayer.lookAt(EntityAnchorArgument.Anchor.EYES, target);
        firstPlayer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_EASEL, 1));
        helper.placeAt(firstPlayer, firstPlayer.getMainHandItem(), easelLand, Direction.UP);
        EntityEasel easel = requireSingleEaselNear(helper, easelLand, "No easel was spawned for two-player test");

        firstPlayer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_CANVAS, 1));
        firstPlayer.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
        TestAsserts.assertTrue(helper, easel.getItem().is(Items.ITEM_CANVAS), "Expected canvas on easel before edit-lock checks");

        firstPlayer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE, 1));
        firstPlayer.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
        TestAsserts.assertTrue(helper, Objects.equals(easel.getPaintLock().getPainter(), firstPlayer), "First player should hold the edit lock");

        secondPlayer.snapTo(target.x - 1.0D, absEaselLand.getY(), target.z, 0.0F, 0.0F);
        secondPlayer.lookAt(EntityAnchorArgument.Anchor.EYES, target);
        secondPlayer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE, 1));
        secondPlayer.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
        TestAsserts.assertTrue(helper, Objects.equals(easel.getPaintLock().getPainter(), firstPlayer), "Second player should not replace first player as editor");

        DamageSource secondAttack = helper.getLevel().damageSources().playerAttack(secondPlayer);
        easel.hurtServer(helper.getLevel(), secondAttack, 1.0F);
        TestAsserts.assertTrue(helper, easel.getPaintLock().isBreakPending(), "Expected deferred drop while first player editor is still active");

        // In GameTests we don't have a real client ack; clear painter to emulate GUI close ack
        easel.getPaintLock().release();
        easel.tick();

        TestAsserts.assertTrue(helper, easel.getItem().isEmpty(), "Expected canvas to be removed from easel after deferred drop runs");
        TestAsserts.assertTrue(helper, countItemDropsNear(helper, easelLand, Items.ITEM_CANVAS) >= 1,
                "Expected canvas item drop after break while another player was editing");

        easel.hurtServer(helper.getLevel(), secondAttack, 1.0F);
        TestAsserts.assertTrue(helper, !easel.isAlive() || easel.isRemoved(), "Expected easel entity to be removed after second break");
        TestAsserts.assertTrue(helper, countItemDropsNear(helper, easelLand, Items.ITEM_EASEL) >= 1,
                "Expected easel item drop when broken by second player");

        helper.succeed();
    }

    @GameTest
    public void easelCanBeBrokenByExplosion(GameTestHelper helper) {
        final BlockPos easelLand = new BlockPos(3, 1, 2);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        BlockPos absEaselLand = helper.absolutePos(easelLand);

        helper.setBlock(easelLand, Blocks.STONE);
        player.snapTo(Vec3.atBottomCenterOf(absEaselLand).add(1.0D, 0.0D, 0.0D));
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(absEaselLand));

        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_EASEL, 1));
        helper.placeAt(player, player.getMainHandItem(), easelLand, Direction.UP);
        EntityEasel easel = requireSingleEaselNear(helper, easelLand, "No easel was spawned for explosion test");

        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_CANVAS, 1));
        player.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
        TestAsserts.assertTrue(helper, easel.getItem().is(Items.ITEM_CANVAS), "Expected canvas to be mounted before explosion break test");

        DamageSource explosion = helper.getLevel().damageSources().explosion(null, null);
        easel.hurtServer(helper.getLevel(), explosion, 1.0F);

        TestAsserts.assertTrue(helper, easel.isRemoved(), "Expected easel entity to be removed by explosion damage");
        TestAsserts.assertTrue(helper, countItemDropsNear(helper, easelLand, Items.ITEM_EASEL) >= 1,
                "Expected easel item to drop when broken by explosion");
        TestAsserts.assertTrue(helper, countItemDropsNear(helper, easelLand, Items.ITEM_CANVAS) >= 1,
                "Expected mounted canvas to drop when broken by explosion");

        helper.succeed();
    }

    @GameTest
    public void invulnerableTaggedEaselIgnoresPlayerAndExplosionDamage(GameTestHelper helper) {
        final BlockPos easelLand = new BlockPos(3, 1, 2);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        BlockPos absEaselLand = helper.absolutePos(easelLand);

        helper.setBlock(easelLand, Blocks.STONE);
        player.snapTo(Vec3.atBottomCenterOf(absEaselLand).add(1.0D, 0.0D, 0.0D));
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(absEaselLand));

        ItemStack invulnerableEaselStack = new ItemStack(Items.ITEM_EASEL, 1);
        CompoundTag entityTag = new CompoundTag();
        entityTag.putBoolean("Invulnerable", true);
        invulnerableEaselStack.set(DataComponents.ENTITY_DATA, TypedEntityData.of(Entities.EASEL, entityTag));
        player.setItemSlot(EquipmentSlot.MAINHAND, invulnerableEaselStack);

        helper.placeAt(player, player.getMainHandItem(), easelLand, Direction.UP);
        EntityEasel easel = requireSingleEaselNear(helper, easelLand, "No easel was spawned for invulnerable-tag test");

        TestAsserts.assertTrue(helper, easel.isInvulnerable(), "Expected easel with Invulnerable:1b to be invulnerable");
        TestAsserts.assertTrue(helper, countItemDropsNear(helper, easelLand, Items.ITEM_EASEL) == 0,
                "Expected no easel drops before invulnerability damage checks");

        DamageSource playerDamage = helper.getLevel().damageSources().playerAttack(player);
        DamageSource explosionDamage = helper.getLevel().damageSources().explosion(null, null);
        easel.hurtServer(helper.getLevel(), playerDamage, 1.0F);
        easel.hurtServer(helper.getLevel(), explosionDamage, 1.0F);

        TestAsserts.assertTrue(helper, easel.isAlive() && !easel.isRemoved(), "Invulnerable easel should remain after player/explosion damage");
        TestAsserts.assertTrue(helper, countItemDropsNear(helper, easelLand, Items.ITEM_EASEL) == 0,
                "Invulnerable easel should not drop itself on damage");
        TestAsserts.assertTrue(helper, countItemDropsNear(helper, easelLand, Items.ITEM_CANVAS) == 0,
                "Invulnerable easel should not drop canvas on damage");

        helper.succeed();
    }

    @GameTest
    public void painterCanReopenTheEditorUntilTheEaselBreaks(GameTestHelper helper) {
        final BlockPos easelLand = new BlockPos(3, 1, 2);
        EntityEasel easel = spawnEaselWithCanvas(helper, easelLand);
        JoinedPlayer joined = JoinedPlayer.join(helper, "easel-painter", besideEasel(helper, easelLand));
        ServerPlayer painter = joined.player();
        try {
            painter.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE, 1));
            sentPayloads(joined);
            // A held use key can send a second open before the first editor opens, and the painter must not be denied
            painter.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
            painter.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
            List<OpenGuiPacket> opens = sentPayloads(joined).stream().filter(OpenGuiPacket.class::isInstance).map(OpenGuiPacket.class::cast).toList();
            TestAsserts.assertTrue(helper, opens.size() == 2 && opens.stream().allMatch(open -> open.allowed() && open.edit()),
                    "Expected the painter to reopen the editor, got " + opens);
            TestAsserts.assertTrue(helper, easel.getPaintLock().isHeldBy(painter), "Expected the painter to keep the edit lock");

            Player breaker = helper.makeMockPlayer(GameType.SURVIVAL);
            easel.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(breaker), 1.0F);
            painter.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
            List<CustomPacketPayload> sent = sentPayloads(joined);
            TestAsserts.assertTrue(helper, sent.stream().anyMatch(CloseGuiPacket.class::isInstance), "Expected the break to close the painter's editor");
            TestAsserts.assertTrue(helper, sent.stream().anyMatch(payload -> payload instanceof OpenGuiPacket open && !open.allowed()),
                    "Expected a pending break to deny reopening the editor");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(painter);
        }
        helper.succeed();
    }

    @GameTest
    public void explosionWhilePaintingDropsEverythingOnceThePainterLeaves(GameTestHelper helper) {
        final BlockPos easelLand = new BlockPos(3, 1, 2);
        EntityEasel easel = spawnEaselWithCanvas(helper, easelLand);
        Player painter = helper.makeMockPlayer(GameType.SURVIVAL);
        painter.snapTo(besideEasel(helper, easelLand));
        painter.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.ITEM_PALETTE, 1));
        painter.interactOn(easel, InteractionHand.MAIN_HAND, easel.position());
        TestAsserts.assertTrue(helper, easel.getPaintLock().isHeldBy(painter), "Expected the palette to take the edit lock");

        // A removed easel no longer ticks, so it has to stand until the drop that waits for the painter has run
        easel.hurtServer(helper.getLevel(), helper.getLevel().damageSources().explosion(null, null), 1.0F);
        easel.tick();
        TestAsserts.assertTrue(helper, !easel.isRemoved() && countItemDropsNear(helper, easelLand, Items.ITEM_CANVAS) == 0,
                "Expected the explosion to wait for the painter's last strokes");

        easel.getPaintLock().release();
        easel.tick();
        TestAsserts.assertTrue(helper, easel.isRemoved(), "Expected the easel to break once its painter left the editor");
        TestAsserts.assertTrue(helper, countItemDropsNear(helper, easelLand, Items.ITEM_CANVAS) == 1
                && countItemDropsNear(helper, easelLand, Items.ITEM_EASEL) == 1, "Expected the canvas and the easel to drop once each");
        helper.succeed();
    }

    private static EntityEasel spawnEaselWithCanvas(GameTestHelper helper, BlockPos easelLand) {
        helper.setBlock(easelLand, Blocks.STONE);
        EntityEasel easel = new EntityEasel(helper.getLevel());
        easel.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(easelLand.above())));
        helper.getLevel().addFreshEntity(easel);
        easel.setItem(new ItemStack(Items.ITEM_CANVAS, 1));
        return easel;
    }

    private static Vec3 besideEasel(GameTestHelper helper, BlockPos easelLand) {
        return Vec3.atBottomCenterOf(helper.absolutePos(easelLand.above())).add(1.0D, 0.0D, 0.0D);
    }

    private static List<CustomPacketPayload> sentPayloads(JoinedPlayer joined) {
        List<Packet<?>> sent = new ArrayList<>();
        joined.readSentPackets(sent);
        List<CustomPacketPayload> payloads = new ArrayList<>();
        for (Packet<?> packet : sent) {
            if (packet instanceof ClientboundCustomPayloadPacket(CustomPacketPayload payload)) {
                payloads.add(payload);
            }
        }
        return payloads;
    }
}

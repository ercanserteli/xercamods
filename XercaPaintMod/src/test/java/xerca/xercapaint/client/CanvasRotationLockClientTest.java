package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.Items;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

import static xerca.xercapaint.client.PaintClientTests.check;

/**
 * Client gametest for locking the rotation of a square canvas on the wall with the button of its editor and its view.
 */
@SuppressWarnings({"DataFlowIssue", "unused"})
public final class CanvasRotationLockClientTest implements FabricClientGameTest {
    private static final BlockPos CANVAS_POS = new BlockPos(1, 101, 5);
    private static final int AREA = CanvasType.getWidth(CanvasType.SMALL) * CanvasType.getHeight(CanvasType.SMALL);
    private static final int BLUE = 0xFF336699;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.restoreDefaultGameOptions();

        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            context.waitFor(client -> client.player != null);
            TestServerContext server = singleplayer.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("fill -2 99 -2 4 99 6 minecraft:stone");
            server.runCommand("fill -2 100 6 4 103 6 minecraft:stone");
            server.runCommand("tp @p 1.5 100 3.5 0 0");
            hangCanvas(server, false);
            setMainHand(context, server, fullPalette());
            context.waitFor(client -> client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof EntityCanvas);

            // The editor handles clicks itself before its widgets, so this also checks that the button gets the click
            context.getInput().pressKey(options -> options.keyUse);
            context.waitFor(client -> client.gui.screen() instanceof GuiCanvasEdit);
            clickLockButton(context, GuiCanvasEdit.class);
            check(pollServer(context, singleplayer, EntityCanvas::isRotationLocked), "Expected the editor's button to lock the rotation");
            context.waitFor(client -> lockButtonShows(client, GuiCanvasEdit.class, true));
            context.setScreen(() -> null);
            context.waitForScreen(null);

            setMainHand(context, server, ItemStack.EMPTY);
            context.getInput().pressKey(options -> options.keyUse);
            context.waitTicks(10);
            check(server.computeOnServer(s -> serverCanvas(s).getRotation()) == 0, "Expected a locked canvas not to rotate on right click");

            // A signed canvas opens the view, which has the same button
            server.runOnServer(s -> serverCanvas(s).discard());
            hangCanvas(server, true);
            context.waitFor(client -> client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof EntityCanvas canvas && canvas.isSigned());
            setMainHand(context, server, fullPalette());
            context.getInput().pressKey(options -> options.keyUse);
            context.waitFor(client -> client.gui.screen() instanceof GuiCanvasView);
            check(context.computeOnClient(client -> lockButtonShows(client, GuiCanvasView.class, false)),
                    "Expected a canvas hung anew to start unlocked");
            clickLockButton(context, GuiCanvasView.class);
            check(pollServer(context, singleplayer, EntityCanvas::isRotationLocked), "Expected the view's button to lock the rotation");
            context.waitFor(client -> lockButtonShows(client, GuiCanvasView.class, true));
            clickLockButton(context, GuiCanvasView.class);
            check(pollServer(context, singleplayer, canvas -> !canvas.isRotationLocked()), "Expected the view's button to unlock the rotation");
            context.waitFor(client -> lockButtonShows(client, GuiCanvasView.class, false));
            context.setScreen(() -> null);
            context.waitForScreen(null);

            setMainHand(context, server, ItemStack.EMPTY);
            context.getInput().pressKey(options -> options.keyUse);
            check(pollServer(context, singleplayer, canvas -> canvas.getRotation() == 1), "Expected an unlocked canvas to rotate on right click");

            // Only square canvases rotate, so others get no button
            boolean wideHasButton = context.computeOnClient(client -> {
                ItemStack wideStack = new ItemStack(ItemCanvas.canvasItemFor(CanvasType.SIZE_2X1, false));
                wideStack.set(Items.CANVAS_ID, "rotation_lock_client_test_wide");
                EntityCanvas wide = new EntityCanvas(client.level, wideStack, CANVAS_POS.above(), Direction.NORTH, CanvasType.SIZE_2X1, 0);
                client.gui.setScreen(new GuiCanvasView(wideStack, Component.empty(), CanvasType.SIZE_2X1, false, wide));
                return PaintClientTests.readField(client.gui.screen(), GuiCanvasView.class, "rotationLockButton") != null;
            });
            check(!wideHasButton, "Expected no rotation lock button for a canvas that does not rotate");
            context.setScreen(() -> null);
            context.waitForScreen(null);
        }
    }

    private static void hangCanvas(TestServerContext server, boolean signed) {
        server.runOnServer(s -> {
            ItemStack stack = new ItemStack(Items.ITEM_CANVAS);
            stack.set(Items.CANVAS_ID, signed ? "rotation_lock_client_test_signed" : "rotation_lock_client_test");
            stack.set(Items.CANVAS_VERSION, 1);
            stack.set(Items.CANVAS_PIXELS, Collections.nCopies(AREA, BLUE));
            if (signed) {
                stack.set(Items.CANVAS_TITLE, "Locked");
                stack.set(Items.CANVAS_AUTHOR, "Someone");
                stack.set(Items.CANVAS_GENERATION, 1);
            }
            ServerLevel level = s.overworld();
            level.addFreshEntity(new EntityCanvas(level, stack, CANVAS_POS, Direction.NORTH, CanvasType.SMALL, 0));
        });
    }

    private static void setMainHand(ClientGameTestContext context, TestServerContext server, ItemStack stack) {
        server.runOnServer(s -> s.getPlayerList().getPlayers().getFirst().setItemSlot(EquipmentSlot.MAINHAND, stack.copy()));
        context.runOnClient(client -> client.player.setItemSlot(EquipmentSlot.MAINHAND, stack.copy()));
    }

    private static void clickLockButton(ClientGameTestContext context, Class<?> screenClass) {
        double[] center = context.computeOnClient(client -> {
            RotationLockButton button = PaintClientTests.readField(client.gui.screen(), screenClass, "rotationLockButton");
            check(button != null && button.isVisible() && button.getWidth() == button.getHeight(),
                    "Expected " + screenClass.getSimpleName() + " to show the square rotation lock button");
            return new double[]{button.getX() + button.getWidth() / 2.0D, button.getY() + button.getHeight() / 2.0D};
        });
        PaintClientTests.clickAt(context, center[0], center[1], InputConstants.MOUSE_BUTTON_LEFT);
    }

    // The icon shows the lock state, while the label and the tooltip name what a click does
    private static boolean lockButtonShows(Minecraft client, Class<?> screenClass, boolean locked) {
        RotationLockButton button = PaintClientTests.readField(client.gui.screen(), screenClass, "rotationLockButton");
        Component label = Component.translatable(locked ? "canvas.unlockRotation" : "canvas.lockRotation");
        return button.isLocked() == locked && label.equals(button.getMessage()) && label.equals(PaintClientTests.tooltipMessage(button));
    }

    private static EntityCanvas serverCanvas(MinecraftServer server) {
        return server.overworld().getEntitiesOfClass(EntityCanvas.class, new AABB(CANVAS_POS).inflate(2.0D), Entity::isAlive).getFirst();
    }

    private static boolean pollServer(ClientGameTestContext context, TestSingleplayerContext singleplayer, Predicate<EntityCanvas> predicate) {
        for (int i = 0; i < 20; i++) {
            boolean satisfied = singleplayer.getServer().computeOnServer(server -> {
                List<EntityCanvas> canvases = server.overworld().getEntitiesOfClass(EntityCanvas.class, new AABB(CANVAS_POS).inflate(2.0D), Entity::isAlive);
                return canvases.size() == 1 && predicate.test(canvases.getFirst());
            });
            if (satisfied) {
                return true;
            }
            context.waitTicks(5);
        }
        return false;
    }

    private static ItemStack fullPalette() {
        ItemStack palette = new ItemStack(Items.ITEM_PALETTE);
        byte[] basics = new byte[16];
        Arrays.fill(basics, (byte) 1);
        palette.set(Items.PALETTE_BASIC_COLORS, basics);
        return palette;
    }
}

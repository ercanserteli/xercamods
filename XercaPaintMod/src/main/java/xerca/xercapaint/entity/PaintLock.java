package xerca.xercapaint.entity;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import xerca.xercapaint.Mod;
import xerca.xercapaint.packets.CloseGuiPacket;

/**
 * Lets one painter at a time paint a canvas holder in place, and holds back its breaking until the painter's last strokes arrive
 */
public final class PaintLock {
    private static final int MAX_PAINTER_DISTANCE_SQR = 64;
    private static final int MAX_BREAK_WAIT_TICKS = 80;
    private @Nullable Player painter;
    private @Nullable Runnable pendingBreak;
    private int breakWaitTicks;

    public @Nullable Player getPainter() {
        return painter;
    }

    public boolean isHeldBy(Player player) {
        return painter != null && painter.getUUID().equals(player.getUUID());
    }

    /**
     * Takes the lock for the player unless another painter holds it or a break is pending; the painter may take it again
     */
    public boolean tryAcquire(Player player) {
        if (pendingBreak != null || (painter != null && !isHeldBy(player))) {
            return false;
        }
        painter = player;
        return true;
    }

    public void release() {
        painter = null;
    }

    public boolean isBreakPending() {
        return pendingBreak != null;
    }

    /**
     * Breaks now, or once the painter's editor has closed and sent the last strokes; a pending break covers later ones
     */
    public void breakOrDefer(Runnable doBreak) {
        if (pendingBreak != null) {
            return;
        }
        if (painter == null) {
            doBreak.run();
        } else {
            pendingBreak = doBreak;
            breakWaitTicks = 0;
            if (painter instanceof ServerPlayer serverPainter) {
                ServerPlayNetworking.send(serverPainter, Mod.CLOSE_GUI_PACKET_ID, new CloseGuiPacket().encode());
            }
        }
    }

    /**
     * Runs a pending break once the painter is done or out of time, and releases a painter who left the holder
     */
    public void tick(Entity holder) {
        if (pendingBreak != null) {
            breakWaitTicks++;
            if (painter == null || breakWaitTicks > MAX_BREAK_WAIT_TICKS) {
                Runnable doBreak = pendingBreak;
                pendingBreak = null;
                doBreak.run();
            }
        }
        if (painter != null && (painter.isRemoved() || !painter.isAlive() || painter.distanceToSqr(holder) > MAX_PAINTER_DISTANCE_SQR)) {
            painter = null;
        }
    }
}

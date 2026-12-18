package xerca.xercapaint.client;

import net.minecraft.client.gui.components.LockIconButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import xerca.xercapaint.entity.EntityCanvas;
import xerca.xercapaint.packets.CanvasRotationLockPacket;

/**
 * Toggles whether right clicks rotate a square canvas on the wall, showing the lock state the server last synced
 */
final class RotationLockButton extends LockIconButton {
    static final int SIZE = 20;
    private final EntityCanvas canvas;

    private RotationLockButton(EntityCanvas canvas, int x, int y) {
        super(x, y, button -> PacketDistributor.sendToServer(new CanvasRotationLockPacket(canvas.getId(), !canvas.isRotationLocked())));
        this.canvas = canvas;
        show(canvas.isRotationLocked());
    }

    /**
     * A lock button for a square canvas on the wall, or null for any other holder
     */
    static @Nullable RotationLockButton forHolder(@Nullable Entity holder, int x, int y) {
        return holder instanceof EntityCanvas canvas && canvas.getCanvasType().isSquare() ? new RotationLockButton(canvas, x, y) : null;
    }

    void refresh() {
        if (canvas.isRotationLocked() != isLocked()) {
            show(canvas.isRotationLocked());
        }
    }

    // The label names what a click does, and is the tooltip since the button only shows an icon
    private void show(boolean locked) {
        setLocked(locked);
        Component label = Component.translatable(locked ? "canvas.unlockRotation" : "canvas.lockRotation");
        setMessage(label);
        setTooltip(Tooltip.create(label));
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        return wrapDefaultNarrationMessage(getMessage());
    }
}

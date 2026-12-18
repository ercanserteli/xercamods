package xerca.xercapaint.common.entity;

import net.minecraft.world.item.ItemStack;

/**
 * An entity whose canvas is painted in place by one painter at a time
 */
public interface CanvasHolder {
    PaintLock getPaintLock();

    /**
     * The held canvas as an item stack, empty when there is none
     */
    ItemStack getItem();

    /**
     * Stores the painted canvas stack back into the holder
     */
    void savePainting(ItemStack canvasStack);
}

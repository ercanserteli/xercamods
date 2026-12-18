package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import xerca.xercapaint.common.CanvasSides;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.XercaPaint;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * A canvas and its one-pixel side border as a single GUI texture, since a fill per pixel makes GUI layering quadratic.
 */
@OnlyIn(Dist.CLIENT)
final class CanvasGuiTexture implements AutoCloseable {
    private static final int CHECKER_LIGHT = 0xFFBFBFBF;
    private static final int CHECKER_DARK = 0xFF7F7F7F;
    private static final AtomicInteger TEXTURE_COUNTER = new AtomicInteger();

    private final CanvasType canvasType;
    private final boolean glass;
    private final int width;
    private final int height;
    private @Nullable DynamicTexture texture;
    // The GUI blits textures by their registered location
    private @Nullable ResourceLocation location;
    private boolean dirty = true;
    private boolean uploadedSidesActive;

    CanvasGuiTexture(CanvasType canvasType, boolean glass) {
        this.canvasType = canvasType;
        this.glass = glass;
        this.width = CanvasType.getWidth(canvasType);
        this.height = CanvasType.getHeight(canvasType);
    }

    void markDirty() {
        dirty = true;
    }

    /**
     * Draws the canvas with its top-left pixel at (x, y) and the sides around it, uploading the pixels first if they changed.
     */
    void draw(GuiGraphics guiGraphics, int x, int y, int scale, int[] pixels, boolean sidesActive, int @Nullable [] sidePixels) {
        if (texture == null) {
            texture = new DynamicTexture(width + 2, height + 2, true);
            location = new ResourceLocation(XercaPaint.MODID, "dynamic/canvas_gui_" + TEXTURE_COUNTER.getAndIncrement());
            Minecraft.getInstance().getTextureManager().register(location, texture);
            dirty = true;
        }
        if (dirty || sidesActive != uploadedSidesActive) {
            upload(texture, pixels, sidesActive, sidePixels);
            uploadedSidesActive = sidesActive;
            dirty = false;
        }
        if (location != null) {
            // The rim stays transparent while the sides are off
            RenderSystem.enableBlend();
            guiGraphics.blit(location, x - scale, y - scale, (width + 2) * scale, (height + 2) * scale, 0, 0, width + 2, height + 2, width + 2, height + 2);
            RenderSystem.disableBlend();
        }
    }

    private void upload(DynamicTexture target, int[] pixels, boolean sidesActive, int @Nullable [] sidePixels) {
        NativeImage image = target.getPixels();
        if (image == null) {
            return;
        }
        image.fillRect(0, 0, width + 2, height + 2, 0);
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                setCell(image, col, row, pixels[row * width + col]);
            }
        }
        if (sidesActive) {
            for (int col = 0; col < width; col++) {
                setCell(image, col, -1, sidePixel(sidePixels, CanvasSides.topOffset() + col));
                setCell(image, col, height, sidePixel(sidePixels, CanvasSides.bottomOffset(canvasType) + col));
            }
            for (int row = 0; row < height; row++) {
                setCell(image, -1, row, sidePixel(sidePixels, CanvasSides.leftOffset(canvasType) + row));
                setCell(image, width, row, sidePixel(sidePixels, CanvasSides.rightOffset(canvasType) + row));
            }
        }
        target.upload();
    }

    private void setCell(NativeImage image, int col, int row, int argb) {
        int color = glass ? overChecker(argb, col + row) : argb;
        // setPixelRGBA takes ABGR, so red and blue swap places
        image.setPixelRGBA(col + 1, row + 1, (color & 0xFF00FF00) | (color >> 16 & 0xFF) | (color & 0xFF) << 16);
    }

    private static int sidePixel(int @Nullable [] sidePixels, int index) {
        return sidePixels != null && index >= 0 && index < sidePixels.length ? sidePixels[index] : CanvasSides.DEFAULT_COLOR;
    }

    /**
     * Blends a glass pixel over the transparency checkerboard, so empty cells stay visible.
     */
    private static int overChecker(int argb, int parity) {
        int alpha = argb >>> 24;
        int checker = (parity & 1) == 0 ? CHECKER_LIGHT : CHECKER_DARK;
        if (alpha == 0xFF) {
            return argb;
        }
        int result = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int channel = ((argb >> shift & 0xFF) * alpha + (checker >> shift & 0xFF) * (0xFF - alpha)) / 0xFF;
            result |= channel << shift;
        }
        return result;
    }

    @Override
    public void close() {
        if (location != null) {
            // Releasing the location also closes the texture
            Minecraft.getInstance().getTextureManager().release(location);
            location = null;
            texture = null;
        }
    }
}

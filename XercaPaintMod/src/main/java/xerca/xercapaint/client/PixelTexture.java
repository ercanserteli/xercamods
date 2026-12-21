package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * A GPU texture with an editable copy of its pixels, which {@link #upload()} writes to the GPU.
 */
@net.fabricmc.api.Environment(net.fabricmc.api.EnvType.CLIENT)
final class PixelTexture implements AutoCloseable {
    private final NativeImage pixels;
    private final TextureResources resources;

    PixelTexture(String label, int width, int height) {
        this.pixels = new NativeImage(width, height, true);
        this.resources = TextureResources.from2dImage(() -> label, pixels);
    }

    NativeImage getPixels() {
        return pixels;
    }

    TextureResources resources() {
        return resources;
    }

    void upload() {
        pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), resources.texture());
    }

    // Writes the pixels for the texture dump, since the GPU texture is not readable
    void dumpContents(Identifier id, Path dir) {
        if (!pixels.isClosed()) {
            try {
                pixels.writeToFile(dir.resolve(id.toDebugFileName() + ".png"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    @Override
    public void close() {
        pixels.close();
        resources.close();
    }
}

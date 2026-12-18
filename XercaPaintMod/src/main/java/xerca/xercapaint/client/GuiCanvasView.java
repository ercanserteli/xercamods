package xerca.xercapaint.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import xerca.xercapaint.common.CanvasSides;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.entity.EntityEasel;
import xerca.xercapaint.common.item.ItemCanvas;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.Arrays;

@OnlyIn(Dist.CLIENT)
public class GuiCanvasView extends Screen {
    private static final int MAX_HOLDER_DISTANCE_SQR = 64;
    private int canvasX;
    private int canvasY;
    private int canvasWidth;
    private int canvasPixelScale;
    private final int canvasPixelWidth;
    private final int canvasPixelHeight;
    private final CanvasType canvasType;

    private final int[] pixels;
    private final boolean sidesActive;
    private int @Nullable [] sidePixels;
    private @Nullable String authorName = "";
    private String canvasTitle = "";
    private int generation;
    private final @Nullable Entity holder;
    private final @Nullable Player player;
    private final CanvasGuiTexture canvasTexture;
    private @Nullable RotationLockButton rotationLockButton;

    protected GuiCanvasView(ItemStack canvasStack, Component title, CanvasType canvasType, boolean glass, @Nullable Entity holder) {
        super(title);

        this.canvasType = canvasType;
        this.canvasPixelWidth = CanvasType.getWidth(canvasType);
        this.canvasPixelHeight = CanvasType.getHeight(canvasType);
        this.holder = holder;
        this.player = Minecraft.getInstance().player;
        this.canvasTexture = new CanvasGuiTexture(canvasType, glass);

        CompoundTag tag = canvasStack.getTag();
        int[] stackPixels = tag != null && tag.contains(ItemCanvas.TAG_PIXELS) ? tag.getIntArray(ItemCanvas.TAG_PIXELS) : null;
        if (stackPixels != null) {
            this.authorName = tag.getString(ItemCanvas.TAG_AUTHOR);
            this.canvasTitle = tag.getString(ItemCanvas.TAG_TITLE);
            this.generation = tag.getInt(ItemCanvas.TAG_GENERATION);
        }
        // A picture of another size, as from a broken paint file, shows blank instead of breaking the view
        if (stackPixels != null && stackPixels.length == canvasPixelWidth * canvasPixelHeight) {
            this.pixels = stackPixels;
        } else {
            this.pixels = new int[canvasPixelWidth * canvasPixelHeight];
            Arrays.fill(this.pixels, 0xFFF9FFFE);
        }

        this.sidesActive = tag != null && tag.getBoolean(ItemCanvas.TAG_SIDES_ACTIVE);
        int[] stackSidePixels = tag == null ? new int[0] : tag.getIntArray(ItemCanvas.TAG_SIDE_PIXELS);
        if (stackSidePixels.length == CanvasSides.count(canvasType)) {
            this.sidePixels = stackSidePixels;
        }
    }

    /**
     * The largest canvas pixel size up to the usual one (10 for 1x1, 5 otherwise) that fits in the given space.
     */
    static int fitPixelScale(CanvasType canvasType, int availableWidth, int availableHeight) {
        int preferred = canvasType == CanvasType.SMALL ? 10 : 5;
        int fit = Math.min(availableWidth / CanvasType.getWidth(canvasType), availableHeight / CanvasType.getHeight(canvasType));
        return Mth.clamp(fit, 1, preferred);
    }

    /**
     * Whether a screen opened on this holder must close: an easel lost its canvas, or the holder is gone or out of reach.
     */
    static boolean holderLost(Entity holder, Player player) {
        return (holder instanceof EntityEasel easel && easel.getItem().isEmpty()) || holder.isRemoved()
                || holder.distanceToSqr(player) > MAX_HOLDER_DISTANCE_SQR;
    }

    @Override
    public void init() {
        rotationLockButton = RotationLockButton.forHolder(holder, width - 22 - RotationLockButton.SIZE, height - 30);
        if (rotationLockButton != null) {
            this.addRenderableWidget(rotationLockButton);
        }

        // Room for the title above the canvas, its sides around it and the rotation lock button below it
        canvasPixelScale = fitPixelScale(canvasType, width - 20, height - (rotationLockButton != null ? 100 : 70));
        canvasWidth = canvasPixelWidth * canvasPixelScale;
        canvasX = (this.width - canvasWidth) / 2;
        canvasY = canvasType == CanvasType.SIZE_2X1 ? 90 : 50;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float f) {
        canvasTexture.draw(guiGraphics, canvasX, canvasY, canvasPixelScale, pixels, sidesActive, sidePixels);

        if (generation > 0 && !canvasTitle.isEmpty()) {
            String title = canvasTitle + " " + I18n.get("canvas.byAuthor", authorName);
            String gen = "(" + I18n.get("canvas.generation." + (generation - 1)) + ")";

            int titleWidth = this.font.width(title);
            int genWidth = this.font.width(gen);

            float titleX = (canvasX + (canvasWidth - titleWidth) / 2.0f);
            float genX = (canvasX + (canvasWidth - genWidth) / 2.0f);
            float minX = Math.min(genX, titleX);
            float maxX = Math.max(genX + genWidth, titleX + titleWidth);

            guiGraphics.fill((int) (minX - 10), canvasY - 40, (int) (maxX + 10), canvasY - 14, 0xFFEEEEEE);

            guiGraphics.drawString(font, title, (int) titleX, (canvasY - 35), 0xFF111111, false);
            guiGraphics.drawString(font, gen, (int) genX, canvasY - 24, 0xFF444444, false);
        }
        super.render(guiGraphics, mouseX, mouseY, f);
    }

    @Override
    public void removed() {
        canvasTexture.close();
    }

    @Override
    public void tick() {
        if (holder != null && player != null && holderLost(holder, player)) {
            this.onClose();
        }
        if (rotationLockButton != null) {
            rotationLockButton.refresh();
        }
        super.tick();
    }
}

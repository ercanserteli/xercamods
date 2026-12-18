package xerca.xercapaint.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import xerca.xercapaint.CanvasSides;
import xerca.xercapaint.CanvasType;
import xerca.xercapaint.PaletteUtil;
import xerca.xercapaint.SoundEvents;
import xerca.xercapaint.item.ItemCanvas;
import xerca.xercapaint.item.Items;
import xerca.xercapaint.packets.CanvasMiniUpdatePacket;
import xerca.xercapaint.packets.CanvasUpdatePacket;
import xerca.xercapaint.packets.EaselLeftPacket;
import xerca.xercapaint.packets.PaletteUpdatePacket;

import java.util.*;
import java.util.stream.Collectors;

import static org.lwjgl.glfw.GLFW.*;

public class GuiCanvasEdit extends BasePalette {
    private static final int BRUSH_LEVEL_COUNT = 4;
    private static final int MAX_TITLE_LENGTH = 16;
    private static final int SIGNING_PANEL_WIDTH = 150;
    private static final int MINI_UPDATE_INTERVAL_TICKS = 10;
    private static final int POSITION_UNSET = -1000;

    private double canvasX;
    private double canvasY;
    private static final double[] CANVAS_XS = unsetPositions(CanvasType.values().length);
    private static final double[] CANVAS_YS = unsetPositions(CanvasType.values().length);
    private static int positionsWidth;
    private static int positionsHeight;
    private int canvasWidth;
    private int canvasHeight;
    private int brushMeterX;
    private int brushMeterY;
    private int brushOpacityMeterX;
    private int brushOpacityMeterY;
    private int canvasPixelScale;
    private final int canvasPixelWidth;
    private final int canvasPixelHeight;
    private int brushSize;
    private boolean touchedCanvas;
    private boolean undoStarted;
    private boolean gettingSigned;
    private boolean isCarryingCanvas;
    private @Nullable Button buttonSign;
    private @Nullable Button buttonCancel;
    private @Nullable Button buttonFinalize;
    private @Nullable RotationLockButton rotationLockButton;
    private @Nullable Button buttonControls;
    private boolean controlsOpen;
    private int updateCount;
    private @Nullable BrushSound brushSound;
    private static final int CANVAS_HOLDER_HEIGHT = 10;
    private int brushOpacitySetting;
    private static final float[] BRUSH_OPACITIES = {1.f, 0.75f, 0.5f, 0.25f};
    private static boolean showHelp;
    private final Set<Integer> draggedPoints = new HashSet<>();

    private static final int SIDES_TOGGLE_SIZE = 8;
    private boolean sidesActive;
    private int @Nullable [] sidePixels;
    private int sidesToggleX;
    private int sidesToggleY;

    private final Player editingPlayer;

    private final CanvasType canvasType;
    private final boolean glass;
    private boolean isSigned;
    private int[] pixels;
    private String canvasTitle = "";
    private final String canvasId;
    private int version;
    private final @Nullable Entity holder;
    private int timeSinceLastUpdate;
    private boolean skippedUpdate;
    private final CanvasGuiTexture canvasTexture;

    private static final int OUTLINE_COLOR = 0xFF4D4D4D;
    private static final int MAX_UNDO_LENGTH = 16;
    private final Deque<Snapshot> undoStack = new ArrayDeque<>(MAX_UNDO_LENGTH);
    private final Deque<Snapshot> redoStack = new ArrayDeque<>(MAX_UNDO_LENGTH);

    /**
     * A snapshot of the editable canvas state for both front and side pixels
     */
    private record Snapshot(int[] pixels, int[] sidePixels) {
    }

    protected GuiCanvasEdit(Player player, ItemStack canvasStack, ItemStack paletteStack, Component title, CanvasType canvasType, boolean glass, @Nullable Entity holder) {
        super(title, paletteStack);
        updateCount = 0;

        this.canvasType = canvasType;
        this.glass = glass;
        this.canvasTexture = new CanvasGuiTexture(canvasType, glass);
        this.canvasPixelWidth = CanvasType.getWidth(canvasType);
        this.canvasPixelHeight = CanvasType.getHeight(canvasType);
        int canvasPixelArea = canvasPixelHeight * canvasPixelWidth;
        this.holder = holder;

        this.editingPlayer = player;
        List<Integer> stackPixels = canvasStack.get(Items.CANVAS_PIXELS);
        String stackCanvasId = canvasStack.get(Items.CANVAS_ID);
        if (stackPixels != null && stackCanvasId != null) {
            // A picture of another size, as from a broken paint file, starts over blank instead of breaking the editor
            this.pixels = stackPixels.size() == canvasPixelArea ? stackPixels.stream().mapToInt(i -> i).toArray() : blankPixels(canvasPixelArea, glass);
            this.canvasId = stackCanvasId;
            this.version = canvasStack.getOrDefault(Items.CANVAS_VERSION, 1);

            canvasTitle = canvasStack.getOrDefault(Items.CANVAS_TITLE, "");
            isSigned = !canvasTitle.isEmpty();
        } else {
            this.pixels = blankPixels(canvasPixelArea, glass);
            this.canvasId = ItemCanvas.generateName(player);
        }

        this.sidesActive = canvasStack.getOrDefault(Items.CANVAS_SIDES_ACTIVE, false);
        List<Integer> stackSidePixels = canvasStack.get(Items.CANVAS_SIDE_PIXELS);
        if (stackSidePixels != null && stackSidePixels.size() == CanvasSides.count(canvasType)) {
            this.sidePixels = stackSidePixels.stream().mapToInt(i -> i).toArray();
        }
    }

    private static int[] blankPixels(int area, boolean glass) {
        int[] blank = new int[area];
        Arrays.fill(blank, glass ? 0 : BASIC_COLORS[15].rgbVal());
        return blank;
    }

    private void ensureSidePixels() {
        if (sidePixels == null || sidePixels.length != CanvasSides.count(canvasType)) {
            sidePixels = CanvasSides.defaultPixels(canvasType, glass);
        }
    }

    private int getSidePixel(int index) {
        if (sidePixels != null && index >= 0 && index < sidePixels.length) {
            return sidePixels[index];
        }
        return CanvasSides.DEFAULT_COLOR;
    }

    private int sideMargin() {
        return sidesActive ? canvasPixelScale : 0;
    }

    @Override
    public void init() {
        if (minecraft == null) {
            return;
        }
        // Room for the palette and the meters beside the canvas, and for the holder and sign button around it
        canvasPixelScale = GuiCanvasView.fitPixelScale(canvasType, width - PALETTE_WIDTH - 70, height - 80);
        canvasWidth = canvasPixelWidth * canvasPixelScale;
        canvasHeight = canvasPixelHeight * canvasPixelScale;

        // Remembered positions only fit the screen size they were arranged on
        if (width != positionsWidth || height != positionsHeight) {
            Arrays.fill(CANVAS_XS, POSITION_UNSET);
            Arrays.fill(CANVAS_YS, POSITION_UNSET);
            Arrays.fill(PALETTE_XS, 0, CANVAS_XS.length, POSITION_UNSET);
            Arrays.fill(PALETTE_YS, 0, CANVAS_YS.length, POSITION_UNSET);
            positionsWidth = width;
            positionsHeight = height;
        }
        loadPositions();
        if (canvasX == POSITION_UNSET || canvasY == POSITION_UNSET || paletteX == POSITION_UNSET || paletteY == POSITION_UNSET) {
            resetPositions(false);
        }

        updateCanvasPos(0, 0);
        updatePalettePos(0, 0);

        Window window = minecraft.getWindow();

        // A resize or a screen closing back to the editor runs init again, so signing keeps its layout and cursor
        if (gettingSigned) {
            resetPositions(true);
            glfwSetInputMode(window.getWindow(), GLFW_CURSOR, GLFW_CURSOR_NORMAL);
        } else {
            glfwSetInputMode(window.getWindow(), GLFW_CURSOR, GLFW_CURSOR_HIDDEN);
        }

        int x = window.getGuiScaledWidth() - 120;
        int y = window.getGuiScaledHeight() - 30;
        this.buttonSign = this.addRenderableWidget(Button.builder(Component.translatable("canvas.signButton"), button -> {
            if (!isSigned) {
                gettingSigned = true;
                resetPositions(true);
                updateButtons();

                glfwSetInputMode(window.getWindow(), GLFW_CURSOR, GLFW_CURSOR_NORMAL);
            }
        }).bounds(x, y, 98, 20).build());
        this.rotationLockButton = RotationLockButton.forHolder(holder, x - RotationLockButton.SIZE - 5, y);
        if (this.rotationLockButton != null) {
            this.addRenderableWidget(this.rotationLockButton);
        }
        this.buttonFinalize = this.addRenderableWidget(Button.builder(Component.translatable("canvas.finalizeButton"), button -> {
            if (!isSigned) {
                canvasDirty = true;
                isSigned = true;
                if (minecraft != null) {
                    minecraft.setScreen(null);
                }
            }

        }).bounds((int) canvasX - 100, 100, 98, 20).build());
        this.buttonCancel = this.addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> {
            if (!isSigned) {
                gettingSigned = false;
                // Signing moved the canvas and palette without remembering it, so this brings back the editing layout
                loadPositions();
                updateButtons();

                glfwSetInputMode(window.getWindow(), GLFW_CURSOR, GLFW_CURSOR_HIDDEN);
            }
        }).bounds((int) canvasX - 100, 130, 98, 20).build());

        x = (int) (window.getGuiScaledWidth() * 0.95) - 21;
        y = (int) (window.getGuiScaledHeight() * 0.05);
        ToggleHelpButton toggleHelpButton = this.addRenderableWidget(new ToggleHelpButton(x, y, 21, 21, 197, 0, 21,
                PALETTE_TEXTURES, 256, 256, button -> showHelp = !showHelp));
        toggleHelpButton.setTooltip(Tooltip.create(Component.translatable("canvas.help.toggleHelp")));
        this.buttonControls = this.addRenderableWidget(new ControlsButton(x - 4 - ControlsButton.SIZE, y, button -> openControls()));

        updateButtons();
    }

    // The editor keeps its canvas while the controls screen is over it, and closes once that screen goes
    private void openControls() {
        controlsOpen = true;
        PaintControlsScreen controls = new PaintControlsScreen(this, () -> {
            controlsOpen = false;
            removed();
        });
        minecraft.setScreen(controls);
        // Another mod may cancel or replace the screen as it opens, which must not leave the editor half closed
        if (minecraft.screen != controls) {
            controlsOpen = false;
            if (minecraft.screen != this) {
                removed();
            }
        }
    }

    @Override
    public void added() {
        controlsOpen = false;
    }

    private void updateButtons() {
        if (this.rotationLockButton != null) {
            this.rotationLockButton.visible = !this.gettingSigned;
        }
        if (this.buttonControls != null) {
            this.buttonControls.visible = !this.gettingSigned;
        }
        if (!this.isSigned) {
            if (this.buttonSign != null) {
                this.buttonSign.visible = !this.gettingSigned;
            }
            if (this.buttonCancel != null) {
                this.buttonCancel.visible = this.gettingSigned;
                this.buttonCancel.setX((int) canvasX - 100);
            }
            if (this.buttonFinalize != null) {
                this.buttonFinalize.visible = this.gettingSigned;
                this.buttonFinalize.active = !this.canvasTitle.trim().isEmpty();
                this.buttonFinalize.setX((int) canvasX - 100);
            }
        }
    }

    private static final int[][][] BRUSH_OFFSETS = {
            {{0, 0}},
            {{0, 0}, {-1, 0}, {0, -1}, {-1, -1}},
            {{-1, 1}, {0, 1}, {-2, 0}, {-1, 0}, {0, 0}, {1, 0}, {-2, -1}, {-1, -1}, {0, -1}, {1, -1}, {-1, -2}, {0, -2}},
            {{-1, 2}, {0, 2}, {1, 2}, {-2, 1}, {-1, 1}, {0, 1}, {1, 1}, {2, 1}, {-2, 0}, {-1, 0}, {0, 0}, {1, 0}, {2, 0}, {-2, -1}, {-1, -1}, {0, -1}, {1, -1}, {2, -1}, {-1, -2}, {0, -2}, {1, -2}}
    };
    /**
     * Whether each brush anchors on the nearest grid corner (true) or the cell under the cursor (false).
     */
    private static final boolean[] BRUSH_CORNER_ANCHOR = {false, true, true, false};
    /**
     * The cells of each brush as cell keys, which the outline traces.
     */
    private static final List<Set<Long>> BRUSH_CELLS = Arrays.stream(BRUSH_OFFSETS)
            .map(offsets -> Arrays.stream(offsets).map(offset -> cellKey(offset[0], offset[1])).collect(Collectors.toUnmodifiableSet()))
            .toList();

    private int brushAnchor(int mousePos, int origin, boolean corner) {
        int rel = mousePos - origin + (corner ? canvasPixelScale / 2 : 0);
        return Math.floorDiv(rel, canvasPixelScale);
    }

    /**
     * Maps a grid cell that lies outside the canvas to its side-pixel index, or -1 if it is not a side cell.
     */
    private int sideIndexFor(int col, int row) {
        int w = canvasPixelWidth;
        int h = canvasPixelHeight;
        if (row == -1 && col >= 0 && col < w) {
            return CanvasSides.topOffset() + col;
        }
        if (row == h && col >= 0 && col < w) {
            return CanvasSides.bottomOffset(canvasType) + col;
        }
        if (col == -1 && row >= 0 && row < h) {
            return CanvasSides.leftOffset(canvasType) + row;
        }
        if (col == w && row >= 0 && row < h) {
            return CanvasSides.rightOffset(canvasType) + row;
        }
        return -1;
    }

    private void paintCell(int col, int row, PaletteUtil.Color color, float opacity, boolean erase) {
        boolean onCanvas = col >= 0 && col < canvasPixelWidth && row >= 0 && row < canvasPixelHeight;
        int sideIndex = -1;
        if (!onCanvas) {
            if (!sidesActive) {
                return;
            }
            sideIndex = sideIndexFor(col, row);
            if (sideIndex < 0) {
                return;
            }
        }
        int key = onCanvas ? row * canvasPixelWidth + col : canvasPixelWidth * canvasPixelHeight + sideIndex;
        if (!draggedPoints.add(key)) {
            return;
        }
        if (onCanvas) {
            int i = row * canvasPixelWidth + col;
            pixels[i] = blendPixel(pixels[i], color, opacity, erase);
        } else {
            ensureSidePixels();
            if (sidePixels == null) {
                return;
            }
            sidePixels[sideIndex] = blendPixel(sidePixels[sideIndex], color, opacity, erase);
        }
    }

    /**
     * Combines a brush stroke with an existing pixel; glass uses binary transparency (erase clears, paint is opaque).
     */
    private int blendPixel(int old, PaletteUtil.Color color, float opacity, boolean erase) {
        if (glass) {
            if (erase) {
                return 0;
            }
            if (((old >> 24) & 0xFF) == 0) {
                return color.rgbVal();
            }
        }
        return PaletteUtil.Color.mix(color, new PaletteUtil.Color(old), opacity).rgbVal();
    }

    private void paintAt(int mouseX, int mouseY, int mouseButton) {
        touchedCanvas = true;
        redoStack.clear();
        boolean erase = mouseButton == GLFW_MOUSE_BUTTON_RIGHT;
        PaletteUtil.Color color = erase ? PaletteUtil.Color.WHITE : currentColor;
        float opacity = erase ? 1.0f : BRUSH_OPACITIES[brushOpacitySetting];
        boolean corner = BRUSH_CORNER_ANCHOR[brushSize];
        int anchorCol = brushAnchor(mouseX, (int) canvasX, corner);
        int anchorRow = brushAnchor(mouseY, (int) canvasY, corner);
        for (int[] offset : BRUSH_OFFSETS[brushSize]) {
            paintCell(anchorCol + offset[0], anchorRow + offset[1], color, opacity, erase);
        }
        canvasDirty = true;
        canvasTexture.markDirty();
    }

    private boolean overSide(int mouseX, int mouseY) {
        if (!sidesActive) {
            return false;
        }
        int col = Math.floorDiv(mouseX - (int) canvasX, canvasPixelScale);
        int row = Math.floorDiv(mouseY - (int) canvasY, canvasPixelScale);
        return sideIndexFor(col, row) >= 0;
    }

    private boolean inPaintable(int mouseX, int mouseY) {
        return inCanvas(mouseX, mouseY) || overSide(mouseX, mouseY);
    }

    /**
     * Returns the color of the canvas/side cell under the cursor, or null if it is not a paintable cell.
     */
    private @Nullable Integer cellColorAt(int mouseX, int mouseY) {
        int col = Math.floorDiv(mouseX - (int) canvasX, canvasPixelScale);
        int row = Math.floorDiv(mouseY - (int) canvasY, canvasPixelScale);
        if (col >= 0 && col < canvasPixelWidth && row >= 0 && row < canvasPixelHeight) {
            return pixels[row * canvasPixelWidth + col];
        }
        if (sidesActive) {
            int sideIndex = sideIndexFor(col, row);
            if (sideIndex >= 0) {
                return getSidePixel(sideIndex);
            }
        }
        return null;
    }

    boolean isEditing(Entity entity) {
        return entity.equals(holder);
    }

    private void loadPositions() {
        int typeIndex = canvasType.toByte();
        canvasX = CANVAS_XS[typeIndex];
        canvasY = CANVAS_YS[typeIndex];
        paletteX = PALETTE_XS[typeIndex];
        paletteY = PALETTE_YS[typeIndex];
    }

    private void resetPositions(boolean signing) {
        final int padding = 40;
        // The signing panel reaches past a canvas drawn narrower than it
        int layoutWidth = signing ? Math.max(canvasWidth, SIGNING_PANEL_WIDTH) : canvasWidth;
        final int paletteCanvasX = (this.width - (PALETTE_WIDTH + layoutWidth + padding)) / 2;
        canvasX = (double) paletteCanvasX + PALETTE_WIDTH + padding;
        if (canvasType == CanvasType.SIZE_2X1) {
            canvasY = 80;
        } else {
            canvasY = 40;
        }

        paletteX = paletteCanvasX;
        paletteY = 40;
    }

    @Override
    public void tick() {
        ++this.updateCount;
        ++this.timeSinceLastUpdate;

        if (holder != null) {
            if (GuiCanvasView.holderLost(holder, editingPlayer)) {
                this.onClose();
            }
            if (rotationLockButton != null) {
                rotationLockButton.refresh();
            }
            if (skippedUpdate && timeSinceLastUpdate > 20 && canvasDirty) {
                updateCanvas(false);
                skippedUpdate = false;
            }
        }

        super.tick();
    }

    @Override
    protected void renderBlurredBackground(float partialTick) {
        // Skip vanilla's world-blur behind the painting GUI so the scene stays crisp
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float f) {
        if (!gettingSigned) {
            super.render(guiGraphics, mouseX, mouseY, f);
        } else {
            super.superRender(guiGraphics, mouseX, mouseY, f);
        }

        // Draw the canvas holder
        int holderMargin = sideMargin();
        guiGraphics.fill((int) (canvasX + canvasWidth * 0.25), (int) canvasY - CANVAS_HOLDER_HEIGHT - holderMargin, (int) (canvasX + canvasWidth * 0.75), (int) canvasY - holderMargin, 0xffe1e1e1);

        // Draw the canvas, with its paintable sides outside signing
        canvasTexture.draw(guiGraphics, (int) canvasX, (int) canvasY, canvasPixelScale, pixels, sidesActive && !gettingSigned, sidePixels);

        if (!gettingSigned) {
            drawSidesToggle(guiGraphics);

            // Draw brush meter
            for (int i = 0; i < 4; i++) {
                int y = brushMeterY + i * BRUSH_SPRITE_SIZE;
                guiGraphics.fill(brushMeterX, y, brushMeterX + 3, y + 3, currentColor.rgbVal());
            }
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            guiGraphics.blit(PALETTE_TEXTURES, brushMeterX, brushMeterY + (3 - brushSize) * BRUSH_SPRITE_SIZE, 15, 246, 10, 10);
            guiGraphics.blit(PALETTE_TEXTURES, brushMeterX, brushMeterY, BRUSH_SPRITE_X, BRUSH_SPRITE_Y - BRUSH_SPRITE_SIZE * 3, BRUSH_SPRITE_SIZE, BRUSH_SPRITE_SIZE * 4);

            // Draw opacity meter
            guiGraphics.blit(PALETTE_TEXTURES, brushOpacityMeterX, brushOpacityMeterY, BRUSH_OPACITY_SPRITE_X, BRUSH_OPACITY_SPRITE_Y, BRUSH_OPACITY_SPRITE_SIZE, BRUSH_OPACITY_SPRITE_SIZE * 4 + 3);
            guiGraphics.blit(PALETTE_TEXTURES, brushOpacityMeterX - 1, brushOpacityMeterY - 1 + brushOpacitySetting * (BRUSH_OPACITY_SPRITE_SIZE + 1), 212, 240, 16, 16);

            // Draw brush and outline
            renderCursor(guiGraphics, mouseX, mouseY);

            if (showHelp) {
                if (inBrushMeter(mouseX, mouseY)) {
                    int selectedSize = 3 - (mouseY - brushMeterY) / BRUSH_SPRITE_SIZE;
                    if (selectedSize <= 3 && selectedSize >= 0) {
                        guiGraphics.renderTooltip(font, Component.translatable("canvas.help.brushSize", selectedSize + 1), mouseX, mouseY);
                    }
                } else if (inBrushOpacityMeter(mouseX, mouseY)) {
                    int relativeY = mouseY - brushOpacityMeterY;
                    int selectedOpacity = relativeY / (BRUSH_OPACITY_SPRITE_SIZE + 1);
                    if (selectedOpacity >= 0 && selectedOpacity <= 3) {
                        int percentage = 100 - 25 * selectedOpacity;
                        guiGraphics.renderTooltip(font, Component.translatable("canvas.help.brushOpacity", percentage), mouseX, mouseY);
                    }
                } else if (inColorPicker(mouseX - (int) paletteX, mouseY - (int) paletteY)) {
                    guiGraphics.renderComponentTooltip(font, Arrays.asList(Component.translatable("canvas.help.colorPicker"),
                            Component.translatable("canvas.help.colorPicker.desc").withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
                } else if (inWater(mouseX - (int) paletteX, mouseY - (int) paletteY)) {
                    guiGraphics.renderComponentTooltip(font, Arrays.asList(Component.translatable("canvas.help.colorRemover"),
                            Component.translatable("canvas.help.colorRemover.desc").withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
                } else if (inCanvasHolder(mouseX, mouseY)) {
                    guiGraphics.renderComponentTooltip(font, Arrays.asList(Component.translatable("canvas.help.canvasHolder"),
                            Component.translatable("canvas.help.canvasHolder.desc").withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
                } else if (inSidesToggle(mouseX, mouseY)) {
                    guiGraphics.renderTooltip(font, Component.translatable("canvas.help.toggleSides"), mouseX, mouseY);
                }
            }
        } else {
            drawSigning(guiGraphics);
        }
    }

    private void renderCursor(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (isCarryingColor && carriedColor != null) {
            carriedColor.setGLColor();
            guiGraphics.blit(PALETTE_TEXTURES, mouseX - BRUSH_SPRITE_SIZE / 2, mouseY - BRUSH_SPRITE_SIZE / 2, BRUSH_SPRITE_X + BRUSH_SPRITE_SIZE, BRUSH_SPRITE_Y, DROP_SPRITE_WIDTH, BRUSH_SPRITE_SIZE);

        } else if (isCarryingWater) {
            WATER_COLOR.setGLColor();
            guiGraphics.blit(PALETTE_TEXTURES, mouseX - BRUSH_SPRITE_SIZE / 2, mouseY - BRUSH_SPRITE_SIZE / 2, BRUSH_SPRITE_X + BRUSH_SPRITE_SIZE, BRUSH_SPRITE_Y, DROP_SPRITE_WIDTH, BRUSH_SPRITE_SIZE);
        } else if (isPickingColor) {
            drawOutline(guiGraphics, mouseX, mouseY, 0);
            PaletteUtil.Color.WHITE.setGLColor();
            guiGraphics.blit(PALETTE_TEXTURES, mouseX, mouseY - COLOR_PICKER_SIZE, COLOR_PICKER_SPRITE_X, COLOR_PICKER_SPRITE_Y, COLOR_PICKER_SIZE, COLOR_PICKER_SIZE);
        } else {
            drawOutline(guiGraphics, mouseX, mouseY, brushSize);

            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            guiGraphics.fill(mouseX, mouseY, mouseX + 3, mouseY + 3, currentColor.rgbVal());

            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            int trueBrushY = BRUSH_SPRITE_Y - BRUSH_SPRITE_SIZE * brushSize;
            guiGraphics.blit(PALETTE_TEXTURES, mouseX, mouseY, BRUSH_SPRITE_X, trueBrushY, BRUSH_SPRITE_SIZE, BRUSH_SPRITE_SIZE);
        }
    }

    private void drawOutline(GuiGraphics guiGraphics, int mouseX, int mouseY, int brushSize) {
        // The outline traces the brush stamp, so it follows the cursor onto the sides too.
        if (!inPaintable(mouseX, mouseY)) {
            return;
        }
        boolean corner = BRUSH_CORNER_ANCHOR[brushSize];
        int anchorCol = brushAnchor(mouseX, (int) canvasX, corner);
        int anchorRow = brushAnchor(mouseY, (int) canvasY, corner);
        Set<Long> cells = BRUSH_CELLS.get(brushSize);
        int s = canvasPixelScale;
        for (int[] offset : BRUSH_OFFSETS[brushSize]) {
            int dx = offset[0];
            int dy = offset[1];
            int x = (anchorCol + dx) * s + (int) canvasX;
            int y = (anchorRow + dy) * s + (int) canvasY;
            // Each open side gets a line one pixel outside the cell, reaching the corner pixel unless that is inside the brush
            if (!cells.contains(cellKey(dx - 1, dy))) {
                guiGraphics.fill(x - 1, y - outlineReach(cells, dx - 1, dy - 1), x, y + s + outlineReach(cells, dx - 1, dy + 1), OUTLINE_COLOR);
            }
            if (!cells.contains(cellKey(dx + 1, dy))) {
                guiGraphics.fill(x + s, y - outlineReach(cells, dx + 1, dy - 1), x + s + 1, y + s + outlineReach(cells, dx + 1, dy + 1), OUTLINE_COLOR);
            }
            if (!cells.contains(cellKey(dx, dy - 1))) {
                guiGraphics.fill(x - outlineReach(cells, dx - 1, dy - 1), y - 1, x + s + outlineReach(cells, dx + 1, dy - 1), y, OUTLINE_COLOR);
            }
            if (!cells.contains(cellKey(dx, dy + 1))) {
                guiGraphics.fill(x - outlineReach(cells, dx - 1, dy + 1), y + s, x + s + outlineReach(cells, dx + 1, dy + 1), y + s + 1, OUTLINE_COLOR);
            }
        }
    }

    private static long cellKey(int dx, int dy) {
        return ((long) dx << 32) | (dy & 0xFFFFFFFFL);
    }

    private static int outlineReach(Set<Long> cells, int dx, int dy) {
        return cells.contains(cellKey(dx, dy)) ? 0 : 1;
    }

    private void drawSigning(GuiGraphics guiGraphics) {
        int i = (int) canvasX;
        int j = (int) canvasY;

        guiGraphics.fill(i + 10, j + 10, i + SIGNING_PANEL_WIDTH, j + 150, 0xFFEEEEEE);
        String s = this.canvasTitle;

        if (!this.isSigned) {
            if (this.updateCount / 6 % 2 == 0) {
                s = s + ChatFormatting.BLACK + "_";
            } else {
                s = s + ChatFormatting.GRAY + "_";
            }
        }
        String s1 = I18n.get("canvas.editTitle");
        int k = this.font.width(s1);
        guiGraphics.drawString(this.font, s1, (int) (i + 26 + (116 - k) / 2.0f), (j + 16 + 16), 0, false);
        int l = this.font.width(s);
        guiGraphics.drawString(this.font, s, (int) (i + 26 + (116 - l) / 2.0f), j + 48, 0, false);
        String s2 = I18n.get("canvas.byAuthor", this.editingPlayer.getName().getString());
        int i1 = this.font.width(s2);
        guiGraphics.drawString(this.font, ChatFormatting.DARK_GRAY + s2, (int) (i + 26 + (116 - i1) / 2.0f), j + 48 + 10, 0, false);
        guiGraphics.drawWordWrap(this.font, Component.translatable("canvas.finalizeWarning"), i + 26, j + 80, 116, 0);
    }

    private void playBrushSound() {
        brushSound = new BrushSound();
        playSound(brushSound);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.gettingSigned) {
            switch (Integer.valueOf(keyCode)) {
                case Integer k when k == GLFW_KEY_BACKSPACE && !this.canvasTitle.isEmpty() -> {
                    this.canvasTitle = this.canvasTitle.substring(0, this.canvasTitle.length() - 1);
                    this.updateButtons();
                }
                case Integer k when k == GLFW_KEY_ENTER && !this.canvasTitle.isEmpty() -> {
                    canvasDirty = true;
                    this.isSigned = true;
                    if (this.minecraft != null) {
                        this.minecraft.setScreen(null);
                    }
                }
                default -> {
                    // Do nothing
                }
            }
            return true;
        }
        PaintControl control = PaintControl.forKey(keyCode, scanCode, modifiers);
        if (control == null) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        switch (control) {
            case UNDO -> restoreSnapshot(undoStack, redoStack);
            case REDO, REDO_ALT -> restoreSnapshot(redoStack, undoStack);
            case COLOR_PICKER -> {
                if (paletteComplete && !isCarryingWater && !isCarryingColor) {
                    setPickingColor();
                    playSound(SoundEvents.COLOR_PICKER);
                }
            }
            case CYCLE_BRUSH_SIZE -> brushSize = (brushSize + 1) % BRUSH_LEVEL_COUNT;
            case CYCLE_OPACITY -> brushOpacitySetting = (brushOpacitySetting + 1) % BRUSH_LEVEL_COUNT;
            case BRUSH_SIZE_1, BRUSH_SIZE_2, BRUSH_SIZE_3, BRUSH_SIZE_4 ->
                    brushSize = PaintControl.BRUSH_SIZES.indexOf(control);
            // Opacity settings run from opaque to faint
            case OPACITY_25, OPACITY_50, OPACITY_75, OPACITY_100 ->
                    brushOpacitySetting = BRUSH_LEVEL_COUNT - 1 - PaintControl.OPACITIES.indexOf(control);
        }
        return true;
    }

    private Snapshot snapshot() {
        return new Snapshot(pixels.clone(), sidePixels != null ? sidePixels.clone() : CanvasSides.defaultPixels(canvasType, glass));
    }

    private static void pushBounded(Deque<Snapshot> stack, Snapshot snapshot) {
        if (stack.size() >= MAX_UNDO_LENGTH) {
            stack.removeLast();
        }
        stack.push(snapshot);
    }

    // Brings back the latest snapshot of one stack and saves the current canvas on the other, so undo and redo mirror each other
    private void restoreSnapshot(Deque<Snapshot> from, Deque<Snapshot> to) {
        // A held click still owns the top undo step, which its release drops if the click painted nothing
        if (undoStarted || from.isEmpty()) {
            return;
        }
        pushBounded(to, snapshot());
        Snapshot snapshot = from.pop();
        pixels = snapshot.pixels();
        sidePixels = snapshot.sidePixels();
        canvasDirty = true;
        canvasTexture.markDirty();
        if (holder != null) {
            updateCanvas(false);
        }
    }

    private static boolean isAllowedChatCharacter(char var0) {
        return var0 != 167 && var0 >= ' ' && var0 != 127;
    }

    @Override
    public boolean charTyped(char typedChar, int something) {
        super.charTyped(typedChar, something);

        if (!this.isSigned) {
            if (this.gettingSigned && this.canvasTitle.length() < MAX_TITLE_LENGTH && isAllowedChatCharacter(typedChar)) {
                this.canvasTitle = this.canvasTitle + typedChar;
                this.updateButtons();
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double posX, double posY, double scrollX, double scrollY) {
        int mouseX = (int) Math.floor(posX);
        int mouseY = (int) Math.floor(posY);
        if (!gettingSigned && scrollY != 0.d) {
            if (inBrushOpacityMeter(mouseX, mouseY)) {
                final int maxBrushOpacity = BRUSH_LEVEL_COUNT - 1;
                brushOpacitySetting += scrollY < 0 ? 1 : -1;
                if (brushOpacitySetting > maxBrushOpacity) brushOpacitySetting = 0;
                else if (brushOpacitySetting < 0) brushOpacitySetting = maxBrushOpacity;
                return true;
            } else {
                final int maxBrushSize = BRUSH_LEVEL_COUNT - 1;
                brushSize += scrollY > 0 ? 1 : -1;
                if (brushSize > maxBrushSize) brushSize = 0;
                else if (brushSize < 0) brushSize = maxBrushSize;
                return true;
            }
        }
        return super.mouseScrolled(posX, posY, scrollX, scrollY);
    }

    // Mouse button 0: left, 1: right
    @Override
    public boolean mouseClicked(double posX, double posY, int mouseButton) {
        if (gettingSigned) {
            return super.superMouseClicked(posX, posY, mouseButton);
        }

        // A press on a button is the button's alone, so it must not begin an undo step, stroke or drag; the controls screen also takes its release
        if (getChildAt(posX, posY).isPresent()) {
            return super.superMouseClicked(posX, posY, mouseButton);
        }

        int mouseX = (int) Math.floor(posX);
        int mouseY = (int) Math.floor(posY);

        undoStarted = true;
        touchedCanvas = false;
        pushBounded(undoStack, snapshot());

        if (inSidesToggle(mouseX, mouseY)) {
            toggleSides();
            return superMouseClicked(mouseX, mouseY, mouseButton);
        }

        if (inPaintable(mouseX, mouseY)) {
            if (isPickingColor) {
                Integer color = cellColorAt(mouseX, mouseY);
                if (color != null) {
                    carriedColor = new PaletteUtil.Color(color);
                    setCarryingColor();
                    playSound(SoundEvents.COLOR_PICKER_SUCK);
                }
            } else {
                paintAt(mouseX, mouseY, mouseButton);
                playBrushSound();
            }
            return superMouseClicked(mouseX, mouseY, mouseButton);
        }

        if (inBrushMeter(mouseX, mouseY)) {
            int selectedSize = 3 - (mouseY - brushMeterY) / BRUSH_SPRITE_SIZE;
            if (selectedSize <= 3 && selectedSize >= 0) {
                brushSize = selectedSize;
            }
            return superMouseClicked(mouseX, mouseY, mouseButton);
        }
        if (inBrushOpacityMeter(mouseX, mouseY)) {
            int relativeY = mouseY - brushOpacityMeterY;
            int selectedOpacity = relativeY / (BRUSH_OPACITY_SPRITE_SIZE + 1);
            if (selectedOpacity >= 0 && selectedOpacity <= 3) {
                brushOpacitySetting = selectedOpacity;
            }
            return superMouseClicked(mouseX, mouseY, mouseButton);
        }
        if (inCanvasHolder(mouseX, mouseY)) {
            isCarryingCanvas = true;
        }
        return super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    // 1.21.1 hands a click to every widget under it, so one covered by the canvas, holder, meters or palette must not take it
    @Override
    protected boolean superMouseClicked(double posX, double posY, int mouseButton) {
        return getChildAt(posX, posY).isPresent() && super.superMouseClicked(posX, posY, mouseButton);
    }

    // The canvas, its holder and frame toggle, the meters and the palette are drawn over the buttons, so a button only takes presses beside them
    @Override
    public Optional<GuiEventListener> getChildAt(double mouseX, double mouseY) {
        int x = (int) Math.floor(mouseX);
        int y = (int) Math.floor(mouseY);
        if (!gettingSigned && (inPaintable(x, y) || inCanvasHolder(x, y) || inSidesToggle(x, y) || inBrushMeter(x, y)
                || inBrushOpacityMeter(x, y) || paletteClick(x, y))) {
            return Optional.empty();
        }
        return super.getChildAt(mouseX, mouseY);
    }

    @Override
    public boolean mouseReleased(double posX, double posY, int mouseButton) {
        isCarryingCanvas = false;
        if (gettingSigned) {
            return super.superMouseReleased(posX, posY, mouseButton);
        }
        draggedPoints.clear();

        if (undoStarted) {
            undoStarted = false;
            if (!touchedCanvas) {
                undoStack.removeFirst();
            }
        }

        if (brushSound != null) {
            brushSound.stopSound();
        }

        if (holder != null) {
            updateCanvas(false);
        }

        return super.mouseReleased(posX, posY, mouseButton);
    }

    @Override
    public boolean mouseDragged(double posX, double posY, int mouseButton, double deltaX, double deltaY) {
        if (gettingSigned) {
            return super.superMouseDragged(posX, posY, mouseButton, deltaX, deltaY);
        }
        // Only a press on the editor paints, not one held over from a button or from the controls screen
        if (undoStarted && !isCarryingColor && !isCarryingWater && !isPickingColor && !isCarryingPalette && !isCarryingCanvas) {
            int mouseX = (int) Math.floor(posX);
            int mouseY = (int) Math.floor(posY);
            if (inPaintable(mouseX, mouseY)) {
                paintAt(mouseX, mouseY, mouseButton);
            }

            if (brushSound != null) {
                brushSound.refreshFade();
            }
        } else if (isCarryingCanvas) {
            updateCanvasPos(deltaX, deltaY);
            return super.superMouseDragged(posX, posY, mouseButton, deltaX, deltaY);
        } else if (isCarryingPalette) {
            boolean ret = super.mouseDragged(posX, posY, mouseButton, deltaX, deltaY);
            updatePalettePos(deltaX, deltaY);
            return ret;
        }
        return super.mouseDragged(posX, posY, mouseButton, deltaX, deltaY);
    }

    private void updateCanvasPos(double deltaX, double deltaY) {
        canvasX += deltaX;
        canvasY += deltaY;

        int margin = sideMargin();
        brushMeterX = (int) canvasX + canvasWidth + 2 + margin;
        // Beside the canvas middle, but never up into the opacity meter beside a short canvas
        brushMeterY = (int) canvasY + Math.max(canvasHeight / 2 + 30, BRUSH_OPACITY_SPRITE_SIZE * 4 + 6);

        brushOpacityMeterX = (int) canvasX + canvasWidth + 2 + margin;
        brushOpacityMeterY = (int) canvasY;

        sidesToggleX = (int) (canvasX + canvasWidth * 0.25) - SIDES_TOGGLE_SIZE - 3;
        sidesToggleY = (int) canvasY - SIDES_TOGGLE_SIZE - 1 - margin;

        int typeIndex = canvasType.toByte();
        CANVAS_XS[typeIndex] = canvasX;
        CANVAS_YS[typeIndex] = canvasY;
    }

    private void updatePalettePos(double deltaX, double deltaY) {
        paletteX += deltaX;
        paletteY += deltaY;

        int typeIndex = canvasType.toByte();
        PALETTE_XS[typeIndex] = paletteX;
        PALETTE_YS[typeIndex] = paletteY;
    }

    // Uses the whole-pixel origin the canvas is drawn at, which a drag can leave between pixels
    private boolean inCanvas(int x, int y) {
        int left = (int) canvasX;
        int top = (int) canvasY;
        return x >= left && x < left + canvasWidth && y >= top && y < top + canvasHeight;
    }

    private boolean inCanvasHolder(int x, int y) {
        int margin = sideMargin();
        return x < canvasX + canvasWidth * 0.75 && x >= canvasX + canvasWidth * 0.25 && y < canvasY - margin && y >= canvasY - CANVAS_HOLDER_HEIGHT - margin;
    }

    private boolean inSidesToggle(int x, int y) {
        return x >= sidesToggleX && x < sidesToggleX + SIDES_TOGGLE_SIZE && y >= sidesToggleY && y < sidesToggleY + SIDES_TOGGLE_SIZE;
    }

    private void drawSidesToggle(GuiGraphics guiGraphics) {
        int x = sidesToggleX;
        int y = sidesToggleY;
        int s = SIDES_TOGGLE_SIZE;
        guiGraphics.fill(x - 1, y - 1, x + s + 1, y + s + 1, 0xFF000000);
        guiGraphics.fill(x, y, x + s, y + s, sidesActive ? 0xFF6699FF : 0xFFB0B0B0);
        int edge = sidesActive ? 0xFFFFFFFF : 0xFF808080;
        guiGraphics.fill(x + 1, y + 1, x + s - 1, y + 2, edge);
        guiGraphics.fill(x + 1, y + s - 2, x + s - 1, y + s - 1, edge);
        guiGraphics.fill(x + 1, y + 2, x + 2, y + s - 2, edge);
        guiGraphics.fill(x + s - 2, y + 2, x + s - 1, y + s - 2, edge);
    }

    private void toggleSides() {
        sidesActive = !sidesActive;
        if (sidesActive) {
            ensureSidePixels();
        }
        canvasDirty = true;
        canvasTexture.markDirty();
        updateCanvasPos(0, 0);
        playSound(SoundEvents.MIX, 0.5f);
        if (holder != null) {
            updateCanvas(false);
        }
    }

    private boolean inBrushMeter(int x, int y) {
        return x < brushMeterX + BRUSH_SPRITE_SIZE && x >= brushMeterX && y < brushMeterY + BRUSH_SPRITE_SIZE * 4 && y >= brushMeterY;
    }

    private boolean inBrushOpacityMeter(int x, int y) {
        return x < brushOpacityMeterX + BRUSH_OPACITY_SPRITE_SIZE && x >= brushOpacityMeterX && y < brushOpacityMeterY + BRUSH_OPACITY_SPRITE_SIZE * 4 + 3 && y >= brushOpacityMeterY;
    }

    @Override
    public void removed() {
        // The controls screen opened over the editor needs the cursor back
        glfwSetInputMode(minecraft.getWindow().getWindow(), GLFW_CURSOR, GLFW_CURSOR_NORMAL);
        if (controlsOpen) {
            return;
        }
        canvasTexture.close();
        updateCanvas(true);
    }

    private void updateCanvas(boolean closing) {
        int[] sideData = sidePixels == null ? new int[0] : sidePixels;
        if (closing) {
            if (canvasDirty) {
                version++;
                int holderId = holder == null ? -1 : holder.getId();
                PacketDistributor.sendToServer(new CanvasUpdatePacket(pixels, isSigned, canvasTitle, canvasId, version, holderId, customColors, canvasType, sidesActive, sideData));
            } else {
                if (holder != null) {
                    PacketDistributor.sendToServer(new EaselLeftPacket(holder.getId()));
                }
                if (paletteDirty) {
                    PaletteUpdatePacket pack = new PaletteUpdatePacket(customColors);
                    PacketDistributor.sendToServer(pack);
                }
            }
        } else {
            if (canvasDirty) {
                if (timeSinceLastUpdate < MINI_UPDATE_INTERVAL_TICKS) {
                    skippedUpdate = true;
                } else {
                    version++;
                    if (holder != null) {
                        PacketDistributor.sendToServer(new CanvasMiniUpdatePacket(pixels, canvasId, version, holder.getId(), canvasType, sidesActive, sideData));
                    }
                    canvasDirty = false;
                    timeSinceLastUpdate = 0;
                }
            }
        }
    }

    public static class ToggleHelpButton extends Button {
        protected final ResourceLocation resourceLocation;
        protected final int xTexStart;
        protected final int yTexStart;
        protected final int yDiffText;
        protected final int texWidth;
        protected final int texHeight;

        public ToggleHelpButton(int x, int y, int width, int height, int xTexStart, int yTexStart, int yDiffText, ResourceLocation texture, int texWidth, int texHeight, OnPress onClick) {
            super(x, y, width, height, Component.empty(), onClick, DEFAULT_NARRATION);
            this.texWidth = texWidth;
            this.texHeight = texHeight;
            this.xTexStart = xTexStart;
            this.yTexStart = yTexStart;
            this.yDiffText = yDiffText;
            this.resourceLocation = texture;
        }

        protected void postRender() {
            GlStateManager._enableDepthTest();
        }

        @Override
        public void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
            RenderSystem.setShaderTexture(0, this.resourceLocation);
            GlStateManager._disableDepthTest();
            int yTexStartNew = this.yTexStart;
            if (this.isHovered) {
                yTexStartNew += this.yDiffText;
            }
            int xTexStartNew = this.xTexStart + (showHelp ? 0 : this.width);
            guiGraphics.blit(resourceLocation, this.getX(), this.getY(), xTexStartNew, yTexStartNew, this.width, this.height, this.texWidth, this.texHeight);
            postRender();
        }
    }

    /**
     * Opens the controls screen: a square button showing a keypad of two rows of keys over a space bar, as the music GUIs do
     */
    static final class ControlsButton extends Button {
        static final int SIZE = 20;
        private static final int ICON_SIZE = 8;

        ControlsButton(int x, int y, OnPress onPress) {
            super(x, y, SIZE, SIZE, Component.translatable("canvas.controls.title"), onPress, DEFAULT_NARRATION);
            setTooltip(Tooltip.create(getMessage()));
        }

        // Draws the icon where vanilla draws the label, over the button sprite
        @Override
        public void renderString(GuiGraphics guiGraphics, Font font, int color) {
            int x = getX() + (width - ICON_SIZE) / 2;
            int y = getY() + (height - ICON_SIZE) / 2;
            for (int row = 0; row < 2; row++) {
                for (int key = 0; key < 3; key++) {
                    int keyX = x + key * 3;
                    int keyY = y + row * 3;
                    guiGraphics.fill(keyX, keyY, keyX + 2, keyY + 2, color);
                }
            }
            guiGraphics.fill(x + 1, y + ICON_SIZE - 2, x + ICON_SIZE - 1, y + ICON_SIZE, color);
        }
    }
}

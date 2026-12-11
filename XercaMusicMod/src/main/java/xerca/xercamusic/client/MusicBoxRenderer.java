package xerca.xercamusic.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import xerca.xercamusic.common.block.BlockMusicBox;
import xerca.xercamusic.common.tile_entity.TileEntityMusicBox;

public class MusicBoxRenderer implements BlockEntityRenderer<TileEntityMusicBox> {
    private static final float SPRITE_SCALE = 0.5f;
    private static final float SPRITE_DEPTH_SCALE = 0.01f;
    private static final float SPRITE_FACE_OFFSET = 0.01f;
    // Name tags are lifted by another 0.5 above their anchor, so the label floats just above the block
    private static final Vec3 LABEL_ANCHOR = new Vec3(0.5, 0.9, 0.5);
    private static final double MAX_LABEL_DISTANCE_SQ = 4096.0;
    private static final float LABEL_SCALE = 0.025f;
    private static final int SEE_THROUGH_LABEL_COLOR = 0x80FFFFFF;
    private static final int MIN_LABEL_LIGHT = 2;
    private final ItemRenderer itemRenderer;
    private final Font font;

    public MusicBoxRenderer(BlockEntityRendererProvider.Context context) {
        this.itemRenderer = context.getItemRenderer();
        this.font = context.getFont();
    }

    @Override
    public void render(TileEntityMusicBox musicBox, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        Level level = musicBox.getLevel();
        BlockPos pos = musicBox.getBlockPos();
        Direction front = musicBox.getBlockState().getValue(BlockMusicBox.FACING).getOpposite();

        ItemStack instrumentStack = musicBox.getInstrument() != null ? musicBox.getInstrumentStack() : ItemStack.EMPTY;
        if (!instrumentStack.isEmpty()) {
            poseStack.pushPose();
            poseStack.translate(0.5f, 0.5f, 0.5f);
            poseStack.mulPose(Axis.YP.rotationDegrees(-front.toYRot()));
            poseStack.translate(0.0f, 0.0f, 0.5f + SPRITE_FACE_OFFSET);
            // Flatten the inventory icon onto the front panel
            poseStack.scale(SPRITE_SCALE, SPRITE_SCALE, SPRITE_DEPTH_SCALE);
            itemRenderer.renderStatic(instrumentStack, ItemDisplayContext.GUI, lightAt(level, pos.relative(front), packedLight),
                    OverlayTexture.NO_OVERLAY, poseStack, bufferSource, level, 0);
            poseStack.popPose();
        }

        Direction face = lookedAtFace(pos);
        if (face == null) {
            return;
        }
        Component label = null;
        ItemStack sheetStack = musicBox.getSheetStack();
        if (face == Direction.UP && !sheetStack.isEmpty()) {
            label = sheetStack.getItem().getName(sheetStack);
        } else if (face == front && !instrumentStack.isEmpty()) {
            label = instrumentStack.getHoverName();
        }
        if (label != null) {
            renderLabel(label, poseStack, bufferSource, lightAt(level, pos.relative(face), packedLight), pos);
        }
    }

    private static @Nullable Direction lookedAtFace(BlockPos pos) {
        if (Minecraft.renderNames() && Minecraft.getInstance().hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) {
            return hit.getDirection();
        }
        return null;
    }

    private static int lightAt(@Nullable Level level, BlockPos pos, int fallback) {
        return level != null ? LevelRenderer.getLightColor(level, pos) : fallback;
    }

    // Drawn like an entity name tag, which shows through blocks
    private void renderLabel(Component label, PoseStack poseStack, MultiBufferSource bufferSource, int light, BlockPos pos) {
        Minecraft minecraft = Minecraft.getInstance();
        Vec3 cameraPosition = minecraft.gameRenderer.getMainCamera().getPosition();
        if (cameraPosition.distanceToSqr(Vec3.atCenterOf(pos)) > MAX_LABEL_DISTANCE_SQ) {
            return;
        }
        poseStack.pushPose();
        poseStack.translate(LABEL_ANCHOR.x, LABEL_ANCHOR.y + 0.5, LABEL_ANCHOR.z);
        poseStack.mulPose(minecraft.getEntityRenderDispatcher().cameraOrientation());
        poseStack.scale(LABEL_SCALE, -LABEL_SCALE, LABEL_SCALE);
        Matrix4f pose = poseStack.last().pose();
        int background = (int) (minecraft.options.getBackgroundOpacity(0.25f) * 255.0f) << 24;
        int halfWidth = font.width(label) / 2;
        float x = -halfWidth;
        font.drawInBatch(label, x, 0, SEE_THROUGH_LABEL_COLOR, false, pose, bufferSource, Font.DisplayMode.SEE_THROUGH, background, light);
        // A minimum light keeps the label readable in the dark
        int labelLight = LightTexture.pack(Math.max(LightTexture.block(light), MIN_LABEL_LIGHT), Math.max(LightTexture.sky(light), MIN_LABEL_LIGHT));
        font.drawInBatch(label, x, 0, -1, false, pose, bufferSource, Font.DisplayMode.NORMAL, 0, labelLight);
        poseStack.popPose();
    }
}

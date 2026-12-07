package xerca.xercamusic.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.block.BlockMusicBox;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.tile_entity.TileEntityMusicBox;

public class MusicBoxRenderer implements BlockEntityRenderer<TileEntityMusicBox, MusicBoxRenderer.MusicBoxRenderState> {
    private static final float SPRITE_SCALE = 0.5f;
    private static final float SPRITE_DEPTH_SCALE = 0.01f;
    private static final float SPRITE_FACE_OFFSET = 0.01f;
    // Name tag rendering lifts the anchor by another 0.5, so the label floats just above the block
    private static final Vec3 LABEL_ANCHOR = new Vec3(0.5, 0.9, 0.5);
    private final ItemModelResolver itemModelResolver;

    public MusicBoxRenderer(BlockEntityRendererProvider.Context context) {
        this.itemModelResolver = context.itemModelResolver();
    }

    @Override
    public MusicBoxRenderState createRenderState() {
        return new MusicBoxRenderState();
    }

    @Override
    public void extractRenderState(TileEntityMusicBox musicBox, MusicBoxRenderState state, float partialTick, Vec3 cameraPosition,
                                   ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(musicBox, state, partialTick, cameraPosition, breakProgress);
        Level level = musicBox.getLevel();
        BlockPos pos = musicBox.getBlockPos();
        state.front = state.blockState.getValue(BlockMusicBox.FACING).getOpposite();

        IItemInstrument instrument = musicBox.getInstrument();
        ItemStack instrumentStack = instrument != null ? new ItemStack((Item) instrument) : ItemStack.EMPTY;
        itemModelResolver.updateForTopItem(state.instrument, instrumentStack, ItemDisplayContext.GUI, level, null, 0);
        state.frontLight = lightAt(level, pos.relative(state.front), state.lightCoords);

        state.label = null;
        Direction face = lookedAtFace(pos);
        if (face == null) {
            return;
        }
        ItemStack sheetStack = musicBox.getSheetStack();
        if (face == Direction.UP && !sheetStack.isEmpty()) {
            state.label = sheetStack.getItem().getName(sheetStack);
        } else if (face == state.front && !instrumentStack.isEmpty()) {
            state.label = instrumentStack.getHoverName();
        }
        state.labelLight = lightAt(level, pos.relative(face), state.lightCoords);
        state.distanceToCameraSq = cameraPosition.distanceToSqr(Vec3.atCenterOf(pos));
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

    @Override
    public void submit(MusicBoxRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState cameraState) {
        if (!state.instrument.isEmpty()) {
            poseStack.pushPose();
            poseStack.translate(0.5f, 0.5f, 0.5f);
            poseStack.mulPose(Axis.YP.rotationDegrees(-state.front.toYRot()));
            poseStack.translate(0.0f, 0.0f, 0.5f + SPRITE_FACE_OFFSET);
            // Flatten the inventory icon onto the front panel
            poseStack.scale(SPRITE_SCALE, SPRITE_SCALE, SPRITE_DEPTH_SCALE);
            state.instrument.submit(poseStack, collector, state.frontLight, OverlayTexture.NO_OVERLAY, 0);
            poseStack.popPose();
        }
        if (state.label != null) {
            collector.submitNameTag(poseStack, LABEL_ANCHOR, 0, state.label, true, state.labelLight, state.distanceToCameraSq, cameraState);
        }
    }

    public static class MusicBoxRenderState extends BlockEntityRenderState {
        final ItemStackRenderState instrument = new ItemStackRenderState();
        Direction front = Direction.SOUTH;
        int frontLight;
        @Nullable Component label;
        int labelLight;
        double distanceToCameraSq;
    }
}

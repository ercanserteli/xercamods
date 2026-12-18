package xerca.xercapaint.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import xerca.xercapaint.common.CanvasType;
import xerca.xercapaint.common.entity.EntityEasel;
import xerca.xercapaint.common.item.ItemCanvas;

public class EaselCanvasLayer extends RenderLayer<EntityEasel, EaselModel> {
    public EaselCanvasLayer(RenderLayerParent<EntityEasel, EaselModel> layerParent) {
        super(layerParent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource bufferSource, int i, EntityEasel entity, float v, float v1, float v2, float v3, float v4, float v5) {
        ItemStack itemstack = entity.getItem();
        if (itemstack.getItem() instanceof ItemCanvas itemCanvas) {
            poseStack.pushPose();

            CanvasType canvasType = itemCanvas.getCanvasType();
            boolean small = canvasType == CanvasType.SMALL;
            float scale = small ? 1.5f : 2f;
            poseStack.scale(scale, scale, scale);
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
            poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
            poseStack.mulPose(Axis.XP.rotationDegrees(-15.0F));
            if (small) {
                poseStack.translate(-0.5, -1.17, -0.5);
            } else {
                // Centered horizontally and resting on the bottom bar that EaselModel places
                int width = itemCanvas.getWidth();
                float itemWidth = 2 * width * CanvasItemRenderer.itemScale(width, itemCanvas.getHeight());
                poseStack.translate(itemWidth / 2 - 0.75f, Mth.lerp(EaselModel.squareness(canvasType), -0.915f, -1.015f), -0.5f);
            }

            ClientStuff.requireCanvasItemRenderer().renderByItem(itemstack, ItemDisplayContext.FIXED, poseStack, bufferSource, i, 0);

            poseStack.popPose();
        }
    }
}

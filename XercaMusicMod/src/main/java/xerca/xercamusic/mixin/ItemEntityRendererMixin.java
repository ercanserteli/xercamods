package xerca.xercamusic.mixin;

import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import xerca.xercamusic.client.PlacedInstrumentModel;

@SuppressWarnings("unused")
@Mixin(ItemEntityRenderer.class)
public abstract class ItemEntityRendererMixin {
    // A dropped instrument hovers and spreads its stack by the block model it is drawn with
    @ModifyVariable(method = "render(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("STORE"))
    private BakedModel xercamusic$groundModel(BakedModel model, ItemEntity entity) {
        return PlacedInstrumentModel.select(model, entity.getItem(), ItemDisplayContext.GROUND);
    }
}

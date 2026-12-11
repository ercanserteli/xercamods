package xerca.xercamusic.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import xerca.xercamusic.common.item.Items;

public final class PlacedInstrumentModel {
    private PlacedInstrumentModel() {
    }

    // Placeable instruments show their icon in menus and hands, and their block model on the ground, in item frames and when worn
    public static BakedModel select(BakedModel model, ItemStack stack, ItemDisplayContext displayContext) {
        boolean placedContext = switch (displayContext) {
            case GROUND, FIXED, HEAD, NONE -> true;
            default -> false;
        };
        if (!placedContext || !(stack.getItem() instanceof BlockItem blockItem) || !(stack.is(Items.PIANO) || stack.is(Items.ORGAN)
                || stack.is(Items.HARPSICHORD) || stack.is(Items.CELESTA) || stack.is(Items.STEELPAN))) {
            return model;
        }
        // The south-facing state is the unrotated block model
        BlockState state = blockItem.getBlock().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH);
        return Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
    }
}

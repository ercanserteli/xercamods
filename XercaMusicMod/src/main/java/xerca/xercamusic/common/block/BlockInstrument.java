package xerca.xercamusic.common.block;


import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import xerca.xercamusic.client.ModClient;
import xerca.xercamusic.common.entity.EntityMusicSpirit;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.ItemMusicSheet;

import java.util.List;

import static xerca.xercamusic.common.Mod.onlyRunOnClient;

public abstract class BlockInstrument extends Block {
    protected BlockInstrument(Properties properties) {
        super(properties);
    }

    public abstract IItemInstrument getItemInstrument();

    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (new Vec3(pos.getX() + 0.5, pos.getY() - 0.5, pos.getZ() + 0.5).distanceTo(player.position()) > 4) {
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        ItemStack handStack = player.getItemInHand(hand);
        if (handStack.getItem() instanceof ItemMusicSheet) {
            playMusic(level, player, pos, true);
            return ItemInteractionResult.SUCCESS;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (new Vec3(pos.getX() + 0.5, pos.getY() - 0.5, pos.getZ() + 0.5).distanceTo(player.position()) > 4) {
            return InteractionResult.PASS;
        }
        // The main hand is tried first and lands here, so a sheet held in the other hand would never be played
        if (player.getOffhandItem().getItem() instanceof ItemMusicSheet) {
            playMusic(level, player, pos, true);
            return InteractionResult.SUCCESS;
        }
        if (level.isClientSide) {
            onlyRunOnClient(() -> () -> ModClient.showInstrumentGui(getItemInstrument(), pos));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public void playMusic(Level worldIn, Player playerIn, BlockPos pos, boolean canStop) {
        // Reaches as far as a block performance may be from the player, so a second use stops it rather than starting another
        List<EntityMusicSpirit> musicSpirits = worldIn.getEntitiesOfClass(EntityMusicSpirit.class, playerIn.getBoundingBox().inflate(EntityMusicSpirit.MAX_BLOCK_PLAY_DISTANCE), entity -> playerIn.equals(entity.getBody()));
        if (musicSpirits.isEmpty()) {
            worldIn.addFreshEntity(new EntityMusicSpirit(worldIn, playerIn, pos, getItemInstrument()));
        } else if (canStop) {
            musicSpirits.forEach(spirit -> spirit.setPlaying(false));
        }
    }
}

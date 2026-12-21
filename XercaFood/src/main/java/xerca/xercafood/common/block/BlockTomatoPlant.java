package xerca.xercafood.common.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import xerca.xercafood.common.item.Items;

public class BlockTomatoPlant extends CropBlock implements BonemealableBlock {
    public static final IntegerProperty TOMATO_AGE = BlockStateProperties.AGE_3;
    private static final VoxelShape[] SHAPE = {box(0.0D, 0.0D, 0.0D, 16.0D, 7.0D, 16.0D), box(0.0D, 0.0D, 0.0D, 16.0D, 12.0D, 16.0D), box(0.0D, 0.0D, 0.0D, 16.0D, 15.0D, 16.0D), box(0.0D, 0.0D, 0.0D, 16.0D, 16.0D, 16.0D)};


    BlockTomatoPlant() {
        super(BlockBehaviour.Properties.of().setId(xerca.xercafood.common.Mod.blockKey("block_tomato_plant")).sound(BlockSoundSets.GRASS).strength(0.0f).randomTicks().noCollision());
    }

    @Override
    protected ItemLike getBaseSeedId() {
        return Items.TOMATO_SEEDS;
    }

    @Override
    public IntegerProperty getAgeProperty() {
        return TOMATO_AGE;
    }

    @Override
    public int getMaxAge() {
        return 3;
    }

    @Override
    public void tick(BlockState state, ServerLevel worldIn, BlockPos pos, RandomSource rand) {
        if (rand.nextInt(3) != 0) {
            super.tick(state, worldIn, pos, rand);
        }
    }

    @Override
    protected int getBonemealAgeIncrease(Level worldIn) {
        return super.getBonemealAgeIncrease(worldIn) / 3;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(TOMATO_AGE);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter worldIn, BlockPos pos, CollisionContext context) {
        return SHAPE[state.getValue(TOMATO_AGE)];
    }
}

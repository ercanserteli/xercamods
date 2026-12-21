package xerca.xercamusic.common.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;

public class BlockHarpsichord extends BlockInstrument {
    public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;
    // Case and raised lid stepped along the bentside, indexed by FACING 3D data value - 2 (north, south, west, east)
    private static final VoxelShape[] SHAPES = {
            Shapes.or(
                    box(1.0D, 0.0D, 1.0D, 15.0D, 10.0D, 9.0D),
                    box(2.0D, 10.0D, 6.0D, 15.0D, 16.0D, 9.0D),
                    box(5.0D, 0.0D, 9.0D, 15.0D, 15.0D, 11.0D),
                    box(7.0D, 0.0D, 11.0D, 15.0D, 14.0D, 13.0D),
                    box(9.0D, 0.0D, 13.0D, 15.0D, 13.0D, 15.0D)),
            Shapes.or(
                    box(1.0D, 0.0D, 7.0D, 15.0D, 10.0D, 15.0D),
                    box(1.0D, 10.0D, 7.0D, 14.0D, 16.0D, 10.0D),
                    box(1.0D, 0.0D, 5.0D, 11.0D, 15.0D, 7.0D),
                    box(1.0D, 0.0D, 3.0D, 9.0D, 14.0D, 5.0D),
                    box(1.0D, 0.0D, 1.0D, 7.0D, 13.0D, 3.0D)),
            Shapes.or(
                    box(1.0D, 0.0D, 1.0D, 9.0D, 10.0D, 15.0D),
                    box(6.0D, 10.0D, 1.0D, 9.0D, 16.0D, 14.0D),
                    box(9.0D, 0.0D, 1.0D, 11.0D, 15.0D, 11.0D),
                    box(11.0D, 0.0D, 1.0D, 13.0D, 14.0D, 9.0D),
                    box(13.0D, 0.0D, 1.0D, 15.0D, 13.0D, 7.0D)),
            Shapes.or(
                    box(7.0D, 0.0D, 1.0D, 15.0D, 10.0D, 15.0D),
                    box(7.0D, 10.0D, 2.0D, 10.0D, 16.0D, 15.0D),
                    box(5.0D, 0.0D, 5.0D, 7.0D, 15.0D, 15.0D),
                    box(3.0D, 0.0D, 7.0D, 5.0D, 14.0D, 15.0D),
                    box(1.0D, 0.0D, 9.0D, 3.0D, 13.0D, 15.0D)),
    };

    public BlockHarpsichord(Properties properties) {
        super(properties.mapColor(MapColor.WOOD).ignitedByLava().instrument(NoteBlockInstrument.BASS).strength(2.f, 6.f).sound(BlockSoundSets.WOOD).noOcclusion());
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter worldIn, BlockPos pos, CollisionContext context) {
        return SHAPES[Math.max(0, state.getValue(FACING).get3DDataValue() - 2)];
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rot) {
        return state.setValue(FACING, rot.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirrorIn) {
        return state.rotate(mirrorIn.getRotation(state.getValue(FACING)));
    }

    @Override
    public IItemInstrument getItemInstrument() {
        return (IItemInstrument) Items.HARPSICHORD;
    }
}

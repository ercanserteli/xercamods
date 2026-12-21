package xerca.xercamusic.common.block;

import com.mojang.math.OctahedralGroup;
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

import java.util.Map;

public class BlockSteelpan extends BlockInstrument {
    public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;

    // The stand and a stepped pan as the model draws them facing south, rotated per facing like the blockstate.
    private static final Map<Direction, VoxelShape> SHAPES = Shapes.rotateHorizontal(Shapes.or(
            box(0.0D, 0.0D, 2.0D, 2.0D, 2.0D, 14.0D),
            box(14.0D, 0.0D, 2.0D, 16.0D, 2.0D, 14.0D),
            box(0.0D, 2.0D, 7.0D, 2.0D, 14.0D, 9.0D),
            box(14.0D, 2.0D, 7.0D, 16.0D, 14.0D, 9.0D),
            box(2.0D, 3.0D, 7.0D, 14.0D, 5.0D, 9.0D),
            box(2.0D, 12.0D, 2.0D, 14.0D, 17.5D, 6.0D),
            box(2.0D, 10.5D, 6.0D, 14.0D, 16.5D, 10.0D),
            box(2.0D, 9.0D, 10.0D, 14.0D, 15.0D, 15.0D)
    ), OctahedralGroup.BLOCK_ROT_Y_180);

    public BlockSteelpan(Properties properties) {
        super(properties
                .mapColor(MapColor.METAL)
                .instrument(NoteBlockInstrument.IRON_XYLOPHONE)
                .strength(2.0f, 6.0f)
                .sound(BlockSoundSets.METAL)
                .noOcclusion());

        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public IItemInstrument getItemInstrument() {
        return (IItemInstrument) Items.STEELPAN;
    }
}

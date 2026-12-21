package xerca.xercablocks.block;

import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;

public class BlockTerracottaTileStairs extends StairBlock {
    public BlockTerracottaTileStairs(BlockState baseState, DyeColor color, Properties properties) {
        super(baseState, properties.mapColor(MapColor.DYE_TO_DEFAULT_COLOR.pick(color)).instrument(NoteBlockInstrument.BASEDRUM).strength(1.5f).sound(BlockSoundSets.STONE));
    }
}

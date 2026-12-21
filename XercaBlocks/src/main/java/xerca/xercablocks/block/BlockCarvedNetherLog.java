package xerca.xercablocks.block;

import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;

public class BlockCarvedNetherLog extends BlockCarvedLog {
    public BlockCarvedNetherLog(Properties properties) {
        super(properties
                .sound(BlockSoundSets.STEM)
                .mapColor(MapColor.NETHER)
                .instrument(NoteBlockInstrument.BASEDRUM)
                .strength(2.0F));
    }
}

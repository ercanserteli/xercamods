package xerca.xercamusic.common.block;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import xerca.xercamusic.common.Mod;


public class Blocks {
    public static final Block BLOCK_METRONOME = new BlockMetronome(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).ignitedByLava().instrument(NoteBlockInstrument.BASS).strength(2.f, 6.f).sound(SoundType.WOOD));
    public static final Block MUSIC_BOX = new BlockMusicBox(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).ignitedByLava().instrument(NoteBlockInstrument.BASS).strength(2.f, 6.f).sound(SoundType.WOOD).isRedstoneConductor((blockState, blockGetter, blockPos) -> false));
    public static final Block PIANO = new BlockPiano();
    public static final Block DRUM_KIT = new BlockDrums();
    public static final Block STEELPAN = new BlockSteelpan();
    public static final Block ORGAN = new BlockOrgan();
    public static final Block HARPSICHORD = new BlockHarpsichord();
    public static final Block CELESTA = new BlockCelesta();

    private Blocks() {
    }

    public static void registerBlocks() {
        Registry.register(BuiltInRegistries.BLOCK, Mod.id("block_metronome"), BLOCK_METRONOME);
        Registry.register(BuiltInRegistries.BLOCK, Mod.id("music_box"), MUSIC_BOX);
        Registry.register(BuiltInRegistries.BLOCK, Mod.id("piano"), PIANO);
        Registry.register(BuiltInRegistries.BLOCK, Mod.id("drum_kit"), DRUM_KIT);
        Registry.register(BuiltInRegistries.BLOCK, Mod.id("steelpan"), STEELPAN);
        Registry.register(BuiltInRegistries.BLOCK, Mod.id("organ"), ORGAN);
        Registry.register(BuiltInRegistries.BLOCK, Mod.id("harpsichord"), HARPSICHORD);
        Registry.register(BuiltInRegistries.BLOCK, Mod.id("celesta"), CELESTA);
    }
}

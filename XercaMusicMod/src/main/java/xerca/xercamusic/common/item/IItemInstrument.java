package xerca.xercamusic.common.item;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;
import xerca.xercamusic.common.entity.EntityMusicSpirit;

import java.util.List;
import java.util.Objects;

public interface IItemInstrument {
    int MIN_NOTE = 21;
    int TOTAL_NOTES = 96;
    int MAX_NOTE = MIN_NOTE + TOTAL_NOTES - 1;

    static int idToNote(int id) {
        return id + MIN_NOTE;
    }

    static int noteToId(int note) {
        return note - MIN_NOTE;
    }

    static void playMusic(Level worldIn, Player playerIn, boolean canStop) {
        // Reaches a placed instrument's performance too, so the two never play at once
        List<EntityMusicSpirit> musicSpirits = worldIn.getEntitiesOfClass(EntityMusicSpirit.class, playerIn.getBoundingBox().inflate(EntityMusicSpirit.MAX_BLOCK_PLAY_DISTANCE), entity -> Objects.equals(playerIn, entity.getBody()));
        if (musicSpirits.isEmpty()) {
            worldIn.addFreshEntity(new EntityMusicSpirit(worldIn, playerIn, (IItemInstrument) playerIn.getMainHandItem().getItem()));
        } else if (canStop) {
            musicSpirits.forEach(spirit -> spirit.setPlaying(false));
        }
    }

    int getMinOctave();

    int getMaxOctave();

    int getInstrumentId();

    void setSounds(List<Pair<Integer, SoundEvent>> sounds);

    @Nullable
    InsSound getSound(int note);

    record InsSound(SoundEvent sound, float pitch) {
    }

    record Pair<F, S>(F first, S second) {
        public static <F, S> Pair<F, S> of(F first, S second) {
            return new Pair<>(first, second);
        }
    }

}

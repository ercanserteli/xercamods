package xerca.xercamusic.common;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.IItemInstrument.Pair;
import xerca.xercamusic.common.item.Items;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SoundEvents {
    private static final Map<ResourceLocation, SoundEvent> TO_REGISTER = new LinkedHashMap<>();

    public static final SoundEvent TICK = createSoundEvent("tick");
    public static final SoundEvent METRONOME_SET = createSoundEvent("metronome_set");
    public static final SoundEvent OPEN_SCROLL = createSoundEvent("open_scroll");
    public static final SoundEvent CLOSE_SCROLL = createSoundEvent("close_scroll");

    // Instrument sounds
    public static final List<Pair<Integer, SoundEvent>> cymbals = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> drum_kits = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> guitars = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> lyres = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> drums = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> flutes = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> banjos = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> saxophones = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> gods = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> harp_mcs = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> sansulas = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> tubular_bells = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> violins = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> xylophones = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> cellos = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> pianos = new ArrayList<>(48);
    public static final List<Pair<Integer, SoundEvent>> oboes = new ArrayList<>(21);
    public static final List<Pair<Integer, SoundEvent>> redstone_guitars = new ArrayList<>(11);
    public static final List<Pair<Integer, SoundEvent>> french_horns = new ArrayList<>(11);
    public static final List<Pair<Integer, SoundEvent>> bass_guitars = new ArrayList<>(8);
    public static final List<Pair<Integer, SoundEvent>> trumpets = new ArrayList<>(7);
    public static final List<Pair<Integer, SoundEvent>> redstone_pianos = new ArrayList<>(13);
    public static final List<Pair<Integer, SoundEvent>> organs = new ArrayList<>(11);
    public static final List<Pair<Integer, SoundEvent>> harpsichords = new ArrayList<>(11);
    public static final List<Pair<Integer, SoundEvent>> steelpans = new ArrayList<>(11);
    public static final List<Pair<Integer, SoundEvent>> cuicas = new ArrayList<>(11);
    public static final List<Pair<Integer, SoundEvent>> accordions = new ArrayList<>(11);
    public static final List<Pair<Integer, SoundEvent>> tenor_saxophones = new ArrayList<>(11);
    public static final List<Pair<Integer, SoundEvent>> vibraphones = new ArrayList<>(16);
    public static final List<Pair<Integer, SoundEvent>> small_music_boxes = new ArrayList<>(16);
    public static final List<Pair<Integer, SoundEvent>> kotos = new ArrayList<>(8);
    public static final List<Pair<Integer, SoundEvent>> taikos = new ArrayList<>(16);
    public static final List<Pair<Integer, SoundEvent>> harps = new ArrayList<>(10);
    public static final List<Pair<Integer, SoundEvent>> shakuhachis = new ArrayList<>(4);
    public static final List<Pair<Integer, SoundEvent>> shamisens = new ArrayList<>(7);
    public static final List<Pair<Integer, SoundEvent>> tin_whistles = new ArrayList<>(5);
    public static final List<Pair<Integer, SoundEvent>> lutes = new ArrayList<>(7);
    public static final List<Pair<Integer, SoundEvent>> bongos = new ArrayList<>(36);
    public static final List<Pair<Integer, SoundEvent>> timpanis = new ArrayList<>(25);
    public static final List<Pair<Integer, SoundEvent>> glockenspiels = new ArrayList<>(7);
    public static final List<Pair<Integer, SoundEvent>> marimbas = new ArrayList<>(10);
    public static final List<Pair<Integer, SoundEvent>> celestas = new ArrayList<>(11);
    public static final List<Pair<Integer, SoundEvent>> harmonicas = new ArrayList<>(9);
    public static final List<Pair<Integer, SoundEvent>> low_whistles = new ArrayList<>(5);

    private static final String NAME_GUITAR = "guitar";
    private static final String NAME_DRUM_KIT = "drum_kit";
    private static final String NAME_LYRE = "lyre";
    private static final String NAME_BANJO = "banjo";
    private static final String NAME_DRUM = "drum";
    private static final String NAME_CYMBAL = "cymbal";
    private static final String NAME_XYLOPHONE = "xylophone";
    private static final String NAME_SANSULA = "sansula";
    private static final String NAME_TUBULAR_BELL = "tubular_bell";
    private static final String NAME_CELLO = "cello";
    private static final String NAME_VOICE_OF_GOD = "god";
    private static final String NAME_VIOLIN = "violin";
    private static final String NAME_FLUTE = "flute";
    private static final String NAME_SAXOPHONE = "saxophone";
    private static final String NAME_PIANO = "piano";
    private static final String NAME_OBOE = "oboe";
    private static final String NAME_REDSTONE_GUITAR = "redstone_guitar";
    private static final String NAME_FRENCH_HORN = "french_horn";
    private static final String NAME_BASS_GUITAR = "bass_guitar";
    private static final String NAME_HARP_MC = "harp_mc";
    private static final String NAME_REDSTONE_PIANO = "redstone_piano";
    private static final String NAME_TRUMPET = "trumpet";
    private static final String NAME_ORGAN = "organ";
    private static final String NAME_HARPSICHORD = "harpsichord";
    private static final String NAME_STEELPAN = "steelpan";
    private static final String NAME_CUICA = "cuica";
    private static final String NAME_ACCORDION = "accordion";
    private static final String NAME_TENOR_SAXOPHONE = "tenor_saxophone";
    private static final String NAME_VIBRAPHONE = "vibraphone";
    private static final String NAME_SMALL_MUSIC_BOX = "small_music_box";
    private static final String NAME_KOTO = "koto";
    private static final String NAME_TAIKO = "taiko";
    private static final String NAME_HARP = "harp";
    private static final String NAME_SHAKUHACHI = "shakuhachi";
    private static final String NAME_SHAMISEN = "shamisen";
    private static final String NAME_TIN_WHISTLE = "tin_whistle";
    private static final String NAME_LUTE = "lute";
    private static final String NAME_BONGOS = "bongos";
    private static final String NAME_TIMPANI = "timpani";
    private static final String NAME_GLOCKENSPIEL = "glockenspiel";
    private static final String NAME_MARIMBA = "marimba";
    private static final String NAME_CELESTA = "celesta";
    private static final String NAME_HARMONICA = "harmonica";
    private static final String NAME_LOW_WHISTLE = "low_whistle";

    private SoundEvents() {
    }

    private static SoundEvent createSoundEvent(String soundName) {
        final ResourceLocation soundID = Mod.id(soundName);
        final SoundEvent soundEvent = SoundEvent.createVariableRangeEvent(soundID);
        TO_REGISTER.put(soundID, soundEvent);
        return soundEvent;
    }

    private static void addSound(List<Pair<Integer, SoundEvent>> array, String insName, int note) {
        array.add(Pair.of(note, createSoundEvent(insName + note)));
    }

    private static void addRange(List<Pair<Integer, SoundEvent>> array, String insName, int start, int end) {
        addRange(array, insName, start, end, 1);
    }

    private static void addRange(List<Pair<Integer, SoundEvent>> array, String insName, int start, int end, int step) {
        for (int i = start; i <= end; i += step) {
            addSound(array, insName, i);
        }
    }

    public static void registerSoundEvents(RegisterEvent.RegisterHelper<SoundEvent> helper) {
        registerInstrumentSounds();
        TO_REGISTER.forEach(helper::register);
    }

    private static void registerInstrumentSounds() {
        cymbals.clear();
        drum_kits.clear();
        french_horns.clear();
        guitars.clear();
        drums.clear();
        redstone_guitars.clear();
        lyres.clear();
        flutes.clear();
        banjos.clear();
        saxophones.clear();
        gods.clear();
        oboes.clear();
        harp_mcs.clear();
        sansulas.clear();
        tubular_bells.clear();
        violins.clear();
        bass_guitars.clear();
        xylophones.clear();
        cellos.clear();
        pianos.clear();
        trumpets.clear();
        redstone_pianos.clear();
        organs.clear();
        harpsichords.clear();
        steelpans.clear();
        cuicas.clear();
        accordions.clear();
        tenor_saxophones.clear();
        vibraphones.clear();
        small_music_boxes.clear();
        kotos.clear();
        taikos.clear();
        harps.clear();
        shakuhachis.clear();
        shamisens.clear();
        tin_whistles.clear();
        lutes.clear();
        bongos.clear();
        timpanis.clear();
        glockenspiels.clear();
        marimbas.clear();
        celestas.clear();
        harmonicas.clear();
        low_whistles.clear();

        // ranges
        addRange(drum_kits, NAME_DRUM_KIT, 21, 116);
        addRange(harp_mcs, NAME_HARP_MC, 27, 111, 6);
        addRange(bongos, NAME_BONGOS, 45, 80);

        addFixed(guitars, NAME_GUITAR,
                24, 28, 34, 40, 48, 54, 55, 59, 65, 72, 78, 84, 90, 96, 102);

        addFixed(lyres, NAME_LYRE,
                33, 39, 45, 51, 57, 63, 69, 75, 81, 87, 93);

        addFixed(gods, NAME_VOICE_OF_GOD,
                27, 33, 39, 45, 51, 57, 63, 69, 75, 81, 87);

        addFixed(banjos, NAME_BANJO,
                27, 33, 39, 45, 51, 57, 63, 69, 75, 81);

        addFixed(drums, NAME_DRUM,
                33, 39, 43, 50, 55, 58, 63, 69, 75, 81);

        addFixed(cymbals, NAME_CYMBAL,
                27, 33, 39, 45, 51, 57, 63, 69, 75, 81);

        addFixed(xylophones, NAME_XYLOPHONE,
                27, 33, 39, 45, 51, 57, 63, 69, 75, 81, 87);

        addFixed(sansulas, NAME_SANSULA,
                33, 39, 45, 51, 57, 63, 69, 75, 81, 87);

        addFixed(tubular_bells, NAME_TUBULAR_BELL,
                33, 39, 45, 51, 57, 63, 69, 75, 81);

        addFixed(cellos, NAME_CELLO,
                25, 31, 37, 43, 49, 52, 55, 58, 61, 64, 67, 70, 73, 76, 79, 82, 85, 88, 91, 94, 97, 100);

        addFixed(violins, NAME_VIOLIN,
                37, 43, 49, 55, 58, 61, 64, 67, 70, 73, 76, 79, 82, 85, 88, 91);

        addFixed(flutes, NAME_FLUTE,
                35, 41, 51, 61, 63, 65, 68, 73, 76, 78, 80, 85, 88, 90, 100);

        addFixed(saxophones, NAME_SAXOPHONE,
                24, 30, 36, 38, 41, 45, 48, 50, 53, 57, 60, 65, 72, 78);

        addFixed(pianos, NAME_PIANO,
                27, 36, 40, 45, 56, 61, 66, 70, 73, 77, 82, 86, 90, 95, 103, 109);

        addFixed(oboes, NAME_OBOE,
                23, 29, 35, 37, 39, 40, 42, 44, 46, 48, 50, 52, 54, 55, 57, 59, 60, 62, 64, 65, 71);

        addFixed(redstone_guitars, NAME_REDSTONE_GUITAR,
                27, 33, 39, 45, 51, 57, 63, 69, 75, 81, 87);

        addFixed(french_horns, NAME_FRENCH_HORN,
                27, 33, 39, 45, 51, 57, 63, 69, 75, 81, 87);

        addFixed(bass_guitars, NAME_BASS_GUITAR,
                33, 39, 45, 51, 57, 63, 69, 75);

        addFixed(trumpets, NAME_TRUMPET, 48, 54, 60, 66, 72, 78, 84);

        addFixed(redstone_pianos, NAME_REDSTONE_PIANO,
                24, 30, 36, 42, 48, 54, 60, 66, 72, 78, 84, 90, 96);

        addFixed(organs, NAME_ORGAN,
                36, 42, 48, 54, 60, 66, 72, 78, 84, 90, 96);

        addFixed(harpsichords, NAME_HARPSICHORD,
                30, 36, 42, 48, 54, 60, 66, 72, 78, 84);

        addFixed(steelpans, NAME_STEELPAN,
                42, 48, 54, 60, 66, 72, 78, 84, 90);

        addFixed(cuicas, NAME_CUICA,
                36, 42, 48, 54, 60, 66, 72, 78, 84, 90);

        addFixed(accordions, NAME_ACCORDION,
                30, 36, 42, 48, 54, 60, 66, 72, 78, 84, 90);

        addFixed(tenor_saxophones, NAME_TENOR_SAXOPHONE,
                24, 30, 36, 42, 48, 54, 60, 66, 72, 78);

        addFixed(vibraphones, NAME_VIBRAPHONE,
                53, 59, 65, 71, 77, 83, 89);

        addFixed(small_music_boxes, NAME_SMALL_MUSIC_BOX,
                24, 30, 36, 42, 48, 54, 60, 66, 72, 78, 84, 90, 96, 102, 108, 114);

        addFixed(kotos, NAME_KOTO,
                48, 54, 60, 66, 72, 78, 84, 86);

        addFixed(taikos, NAME_TAIKO,
                24, 30, 36, 42, 48, 54, 60, 66, 72, 78, 84, 90, 96, 102, 108, 114);

        addFixed(harps, NAME_HARP,
                36, 42, 48, 54, 60, 66, 72, 78, 84, 90);

        addFixed(shakuhachis, NAME_SHAKUHACHI,
                55, 61, 67, 73);

        addFixed(shamisens, NAME_SHAMISEN,
                55, 61, 67, 73, 79, 85, 91);

        addFixed(tin_whistles, NAME_TIN_WHISTLE,
                62, 68, 74, 80, 86);

        addFixed(lutes, NAME_LUTE,
                38, 44, 50, 56, 62, 68, 74);

        addFixed(timpanis, NAME_TIMPANI,
                45, 46, 48, 50, 52, 54, 56, 58, 60, 62, 64, 66, 68,
                69, 70, 72, 74, 76, 78, 80, 82, 84, 86, 88, 90);

        addFixed(glockenspiels, NAME_GLOCKENSPIEL,
                48, 54, 60, 66, 72, 78, 84);

        addFixed(marimbas, NAME_MARIMBA,
                41, 47, 53, 59, 65, 71, 77, 83, 89, 95);

        addFixed(celestas, NAME_CELESTA,
                36, 42, 48, 54, 60, 66, 72, 78, 84, 90, 96);

        addFixed(harmonicas, NAME_HARMONICA,
                59, 65, 71, 77, 83, 89, 95, 101, 107);

        addFixed(low_whistles, NAME_LOW_WHISTLE,
                74, 80, 86, 92, 98);

        // Instrument SoundEvent setting
        ((IItemInstrument) Items.CYMBAL).setSounds(cymbals);
        ((IItemInstrument) Items.DRUM_KIT).setSounds(drum_kits);
        ((IItemInstrument) Items.GUITAR).setSounds(guitars);
        ((IItemInstrument) Items.LYRE).setSounds(lyres);
        ((IItemInstrument) Items.DRUM).setSounds(drums);
        ((IItemInstrument) Items.FLUTE).setSounds(flutes);
        ((IItemInstrument) Items.BANJO).setSounds(banjos);
        ((IItemInstrument) Items.SAXOPHONE).setSounds(saxophones);
        ((IItemInstrument) Items.GOD).setSounds(gods);
        ((IItemInstrument) Items.SANSULA).setSounds(sansulas);
        ((IItemInstrument) Items.TUBULAR_BELL).setSounds(tubular_bells);
        ((IItemInstrument) Items.VIOLIN).setSounds(violins);
        ((IItemInstrument) Items.XYLOPHONE).setSounds(xylophones);
        ((IItemInstrument) Items.CELLO).setSounds(cellos);
        ((IItemInstrument) Items.PIANO).setSounds(pianos);
        ((IItemInstrument) Items.OBOE).setSounds(oboes);
        ((IItemInstrument) Items.REDSTONE_GUITAR).setSounds(redstone_guitars);
        ((IItemInstrument) Items.FRENCH_HORN).setSounds(french_horns);
        ((IItemInstrument) Items.BASS_GUITAR).setSounds(bass_guitars);
        ((IItemInstrument) Items.TRUMPET).setSounds(trumpets);
        ((IItemInstrument) Items.REDSTONE_PIANO).setSounds(redstone_pianos);
        ((IItemInstrument) Items.ORGAN).setSounds(organs);
        ((IItemInstrument) Items.HARPSICHORD).setSounds(harpsichords);
        ((IItemInstrument) Items.STEELPAN).setSounds(steelpans);
        ((IItemInstrument) Items.CUICA).setSounds(cuicas);
        ((IItemInstrument) Items.ACCORDION).setSounds(accordions);
        ((IItemInstrument) Items.TENOR_SAXOPHONE).setSounds(tenor_saxophones);
        ((IItemInstrument) Items.VIBRAPHONE).setSounds(vibraphones);
        ((IItemInstrument) Items.SMALL_MUSIC_BOX).setSounds(small_music_boxes);
        ((IItemInstrument) Items.KOTO).setSounds(kotos);
        ((IItemInstrument) Items.TAIKO).setSounds(taikos);
        ((IItemInstrument) Items.HARP).setSounds(harps);
        ((IItemInstrument) Items.SHAKUHACHI).setSounds(shakuhachis);
        ((IItemInstrument) Items.SHAMISEN).setSounds(shamisens);
        ((IItemInstrument) Items.TIN_WHISTLE).setSounds(tin_whistles);
        ((IItemInstrument) Items.LUTE).setSounds(lutes);
        ((IItemInstrument) Items.BONGOS).setSounds(bongos);
        ((IItemInstrument) Items.TIMPANI).setSounds(timpanis);
        ((IItemInstrument) Items.GLOCKENSPIEL).setSounds(glockenspiels);
        ((IItemInstrument) Items.MARIMBA).setSounds(marimbas);
        ((IItemInstrument) Items.CELESTA).setSounds(celestas);
        ((IItemInstrument) Items.HARMONICA).setSounds(harmonicas);
        ((IItemInstrument) Items.LOW_WHISTLE).setSounds(low_whistles);

        ((IItemInstrument) Items.HARP_MC).setSounds(harp_mcs);
    }

    private static void addFixed(List<Pair<Integer, SoundEvent>> target, String instrumentName, int... notes) {
        for (int note : notes) {
            addSound(target, instrumentName, note);
        }
    }
}

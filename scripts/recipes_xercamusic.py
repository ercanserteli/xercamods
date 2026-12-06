from recipe_generator import *


recipes = [
    ShapedRecipe(['www', 'wew', 'wrw'], {'id': 'xercamusic:music_box'}, {'e': {'item': 'minecraft:gold_ingot'}, 'r': {'item': 'minecraft:redstone'}, 'w': {'tag': 'minecraft:planks'}}, {'tag': 'minecraft:planks'}, ""),

    ShapedRecipe([' s ', 'pip', ' p '], {'id': 'xercamusic:cello'}, {'p': {'item': 'minecraft:dark_oak_planks'}, 's': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:string'}}, {'item': 'minecraft:dark_oak_planks'}, ""),
    ShapedRecipe([' g ', 'gig', ' g '], {'id': 'xercamusic:cymbal'}, {'g': {'item': 'minecraft:gold_nugget'}, 'i': {'item': 'minecraft:iron_nugget'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe([' s ', 'pip', ' p '], {'id': 'xercamusic:banjo'}, {'p': {'item': 'minecraft:acacia_planks'}, 's': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:string'}}, {'item': 'minecraft:acacia_planks'}, ""),
    ShapedRecipe([' p ', 'plp', ' p '], {'id': 'xercamusic:drum'}, {'p': {'item': 'minecraft:oak_planks'}, 'l': {'item': 'minecraft:leather'}}, {'item': 'minecraft:oak_planks'}, ""),
    ShapedRecipe(['c c', 'ddd'], {'id': 'xercamusic:drum_kit'}, {'c': {'item': 'xercamusic:cymbal'}, 'd': {'item': 'xercamusic:drum'}}, {'item': 'xercamusic:drum'}, ""),
    ShapedRecipe(['sss'], {'id': 'xercamusic:flute'}, {'s': {'item': 'minecraft:stick'}}, {'item': 'minecraft:stick'}, ""),
    ShapedRecipe([' s ', 'pip', ' p '], {'id': 'xercamusic:guitar'}, {'p': {'item': 'minecraft:oak_planks'}, 's': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:string'}}, {'item': 'minecraft:oak_planks'}, ""),
    ShapedRecipe(['sis', ' s '], {'id': 'xercamusic:lyre'}, {'s': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:string'}}, {'item': 'minecraft:stick'}, ""),
    ShapedRecipe(['iii', 'ppp'], {'id': 'xercamusic:sansula'}, {'i': {'item': 'minecraft:iron_nugget'}, 'p': {'tag': 'minecraft:planks'}}, {'item': 'minecraft:iron_nugget'}, ""),
    ShapedRecipe(['  g', 'g g', ' g '], {'id': 'xercamusic:saxophone'}, {'g': {'item': 'minecraft:gold_nugget'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe(['  g', 'gg ', 'gg '], {'id': 'xercamusic:trumpet'}, {'g': {'item': 'minecraft:gold_nugget'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe(['sss', 'g g'], {'id': 'xercamusic:tubular_bell'}, {'s': {'item': 'minecraft:stick'}, 'g': {'item': 'minecraft:gold_nugget'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe([' s ', 'pip', ' p '], {'id': 'xercamusic:violin'}, {'p': {'item': 'minecraft:spruce_planks'}, 's': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:string'}}, {'item': 'minecraft:spruce_planks'}, ""),
    ShapedRecipe(['sss', 'ppp'], {'id': 'xercamusic:xylophone'}, {'s': {'item': 'minecraft:stick'}, 'p': {'tag': 'minecraft:planks'}}, {'tag': 'minecraft:planks'}, ""),
    ShapedRecipe(['ppp', 'sis', 'ppp'], {'id': 'xercamusic:piano'}, {'s': {'item': 'minecraft:string'}, 'i': {'item': 'minecraft:iron_nugget'}, 'p': {'tag': 'minecraft:planks'}}, {'tag': 'minecraft:planks'}, ""),
    ShapedRecipe(['ppp', 'srs', 'ppp'], {'id': 'xercamusic:redstone_piano'}, {'s': {'item': 'minecraft:string'}, 'r': {'item': 'minecraft:redstone'}, 'p': {'tag': 'minecraft:planks'}}, {'item': 'minecraft:redstone'}, ""),
    ShapedRecipe(['ppp', 'sgs', 'ppp'], {'id': 'xercamusic:organ'}, {'s': {'item': 'minecraft:string'}, 'g': {'item': 'minecraft:gold_nugget'}, 'p': {'tag': 'minecraft:planks'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe([' s ', 'pip', 'rpr'], {'id': 'xercamusic:redstone_guitar'}, {'p': {'item': 'minecraft:oak_planks'}, 's': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:string'}, 'r': {'item': 'minecraft:redstone'}}, {'item': 'minecraft:redstone'}, ""),
    ShapedRecipe([' s ', 'pip', 'rpr'], {'id': 'xercamusic:bass_guitar'}, {'p': {'item': 'minecraft:spruce_planks'}, 's': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:string'}, 'r': {'item': 'minecraft:redstone'}}, {'item': 'minecraft:redstone'}, ""),
    ShapedRecipe(['iii', 'sss'], {'id': 'xercamusic:oboe'}, {'s': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:iron_nugget'}}, {'item': 'minecraft:stick'}, ""),
    ShapedRecipe(['  g', 'ggg', 'gg '], {'id': 'xercamusic:french_horn'}, {'g': {'item': 'minecraft:gold_nugget'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe(['ppp', 'sss', 'ppp'], {'id': 'xercamusic:harpsichord'}, {'s': {'item': 'minecraft:string'}, 'p': {'tag': 'minecraft:planks'}}, {'item': 'minecraft:string'}, ""),
    ShapedRecipe(['sis', 's s'], {'id': 'xercamusic:steelpan'}, {'s': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:iron_ingot'}}, {'item': 'minecraft:iron_ingot'}, ""),
    ShapedRecipe([' i ', 'ili', ' i '], {'id': 'xercamusic:cuica'}, {'i': {'item': 'minecraft:iron_nugget'}, 'l': {'item': 'minecraft:leather'}}, {'item': 'minecraft:leather'}, ""),
    ShapedRecipe(['plp', 'plp'], {'id': 'xercamusic:accordion'}, {'p': {'tag': 'minecraft:planks'}, 'l': {'item': 'minecraft:leather'}}, {'item': 'minecraft:leather'}, ""),
    ShapedRecipe(['  g', 'g g', 'gg '], {'id': 'xercamusic:tenor_saxophone'}, {'g': {'item': 'minecraft:gold_nugget'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe(['sss', 'ggg', 'iri'], {'id': 'xercamusic:vibraphone'}, {'s': {'item': 'minecraft:stick'}, 'g': {'item': 'minecraft:gold_nugget'}, 'i': {'item': 'minecraft:iron_nugget'}, 'r': {'item': 'minecraft:redstone'}}, {'item': 'minecraft:redstone'}, ""),
    ShapedRecipe([' p ', 'pgp', ' r '], {'id': 'xercamusic:small_music_box'}, {'p': {'tag': 'minecraft:planks'}, 'g': {'item': 'minecraft:gold_nugget'}, 'r': {'item': 'minecraft:redstone'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe(['sss', 'ppp'], {'id': 'xercamusic:koto'}, {'s': {'item': 'minecraft:string'}, 'p': {'item': 'minecraft:cherry_planks'}}, {'item': 'minecraft:cherry_planks'}, ""),
    ShapedRecipe([' p ', 'plp', ' p '], {'id': 'xercamusic:taiko'}, {'p': {'item': 'minecraft:dark_oak_planks'}, 'l': {'item': 'minecraft:leather'}}, {'item': 'minecraft:dark_oak_planks'}, ""),
    ShapedRecipe(['pss', 'pss', 'pss'], {'id': 'xercamusic:harp'}, {'p': {'tag': 'minecraft:planks'}, 's': {'item': 'minecraft:string'}}, {'item': 'minecraft:string'}, ""),
    ShapedRecipe(['bbb'], {'id': 'xercamusic:shakuhachi'}, {'b': {'item': 'minecraft:bamboo'}}, {'item': 'minecraft:bamboo'}, ""),
    ShapedRecipe([' s ', 'pip', ' p '], {'id': 'xercamusic:shamisen'}, {'p': {'item': 'minecraft:mangrove_planks'}, 's': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:string'}}, {'item': 'minecraft:mangrove_planks'}, ""),
    ShapedRecipe(['iii'], {'id': 'xercamusic:tin_whistle'}, {'i': {'item': 'minecraft:iron_nugget'}}, {'item': 'minecraft:iron_nugget'}, ""),
    ShapedRecipe([' s ', 'pip', ' p '], {'id': 'xercamusic:lute'}, {'p': {'item': 'minecraft:birch_planks'}, 's': {'item': 'minecraft:stick'}, 'i': {'item': 'minecraft:string'}}, {'item': 'minecraft:birch_planks'}, ""),
    ShapedRecipe([' p ', 'plp', ' p '], {'id': 'xercamusic:bongos'}, {'p': {'item': 'minecraft:jungle_planks'}, 'l': {'item': 'minecraft:leather'}}, {'item': 'minecraft:jungle_planks'}, ""),
    ShapedRecipe(['lll', 'i i', ' i '], {'id': 'xercamusic:timpani'}, {'l': {'item': 'minecraft:leather'}, 'i': {'item': 'minecraft:iron_ingot'}}, {'item': 'minecraft:iron_ingot'}, ""),
    ShapedRecipe(['sss', 'ggg'], {'id': 'xercamusic:glockenspiel'}, {'s': {'item': 'minecraft:stick'}, 'g': {'item': 'minecraft:gold_nugget'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe(['sss', 'ppp', 'iii'], {'id': 'xercamusic:marimba'}, {'s': {'item': 'minecraft:stick'}, 'p': {'tag': 'minecraft:planks'}, 'i': {'item': 'minecraft:iron_nugget'}}, {'item': 'minecraft:iron_nugget'}, ""),
    ShapedRecipe(['ppp', 'iii', 'ppp'], {'id': 'xercamusic:celesta'}, {'p': {'tag': 'minecraft:planks'}, 'i': {'item': 'minecraft:iron_nugget'}}, {'item': 'minecraft:iron_nugget'}, ""),
    ShapedRecipe(['ggg', 'ggg'], {'id': 'xercamusic:harmonica'}, {'g': {'item': 'minecraft:gold_nugget'}}, {'item': 'minecraft:gold_nugget'}, ""),
    ShapedRecipe(['iii'], {'id': 'xercamusic:low_whistle'}, {'i': {'item': 'minecraft:iron_ingot'}}, {'item': 'minecraft:iron_ingot'}, ""),

    ShapelessRecipe([{'item': 'minecraft:note_block'}, {'item': 'minecraft:clock'}], {'id': 'xercamusic:metronome'}, {'item': 'minecraft:note_block'}, ""),
    ShapelessRecipe([{'item': 'minecraft:paper'}, {'item': 'minecraft:ink_sac'}, {'item': 'minecraft:feather'}], {'id': 'xercamusic:music_sheet'}, {'item': 'minecraft:paper'}, ""),

    SpecialRecipe("xercamusic:crafting_special_notecloning", None, ""),
]


clean_recipe_jsons("xercamusic")
generate_recipe_jsons(recipes, "xercamusic")

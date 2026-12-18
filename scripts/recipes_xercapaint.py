from itertools import product

from recipe_generator import *


class NamedShapedRecipe(ShapedRecipe):
    def __init__(self, name, *args, **kwargs):
        super().__init__(*args, **kwargs)
        self.name = name

    def get_name(self):
        return self.name


recipes = [
    ShapedRecipe(['sss', 'sps', 'sss'], {'item': 'xercapaint:item_canvas'}, {'p': {'item': 'minecraft:paper'}, 's': {'item': 'minecraft:stick'}}, {'item': 'minecraft:paper'}, ""),
    ShapedRecipe(['sss', 'sgs', 'sss'], {'item': 'xercapaint:item_canvas_glass'},
                 {'g': {'item': 'minecraft:glass_pane'}, 's': {'item': 'minecraft:stick'}},
                 {'item': 'minecraft:glass_pane'}, ""),

    ShapedRecipe([' s ', ' s ', 's s'], {'item': 'xercapaint:item_easel'}, {'s': {'item': 'minecraft:stick'}}, {'item': 'minecraft:stick'}, ""),
    ShapedRecipe([' b ', 'ppp'], {'item': 'xercapaint:item_palette'},
                 {'b': {'item': 'minecraft:brush'}, 'p': {'tag': 'minecraft:planks'}}, {'item': 'minecraft:brush'}, ""),

    SpecialRecipe("xercapaint:crafting_special_palette_filling", None, ""),
    SpecialRecipe("xercapaint:crafting_special_canvas_cloning", None, ""),
]

# Canvas item id suffix per size in blocks (width, height)
CANVAS_SUFFIXES = {
    (1, 1): '', (2, 1): '_long', (1, 2): '_tall', (2, 2): '_large', (3, 2): '_3x2', (2, 3): '_2x3', (3, 3): '_3x3',
    (4, 2): '_4x2', (2, 4): '_2x4', (4, 3): '_4x3', (3, 4): '_3x4', (4, 4): '_4x4',
}
# Ids the first canvas recipes shipped with, keyed by (size, column widths, row heights)
LEGACY_NAMES = {
    ((2, 1), (1, 1), (1,)): '_long', ((1, 2), (1,), (1, 1)): '_tall', ((2, 2), (1, 1), (1, 1)): '_large',
    ((2, 2), (1, 1), (2,)): '_large_alt', ((2, 2), (2,), (1, 1)): '_large_alt_alt',
}


def canvas_item(size, material):
    return {'item': f'xercapaint:item_canvas{material}{CANVAS_SUFFIXES[size]}'}


def splits(total):
    return [s for n in (1, 2, 3) for s in product(range(1, 5), repeat=n) if sum(s) == total]


# Every canvas from a grid of smaller canvases sized by column widths and row heights, grouped by the canvas it makes
def tiling_recipes(material):
    result = []
    for size in sorted(CANVAS_SUFFIXES, key=lambda s: (s[0] * s[1], s)):
        tilings = {(min(widths, widths[::-1]), heights) for widths in splits(size[0]) for heights in splits(size[1])
                   if
                   len(widths) * len(heights) > 1 and all((w, h) in CANVAS_SUFFIXES for w in widths for h in heights)}
        # Simplest first (one kind of canvas, the smallest ones), which recipe_collage.py shows
        for widths, heights in sorted(tilings,
                                      key=lambda t: (len(set(t[0])) * len(set(t[1])), -len(t[0]) * len(t[1]), t)):
            cells = [[(w, h) for w in widths] for h in heights]
            pieces = list(dict.fromkeys(cell for row in cells for cell in row))
            letters = {pieces[0]: 'c'} if len(pieces) == 1 else {piece: 'abcd'[i] for i, piece in enumerate(pieces)}
            pattern = [''.join(letters[cell] for cell in row) for row in cells]
            key = {letters[piece]: canvas_item(piece, material) for piece in pieces}
            legacy = LEGACY_NAMES.get((size, widths, heights))
            dims = f"_from_w{''.join(map(str, widths))}_h{''.join(map(str, heights))}"
            name = f"item_canvas{material}{legacy if legacy else CANVAS_SUFFIXES[size] + dims}"
            result.append(NamedShapedRecipe(name, pattern, {'item': canvas_item(size, material)['item']}, key,
                                            canvas_item(pieces[0], material), canvas_item(size, material)['item'],
                                            type="xercapaint:crafting_tagless_shaped"))
    return result


# A lone canvas that is not square turns into its rotated size
def rotation_recipes(material):
    return [NamedShapedRecipe(f"item_canvas{material}{CANVAS_SUFFIXES[(h, w)]}_rotated", ['c'],
                              {'item': canvas_item((h, w), material)['item']}, {'c': canvas_item((w, h), material)},
                              canvas_item((w, h), material), canvas_item((h, w), material)['item'],
                              type="xercapaint:crafting_tagless_shaped")
            for (w, h) in CANVAS_SUFFIXES if w != h]


for canvas_material in ['', '_glass']:
    recipes += tiling_recipes(canvas_material) + rotation_recipes(canvas_material)

clean_recipe_jsons("xercapaint")
# generate_recipe_code_from_files("xercapaint")
generate_recipe_jsons(recipes, "xercapaint")

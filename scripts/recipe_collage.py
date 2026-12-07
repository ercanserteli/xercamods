"""Renders a collage of crafting recipes for a list of items into one image.

Usage: python recipe_collage.py [-m MOD] [-c COLUMNS] [-s SCALE] [-o OUT] item [item ...]
Items may be given as "xercamusic:guitar" or bare "guitar"; with no items the whole mod is used.
"""
import argparse
import importlib
import io
import json
import math
import os
import sys
import zipfile

from PIL import Image, ImageDraw, ImageFont

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_DIR = os.path.dirname(SCRIPT_DIR)
LOOM_CACHE = os.path.join(os.path.expanduser("~"), ".gradle", "caches", "fabric-loom")

BACKGROUND = (198, 198, 198)
SLOT_FILL = (139, 139, 139)
SLOT_DARK = (55, 55, 55)
SLOT_LIGHT = (255, 255, 255)
ARROW_COLOR = (139, 139, 139)
TEXT_COLOR = (0, 0, 0)

SLOT = 18
RESULT_SLOT = 26
ARROW_W = 22
ARROW_H = 14
PAD = 2
GAP = 7
CELL_H = 3 * SLOT + 2 * PAD

# Single ingredient recipes are drawn as one input slot plus the block that processes it
RECIPE_DEVICE = {
    "smelting": "minecraft:furnace",
    "blasting": "minecraft:blast_furnace",
    "smoking": "minecraft:smoker",
    "campfire_cooking": "minecraft:campfire",
    "stonecutting": "minecraft:stonecutter",
    "carving": "xercablocks:carving_station",
}
# Preferred recipe when one item has several; the cooking variants collapse to the furnace one
RECIPE_ORDER = ("crafting_shaped", "crafting_shapeless", "smelting", "blasting", "smoking", "campfire_cooking")
DEVICE_GAP = 4

FACE_SHADE = {"up": 1.0, "down": 0.5, "north": 0.8, "south": 0.8, "east": 0.6, "west": 0.6}
COS45 = math.sqrt(0.5)
SIN30 = 0.5
COS30 = math.sqrt(3) / 2
DEFAULT_GUI_YAW = 225

# Corner order per face: uv origin, +u, +u+v, +v
FACE_CORNERS = {
    "up": (4, 5, 6, 7),
    "down": (3, 2, 1, 0),
    "north": (5, 4, 0, 1),
    "south": (7, 6, 2, 3),
    "east": (6, 5, 1, 2),
    "west": (4, 7, 3, 0),
}


def split_id(identifier):
    if ":" in identifier:
        return identifier.split(":", 1)
    return "minecraft", identifier


class Assets:
    """Reads resources from the mod source trees and the vanilla client/server jars."""

    def __init__(self, mod_folders, mc_version, repo_dir=REPO_DIR):
        self.roots = [os.path.join(repo_dir, folder, "src", "main", "resources") for folder in mod_folders]
        version_dir = os.path.join(LOOM_CACHE, mc_version)
        self.jars = []
        for name in ("minecraft-client.jar", "minecraft-extracted_server.jar"):
            path = os.path.join(version_dir, name)
            if os.path.exists(path):
                self.jars.append(zipfile.ZipFile(path))
        if not self.jars:
            raise SystemExit(f"No vanilla jars found in {version_dir}; run a gradle task to populate the loom cache")
        self._cache = {}

    def read(self, path):
        if path in self._cache:
            return self._cache[path]
        data = None
        for root in self.roots:
            candidate = os.path.join(root, path.replace("/", os.sep))
            if os.path.exists(candidate):
                with open(candidate, "rb") as f:
                    data = f.read()
                break
        if data is None:
            for jar in self.jars:
                try:
                    data = jar.read(path)
                    break
                except KeyError:
                    continue
        self._cache[path] = data
        return data

    def read_json(self, path):
        data = self.read(path)
        return json.loads(data) if data is not None else None

    def texture(self, texture_id):
        ns, path = split_id(texture_id)
        data = self.read(f"assets/{ns}/textures/{path}.png")
        if data is None:
            print(f"warning: missing texture {texture_id}")
            return None
        image = Image.open(io.BytesIO(data)).convert("RGBA")
        if image.height > image.width and image.height % image.width == 0:
            image = image.crop((0, 0, image.width, image.width))
        return image

    def lang_name(self, item_id):
        ns, path = split_id(item_id)
        lang = self.read_json(f"assets/{ns}/lang/en_us.json") or {}
        for key in (f"item.{ns}.{path}", f"block.{ns}.{path}"):
            if key in lang:
                return lang[key]
        return path.replace("_", " ").title()

    def resolve_tag(self, tag):
        ns, path = split_id(tag.lstrip("#"))
        tag_json = self.read_json(f"data/{ns}/tags/item/{path}.json")
        if not tag_json:
            return None
        for value in tag_json.get("values", []):
            entry = value if isinstance(value, str) else value.get("id", "")
            resolved = self.resolve_tag(entry) if entry.startswith("#") else entry
            if resolved:
                return resolved
        return None


class ItemRenderer:
    def __init__(self, assets):
        self.assets = assets
        self._cache = {}

    def render(self, item_id, size):
        key = (item_id, size)
        if key not in self._cache:
            self._cache[key] = self._render(item_id, size)
        return self._cache[key]

    def _render(self, item_id, size):
        ns, path = split_id(item_id)
        chest = chest_model(self.assets.read_json(f"assets/{ns}/items/{path}.json"))
        if chest:
            return self._render_elements(chest[0], chest[1], size, 45)
        model_id = self._model_of(item_id)
        if model_id is None:
            print(f"warning: no model found for {item_id}")
            return Image.new("RGBA", (size, size))
        textures, elements, parents, gui_yaw = self._load_model(model_id)
        flat = any(parent.endswith(("item/generated", "item/handheld")) for parent in parents)
        if flat or (elements is None and "layer0" in textures):
            return self._render_flat(textures, size)
        if elements:
            return self._render_elements(textures, elements, size, gui_yaw)
        print(f"warning: unrenderable model {model_id} for {item_id}")
        return Image.new("RGBA", (size, size))

    def _model_of(self, item_id):
        ns, path = split_id(item_id)
        definition = self.assets.read_json(f"assets/{ns}/items/{path}.json")
        if definition:
            found = self._find_model(definition)
            if found:
                return found
        if self.assets.read(f"assets/{ns}/models/item/{path}.json"):
            return f"{ns}:item/{path}"
        blockstate = self.assets.read_json(f"assets/{ns}/blockstates/{path}.json")
        if blockstate:
            for variant in blockstate.get("variants", {}).values():
                entry = variant[0] if isinstance(variant, list) else variant
                return entry["model"]
            for part in blockstate.get("multipart", []):
                entry = part["apply"]
                return (entry[0] if isinstance(entry, list) else entry)["model"]
        if self.assets.read(f"assets/{ns}/models/block/{path}.json"):
            return f"{ns}:block/{path}"
        return None

    def _find_model(self, node):
        if isinstance(node, dict):
            if node.get("type") in ("minecraft:model", "model") and isinstance(node.get("model"), str):
                return node["model"]
            for key in ("model", "fallback", "on_true", "on_false", "cases", "entries", "models"):
                if key in node:
                    found = self._find_model(node[key])
                    if found:
                        return found
            for value in node.values():
                found = self._find_model(value)
                if found:
                    return found
        elif isinstance(node, list):
            for value in node:
                found = self._find_model(value)
                if found:
                    return found
        return None

    def _load_model(self, model_id):
        textures = {}
        elements = None
        parents = []
        gui_yaw = None
        current = model_id
        while current and current not in parents:
            ns, path = split_id(current)
            model = self.assets.read_json(f"assets/{ns}/models/{path}.json")
            parents.append(current)
            if model is None:
                break
            for name, value in model.get("textures", {}).items():
                textures.setdefault(name, value)
            if elements is None and "elements" in model:
                elements = model["elements"]
            if gui_yaw is None:
                gui_yaw = model.get("display", {}).get("gui", {}).get("rotation", [None, None])[1]
            current = model.get("parent")
        return textures, elements, parents, DEFAULT_GUI_YAW if gui_yaw is None else gui_yaw

    def _texture_for(self, textures, name):
        value = textures.get(name)
        seen = set()
        while isinstance(value, str) and value.startswith("#") and value not in seen:
            seen.add(value)
            value = textures.get(value[1:])
        if not isinstance(value, str) or value.startswith("#"):
            return None
        return self.assets.texture(value)

    def _render_flat(self, textures, size):
        canvas = Image.new("RGBA", (size, size))
        for index in range(16):
            layer = self._texture_for(textures, f"layer{index}")
            if layer is None:
                break
            canvas.alpha_composite(layer.resize((size, size), Image.NEAREST))
        return canvas

    def _render_elements(self, textures, elements, size, gui_yaw):
        canvas = Image.new("RGBA", (size, size))
        scale = size / (2 * (8 * 2 * COS45 * SIN30 + 8 * COS30))
        yaw = {"origin": [8, 8, 8], "axis": "y", "angle": gui_yaw - DEFAULT_GUI_YAW}
        faces = []
        for element in elements:
            corners = [rotate_point(point, yaw) for point in element_corners(element)]
            for name, face in element.get("faces", {}).items():
                quad = FACE_CORNERS.get(name)
                if quad is None:
                    continue
                points = [corners[i] for i in quad]
                if not front_facing(points, size, scale):
                    continue
                depth = sum(depth_of(p) for p in points) / 4.0
                faces.append((depth, name, face, points, element))
        for _, name, face, points, element in sorted(faces, key=lambda entry: entry[0]):
            self._draw_face(canvas, points, name, face, element, textures, size, scale)
        return canvas

    def _draw_face(self, canvas, points, name, face, element, textures, size, scale):
        texture = self._texture_for(textures, face.get("texture", "").lstrip("#"))
        if texture is None:
            return
        u1, v1, u2, v2 = face.get("uv") or default_uv(name, element)
        unit = texture.width / 16.0
        box = (round(min(u1, u2) * unit), round(min(v1, v2) * unit),
               round(max(u1, u2) * unit), round(max(v1, v2) * unit))
        box = (box[0], box[1], max(box[2], box[0] + 1), max(box[3], box[1] + 1))
        patch = texture.crop(box)
        if u1 > u2:
            patch = patch.transpose(Image.FLIP_LEFT_RIGHT)
        if v1 > v2:
            patch = patch.transpose(Image.FLIP_TOP_BOTTOM)
        rotation = face.get("rotation", 0)
        if rotation:
            patch = patch.rotate(-rotation, expand=True)
        shade = FACE_SHADE.get(name, 1.0)
        if shade < 1.0:
            patch = shade_image(patch, shade)
        p0, p1, p3 = [project(points[i], size, scale) for i in (0, 1, 3)]
        canvas.alpha_composite(affine_patch(patch, p0, p1, p3, size))


def chest_model(definition):
    """Builds a chest shaped model for items that use the minecraft:chest special renderer."""
    special = (definition or {}).get("model", {})
    if special.get("type") != "minecraft:special":
        return None
    special = special.get("model", {})
    if special.get("type") != "minecraft:chest":
        return None
    ns, name = split_id(special.get("texture", "minecraft:normal"))
    elements = [
        entity_box((1, 0, 1), (15, 9, 15), 0, 19, 14, 10, 14),
        entity_box((1, 9, 1), (15, 14, 15), 0, 0, 14, 5, 14),
        entity_box((7, 7, 15), (9, 11, 16), 0, 0, 2, 4, 1),
    ]
    return {"chest": f"{ns}:entity/chest/{name}"}, elements


def entity_box(start, end, u, v, w, h, d):
    """Makes a model element whose faces are unwrapped like an entity model cube on a 64px texture."""
    unit = 16.0 / 64.0
    regions = {
        "down": (u + d, v, u + d + w, v + d),
        "up": (u + d + w, v, u + d + 2 * w, v + d),
        "west": (u, v + d, u + d, v + d + h),
        "north": (u + d, v + d, u + d + w, v + d + h),
        "east": (u + d + w, v + d, u + 2 * d + w, v + d + h),
        "south": (u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h),
    }
    faces = {name: {"texture": "#chest", "uv": [value * unit for value in uv]} for name, uv in regions.items()}
    return {"from": list(start), "to": list(end), "faces": faces}


def element_corners(element):
    x1, y1, z1 = element["from"]
    x2, y2, z2 = element["to"]
    corners = [(x1, y1, z1), (x2, y1, z1), (x2, y1, z2), (x1, y1, z2),
               (x1, y2, z1), (x2, y2, z1), (x2, y2, z2), (x1, y2, z2)]
    rotation = element.get("rotation")
    if rotation:
        corners = [rotate_point(point, rotation) for point in corners]
    return corners


def depth_of(point):
    return SIN30 * (point[1] - 8) + COS30 * COS45 * (point[0] - point[2])


def front_facing(points, size, scale):
    (ax, ay), (bx, by), (cx, cy) = [project(points[i], size, scale) for i in (0, 1, 2)]
    return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax) > 0


def default_uv(name, element):
    x1, y1, z1 = element["from"]
    x2, y2, z2 = element["to"]
    if name == "up":
        return [x1, z1, x2, z2]
    if name == "down":
        return [x1, 16 - z2, x2, 16 - z1]
    if name == "north":
        return [16 - x2, 16 - y2, 16 - x1, 16 - y1]
    if name == "south":
        return [x1, 16 - y2, x2, 16 - y1]
    if name == "east":
        return [16 - z2, 16 - y2, 16 - z1, 16 - y1]
    return [z1, 16 - y2, z2, 16 - y1]


def rotate_point(point, rotation):
    origin = rotation.get("origin", [8, 8, 8])
    angle = math.radians(rotation.get("angle", 0))
    axis = rotation.get("axis", "y")
    dx, dy, dz = (point[i] - origin[i] for i in range(3))
    cos_a, sin_a = math.cos(angle), math.sin(angle)
    if axis == "x":
        dy, dz = dy * cos_a - dz * sin_a, dy * sin_a + dz * cos_a
    elif axis == "y":
        dx, dz = dx * cos_a + dz * sin_a, -dx * sin_a + dz * cos_a
    else:
        dx, dy = dx * cos_a - dy * sin_a, dx * sin_a + dy * cos_a
    return (origin[0] + dx, origin[1] + dy, origin[2] + dz)


def project(point, size, scale):
    """Projects model space onto the screen the way the inventory renders block models."""
    dx, dy, dz = point[0] - 8, point[1] - 8, point[2] - 8
    u = -(dx + dz) * COS45
    v = (dx - dz) * COS45 * SIN30 - dy * COS30
    return (size / 2.0 + u * scale, size / 2.0 + v * scale)


def shade_image(image, factor):
    r, g, b, a = image.split()
    table = [min(255, round(i * factor)) for i in range(256)]
    return Image.merge("RGBA", (r.point(table), g.point(table), b.point(table), a))


def affine_patch(patch, p0, p1, p3, size):
    """Maps the patch rectangle onto the parallelogram spanned by p0->p1 and p0->p3."""
    ax, ay = p1[0] - p0[0], p1[1] - p0[1]
    bx, by = p3[0] - p0[0], p3[1] - p0[1]
    det = ax * by - ay * bx
    if abs(det) < 1e-6:
        return Image.new("RGBA", (size, size))
    width, height = patch.size
    ia, ib = by / det * width, -bx / det * width
    ic, idd = -ay / det * height, ax / det * height
    coeffs = (ia, ib, -(ia * p0[0] + ib * p0[1]), ic, idd, -(ic * p0[0] + idd * p0[1]))
    return patch.transform((size, size), Image.AFFINE, coeffs, resample=Image.NEAREST)


def load_recipes(mod_id):
    """Imports the mod's recipe script with its json generation stubbed out."""
    sys.path.insert(0, SCRIPT_DIR)
    import recipe_generator

    recipe_generator.clean_recipe_jsons = lambda *args, **kwargs: None
    recipe_generator.generate_recipe_jsons = lambda *args, **kwargs: None
    module = importlib.import_module(f"recipes_{mod_id}")
    recipes = getattr(module, "recipes", None) or getattr(module, "all_recipes", None)
    if recipes is None:
        raise SystemExit(f"recipes_{mod_id}.py defines no recipes or all_recipes list")
    return recipes, recipe_generator


def recipe_slots(recipe, generator):
    """Returns 9 slots (ingredient or None) laid out like the crafting grid."""
    slots = [None] * 9
    if isinstance(recipe, generator.ShapedRecipe):
        for row, line in enumerate(recipe.pattern[:3]):
            for col, symbol in enumerate(line[:3]):
                if symbol != " ":
                    slots[row * 3 + col] = recipe.key[symbol]
    elif isinstance(recipe, generator.ShapelessRecipe):
        ingredients = recipe.ingredients[:9]
        offset = (3 - math.ceil(len(ingredients) / 3)) // 2 * 3
        for index, ingredient in enumerate(ingredients):
            slots[offset + index] = ingredient
    elif isinstance(recipe, generator.SmithingRecipe):
        slots[3], slots[4], slots[5] = recipe.template, recipe.base, recipe.addition
    elif hasattr(recipe, "ingredient"):
        slots[4] = recipe.ingredient
    else:
        return None
    return slots


def recipe_kind(recipe):
    return recipe.type.split(":")[-1]


def recipe_rank(recipe):
    kind = recipe_kind(recipe)
    return RECIPE_ORDER.index(kind) if kind in RECIPE_ORDER else len(RECIPE_ORDER)


def ingredient_item(ingredient, assets):
    """Reduces an ingredient (item, tag or list of options) to a single item id."""
    if isinstance(ingredient, list):
        return ingredient_item(ingredient[0], assets) if ingredient else None
    if isinstance(ingredient, str):
        normalized = ingredient
    elif isinstance(ingredient, dict):
        normalized = ingredient.get("item") or ingredient.get("id")
        if not normalized and ingredient.get("tag"):
            normalized = "#" + ingredient["tag"].lstrip("#")
    else:
        normalized = None
    if not normalized:
        return None
    if normalized.startswith("#"):
        resolved = assets.resolve_tag(normalized)
        if resolved is None:
            print(f"warning: could not resolve tag {normalized}")
        return resolved
    return normalized


def draw_slot(draw, x, y, size, scale):
    draw.rectangle([x, y, x + size * scale - 1, y + size * scale - 1], fill=SLOT_FILL)
    for i in range(scale):
        far = size * scale - 1 - i
        draw.line([(x + i, y + i), (x + far, y + i)], fill=SLOT_DARK)
        draw.line([(x + i, y + i), (x + i, y + far)], fill=SLOT_DARK)
        draw.line([(x + i, y + far), (x + far, y + far)], fill=SLOT_LIGHT)
        draw.line([(x + far, y + i), (x + far, y + far)], fill=SLOT_LIGHT)


def draw_arrow(draw, x, y, scale):
    draw.rectangle([x, y + 4 * scale, x + 13 * scale, y + 10 * scale - 1], fill=ARROW_COLOR)
    draw.polygon([(x + 12 * scale, y), (x + 12 * scale, y + ARROW_H * scale - 1),
                  (x + ARROW_W * scale - 1, y + ARROW_H * scale // 2)], fill=ARROW_COLOR)


def load_font(size):
    for name in ("arial.ttf", "segoeui.ttf", "DejaVuSans.ttf"):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            continue
    return ImageFont.load_default()


def build_collage(entries, columns, scale, renderer):
    font = load_font(round(7.5 * scale))
    count_font = load_font(round(6 * scale))
    measure = ImageDraw.Draw(Image.new("RGB", (1, 1)))
    title_width = max(measure.textlength(entry["name"], font=font) for entry in entries)
    base_width = (PAD + 3 * SLOT + GAP + ARROW_W + GAP + RESULT_SLOT + PAD + 2) * scale
    cell_w = max(base_width, math.ceil((2 * PAD + 3 * SLOT + GAP) * scale + title_width))
    cell_h = CELL_H * scale
    rows = math.ceil(len(entries) / columns)
    image = Image.new("RGB", (cell_w * columns, cell_h * rows), BACKGROUND)
    draw = ImageDraw.Draw(image)

    for index, entry in enumerate(entries):
        ox = (index % columns) * cell_w
        oy = (index // columns) * cell_h
        if entry["device"]:
            sx = ox + PAD * scale
            sy = oy + (CELL_H - SLOT - DEVICE_GAP - 16) // 2 * scale
            draw_slot(draw, sx, sy, SLOT, scale)
            if entry["slots"][4]:
                sprite = renderer.render(entry["slots"][4], 16 * scale)
                image.paste(sprite, (sx + scale, sy + scale), sprite)
            device = renderer.render(entry["device"], 16 * scale)
            image.paste(device, (sx + scale, sy + (SLOT + DEVICE_GAP) * scale), device)
        else:
            for row in range(3):
                for col in range(3):
                    sx = ox + (PAD + col * SLOT) * scale
                    sy = oy + (PAD + row * SLOT) * scale
                    draw_slot(draw, sx, sy, SLOT, scale)
                    item = entry["slots"][row * 3 + col]
                    if item:
                        sprite = renderer.render(item, 16 * scale)
                        image.paste(sprite, (sx + scale, sy + scale), sprite)
        draw_arrow(draw, ox + (PAD + 3 * SLOT + GAP) * scale, oy + (CELL_H - ARROW_H) // 2 * scale, scale)
        result_x = ox + (PAD + 3 * SLOT + GAP + ARROW_W + GAP) * scale
        result_y = oy + (CELL_H - RESULT_SLOT) // 2 * scale
        draw_slot(draw, result_x, result_y, RESULT_SLOT, scale)
        sprite = renderer.render(entry["item"], 16 * scale)
        inset = (RESULT_SLOT - 16) // 2 * scale
        image.paste(sprite, (result_x + inset, result_y + inset), sprite)
        if entry["count"] > 1:
            label = str(entry["count"])
            lx = result_x + (RESULT_SLOT - 3) * scale - measure.textlength(label, font=count_font)
            ly = result_y + (RESULT_SLOT - 10) * scale
            draw.text((lx + scale, ly + scale), label, font=count_font, fill=(63, 63, 63))
            draw.text((lx, ly), label, font=count_font, fill=(255, 255, 255))
        draw.text((ox + cell_w - (PAD + 2) * scale, oy + 3 * scale), entry["name"], font=font, fill=TEXT_COLOR, anchor="ra")
        if index % columns:
            draw.rectangle([ox, oy, ox + scale - 1, oy + cell_h - 1], fill=SLOT_DARK)
        if index >= columns:
            draw.rectangle([ox, oy, ox + cell_w - 1, oy + scale - 1], fill=SLOT_DARK)
    return image


def mc_version(mod_folder):
    with open(os.path.join(REPO_DIR, mod_folder, "gradle.properties")) as f:
        for line in f:
            if line.startswith("minecraft_version="):
                return line.split("=", 1)[1].strip()
    raise SystemExit(f"minecraft_version not found in {mod_folder}/gradle.properties")


def main():
    parser = argparse.ArgumentParser(description="Generate a crafting recipe collage image")
    parser.add_argument("items", nargs="*", help="item ids, e.g. xercamusic:guitar or guitar")
    parser.add_argument("-m", "--mod", help="mod id (inferred from the first item id if omitted)")
    parser.add_argument("-c", "--columns", type=int, default=3, help="number of columns (default 3)")
    parser.add_argument("-s", "--scale", type=int, default=2, help="pixel scale (default 2)")
    parser.add_argument("-o", "--out", help="output png path")
    args = parser.parse_args()

    mod_id = args.mod
    if not mod_id and args.items and ":" in args.items[0]:
        mod_id = args.items[0].split(":", 1)[0]
    if not mod_id:
        raise SystemExit("Specify --mod or use namespaced item ids")

    recipes, generator = load_recipes(mod_id)
    assets = Assets(list(generator.mod_id_to_folder.values()), mc_version(generator.mod_id_to_folder[mod_id]))
    renderer = ItemRenderer(assets)

    by_item = {}
    for recipe in recipes:
        result = getattr(recipe, "result", None)
        if result is None:
            continue
        item_id = generator.result_id(result)
        if item_id not in by_item or recipe_rank(recipe) < recipe_rank(by_item[item_id]):
            by_item[item_id] = recipe

    wanted = [item if ":" in item else f"{mod_id}:{item}" for item in args.items] or list(by_item)
    entries = []
    for item_id in wanted:
        recipe = by_item.get(item_id)
        if recipe is None:
            print(f"warning: no recipe found for {item_id}")
            continue
        slots = recipe_slots(recipe, generator)
        if slots is None:
            print(f"warning: unsupported recipe type for {item_id}")
            continue
        entries.append({
            "item": item_id,
            "name": assets.lang_name(item_id),
            "count": generator.normalize_itemstack(recipe.result).get("count", 1),
            "slots": [ingredient_item(slot, assets) if slot else None for slot in slots],
            "device": RECIPE_DEVICE.get(recipe_kind(recipe)),
        })
    if not entries:
        raise SystemExit("Nothing to draw")

    image = build_collage(entries, max(1, args.columns), max(1, args.scale), renderer)
    out = args.out or os.path.join(REPO_DIR, f"{mod_id}_recipes.png")
    image.save(out)
    print(f"Wrote {out} ({image.width}x{image.height}, {len(entries)} recipes)")


if __name__ == "__main__":
    main()

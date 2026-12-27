"""Draws the placeholder textures. Run from the project folder: python tools/textures.py"""
import os
import random
import struct
import zlib

OUT = "src/main/resources/assets/aeolian/textures"
STONE, DARK, FLINT = (138, 138, 138), (92, 92, 92), (62, 64, 72)
WOOD, FIBRE, ROPE = (124, 92, 52), (142, 160, 74), (186, 156, 96)
CLAY, FIRED, MUD = (160, 166, 179), (168, 96, 62), (134, 104, 80)
COPPER, WATER, MURKY = (206, 112, 78), (62, 124, 208), (92, 116, 84)
COAL, EMBER = (38, 36, 36), (240, 132, 32)


class Image:
    """16x16 pixels. Colours get a little noise and a darker rim, so shapes read well in the inventory."""

    def __init__(self, name, fill=None):
        self.name = name
        self.random = random.Random(name)
        self.pixels = {(x, y): fill for x in range(16) for y in range(16)} if fill else {}
        self.solid = bool(fill)
        self.gaps = (0, 0, 0)
        self.alpha = {}

    def dot(self, color, *points):
        for x, y in points:
            if 0 <= x < 16 and 0 <= y < 16:
                self.pixels[x, y] = color
        return self

    def rect(self, color, x0, y0, x1, y1):
        return self.dot(color, *((x, y) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1)))

    def line(self, color, x0, y0, x1, y1, width=1):
        steps = max(abs(x1 - x0), abs(y1 - y0), 1)
        for i in range(steps + 1):
            x, y = round(x0 + (x1 - x0) * i / steps), round(y0 + (y1 - y0) * i / steps)
            self.dot(color, *((x + w, y) for w in range(width)))
        return self

    def oval(self, color, cx, cy, rx, ry):
        return self.dot(color, *((x, y) for x in range(16) for y in range(16) if ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1))

    def blobs(self, color, count, size=2):
        for _ in range(count):
            self.oval(color, self.random.randrange(16), self.random.randrange(16), self.random.uniform(1, size), self.random.uniform(1, size))
        return self

    def save(self):
        rows = b""
        for y in range(16):
            rows += b"\0"
            for x in range(16):
                color = self.pixels.get((x, y))
                if color is None:
                    rows += bytes(self.gaps) + b"\0"
                    continue
                rim = not self.solid and any((x + dx, y + dy) not in self.pixels for dx, dy in ((1, 0), (0, 1)))
                shade = (0.68 if rim else 1) * self.random.uniform(0.9, 1.08)
                rows += bytes(min(255, int(c * shade)) for c in color) + bytes((self.alpha.get(color, 255),))

        def chunk(kind, data):
            return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

        path = f"{OUT}/{self.name}.png"
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as file:
            file.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


def pot(name, color):
    return Image(name).oval(color, 7.5, 9.5, 5.6, 5).rect(color, 4, 3, 11, 5).rect(DARK, 5, 3, 10, 3)


def bucket(name, color, content=None):
    image = Image(name)
    for y in range(5, 14):
        image.rect(color, 3 + (y - 5) // 4, y, 12 - (y - 5) // 4, y)
    return image.rect(content or DARK, 4, 5, 11, 6).line(ROPE, 3, 4, 7, 1).line(ROPE, 12, 4, 8, 1)


def mould(name, color):
    image = Image(name).rect(color, 2, 3, 13, 12)
    return image.line(DARK, 4, 7, 7, 5).line(DARK, 8, 5, 11, 7).line(DARK, 4, 8, 7, 6).line(DARK, 8, 6, 11, 8)


def furnace_top(name, content=None):
    image = Image(name, MUD).blobs(STONE, 9)
    return image.oval(COAL, 7.5, 7.5, 5, 5).oval(content or COAL, 7.5, 7.5, 3.6, 3.6)


def burnt_log(name, bark, glow):
    """Bark with upright furrows, and glowing cracks while it burns."""
    image = Image(name, bark)
    for x in range(0, 16, 3):
        image.line(tuple(int(c * 0.6) for c in bark), x, 0, x + image.random.randrange(2), 15)
    for _ in range(5 if glow else 0):
        x, y = image.random.randrange(16), image.random.randrange(12)
        image.line(EMBER, x, y, x + image.random.randrange(-1, 2), y + image.random.randrange(2, 5))
    return image


def burnt_end(name, bark, wood, glow):
    image = Image(name, bark).rect(wood, 1, 1, 14, 14)
    for inset in (3, 5, 7):
        image.rect(tuple(int(c * 0.7) for c in wood), inset, inset, 15 - inset, 15 - inset).rect(wood, inset + 1, inset + 1, 14 - inset, 14 - inset)
    return image.blobs(EMBER, 3, 1.4) if glow else image


def branches(name, bark):
    """Forked twigs that run on across the edges. With fast graphics the gaps show their colour."""
    image = Image(name)
    image.gaps = tuple(int(c * 0.55) for c in bark)
    dark = tuple(int(c * 0.75) for c in bark)

    # One forked twig for each quarter, so they spread evenly.
    for i, (x, y) in enumerate(((2, 7), (10, 6), (5, 15), (13, 14))):
        lean = (0.55, -0.45, -0.6, 0.5)[i] + image.random.uniform(-0.15, 0.15)
        for step in range(9):
            image.dot(bark, (round(x) % 16, round(y) % 16))
            if step in (2, 5):
                side = 1 if (step == 2) == (lean < 0) else -1
                image.dot(dark, *(((round(x) + side * k) % 16, (round(y) - k // 2) % 16) for k in range(1, 5)))
            x, y = x + lean, y - 0.9
    return image


def fallen_leaves(name):
    """Leaves of all autumn colours lying across each other, each with a lit side, a vein and a shadow."""
    image = Image(name, (92, 58, 30))
    colors = ((176, 112, 48), (150, 88, 38), (198, 138, 52), (168, 74, 38), (128, 84, 44), (206, 160, 70))
    for i in range(34):
        x, y, color = image.random.randrange(16), image.random.randrange(16), colors[i % len(colors)]
        wide = image.random.random() < 0.5
        cells = [(a, b) for a in range(-2, 3) for b in range(-1, 2) if abs(a) + 2 * abs(b) <= 3]
        for a, b in cells:
            dx, dy = (a, b) if wide else (b, a)
            light = 0.75 if a == 0 and b == 0 else 1.15 if dy < 0 or dx < 0 else 0.9
            image.dot(tuple(min(255, int(c * light)) for c in color), ((x + dx) % 16, (y + dy) % 16))
        image.dot((70, 42, 22), ((x + 1) % 16, (y + 2) % 16))
    return image


def strips(name, meat, dark):
    """Three pieces side by side with a grain."""
    image = Image(name)
    for i, (x, top, bottom) in enumerate(((2, 3, 12), (6, 2, 13), (11, 4, 12))):
        image.rect(meat, x, top, x + 2, bottom).line(dark, x + 1, top + 1 + i, x + 1, bottom - 1)
    return image


def fish(name, body, dark):
    image = Image(name).oval(body, 8.5, 7.5, 5.5, 3).line(body, 1, 4, 4, 7, 2).line(body, 1, 11, 4, 8, 2)
    return image.dot(COAL, (12, 7)).line(dark, 5, 6, 5, 9).line(dark, 7, 6, 7, 9).line(dark, 9, 6, 9, 9)


def thin_ice(name, alpha, cracked):
    """Clear ice lets the dark water through. Cracks are white and run from the middle to all edges."""
    clear, streak, crack = (150, 184, 226), (178, 206, 240), (236, 244, 255)
    image = Image(name, clear).line(streak, 2, 5, 6, 1).line(streak, 9, 14, 14, 9).line(streak, 3, 12, 5, 10)
    image.alpha = {clear: alpha, streak: alpha + 40, crack: 235}
    if cracked:
        for x, y in ((0, 3), (6, 0), (15, 2), (15, 9), (11, 15), (3, 15), (0, 10)):
            bend = ((x + 7) // 2 + image.random.randrange(-1, 2), (y + 7) // 2 + image.random.randrange(-1, 2))
            image.line(crack, 7, 7, *bend).line(crack, *bend, x, y)
    return image


IMAGES = [
    Image("item/loose_rock").oval(STONE, 7.5, 9, 5.5, 4).oval((160, 160, 160), 6, 8, 2.5, 1.5),
    Image("item/flint_blade").line(FLINT, 5, 12, 10, 3, 3).line((104, 106, 116), 5, 11, 10, 3),
    Image("item/flint_knife").line(WOOD, 3, 13, 7, 9, 2).line(FLINT, 7, 8, 12, 2, 3).line((104, 106, 116), 7, 8, 12, 2),
    Image("item/plant_fibre").line(FIBRE, 4, 14, 3, 3).line(FIBRE, 6, 14, 7, 2).line(FIBRE, 8, 14, 11, 3).line(FIBRE, 10, 14, 13, 6),
    Image("item/rope").oval(ROPE, 7.5, 7.5, 6, 5).oval(None, 7.5, 7.5, 3.4, 2.6).line(ROPE, 10, 11, 13, 14, 2),
    Image("item/flint_axe").line(WOOD, 3, 14, 11, 4, 2).oval(FLINT, 10.5, 4, 4, 3).rect(ROPE, 8, 6, 10, 7),
    Image("item/fire_drill").line(WOOD, 8, 1, 8, 12, 2).line(WOOD, 2, 14, 13, 13, 2).line(ROPE, 3, 5, 13, 7).dot(EMBER, (8, 13), (9, 13)),
    pot("item/unfired_clay_pot", CLAY), pot("item/clay_pot", FIRED),
    bucket("item/unfired_clay_bucket", CLAY), bucket("item/clay_bucket", FIRED),
    bucket("item/clay_water_bucket", FIRED, MURKY), bucket("item/clay_clean_water_bucket", FIRED, WATER),
    mould("item/unfired_pickaxe_mould", CLAY), mould("item/pickaxe_mould", FIRED),
    Image("item/rubble").oval(STONE, 5, 10, 3.6, 3).oval(DARK, 11, 11, 3, 2.6).oval((118, 118, 118), 8, 6, 3, 2.6),
    Image("item/copper_pickaxe_head").line(COPPER, 2, 9, 7, 5, 2).line(COPPER, 8, 5, 13, 9, 2).line(COPPER, 3, 8, 7, 4, 2).line(COPPER, 8, 4, 12, 8, 2),
    Image("block/clay_pot", FIRED).rect((150, 84, 54), 0, 4, 15, 4).rect((150, 84, 54), 0, 11, 15, 11),
    Image("block/clay_pot_clean_water", WATER), Image("block/clay_pot_dirty_water", MURKY).blobs((78, 98, 62), 6),
    Image("block/primitive_furnace_side", MUD).blobs(STONE, 14),
    Image("block/primitive_furnace_front", MUD).blobs(STONE, 12).rect(COAL, 4, 7, 11, 14),
    Image("block/primitive_furnace_front_lit", MUD).blobs(STONE, 12).rect(COAL, 4, 7, 11, 14).rect(EMBER, 5, 10, 10, 14).rect((255, 214, 92), 6, 12, 9, 14),
    furnace_top("block/primitive_furnace_top_empty"),
    furnace_top("block/primitive_furnace_top_solid", COPPER).dot(COAL, (6, 6), (9, 8), (7, 9), (8, 6)),
    furnace_top("block/primitive_furnace_top_molten", (255, 160, 60)),
    burnt_log("block/smouldering_log", (74, 58, 44), True), burnt_end("block/smouldering_log_end", (74, 58, 44), (112, 88, 60), True),
    burnt_log("block/charcoal_log", (48, 45, 44), False), burnt_end("block/charcoal_log_end", COAL, (62, 58, 56), False),
    branches("block/bare_branches_oak", (118, 96, 64)), branches("block/bare_branches_birch", (206, 204, 194)), branches("block/bare_branches_dark_oak", (78, 58, 38)),
    branches("block/bare_branches_pale_oak", (158, 150, 146)), branches("block/bare_branches_cherry", (92, 58, 66)), fallen_leaves("block/leaf_pile"),
    strips("item/dried_meat", (142, 66, 48), (98, 42, 34)), strips("item/smoked_meat", (104, 54, 36), (62, 32, 26)),
    fish("item/dried_fish", (196, 172, 132), (150, 124, 90)), fish("item/smoked_fish", (150, 98, 52), (104, 64, 34)),
    Image("item/dried_fruit").oval((150, 52, 44), 5, 6, 3, 2.4).oval((186, 122, 48), 10.5, 7, 3, 2.4).oval((112, 44, 62), 7, 11, 3.2, 2.4),
    Image("item/spoiled_food").oval((112, 116, 62), 7.5, 9, 5.5, 4).oval((84, 92, 50), 6, 8, 2, 1.6).oval((148, 158, 96), 10, 10, 1.6, 1.4).line((132, 146, 84), 5, 1, 4, 3).line((132, 146, 84), 9, 1, 10, 3),
    thin_ice("block/thin_ice_1", 110, False), thin_ice("block/thin_ice_1_cracked", 110, True), thin_ice("block/thin_ice_2", 165, False), thin_ice("block/thin_ice_2_cracked", 165, True),
    Image("mob_effect/stomach_illness").oval((122, 143, 60), 7.5, 7.5, 6, 6).dot(COAL, (5, 6), (10, 6)).line(COAL, 5, 11, 7, 10).line(COAL, 8, 10, 10, 11),
]

for image in IMAGES:
    image.pixels = {at: color for at, color in image.pixels.items() if color}
    image.save()
print(len(IMAGES), "textures")

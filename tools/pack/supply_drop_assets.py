"""Supply drop assets: three crates (common, rare, legendary; each with an opened version) and the parachute.

    python3 tools/pack/supply_drop_assets.py <pack_dir> [preview.png]

Item models (the plugin's supply-drops.tiers.<tier>.model and parachute-model):
    blissgems:supply/crate_common, crate_rare, crate_legendary   a block-sized crate
    blissgems:supply/crate_<tier>_open                           its lid tipped back, the inside showing
    blissgems:supply/parachute                                   a striped canopy on four cords (the plugin scales it x3)
Textures go in assets/blissgems/textures/item/supply/. The legendary crate's rune pulses (an animated texture).
Re-runnable. Deterministic: a fixed seed for the wood grain and sparkles.
"""
import json, math, os, random, sys
from PIL import Image, ImageDraw

R = random.Random(1717)


def write_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2)
        f.write("\n")


def px(im, x, y, c):
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), c if len(c) == 4 else c + (255,))


def mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def jitter(c, amount):
    j = R.randint(-amount, amount)
    return tuple(max(0, min(255, v + j)) for v in c)


# ---------------------------------------------------------------- common: a wooden crate

WOOD = (176, 124, 66)
WOOD_D = (128, 86, 42)
WOOD_DD = (86, 56, 28)
IRON = (178, 184, 194)
IRON_D = (104, 110, 122)


def wood_planks(vertical=False):
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            a, b = (x, y) if vertical else (y, x)
            c = WOOD_D if a % 5 == 4 else jitter(WOOD, 7)
            if a % 5 != 4 and R.random() < 0.08:
                c = mix(c, WOOD_D, 0.6)  # grain
            px(im, x, y, c)
    return im


def frame(im, colour, inner=None):
    for i in range(16):
        for t in (0, 15):
            px(im, i, t, colour)
            px(im, t, i, colour)
    if inner:
        for i in range(1, 15):
            for t in (1, 14):
                px(im, i, t, inner)
                px(im, t, i, inner)


def corners(im, c, d):
    for cx, cy, sx, sy in ((0, 0, 1, 1), (15, 0, -1, 1), (0, 15, 1, -1), (15, 15, -1, -1)):
        for k in range(4):
            px(im, cx + sx * k, cy, c)
            px(im, cx, cy + sy * k, c)
        px(im, cx + sx, cy + sy, d)  # the rivet


def common_side():
    im = wood_planks()
    frame(im, WOOD_DD, WOOD_D)
    for i in range(2, 14):  # the diagonal brace
        px(im, i, 15 - i, WOOD_D)
        px(im, i + 1, 15 - i, mix(WOOD, (255, 230, 180), 0.25))
    corners(im, IRON, IRON_D)
    return im


def common_top():
    im = wood_planks(vertical=True)
    frame(im, WOOD_DD, WOOD_D)
    corners(im, IRON, IRON_D)
    # a stencilled red cross: it's supplies
    for i in range(5, 11):
        for j in range(7, 9):
            px(im, i, j, (198, 40, 36))
            px(im, j, i, (198, 40, 36))
    return im


def common_inside():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            px(im, x, y, jitter((60, 40, 22), 5))
    for _ in range(46):  # straw
        x, y = R.randint(1, 14), R.randint(1, 14)
        c = R.choice([(226, 196, 98), (196, 160, 72), (240, 216, 130)])
        for k in range(R.randint(2, 4)):
            px(im, x + k, y + (k if R.random() < 0.4 else 0), c)
    frame(im, WOOD_DD, WOOD_D)
    return im


# ---------------------------------------------------------------- rare: a steel crate with cyan seams

STEEL = (108, 122, 140)
STEEL_L = (150, 166, 186)
STEEL_D = (62, 72, 88)
CYAN = (79, 227, 240)
CYAN_L = (200, 252, 255)


def steel(im):
    for y in range(16):
        for x in range(16):
            px(im, x, y, jitter(mix(STEEL_L, STEEL, y / 15), 4))


def rare_side():
    im = Image.new("RGBA", (16, 16))
    steel(im)
    frame(im, STEEL_D, STEEL)
    for x in range(2, 14):  # the glowing seam
        px(im, x, 7, CYAN)
        px(im, x, 8, mix(CYAN, STEEL_D, 0.5))
    for dx, dy in ((0, -3), (-1, -2), (0, -2), (1, -2), (-2, -1), (-1, -1), (0, -1), (1, -1), (2, -1),  # a diamond
                   (-2, 0), (-1, 0), (0, 0), (1, 0), (2, 0), (-1, 1), (0, 1), (1, 1), (0, 2)):
        px(im, 8 + dx, 8 + dy, CYAN_L if dy < 0 and dx <= 0 else CYAN)
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):  # rivets
        px(im, x, y, STEEL_L)
        px(im, x + 1, y + 1, STEEL_D)
    return im


def rare_top():
    im = Image.new("RGBA", (16, 16))
    steel(im)
    frame(im, STEEL_D, STEEL)
    for i in range(2, 14):
        px(im, i, 7, CYAN)
        px(im, 7, i, CYAN)
        px(im, i, 8, mix(CYAN, STEEL_D, 0.4))
        px(im, 8, i, mix(CYAN, STEEL_D, 0.4))
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        px(im, x, y, STEEL_L)
    return im


def rare_inside():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            px(im, x, y, jitter((22, 44, 58), 4))  # dark foam
    for y in range(2, 14, 3):
        for x in range(2, 14, 3):
            px(im, x, y, (40, 74, 92))
    for _ in range(6):
        px(im, R.randint(2, 13), R.randint(2, 13), CYAN_L)
    frame(im, STEEL_D, STEEL)
    return im


# ---------------------------------------------------------------- legendary: netherite and gold, a pulsing rune

NETH = (58, 48, 58)
NETH_D = (34, 28, 36)
GOLD = (255, 177, 43)
GOLD_L = (255, 232, 140)
GOLD_D = (178, 110, 18)

RUNE = ["........", "...GG...", ".G.GG.G.", "..GGGG..", "GGGLLGGG", "..GGGG..", ".G.GG.G.", "...GG..."]


def legendary_face(frame_no, frames, top=False):
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = jitter(NETH, 4)
            if (x + y) % 7 == 0:
                c = mix(c, NETH_D, 0.7)  # netherite's streaks
            px(im, x, y, c)
    frame(im, GOLD_D, GOLD)
    for x, y in ((1, 1), (14, 1), (1, 14), (14, 14)):
        px(im, x, y, GOLD_L)
    glow = 0.5 + 0.5 * math.sin(2 * math.pi * frame_no / frames)
    for ry, row in enumerate(RUNE):
        for rx, ch in enumerate(row):
            if ch == ".":
                continue
            base = GOLD_L if ch == "L" else GOLD
            px(im, 4 + rx, 4 + ry, mix(mix(base, GOLD_D, 0.55), base, glow))
    # a halo of light round the rune at its brightest
    if glow > 0.6:
        for x, y in ((3, 8), (12, 8), (8, 3), (8, 12)):
            px(im, x, y, mix(NETH, GOLD, (glow - 0.6) * 2))
    if top:
        k = frame_no % frames
        sx, sy = 3 + (k * 5) % 10, 3 + (k * 3) % 10  # a sparkle wandering the lid
        px(im, sx, sy, (255, 255, 230))
    return im


def legendary_strip(top=False, frames=8):
    strip = Image.new("RGBA", (16, 16 * frames))
    for i in range(frames):
        strip.paste(legendary_face(i, frames, top), (0, 16 * i))
    return strip


def legendary_inside():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            px(im, x, y, jitter((78, 20, 60), 5))  # velvet
    for _ in range(14):
        x, y = R.randint(2, 13), R.randint(2, 13)
        px(im, x, y, GOLD)
        px(im, x + 1, y, GOLD_L)
    frame(im, GOLD_D, GOLD)
    return im


# ---------------------------------------------------------------- the parachute

ORANGE = (255, 138, 31)
ORANGE_D = (204, 96, 14)
WHITE = (246, 244, 238)
WHITE_D = (206, 204, 198)


def canopy():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            stripe = (x // 4) % 2 == 0
            c = (ORANGE if stripe else WHITE) if y < 13 else (ORANGE_D if stripe else WHITE_D)  # the hem
            if x % 4 == 3:
                c = mix(c, (0, 0, 0), 0.12)  # a seam
            px(im, x, y, c)
    return im


def cord():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            px(im, x, y, (226, 222, 210) if (x + y) % 3 else (180, 176, 166))
    return im


# ---------------------------------------------------------------- models

def cube_faces(side, top, bottom):
    f = lambda t: {"uv": [0, 0, 16, 16], "texture": t}
    return {"north": f(side), "south": f(side), "east": f(side), "west": f(side), "up": f(top), "down": f(bottom)}


def crate_model(tier):
    t = f"blissgems:item/supply/{tier}"
    return {"textures": {"side": t + "_side", "top": t + "_top", "particle": t + "_side"},
            "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": cube_faces("#side", "#top", "#side")}]}


def crate_open_model(tier):
    """The walls, the inside where the lid was, and the lid standing up off the back edge, leaning back."""
    t = f"blissgems:item/supply/{tier}"
    f = lambda tex, uv=(0, 0, 16, 16): {"uv": list(uv), "texture": tex}
    walls = {"from": [0, 0, 0], "to": [16, 15, 16], "faces": {
        "north": f("#side", (0, 1, 16, 16)), "south": f("#side", (0, 1, 16, 16)), "east": f("#side", (0, 1, 16, 16)),
        "west": f("#side", (0, 1, 16, 16)), "up": f("#inside"), "down": f("#side")}}
    lid = {"from": [0, 15, 15], "to": [16, 31, 16.5], "rotation": {"angle": 22.5, "axis": "x", "origin": [8, 15, 16]},
           "faces": {"south": f("#top"), "north": f("#side"), "up": f("#side", (0, 0, 16, 1.5)), "down": f("#side", (0, 0, 16, 1.5)),
                     "east": f("#side", (0, 0, 1.5, 16)), "west": f("#side", (0, 0, 1.5, 16))}}
    return {"textures": {"side": t + "_side", "top": t + "_top", "inside": t + "_inside", "particle": t + "_side"},
            "elements": [walls, lid]}


def parachute_model():
    """A stepped dome and four cords down to the crate (cardinal points, the most a model's 45-degree tilt allows)."""
    cv = "#canopy"
    def box(a, b, tex=cv, rot=None):
        e = {"from": a, "to": b, "faces": {k: {"uv": [0, 0, 16, 16], "texture": tex} for k in ("north", "south", "east", "west", "up", "down")}}
        if rot:
            e["rotation"] = rot
        return e
    els = [box([-6, 12, -6], [22, 14, 22]), box([-3, 14, -3], [19, 16, 19]), box([1, 16, 1], [15, 17.5, 15]),
           box([5, 17.5, 5], [11, 18.5, 11])]
    for axis, angle in (("z", 45), ("z", -45), ("x", 45), ("x", -45)):
        els.append(box([7.75, -2, 7.75], [8.25, 17, 8.25], "#cord", {"angle": angle, "axis": axis, "origin": [8, -2, 8]}))
    return {"textures": {"canopy": "blissgems:item/supply/parachute", "cord": "blissgems:item/supply/cord",
                         "particle": "blissgems:item/supply/parachute"}, "elements": els}


def main():
    pack = sys.argv[1]
    A = os.path.join(pack, "assets/blissgems")
    tex = os.path.join(A, "textures/item/supply")
    os.makedirs(tex, exist_ok=True)
    out = {
        "common_side": common_side(), "common_top": common_top(), "common_inside": common_inside(),
        "rare_side": rare_side(), "rare_top": rare_top(), "rare_inside": rare_inside(),
        "legendary_side": legendary_strip(False), "legendary_top": legendary_strip(True), "legendary_inside": legendary_inside(),
        "parachute": canopy(), "cord": cord(),
    }
    for name, im in out.items():
        im.save(os.path.join(tex, name + ".png"))
    for name in ("legendary_side", "legendary_top"):
        write_json(os.path.join(tex, name + ".png.mcmeta"), {"animation": {"frametime": 3, "interpolate": True}})
    for tier in ("common", "rare", "legendary"):
        write_json(os.path.join(A, f"models/item/supply/crate_{tier}.json"), crate_model(tier))
        write_json(os.path.join(A, f"models/item/supply/crate_{tier}_open.json"), crate_open_model(tier))
        for suffix in ("", "_open"):
            write_json(os.path.join(A, f"items/supply/crate_{tier}{suffix}.json"),
                       {"model": {"type": "minecraft:model", "model": f"blissgems:item/supply/crate_{tier}{suffix}"}})
    write_json(os.path.join(A, "models/item/supply/parachute.json"), parachute_model())
    write_json(os.path.join(A, "items/supply/parachute.json"),
               {"model": {"type": "minecraft:model", "model": "blissgems:item/supply/parachute"}})
    if len(sys.argv) > 2:
        preview(out, sys.argv[2])
    print("supply drop assets written")


# ---------------------------------------------------------------- a preview: each crate drawn as a little isometric block

def iso_block(side, top, scale=8):
    """Top, left and right faces of a cube, pixel by pixel, the right face a little darker."""
    w = 16 * scale
    im = Image.new("RGBA", (2 * w + 4, 2 * w + 4), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    ox, oy = w + 2, 2

    def P(u, v, h):  # u along the right edge, v along the left, h up
        return (ox + (u - v) * scale, oy + (u + v) * scale / 2 + (16 - h) * scale)
    for y in range(16):
        for x in range(16):
            c = top.getpixel((x, y))
            d.polygon([P(x, y, 16), P(x + 1, y, 16), P(x + 1, y + 1, 16), P(x, y + 1, 16)], fill=c)
            c = side.getpixel((x, y))
            d.polygon([P(16, x, 16 - y), P(16, x + 1, 16 - y), P(16, x + 1, 15 - y), P(16, x, 15 - y)],
                      fill=tuple(int(v * 0.8) for v in c[:3]) + (255,))
            d.polygon([P(x, 16, 16 - y), P(x + 1, 16, 16 - y), P(x + 1, 16, 15 - y), P(x, 16, 15 - y)], fill=c)
    return im


def preview(out, path):
    first = lambda im: im.crop((0, 0, 16, 16))
    blocks = [iso_block(first(out[f"{t}_side"]), first(out[f"{t}_top"])) for t in ("common", "rare", "legendary")]
    flat = [out[k] for k in ("common_inside", "rare_inside", "legendary_inside", "parachute")]
    w = sum(b.width for b in blocks) + 40
    sheet = Image.new("RGBA", (w, blocks[0].height + 150), (44, 47, 54, 255))
    x = 10
    for b in blocks:
        sheet.alpha_composite(b, (x, 10))
        x += b.width + 10
    x = 10
    for im in flat:
        sheet.alpha_composite(im.resize((128, 128), Image.NEAREST), (x, blocks[0].height + 15))
        x += 140
    sheet.save(path)


if __name__ == "__main__":
    main()

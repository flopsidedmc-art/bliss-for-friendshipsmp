"""Chat emoji: every emoji the plugin's chat lines and lore use, shown with the pack's own art.

    python3 tools/pack/chat_emoji.py <pack_dir> [preview.png]

<pack_dir> is the unzipped Solstice pack. Re-runnable: the providers are put back in front of the font every time.

Each power's emoji is drawn with that power's action-bar icon (PACK_ART), and 🔮 / 🔺 with the grey Tier 2 / Tier 1
crystals. Minecraft multiplies a glyph by its text colour, so the crystals take the gem's colour written before them and
the power icons are written after &f to keep their own colours. Only what the pack has no art for is drawn here (GLYPHS).
"""
import json, math, os, sys
from PIL import Image

OUTLINE = (24, 18, 30, 255)
GREY_OUTLINE = (40, 40, 40, 255)


def grid(rows, palette):
    assert len(rows) == 16, len(rows)
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        assert len(row) == 16, (row, len(row))
        for x, ch in enumerate(row):
            if ch != ".":
                c = palette[ch]
                im.putpixel((x, y), c if len(c) == 4 else c + (255,))
    return im


def outline(im, colour=OUTLINE):
    """A 1-pixel outline round every opaque pixel (4 neighbours), as the gem icons have."""
    out = im.copy()
    w, h = im.size
    for y in range(h):
        for x in range(w):
            if im.getpixel((x, y))[3]:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < w and 0 <= ny < h and im.getpixel((nx, ny))[3] > 0:
                    out.putpixel((x, y), colour)
                    break
    return out


def skull():
    """☠ a Bounty Hunter's hunt (dark red)."""
    rows = ["................", "....WWWWWWW.....", "...WLLLLLLLM....", "..WLLLLLLLLLM...", "..WLLLLLLLLLM...",
            "..WL..LLL..LM...", "..WL..LLL..LM...", "..WLLLL.LLLLM...", "...MLLL.LLLM....", "....MLLLLLM.....",
            "....M.M.M.M.....", "W..............W", "WW.WW......WW.WW", "..WLLMM..MMLLW..", "WW.MM......MM.WW",
            "W..............W"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (215, 215, 215), "M": (150, 150, 150)}), GREY_OUTLINE)


def chains():
    """⛓ the Auratus' Venerated Perforators (gold)."""
    rows = ["................", "..LLLL..........", ".LW..ML.........", ".L....M.........", ".LM..ML.........",
            "..MLLMWLL.......", "......L..M......", ".....LM..ML.....", "......MLLMWLL...", ".........L..M...",
            "........LM..ML..", ".........MLLM.M.", "............LM..", "..........MLLM..", "................",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (220, 220, 220), "M": (150, 150, 150)}), GREY_OUTLINE)


def bolt():
    """⚡ Flux charging on the action bar (aqua) and Flux's own mark."""
    rows = ["................", ".........WWW....", "........WLLM....", ".......WLLM.....", "......WLLM......",
            ".....WLLLWWWW...", "....WLLLLLLLM...", "....MMMMLLLM....", "......WLLLM.....", ".....WLLM.......",
            "....WLLM........", "....WLM.........", "...WLM..........", "...WM...........", "...M............",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (215, 215, 215), "M": (150, 150, 150)}), GREY_OUTLINE)


# ---------------------------------------------------------------- full colour (written after &f)


def crossed_swords():
    """⚔ Chad Strength: two steel swords with gold guards."""
    rows = ["W..............W", "WS............SW", ".WS..........SW.", "..WS........SW..", "...WS......SW...",
            "....WS....SW....", ".....WS..SW.....", "......WSSW......", "......SWWS......", ".....SW..WS.....",
            "..GGSW....WSGG..", "...GGW....WGG...", "..BBGG....GGBB..", ".BB..........BB.", "BB............BB",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "S": (176, 188, 204), "G": (247, 196, 58), "B": (120, 72, 40)}))


def cross_mark():
    """❌ a red cross."""
    rows = ["................", ".RR.........RR..", ".RRR.......RRR..", "..RRR.....RRR...", "...RRR...RRR....",
            "....RRR.RRR.....", ".....RRRRR......", "......RRR.......", ".....RRRRR......", "....RRR.RRR.....",
            "...RRR...RRR....", "..RRR.....RRR...", ".RRR.......RRR..", ".RR.........RR..", "................",
            "................"]
    return outline(grid(rows, {"R": (232, 40, 40)}))


def star(glow=False):
    """⭐ a gold star; 🌟 with a glow round it."""
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    cx, cy = 7.5, 8.0
    pts = []
    for i in range(10):
        a = -math.pi / 2 + i * math.pi / 5
        r = 6.6 if i % 2 == 0 else 2.8
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))

    def inside(x, y):
        n, c = len(pts), False
        for i in range(n):
            (x1, y1), (x2, y2) = pts[i], pts[(i + 1) % n]
            if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
                c = not c
        return c
    for y in range(16):
        for x in range(16):
            if inside(x + 0.5, y + 0.5):
                c = (255, 214, 50) if x + y > 14 else (255, 238, 130)
                im.putpixel((x, y), c + (255,))
    im = outline(im, (150, 92, 10, 255))
    if glow:
        for x, y in ((1, 1), (14, 2), (1, 13), (14, 14), (0, 7), (15, 8)):
            im.putpixel((x, y), (255, 250, 200, 255))
    return im


def crate():
    """📦 a supply drop: a wooden crate with iron corners and a red cross stencil."""
    rows = ["................", ".KKKKKKKKKKKKKK.", ".KIBBBBBBBBBBIK.", ".KBLBBBBBBBBLBK.", ".KBBLBBRRBBLBBK.",
            ".KBBBLBRRBLBBBK.", ".KBBRRRRRRRRBBK.", ".KBBRRRRRRRRBBK.", ".KBBBLBRRBLBBBK.", ".KBBLBBRRBBLBBK.",
            ".KBLBBBBBBBBLBK.", ".KIBBBBBBBBBBIK.", ".KKKKKKKKKKKKKK.", "..DDDDDDDDDDDD..", "................",
            "................"]
    return outline(grid(rows, {"K": (80, 84, 92), "I": (190, 196, 206), "B": (176, 124, 66), "L": (132, 88, 44),
                               "R": (214, 40, 40), "D": (0, 0, 0, 70)}))


# Drawn here: only what the pack has no art for. Everything else is the pack's own icon (PACK_ART).
GLYPHS = [
    ("☠", "skull", skull), ("⛓", "chains", chains), ("⚡", "bolt", bolt), ("⚔", "crossed_swords", crossed_swords),
    ("❌", "cross_mark", cross_mark), ("⭐", "star", lambda: star(False)), ("\U0001F31F", "glowing_star", lambda: star(True)),
    ("\U0001F4E6", "crate", crate),
]
# The chat and lore emoji drawn with the pack's own art: the same icons as the action bar. 🔮 and 🔺 are the grey Tier 2
# and Tier 1 crystals (the gem's colour before them tints them; GemChat picks the reader's tier); every power's icon is
# written after &f so it keeps its colours.
PACK_ART = [
    ("\U0001F52E", "blissgems:gems/icons/tier2.png"),            # 🔮 Tier 2 crystal
    ("\U0001F53A", "blissgems:gems/icons/tier1.png"),            # 🔺 Tier 1 crystal
    ("\U0001F9D1", "blissgems:gems/icons/solo.png"),             # 🧑 on you
    ("\U0001F93C", "blissgems:gems/icons/group.png"),            # 🤼 on a group
    ("\U0001F93A", "blissgems:gems/icons/strength_muscle.png"),  # 🤺 Frailer, Nullify
    ("\U0001F44A", "blissgems:gems/icons/strength_giga.png"),    # 👊 Chad Strength
    ("\U0001F9E8", "blissgems:gems/icons/fire_fireball.png"),    # 🧨 Fireball, Meteor Shower
    ("\U0001F97E", "blissgems:gems/icons/firecampfire.png"),     # 🥾 Cozy Campfire, Crisp
    ("\U0001F340", "blissgems:gems/icons/wealth_clover.png"),    # 🍀 Unfortunate, Item Lock
    ("\U0001F4B8", "blissgems:gems/icons/wealth_money.png"),     # 💸 Rich Rush, Amplification
    ("\U0001F3AF", "blissgems:gems/icons/speed_injection.png"),  # 🎯 Blur
    ("\U0001F329", "blissgems:gems/icons/speed_bolt.png"),       # 🌩 Speedy Storm
    ("☁", "blissgems:gems/icons/puff_fist.png"),                  # ☁ Breezy Bash
    ("⏫", "blissgems:gems/icons/puff_arrow.png"),                 # ⏫ Dash
    ("\U0001F52A", "blissgems:gems/icons/astradagger.png"),      # 🔪 Phantom Daggers, Unbounded
    ("\U0001F47B", "blissgems:gems/icons/astraprojection.png"),  # 👻 Astral Projection, Astral Void
    ("\U0001F498", "blissgems:gems/icons/life_heart.png"),       # 💘 Heart Drainer, Heart Lock
    ("\U0001F496", "blissgems:gems/icons/life_rose.png"),        # 💖 Life Circle, Privilege Precinct, Vitality Vortex
    ("☄", "blissgems:gems/icons/flux_beam.png"),                  # ☄ Energy Beam, Ground
    ("\U0001F300", "blissgems:gems/icons/flux_domain.png"),      # 🌀 Kinetic Overdrive
    ("\U0001F512", "minecraft:font/lock.png"),                   # 🔒 the pack's padlock
]

def main():
    pack = sys.argv[1]
    tex = os.path.join(pack, "assets/blissgems/textures/font/emoji")
    os.makedirs(tex, exist_ok=True)
    keep = {name + ".png" for _, name, _ in GLYPHS}
    for f in os.listdir(tex):
        if f not in keep:
            os.remove(os.path.join(tex, f))  # an earlier run's drawing, now the pack's own art
    providers = []
    images = []
    for ch, name, draw in GLYPHS:
        im = draw()
        assert im.size == (16, 16)
        im.save(os.path.join(tex, name + ".png"))
        images.append(im)
        providers.append({"type": "bitmap", "file": f"blissgems:font/emoji/{name}.png", "ascent": 7, "height": 8,
                          "chars": [ch], "_chat_emoji": True})
    for ch, file in PACK_ART:
        ns, path = file.split(":")
        assert os.path.exists(os.path.join(pack, "assets", ns, "textures", path)), file
        providers.append({"type": "bitmap", "file": file, "ascent": 7, "height": 8, "chars": [ch], "_chat_emoji": True})
    path = os.path.join(pack, "assets/minecraft/font/default.json")
    with open(path, encoding="utf-8") as f:
        font = json.load(f)
    mine = {p["chars"][0] for p in providers}
    # Out with an earlier run's (and anything else claiming these characters), then in front of everything,
    # so they win over unifont.
    kept = [p for p in font["providers"] if not (p.get("type") == "bitmap" and p.get("chars") and p["chars"][0] in mine)]
    for p in providers:
        p.pop("_chat_emoji")
    font["providers"] = providers + kept
    with open(path, "w", encoding="utf-8") as f:
        json.dump(font, f, indent=2, ensure_ascii=True)
        f.write("\n")
    if len(sys.argv) > 2:
        for ch, file in PACK_ART:
            ns, path = file.split(":")
            images.append(Image.open(os.path.join(pack, "assets", ns, "textures", path)).convert("RGBA").resize((16, 16), Image.NEAREST))
        cell = 16 * 6
        sheet = Image.new("RGBA", (cell * 9 + 8, cell * ((len(images) + 8) // 9) + 8), (54, 57, 63, 255))
        for i, im in enumerate(images):
            sheet.alpha_composite(im.resize((cell - 8, cell - 8), Image.NEAREST), (8 + (i % 9) * cell, 8 + (i // 9) * cell))
        sheet.save(sys.argv[2])
    print(f"{len(providers)} glyphs")


if __name__ == "__main__":
    main()

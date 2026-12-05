"""Chat emoji glyphs: a 16x16 texture for every emoji the plugin's chat lines and lore use, drawn in the style of the
pack's gem icons (bold pixel art, dark outline, top-left light), and the font providers that put them in place of
the unifont shapes.

    python3 tools/pack/chat_emoji.py <pack_dir> [preview.png]

<pack_dir> is the unzipped Solstice pack. Re-runnable: the providers are put back in front of the font every time.

Minecraft multiplies a glyph by its text colour. The ones always written after a colour that means something (the gem's
own colour before every 🔮, Heart Drainer's dark &8💘, Flux's aqua) are drawn in greys, so they come out in that
colour. The rest are written after &f and keep their own colours.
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


def shade(base, k):
    return tuple(max(0, min(255, int(c * k))) for c in base)


# ---------------------------------------------------------------- the greys (tinted by their text colour)

def crystal_ball():
    """🔮 before every Chapter 3 chat line, in the gem's colour: a glass orb sitting in a dark cradle."""
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    cx, cy, r = 7.5, 6.3, 5.8
    for y in range(16):
        for x in range(16):
            d = math.hypot(x + 0.5 - (cx + 0.5), y + 0.5 - (cy + 0.5))
            if d <= r:
                lx, ly = (x - cx) / r, (y - cy) / r
                v = 0.62 + 0.38 * max(0.0, -0.6 * lx - 0.75 * ly) - 0.22 * max(0.0, ly) ** 2
                v += 0.3 * max(0.0, 0.5 * lx + 0.7 * ly) * (d / r) ** 4  # light through the glass, low right
                v = max(0.4, min(1.0, v))
                g = int(255 * v)
                im.putpixel((x, y), (g, g, g, 255))
    for x, y in ((5, 2), (4, 3), (5, 3), (4, 4), (6, 2)):
        im.putpixel((x, y), (255, 255, 255, 255))  # the glint
    stand = ["...DMMMMMMMMD...", "..DMLLLLLLLLMD..", "..DDDDDDDDDDDD.."]
    pal = {"M": (120, 120, 120), "L": (170, 170, 170), "D": (75, 75, 75)}
    for i, row in enumerate(stand):
        for x, ch in enumerate(row):
            if ch != ".":
                im.putpixel((x, 12 + i), pal[ch] + (255,))
    return outline(im, GREY_OUTLINE)


def red_triangle():
    """🔺 "you need a Tier 2 gem", and the Tier 1 mark on the action bar: a bevelled triangle."""
    rows = ["................", "................", ".......WW.......", "......WWLL......", "......WLLL......",
            ".....WWLLLM.....", ".....WLLLLM.....", "....WWLLLLMM....", "....WLLLLLMM....", "...WWLLLLLLMM...",
            "...WLLLLLLLMM...", "..WWLLLLLLLLMM..", "..WMMMMMMMMMMD..", "..DDDDDDDDDDDD..", "................",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (215, 215, 215), "M": (165, 165, 165), "D": (115, 115, 115)}), GREY_OUTLINE)


def heart_arrow():
    """💘 Heart Drainer and Heart Lock (written dark, &8, in Chapter 3; pink in the lore)."""
    rows = ["................", ".............AA.", "............AAA.", "..WWW...LLL.AA..", ".WWLLL.LLLLA....",
            ".WLLLLLLLLALM...", ".WLLLLLLLALLM...", ".LLLLLLLALLLM...", "..LLLLLALLLM....", "..MLLLALLLMM....",
            "...MLALLLMM.....", "...AALLLMM......", "..AA.MLMM.......", ".AA...MM........", "................",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (215, 215, 215), "M": (150, 150, 150), "A": (110, 110, 110)}), GREY_OUTLINE)


def skull():
    """☠ the Heretic's Bloodsaws and a Bounty Hunter's hunt (dark red)."""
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


def comet():
    """☄ Flux's Energy Beam and Ground (aqua): a bright head with a streaming tail."""
    rows = ["................", "................", "M...............", ".MM.............", "..LMM...........",
            "..MLLM..........", "...LLLMM........", "....LLLLLWW.....", ".....LLLWWWWW...", "......LWWWWWWL..",
            ".......WWWWWWL..", "........WWWWWL..", ".........WWWLM..", "..........LLM...", "................",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (205, 205, 205), "M": (140, 140, 140)}), GREY_OUTLINE)


def cyclone():
    """🌀 Kinetic Overdrive (aqua): a three-turn spiral."""
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    cx, cy = 7.5, 7.5
    t = 0.0
    while t < 3 * 2 * math.pi:
        r = 0.6 + t * 0.34
        x, y = int(round(cx + r * math.cos(t))), int(round(cy + r * math.sin(t)))
        if 0 < x < 15 and 0 < y < 15:
            g = int(150 + 105 * (t / (6 * math.pi)))
            im.putpixel((x, y), (g, g, g, 255))
        t += 0.05
    return outline(im, GREY_OUTLINE)


def bolt():
    """⚡ Flux charging on the action bar (aqua) and Flux's own mark."""
    rows = ["................", ".........WWW....", "........WLLM....", ".......WLLM.....", "......WLLM......",
            ".....WLLLWWWW...", "....WLLLLLLLM...", "....MMMMLLLM....", "......WLLLM.....", ".....WLLM.......",
            "....WLLM........", "....WLM.........", "...WLM..........", "...WM...........", "...M............",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (215, 215, 215), "M": (150, 150, 150)}), GREY_OUTLINE)


# ---------------------------------------------------------------- full colour (written after &f)

def fencer():
    """🤺 Frailer and Nullify: a red rapier with a gold basket hilt."""
    rows = ["................", ".............WW.", "............WSW.", "...........WSD..", "..........WSD...",
            ".........WSD....", "........WSD.....", ".......WSD......", "..GG..WSD.......", "..GYGWSD........",
            "...GRRD.........", "...RRR..........", "..RRDGG.........", ".RRD..GG........", ".RD.............",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "S": (205, 214, 224), "D": (128, 138, 152), "G": (247, 196, 58),
                               "Y": (255, 236, 140), "R": (209, 22, 22)}))


def cloud():
    """☁ Breezy Bash: a puffy white cloud."""
    rows = ["................", "................", "................", "......WWW.......", ".....WWWWW......",
            "...WWWWWWWWW....", "..WWWWWWWWWWLW..", ".WWWWWWWWWWWWWL.", ".WWWWWWWWWWWWLL.", ".LWWWWWWWWWWLLM.",
            "..LLLWWWWLLLLM..", "...MMMLLLLMMM...", "................", "................", "................",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (214, 226, 238), "M": (160, 176, 196)}))


def clover():
    """🍀 Unfortunate: a four-leaf clover with a stem."""
    rows = ["................", "...GGG..GGG.....", "..GLLGGGLLGG....", "..GLGGGGGLGG....", "...GGDGGDGG.....",
            ".GGGGDDDDGGGG...", "GLLGGGDDGGGLLG..", "GLGGGDDDDGGGLG..", ".GGGGDGGDGGGG...", "...GGGDGGGG.....",
            "..GLGG.DGLGG....", "..GGGG..DGGG....", "...GG....D......", ".........D......", "..........D.....",
            "................"]
    return outline(grid(rows, {"G": (46, 186, 62), "L": (140, 232, 120), "D": (20, 110, 40)}))


def sparkling_heart():
    """💖 Life Circle and Privilege Precinct: a pink heart with sparkles."""
    rows = ["Y..............Y", "...............Y", "..PPP...PPP.....", ".PWWPP.PPPPP....", ".PWPPPPPPPPPD...",
            ".PPPPPPPPPPPD...", ".PPPPPPPPPPPD...", "..PPPPPPPPPD..Y.", "..DPPPPPPPDD.YYY", "...DPPPPPDD...Y.",
            "....DPPPDD......", ".....DPDD.......", "......DD........", ".Y..............", "YYY.............",
            ".Y.............."]
    return outline(grid(rows, {"P": (255, 92, 178), "W": (255, 214, 236), "D": (196, 32, 118), "Y": (255, 240, 150)}))


def storm():
    """🌩 Speedy Storm: a grey thundercloud and a yellow bolt."""
    rows = ["................", "......LLL.......", "....LLWWWL......", "..LLWWWWWWLL....", ".LWWWWWWWWWWL...",
            ".LWWWWWWWWWWWL..", ".MLLLLLLLLLLLM..", "..MMMMYYMMMMM...", "......YY........", ".....YYYYY......",
            ".......YY.......", "......YY........", ".....YY.........", ".....Y..........", "................",
            "................"]
    return outline(grid(rows, {"W": (196, 204, 216), "L": (150, 158, 172), "M": (98, 104, 118), "Y": (255, 222, 40)}))


def firecracker():
    """🧨 Fireball: a red stick of dynamite with a lit fuse."""
    rows = ["...........Y.Y..", "............O...", "...........YOY..", "..........K.....", ".........K......",
            "......RRK.......", ".....RRWRR......", "....RRWRRRD.....", "...RRWRRRDD.....", "..GGGGGGGGG.....",
            "..RRRRRRDD......", ".RRWRRRDD.......", ".RWRRRDD........", ".RRRRDD.........", "..RDD...........",
            "................"]
    return outline(grid(rows, {"R": (220, 40, 30), "W": (255, 140, 120), "D": (140, 16, 16), "G": (255, 214, 90),
                               "K": (70, 50, 40), "Y": (255, 236, 80), "O": (255, 140, 30)}))


def crossed_swords():
    """⚔ Chad Strength: two steel swords with gold guards."""
    rows = ["W..............W", "WS............SW", ".WS..........SW.", "..WS........SW..", "...WS......SW...",
            "....WS....SW....", ".....WS..SW.....", "......WSSW......", "......SWWS......", ".....SW..WS.....",
            "..GGSW....WSGG..", "...GGW....WGG...", "..BBGG....GGBB..", ".BB..........BB.", "BB............BB",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "S": (176, 188, 204), "G": (247, 196, 58), "B": (120, 72, 40)}))


def money_wings():
    """💸 Rich Rush: a green banknote flying on white wings."""
    rows = ["................", "................", "W..............W", "WW............WW", "WWW..........WWW",
            ".WWW........WWW.", ".LWWGGGGGGGGWWL.", "..LWGLGGGGLGWL..", "...GGGGYYGGGG...", "...GLGYGGYGLG...",
            "...GGGGYYGGGG...", "...GLGGGGGGLG...", "...GGGGGGGGGG...", "...DDDDDDDDDD...", "................",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (200, 210, 226), "G": (82, 188, 82), "Y": (214, 250, 190),
                               "D": (30, 110, 40)}))


def dagger():
    """🔪 Phantom Daggers: Astra's violet blade."""
    rows = ["................", "..............W.", ".............WP.", "............WPD.", "...........WPD..",
            "..........WPD...", ".........WPD....", "........WPD.....", "...G...WPD......", "....G.WPD.......",
            ".....GPD........", "....BBG.........", "...BBD.G........", "..BBD...........", ".GD.............",
            "................"]
    return outline(grid(rows, {"W": (236, 210, 255), "P": (168, 92, 240), "D": (96, 40, 160), "G": (247, 196, 58),
                               "B": (70, 44, 90)}))


def ghost():
    """👻 Astral Projection and Spook: a little white ghost."""
    rows = ["................", ".....WWWWW......", "....WWWWWWW.....", "...WWWWWWWWW....", "...WWKWWWKWWL...",
            "...WWKWWWKWWL...", "...WWWWWWWWWL...", "...WWWWKKWWWL...", "...WWWWKKWWWL...", "...WWWWWWWWLL...",
            "...WWWWWWWWLL...", "...WWWWWWWLLL...", "...WW.WWW.WLL...", "...W...W...L....", "................",
            "................"]
    return outline(grid(rows, {"W": (250, 250, 255), "L": (196, 200, 226), "K": (40, 30, 60)}))


def boot():
    """🥾 Fire's Crisp: a brown hiking boot."""
    rows = ["................", "....BBBBB.......", "....BLLLB.......", "....BLYLB.......", "....BLLLB.......",
            "....BLYLB.......", "....BLLLBB......", "....BLLLLBBB....", "...BLLLLLLLBB...", "...BLLLLLLLLBB..",
            "...BLLLLLLLLLB..", "...KKKKKKKKKKKK.", "...KDKDKDKDKDKK.", "................", "................",
            "................"]
    return outline(grid(rows, {"B": (120, 72, 36), "L": (170, 108, 56), "Y": (240, 210, 120), "K": (48, 36, 30),
                               "D": (90, 80, 70)}))


def double_up():
    """⏫ Dash: two white chevrons."""
    rows = ["................", ".......WW.......", "......WWWW......", ".....WWLLWW.....", "....WWL..LWW....",
            "...WWL....LWW...", "...WL..WW..LW...", "......WWWW......", ".....WWLLWW.....", "....WWL..LWW....",
            "...WWL....LWW...", "...WL......LW...", "................", "................", "................",
            "................"]
    return outline(grid(rows, {"W": (255, 255, 255), "L": (200, 210, 226)}))


def target():
    """🎯 a red and white bullseye with a dart."""
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    cx, cy = 7.0, 8.0
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - cx, y - cy)
            if d <= 6.2:
                band = int(d / 1.6)
                c = (225, 30, 30) if band % 2 == 0 else (255, 255, 255)
                if d > 5.4: c = shade(c, 0.8)
                im.putpixel((x, y), c + (255,))
    for i in range(5):
        im.putpixel((8 + i, 7 - i), (90, 60, 40, 255))
    for x, y in ((13, 1), (14, 1), (13, 2), (12, 1), (14, 2)):
        im.putpixel((x, y), (60, 180, 255, 255))
    return outline(im)


def lock():
    """🔒 a gold padlock."""
    rows = ["................", "......SSSS......", ".....SS..SS.....", ".....S....S.....", ".....S....S.....",
            "....GGGGGGGG....", "....GYYYYYYG....", "....GYYYYYYD....", "....GYYKKYYD....", "....GYYKKYYD....",
            "....GYYYKYYD....", "....GYYYYYYD....", "....DDDDDDDD....", "................", "................",
            "................"]
    return outline(grid(rows, {"S": (190, 196, 206), "G": (247, 196, 58), "Y": (255, 220, 96), "D": (176, 120, 24),
                               "K": (70, 44, 20)}))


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


# The table: character, file name, drawing. 🧑 and 🤼 use the pack's own solo and group icons.
GLYPHS = [
    ("\U0001F52E", "crystal_ball", crystal_ball), ("\U0001F53A", "red_triangle", red_triangle),
    ("\U0001F498", "heart_arrow", heart_arrow), ("☠", "skull", skull), ("⛓", "chains", chains),
    ("☄", "comet", comet), ("\U0001F300", "cyclone", cyclone), ("⚡", "bolt", bolt),
    ("\U0001F93A", "fencer", fencer), ("☁", "cloud", cloud), ("\U0001F340", "clover", clover),
    ("\U0001F496", "sparkling_heart", sparkling_heart), ("\U0001F329", "storm", storm),
    ("\U0001F9E8", "firecracker", firecracker), ("⚔", "crossed_swords", crossed_swords),
    ("\U0001F4B8", "money_wings", money_wings), ("\U0001F52A", "dagger", dagger), ("\U0001F47B", "ghost", ghost),
    ("\U0001F97E", "boot", boot), ("⏫", "double_up", double_up), ("\U0001F3AF", "target", target),
    ("\U0001F512", "lock", lock), ("❌", "cross_mark", cross_mark), ("⭐", "star", lambda: star(False)),
    ("\U0001F31F", "glowing_star", lambda: star(True)), ("\U0001F4E6", "crate", crate),
]
REUSED = [("\U0001F9D1", "blissgems:gems/icons/solo.png"), ("\U0001F93C", "blissgems:gems/icons/group.png")]


def main():
    pack = sys.argv[1]
    tex = os.path.join(pack, "assets/blissgems/textures/font/emoji")
    os.makedirs(tex, exist_ok=True)
    providers = []
    images = []
    for ch, name, draw in GLYPHS:
        im = draw()
        assert im.size == (16, 16)
        im.save(os.path.join(tex, name + ".png"))
        images.append(im)
        providers.append({"type": "bitmap", "file": f"blissgems:font/emoji/{name}.png", "ascent": 7, "height": 8,
                          "chars": [ch], "_chat_emoji": True})
    for ch, file in REUSED:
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
        cell = 16 * 6
        sheet = Image.new("RGBA", (cell * 9 + 8, cell * 3 + 8), (54, 57, 63, 255))
        for i, im in enumerate(images):
            sheet.alpha_composite(im.resize((cell - 8, cell - 8), Image.NEAREST), (8 + (i % 9) * cell, 8 + (i // 9) * cell))
        sheet.save(sys.argv[2])
    print(f"{len(providers)} glyphs")


if __name__ == "__main__":
    main()

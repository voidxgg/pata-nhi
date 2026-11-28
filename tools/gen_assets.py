#!/usr/bin/env python3
"""
Generates the Soulbound resource pack (textures, 3D item models, item definitions, fonts, sounds).

Usage:  python3 tools/gen_assets.py          (needs Pillow:  pip install pillow)
Output: resourcepack/   (zip its CONTENTS so pack.mcmeta is at the root of the zip)
"""
import colorsys
import json
import math
import os
import random
import re
import shutil
import sys

from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import icons as pixel_icons

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "resourcepack")
NS = "soulbound"
A = os.path.join(OUT, "assets", NS)

# ---------------------------------------------------------------- power colours (read from the Java source)
def read_colours():
    cols = {}
    for fn in ("PowersAM.java", "PowersNZ.java"):
        src = open(os.path.join(ROOT, "src/main/java/dev/soulbound", fn), encoding="utf-8").read()
        for m in re.finditer(r"r\('([A-Z])',\s*\"([^\"]+)\",\s*\"(#[0-9A-Fa-f]{6})\"", src):
            cols[m.group(1)] = (m.group(2), m.group(3))
    return cols


COLS = read_colours()
if len(COLS) != 26:
    sys.exit("expected 26 powers, found %d" % len(COLS))


# ---------------------------------------------------------------- helpers
def h2r(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def mix(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def rot_hue(c, deg):
    r, g, b = [x / 255 for x in c]
    h, s, v = colorsys.rgb_to_hsv(r, g, b)
    h = (h + deg / 360.0) % 1
    s = max(s, 0.55)
    v = max(v, 0.75)
    r, g, b = colorsys.hsv_to_rgb(h, s, v)
    return (int(r * 255), int(g * 255), int(b * 255))


def pal(base):
    return {
        "base": base,
        "light": mix(base, (255, 255, 255), 0.5),
        "dark": mix(base, (0, 0, 0), 0.6),
        "glow": mix(base, (255, 255, 255), 0.85),
        "accent": rot_hue(base, 150),
        "deep": mix(base, (0, 0, 0), 0.8),
    }


def font(size):
    try:
        return ImageFont.load_default(size=size)
    except Exception:
        return ImageFont.load_default()


def save(img, *path):
    p = os.path.join(A, *path)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    img.save(p)


def write_json(obj, *path):
    p = os.path.join(A, *path)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        json.dump(obj, f, indent=1)


# ---------------------------------------------------------------- 64x64 palette sheet (4x4 swatches of 16px)
def grad(draw, x0, y0, w, h, c0, c1):
    for y in range(h):
        t = y / max(1, h - 1)
        draw.line([(x0, y0 + y), (x0 + w - 1, y0 + y)], fill=mix(c0, c1, t) + (255,))


def sheet(base, letter, metal=None):
    """Return a 64x64 sheet. Swatch (row, col) -> pixels [col*16, row*16, +16, +16]."""
    p = pal(base)
    im = Image.new("RGBA", (64, 64), (0, 0, 0, 255))
    d = ImageDraw.Draw(im)
    S = 16
    # row 0: light / base / dark / glow
    grad(d, 0 * S, 0, S, S, p["glow"], p["light"])
    grad(d, 1 * S, 0, S, S, p["light"], p["base"])
    grad(d, 2 * S, 0, S, S, p["base"], p["dark"])
    for y in range(S):
        for x in range(S):
            dist = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5 / 10.6
            c = mix((255, 255, 255), p["light"], min(1, dist))
            im.putpixel((3 * S + x, y), c + (255,))
    # row 1: metal light / base / dark / gold
    mt = metal or ((214, 218, 224), (174, 180, 189), (141, 150, 161), (74, 81, 91))
    grad(d, 0 * S, S, S, S, mt[0], mt[1])
    grad(d, 1 * S, S, S, S, mt[1], mt[2])
    grad(d, 2 * S, S, S, S, mt[2], mt[3])
    grad(d, 3 * S, S, S, S, (242, 207, 107), (184, 138, 44))
    # row 2: grip dark / grip wrap / accent / accent dark
    d.rectangle([0, 2 * S, S - 1, 3 * S - 1], fill=(42, 32, 48, 255))
    d.rectangle([S, 2 * S, 2 * S - 1, 3 * S - 1], fill=(42, 32, 48, 255))
    for k in range(-S, S, 4):
        d.line([(S + k, 2 * S), (S + k + S, 3 * S - 1)], fill=mix(p["base"], (40, 30, 50), 0.4) + (255,), width=2)
    grad(d, 2 * S, 2 * S, S, S, p["accent"], mix(p["accent"], (0, 0, 0), 0.4))
    grad(d, 3 * S, 2 * S, S, S, mix(p["accent"], (0, 0, 0), 0.5), mix(p["accent"], (0, 0, 0), 0.75))
    # row 3: letter tile / ring / energy / void
    d.rectangle([0, 3 * S, S - 1, 4 * S - 1], fill=p["deep"] + (255,))
    d.rectangle([0, 3 * S, S - 1, 4 * S - 1], outline=p["light"] + (255,), width=1)
    d.rectangle([1, 3 * S + 1, S - 2, 4 * S - 2], outline=p["base"] + (255,), width=1)
    f = font(13)
    d.text((S / 2 + 0.5, 3 * S + S / 2), letter, font=f, fill=p["glow"] + (255,), anchor="mm")
    for i in range(8):
        c = [p["accent"], p["dark"], p["light"], p["base"]][i % 4]
        d.rectangle([S + i, 3 * S + i, 2 * S - 1 - i, 4 * S - 1 - i], outline=c + (255,))
    for k in range(-S, S, 5):
        d.line([(2 * S + k, 3 * S), (2 * S + k + S, 4 * S - 1)], fill=p["light"] + (255,), width=2)
    d.rectangle([2 * S, 3 * S, 3 * S - 1, 4 * S - 1], fill=None)
    d.rectangle([3 * S, 3 * S, 4 * S - 1, 4 * S - 1], fill=(8, 6, 14, 255))
    for (x, y) in ((3, 4), (9, 2), (12, 11), (5, 12), (10, 7)):
        im.putpixel((3 * S + x, 3 * S + y), p["base"] + (255,))
    return im



# ---------------------------------------------------------------- METAL + MAGIC sheet (relic, fragment, gauntlet, crowns)
def _clamp(v):
    return max(0, min(255, int(v)))


def _tint(c, f):
    return tuple(_clamp(c[i] * f) for i in range(3))


def brushed(c0, c1, seed, streak=9):
    """brushed-metal swatch: vertical gradient, per-row streaks, bevelled edge."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        base = mix(c0, c1, y / 15.0)
        n = rnd.randint(-streak, streak)
        for x in range(16):
            j = rnd.randint(-3, 3)
            im.putpixel((x, y), tuple(_clamp(base[k] + n + j) for k in range(3)) + (255,))
    for k in range(16):
        im.putpixel((k, 0), tuple(_clamp(v + 40) for v in im.getpixel((k, 0))[:3]) + (255,))
        im.putpixel((0, k), tuple(_clamp(v + 28) for v in im.getpixel((0, k))[:3]) + (255,))
        im.putpixel((k, 15), tuple(_clamp(v - 45) for v in im.getpixel((k, 15))[:3]) + (255,))
        im.putpixel((15, k), tuple(_clamp(v - 35) for v in im.getpixel((15, k))[:3]) + (255,))
    return im


def crystal(base, f, seed):
    """faceted crystal swatch; f = overall brightness factor."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (16, 16))
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, 15, 15], fill=_tint(base, 0.7 * f) + (255,))
    d.polygon([(0, 0), (15, 0), (8, 8)], fill=mix(_tint(base, f), (255, 255, 255), 0.5) + (255,))
    d.polygon([(0, 0), (8, 8), (0, 15)], fill=_tint(base, 1.0 * f) + (255,))
    d.polygon([(15, 0), (15, 15), (8, 8)], fill=_tint(base, 0.62 * f) + (255,))
    d.polygon([(0, 15), (15, 15), (8, 8)], fill=_tint(base, 0.42 * f) + (255,))
    d.line([(0, 0), (8, 8)], fill=(255, 255, 255, 200))
    d.line([(15, 0), (8, 8)], fill=mix(base, (255, 255, 255), 0.6) + (255,))
    d.line([(0, 15), (8, 8)], fill=mix(base, (255, 255, 255), 0.35) + (255,))
    d.line([(15, 15), (8, 8)], fill=_tint(base, 0.3) + (255,))
    for _ in range(5):
        x, y = rnd.randint(1, 14), rnd.randint(1, 14)
        im.putpixel((x, y), (255, 255, 255, 255))
    return im


def glow_line(d, pts, col, w=1):
    d.line(pts, fill=col + (70,), width=w + 2)
    d.line(pts, fill=mix(col, (255, 255, 255), 0.35) + (255,), width=w)


def msheet(base, letter, steel=((214, 220, 228), (166, 174, 186), (112, 120, 134), (58, 64, 76))):
    """64x64 sheet, 4x4 swatches of 16px (same coordinates as the old sheet)."""
    p = pal(base)
    im = Image.new("RGBA", (64, 64), (0, 0, 0, 255))
    S = 16
    # row 0: crystal facets (light / base / dark / glowing core)
    im.paste(crystal(base, 1.25, 1), (0, 0))
    im.paste(crystal(base, 1.0, 2), (S, 0))
    im.paste(crystal(base, 0.7, 3), (2 * S, 0))
    core = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            dist = math.hypot(x - 7.5, y - 7.5) / 10.6
            core.putpixel((x, y), mix((255, 255, 255), p["light"], min(1, dist)) + (255,))
    im.paste(core, (3 * S, 0))
    # row 1: steel light / steel / steel dark / gold
    im.paste(brushed(steel[0], steel[1], 11), (0, S))
    im.paste(brushed(steel[1], steel[2], 12), (S, S))
    im.paste(brushed(steel[2], steel[3], 13), (2 * S, S))
    im.paste(brushed((250, 220, 120), (176, 128, 40), 14, 12), (3 * S, S))
    # row 2: rune plate / riveted plate / glowing inlay / dark accent
    rune = brushed((60, 62, 80), (30, 30, 44), 21, 5)
    d = ImageDraw.Draw(rune)
    glow_line(d, [(8, 2), (8, 13)], p["accent"] if False else p["light"])
    glow_line(d, [(8, 3), (12, 6)], p["light"])
    glow_line(d, [(8, 8), (12, 11)], p["light"])
    glow_line(d, [(4, 6), (8, 9)], p["light"])
    im.paste(rune, (0, 2 * S))
    riv = brushed(steel[1], steel[2], 22, 7)
    d = ImageDraw.Draw(riv)
    for (x, y) in ((2, 2), (12, 2), (2, 12), (12, 12)):
        d.rectangle([x, y, x + 1, y + 1], fill=steel[0] + (255,))
        d.point((x + 1, y + 1), fill=steel[3] + (255,))
    d.line([(4, 7), (11, 7)], fill=steel[3] + (255,))
    d.line([(4, 8), (11, 8)], fill=steel[0] + (255,))
    im.paste(riv, (S, 2 * S))
    inlay = brushed((38, 36, 54), (20, 18, 32), 23, 4)
    d = ImageDraw.Draw(inlay)
    glow_line(d, [(0, 4), (5, 4), (5, 9), (11, 9), (11, 14), (15, 14)], p["light"])
    glow_line(d, [(0, 12), (3, 12), (3, 7), (8, 7), (8, 2), (15, 2)], p["base"])
    im.paste(inlay, (2 * S, 2 * S))
    dk = brushed(_tint(base, 0.35), _tint(base, 0.15), 24, 5)
    d = ImageDraw.Draw(dk)
    for (x, y) in ((3, 4), (11, 3), (8, 11), (13, 12), (4, 13)):
        d.point((x, y), fill=p["light"] + (255,))
    im.paste(dk, (3 * S, 2 * S))
    # row 3: letter plaque / engraved ring band / energy swirl / void
    pl = brushed((250, 220, 120), (176, 128, 40), 31, 8)
    d = ImageDraw.Draw(pl)
    d.rectangle([2, 2, 13, 13], fill=p["deep"] + (255,))
    d.rectangle([2, 2, 13, 13], outline=(120, 84, 24, 255))
    f = font(13)
    d.text((8.5, 8.5), letter, font=f, fill=p["dark"] + (255,), anchor="mm")
    d.text((8, 8), letter, font=f, fill=mix(p["glow"], (255, 255, 255), 0.4) + (255,), anchor="mm")
    im.paste(pl, (0, 3 * S))
    band = brushed(steel[0], steel[2], 32, 6)
    d = ImageDraw.Draw(band)
    d.line([(0, 8), (15, 8)], fill=p["light"] + (255,))
    d.line([(0, 7), (15, 7)], fill=p["base"] + (150,))
    for x in range(1, 16, 4):
        d.line([(x, 2), (x, 5)], fill=steel[3] + (255,))
        d.line([(x, 10), (x, 13)], fill=steel[3] + (255,))
    im.paste(band, (S, 3 * S))
    en = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            a = math.atan2(y - 7.5, x - 7.5)
            r = math.hypot(x - 7.5, y - 7.5)
            v = (math.sin(a * 3 + r * 0.9) + 1) / 2
            c = mix(p["base"], p["glow"], v * (1 - min(1, r / 11.0) * 0.5))
            en.putpixel((x, y), c + (255,))
    im.paste(en, (2 * S, 3 * S))
    vd = Image.new("RGBA", (16, 16), (8, 6, 14, 255))
    rnd = random.Random(41)
    for _ in range(10):
        vd.putpixel((rnd.randint(0, 15), rnd.randint(0, 15)), mix(p["base"], (255, 255, 255), rnd.random()) + (255,))
    im.paste(vd, (3 * S, 3 * S))
    return im


# ---------------------------------------------------------------- model helpers (swatch (row,col) -> uv in 16-space)
def uv(sw):
    r, c = sw
    return {"uv": [c * 4, r * 4, c * 4 + 4, r * 4 + 4], "texture": "#0"}


def box(frm, to, faces, rot=None):
    """faces: dict face->(row,col) or a single (row,col) for all faces."""
    if isinstance(faces, tuple):
        faces = {k: faces for k in ("north", "east", "south", "west", "up", "down")}
    el = {"from": list(frm), "to": list(to), "faces": {k: uv(v) for k, v in faces.items()}}
    if rot:
        el["rotation"] = rot
    return el


LIGHT, BASE, DARK, GLOW = (0, 0), (0, 1), (0, 2), (0, 3)
MLIGHT, MBASE, MDARK, GOLD = (1, 0), (1, 1), (1, 2), (1, 3)
GRIP, WRAP, ACC, ACCD = (2, 0), (2, 1), (2, 2), (2, 3)
LETTER, RING, ENERGY, VOID = (3, 0), (3, 1), (3, 2), (3, 3)
RUNE, PLATE, INLAY, DEEP = (2, 0), (2, 1), (2, 2), (2, 3)
BAND = (3, 1)


def display_block():
    return {
        "gui": {"rotation": [30, 45, 0], "translation": [0, 0, 0], "scale": [0.85, 0.85, 0.85]},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.5, 0.5, 0.5]},
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
        "head": {"rotation": [0, 180, 0], "translation": [0, 13, 7], "scale": [1, 1, 1]},
        "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
        "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
        "firstperson_righthand": {"rotation": [0, -90, 25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
        "firstperson_lefthand": {"rotation": [0, 90, -25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
    }


def display_sword():
    # same transforms as vanilla item/handheld
    return {
        "thirdperson_righthand": {"rotation": [0, -90, 55], "translation": [0, 4.0, 0.5], "scale": [0.85, 0.85, 0.85]},
        "thirdperson_lefthand": {"rotation": [0, 90, -55], "translation": [0, 4.0, 0.5], "scale": [0.85, 0.85, 0.85]},
        "firstperson_righthand": {"rotation": [0, -90, 25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
        "firstperson_lefthand": {"rotation": [0, 90, -25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5]},
        "head": {"rotation": [0, 180, 0], "translation": [0, 13, 7], "scale": [1, 1, 1]},
        "fixed": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
    }


def sq_ring(el, cx, cy, ap, th, z0, z1, face, rot=None, plane="xy"):
    """square ring of four bars; plane 'xy' (front facing) or 'xz' (horizontal)."""
    h = ap
    bars = [((-h - th / 2, -h - th / 2), (h + th / 2, -h + th / 2)), ((-h - th / 2, h - th / 2), (h + th / 2, h + th / 2)),
            ((-h - th / 2, -h + th / 2), (-h + th / 2, h - th / 2)), ((h - th / 2, -h + th / 2), (h + th / 2, h - th / 2))]
    for (a0, b0), (a1, b1) in bars:
        if plane == "xy":
            frm, to = (cx + a0, cy + b0, z0), (cx + a1, cy + b1, z1)
        else:
            frm, to = (cx + a0, z0, cy + b0), (cx + a1, z1, cy + b1)
        el.append(box(frm, to, face, rot))


def relic_model(l):
    tex = "%s:item/relic_%s" % (NS, l.lower())
    el = []
    rY = {"origin": [8, 8, 8], "axis": "y", "angle": 45}
    rZ = {"origin": [8, 8, 8], "axis": "z", "angle": 45}
    rX = {"origin": [8, 8, 8], "axis": "x", "angle": 45}
    # crystal core: three crossed shards + a bright heart
    el.append(box((6.4, 3.0, 6.4), (9.6, 13.0, 9.6), {"north": LIGHT, "south": BASE, "east": BASE, "west": LIGHT, "up": GLOW, "down": DARK}, rY))
    el.append(box((6.4, 3.0, 6.4), (9.6, 13.0, 9.6), {"north": BASE, "south": LIGHT, "east": DARK, "west": BASE, "up": GLOW, "down": DARK}, rZ))
    el.append(box((6.4, 3.0, 6.4), (9.6, 13.0, 9.6), {"north": DARK, "south": BASE, "east": LIGHT, "west": BASE, "up": GLOW, "down": DARK}, rX))
    el.append(box((6.9, 6.9, 6.9), (9.1, 9.1, 9.1), ENERGY, rY))
    # gimbal: front square ring (runes) + turned inner ring + horizontal ring
    sq_ring(el, 8, 8, 6.4, 1.2, 7.3, 8.7, {k: RUNE for k in ("north", "south", "east", "west", "up", "down")})
    sq_ring(el, 8, 8, 4.8, 0.9, 7.55, 8.45, MBASE, rZ)
    sq_ring(el, 8, 8, 5.6, 1.0, 7.45, 8.55, BAND, rY, plane="xz")
    # gold studs on the corners + plaque with the power letter
    for (x, y) in ((1.6, 1.6), (12.8, 1.6), (1.6, 12.8), (12.8, 12.8)):
        el.append(box((x, y, 7.1), (x + 1.6, y + 1.6, 8.9), GOLD))
    el.append(box((6.3, 0.2, 7.2), (9.7, 1.8, 8.8), {"south": LETTER, "north": GOLD, "east": GOLD, "west": GOLD, "up": GOLD, "down": GOLD}))
    return {"gui_light": "front", "textures": {"0": tex, "particle": tex}, "elements": el, "display": display_block()}


def crown_model(kind):
    """floating crown (item display). kind 'r' = golden royal crown, 'u' = tall spirit crown."""
    tex = "%s:item/fx_crown_%s" % (NS, kind)
    el = []
    tall = 4.2 if kind == "r" else 6.0
    th = 1.5 if kind == "r" else 1.1
    # band
    el.append(box((3.4, 4.5, 3.4), (12.6, 7.4, 4.6), MBASE))
    el.append(box((3.4, 4.5, 11.4), (12.6, 7.4, 12.6), MBASE))
    el.append(box((3.4, 4.5, 4.6), (4.6, 7.4, 11.4), MBASE))
    el.append(box((11.4, 4.5, 4.6), (12.6, 7.4, 11.4), MBASE))
    el.append(box((3.3, 7.2, 3.3), (12.7, 7.9, 12.7), GOLD))
    el.append(box((3.3, 4.2, 3.3), (12.7, 4.8, 12.7), GOLD))
    # corner spikes (tall) and edge spikes (short)
    for (x, z) in ((3.4, 3.4), (11.0, 3.4), (3.4, 11.0), (11.0, 11.0)):
        el.append(box((x, 7.5, z), (x + 1.6, 7.5 + tall * 0.6, z + 1.6), GOLD))
        el.append(box((x + 0.35, 7.5 + tall * 0.6, z + 0.35), (x + 1.25, 7.5 + tall, z + 1.25), GOLD))
    for (x, z) in ((7.2, 3.4), (7.2, 11.2), (3.4, 7.2), (11.2, 7.2)):
        el.append(box((x, 7.5, z), (x + 1.6, 7.5 + tall * 0.45, z + 1.2 if x == 7.2 else z + 1.6), MLIGHT))
        el.append(box((x + 0.4, 7.5 + tall * 0.45, z + 0.3), (x + 1.2, 7.5 + tall * 0.8, z + 0.9), MLIGHT))
    # gems: front centre + sides
    el.append(box((7.0, 4.9, 12.5), (9.0, 7.0, 13.2), {"south": ENERGY, "north": ENERGY, "east": ENERGY, "west": ENERGY, "up": GLOW, "down": ENERGY}))
    el.append(box((3.2, 4.9, 7.0), (3.9, 7.0, 9.0), ENERGY))
    el.append(box((12.1, 4.9, 7.0), (12.8, 7.0, 9.0), ENERGY))
    el.append(box((7.0, 4.9, 2.8), (9.0, 7.0, 3.5), ENERGY))
    return {"gui_light": "front", "textures": {"0": tex, "particle": tex}, "elements": el, "display": display_block()}


STYLES = [
    dict(bw=2.4, L=12.8, gw=3.2, spikes=0, wings=False),
    dict(bw=3.2, L=12.2, gw=3.8, spikes=0, wings=True),
    dict(bw=1.8, L=13.2, gw=3.0, spikes=3, wings=False),
    dict(bw=2.8, L=12.4, gw=4.2, spikes=2, wings=True),
    dict(bw=3.6, L=11.8, gw=3.4, spikes=0, wings=False),
    dict(bw=2.2, L=12.8, gw=4.4, spikes=4, wings=True),
]


def blade_model(l):
    tex = "%s:item/blade_%s" % (NS, l.lower())
    st = STYLES[(ord(l) - 65) % len(STYLES)]
    bw, L, gw = st["bw"], st["L"], st["gw"]
    R = {"origin": [8, 8, 8], "axis": "z", "angle": -45}
    el = []
    el.append(box((7.2, -3.3, 7.2), (8.8, -1.6, 8.8), GOLD, R))                            # pommel
    el.append(box((7.4, -1.6, 7.4), (8.6, 3.4, 8.6), {"north": GRIP, "south": GRIP, "east": WRAP, "west": WRAP, "up": GRIP, "down": GRIP}, R))  # grip
    el.append(box((8 - gw, 3.4, 7.0), (8 + gw, 5.0, 9.0), MBASE, R))                       # guard
    el.append(box((7.1, 3.1, 8.9), (8.9, 5.3, 9.4), {"south": LETTER, "north": MDARK, "east": MDARK, "west": MDARK, "up": GOLD, "down": GOLD}, R))  # letter gem
    if st["wings"]:
        el.append(box((8 - gw - 1.3, 4.2, 7.4), (8 - gw, 5.9, 8.6), MLIGHT, R))
        el.append(box((8 + gw, 4.2, 7.4), (8 + gw + 1.3, 5.9, 8.6), MLIGHT, R))
    top = 5.0 + L
    el.append(box((8 - bw / 2, 5.0, 7.55), (8 + bw / 2, top, 8.45),
                  {"north": BASE, "south": BASE, "east": LIGHT, "west": LIGHT, "up": LIGHT, "down": DARK}, R))   # blade
    el.append(box((8 - 0.35, 5.4, 8.45), (8 + 0.35, top - 1.2, 8.7), GLOW, R))             # glowing fuller (front)
    el.append(box((8 - 0.35, 5.4, 7.3), (8 + 0.35, top - 1.2, 7.55), GLOW, R))             # glowing fuller (back)
    el.append(box((8 - bw / 4, top, 7.8), (8 + bw / 4, top + 1.5, 8.2), LIGHT, R))         # tip
    for k in range(st["spikes"]):
        y = 7.0 + k * 2.6
        el.append(box((8 - bw / 2 - 0.9, y, 7.8), (8 - bw / 2, y + 1.0, 8.2), LIGHT, R))
        el.append(box((8 + bw / 2, y, 7.8), (8 + bw / 2 + 0.9, y + 1.0, 8.2), LIGHT, R))
    return {"gui_light": "front", "textures": {"0": tex, "particle": tex}, "elements": el, "display": display_sword()}


def fist_model():
    """Silver battle gauntlet pointing DOWN, knuckles facing south: fluted forearm, gold bands, curled plated fingers, glowing rune."""
    tex = "%s:item/fx_fist" % NS
    el = []
    # forearm vambrace with ridges and gold bands
    el.append(box((4.6, 10.4, 4.6), (11.4, 16, 11.4), MBASE))
    el.append(box((4.2, 14.6, 4.2), (11.8, 15.9, 11.8), GOLD))
    el.append(box((4.2, 11.0, 4.2), (11.8, 12.2, 11.8), GOLD))
    el.append(box((3.6, 11.0, 6.0), (4.6, 15.5, 10.0), MDARK))     # side fins
    el.append(box((11.4, 11.0, 6.0), (12.4, 15.5, 10.0), MDARK))
    el.append(box((6.0, 12.4, 3.8), (10.0, 14.4, 4.7), {k: RUNE for k in ("north", "south", "east", "west", "up", "down")}))
    # wrist guard + back of hand
    el.append(box((4.0, 9.0, 4.0), (12.0, 10.6, 12.0), GOLD))
    el.append(box((4.4, 3.6, 4.4), (11.6, 9.2, 11.6), MLIGHT))
    el.append(box((5.4, 5.0, 3.9), (10.6, 8.6, 4.5), ENERGY))      # glowing rune on the back of the hand
    # four curled fingers: proximal (forward) + distal (folded down) + knuckle plate + spike
    for k in range(4):
        x = 4.4 + k * 1.85
        w = 1.75
        el.append(box((x, 5.4, 11.4), (x + w, 8.6, 13.3), MBASE if k % 2 else MLIGHT))
        el.append(box((x, 1.9, 12.3), (x + w, 6.2, 14.0), MLIGHT if k % 2 else MBASE))
        el.append(box((x - 0.05, 7.6, 13.0), (x + w + 0.05, 9.0, 13.7), GOLD))
        el.append(box((x + 0.45, 9.0, 13.1), (x + 1.3, 10.6, 13.9), GOLD, {"origin": [x + 0.9, 9.0, 13.5], "axis": "x", "angle": -22.5}))
    # thumb wrapped over the fingers
    el.append(box((3.0, 4.0, 6.5), (4.6, 8.4, 11.2), MBASE))
    el.append(box((3.2, 3.2, 10.2), (5.0, 5.6, 12.4), MLIGHT))
    el.append(box((11.4, 4.0, 5.0), (12.0, 9.0, 11.0), MDARK))
    return {"gui_light": "side", "textures": {"0": tex, "particle": tex}, "elements": el, "display": display_block()}


def fragment_model():
    """Soul fragment: a faceted shard clamped in steel and gold bands, with floating motes."""
    tex = "%s:item/soul_fragment" % NS
    rY = {"origin": [8, 8, 8], "axis": "y", "angle": 45}
    el = [
        box((6.0, 1.5, 6.0), (10.0, 14.0, 10.0), {"north": LIGHT, "south": BASE, "east": BASE, "west": LIGHT, "up": GLOW, "down": DARK}, rY),
        box((6.6, 3.0, 6.6), (9.4, 12.5, 9.4), {"north": BASE, "south": LIGHT, "east": LIGHT, "west": DARK, "up": GLOW, "down": DARK},
            {"origin": [8, 8, 8], "axis": "z", "angle": 22.5}),
        box((7.0, 5.0, 7.0), (9.0, 10.0, 9.0), ENERGY, rY),
        box((5.3, 5.6, 5.3), (10.7, 7.2, 10.7), MBASE, rY),                      # steel clamp
        box((5.5, 9.2, 5.5), (10.5, 10.4, 10.5), GOLD, rY),                      # gold band
        box((7.0, 13.2, 7.0), (9.0, 14.8, 9.0), GOLD, rY),                       # cap
        box((7.4, 14.8, 7.4), (8.6, 16.0, 8.6), MLIGHT, rY),                     # loop
        box((7.2, 0.0, 7.2), (8.8, 1.8, 8.8), GOLD, rY),                         # tip
        box((2.6, 8.0, 7.4), (3.8, 9.2, 8.6), ENERGY, rY),                       # floating motes
        box((12.2, 4.8, 6.6), (13.2, 5.8, 7.6), ENERGY, rY),
        box((9.2, 11.6, 11.8), (10.2, 12.6, 12.8), ENERGY, rY),
    ]
    return {"gui_light": "side", "textures": {"0": tex, "particle": tex}, "elements": el, "display": display_block()}


# ---------------------------------------------------------------- textures
def make_question():
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    for r, a in ((7, 40), (6, 70), (5, 110)):
        d.ellipse([8 - r, 8 - r, 8 + r, 8 + r], fill=(130, 90, 255, a))
    f = font(15)
    d.text((8.5, 8.5), "?", font=f, fill=(20, 10, 40, 255), anchor="mm")
    d.text((8, 8), "?", font=f, fill=(190, 240, 255, 255), anchor="mm")
    d.ellipse([0, 0, 15, 15], outline=(0, 229, 255, 160))
    return im


def make_icon_strip(ultimate):
    im = Image.new("RGBA", (16 * 26, 16), (0, 0, 0, 0))
    for i in range(26):
        l = chr(65 + i)
        im.paste(pixel_icons.render(l, ultimate, COLS[l][1]), (i * 16, 0))
    return im


def make_overlay(alpha):
    return Image.new("RGBA", (8, 8), (255, 255, 255, alpha))


def make_pack_png():
    im = Image.new("RGBA", (64, 64))
    d = ImageDraw.Draw(im)
    for y in range(64):
        d.line([(0, y), (63, y)], fill=mix((40, 10, 90), (0, 190, 220), y / 63) + (255,))
    f = font(34)
    d.text((32, 32), "S", font=f, fill=(255, 255, 255, 255), anchor="mm")
    return im


# ---------------------------------------------------------------- build
def main():
    if os.path.exists(OUT):
        shutil.rmtree(OUT)
    os.makedirs(A)

    # pack meta
    meta = {
        "pack": {
            "pack_format": 46,
            "supported_formats": {"min_inclusive": 46, "max_inclusive": 999},
            "min_format": 46,
            "max_format": 999,
            "description": "§bSoulbound §7— awakened powers A-Z (3D models, HUD icons, sounds)",
        }
    }
    with open(os.path.join(OUT, "pack.mcmeta"), "w", encoding="utf-8") as f:
        json.dump(meta, f, indent=1)
    make_pack_png().save(os.path.join(OUT, "pack.png"))

    items = {}

    for i in range(26):
        l = chr(65 + i)
        base = h2r(COLS[l][1])
        key = l.lower()
        rb = base if sum(base) > 230 else mix(base, (170, 125, 255), 0.55)   # keep very dark powers (e.g. N) readable
        save(msheet(rb, l), "textures", "item", "relic_%s.png" % key)
        save(sheet(base, l), "textures", "item", "blade_%s.png" % key)
        write_json(relic_model(l), "models", "item", "relic_%s.json" % key)
        write_json(blade_model(l), "models", "item", "blade_%s.json" % key)
        items["relic_" + key] = "relic_" + key
        items["blade_" + key] = "blade_" + key

    # silver/cyan metal sheet for the gauntlets, cyan-violet metal-and-crystal sheet for fragments
    save(msheet((110, 220, 255), "T"), "textures", "item", "fx_fist.png")
    write_json(fist_model(), "models", "item", "fx_fist.json")
    items["fx_fist"] = "fx_fist"
    save(msheet((125, 235, 255), "S"), "textures", "item", "soul_fragment.png")
    write_json(fragment_model(), "models", "item", "soul_fragment.json")
    items["soul_fragment"] = "soul_fragment"

    # crowns: R = golden royal crown, U = pale-teal spirit crown
    save(msheet((255, 205, 70), "R"), "textures", "item", "fx_crown_r.png")
    write_json(crown_model("r"), "models", "item", "fx_crown_r.json")
    items["fx_crown_r"] = "fx_crown_r"
    save(msheet((0, 229, 200), "U"), "textures", "item", "fx_crown_u.png")
    write_json(crown_model("u"), "models", "item", "fx_crown_u.json")
    items["fx_crown_u"] = "fx_crown_u"

    save(make_question(), "textures", "item", "question.png")
    write_json({"parent": "minecraft:item/generated", "textures": {"layer0": "%s:item/question" % NS}},
               "models", "item", "question.json")
    items["question"] = "question"

    # item definitions (1.21.4+): items/<name>.json  ->  models
    for name, model in items.items():
        write_json({"model": {"type": "minecraft:model", "model": "%s:item/%s" % (NS, model)}},
                   "items", name + ".json")

    # fonts: 26 normal-ability icons (U+E200..) + 26 ultimate icons (U+E300..) for the HUD, plus the tint overlay
    save(make_icon_strip(False), "textures", "font", "icons_normal.png")
    save(make_icon_strip(True), "textures", "font", "icons_ultimate.png")
    write_json({"providers": [
        {"type": "bitmap", "file": "%s:font/icons_normal.png" % NS, "ascent": 9, "height": 11,
         "chars": ["".join(chr(0xE200 + i) for i in range(26))]},
        {"type": "bitmap", "file": "%s:font/icons_ultimate.png" % NS, "ascent": 9, "height": 11,
         "chars": ["".join(chr(0xE300 + i) for i in range(26))]},
    ]}, "font", "icons.json")
    provs = []
    for name, alpha, ch in (("overlay", 26, "\ue000"), ("overlay_medium", 13, "\ue001"), ("overlay_light", 6, "\ue002")):
        save(make_overlay(alpha), "textures", "font", name + ".png")
        provs.append({"type": "bitmap", "file": "%s:font/%s.png" % (NS, name), "ascent": 256, "height": 512, "chars": [ch]})
    write_json({"providers": provs}, "font", "overlay.json")

    # sounds: custom events that currently wrap vanilla events.
    # To use your own audio: drop .ogg files in assets/soulbound/sounds/ and replace
    #   {"name": "minecraft:...", "type": "event"}   with   {"name": "soulbound:yourfile"}
    def ev(name):
        return {"sounds": [{"name": name, "type": "event"}]}

    write_json({
        "roll_tick": ev("minecraft:block.note_block.chime"),
        "ability": ev("minecraft:entity.player.attack.sweep"),
        "ultimate": ev("minecraft:entity.ender_dragon.growl"),
        "awaken": ev("minecraft:block.beacon.activate"),
        "bind": ev("minecraft:item.totem.use"),
        "fragment": ev("minecraft:entity.experience_orb.pickup"),
    }, "sounds.json")

    n = sum(len(f) for _, _, f in os.walk(OUT))
    print("generated %d files in %s" % (n, OUT))


if __name__ == "__main__":
    main()

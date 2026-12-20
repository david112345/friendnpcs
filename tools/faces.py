#!/usr/bin/env python3
"""Draws Alex's poker faces (16x16 pixel art) for the poker screen.

Each mood is a font glyph in the resource pack (friendnpcs:faces), shown above the table.
Output: src/main/resources/pack/assets/friendnpcs/textures/font/alex_<mood>.png
        src/main/resources/pack/assets/friendnpcs/font/faces.json
Run: python3 tools/faces.py [preview.png]
"""
import json
import os
import sys
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PACK = os.path.join(ROOT, "src/main/resources/pack/assets/friendnpcs")

PAL = {
    "H": (100, 70, 45), "h": (125, 90, 58),          # hair
    "S": (233, 190, 160), "s": (211, 163, 132),      # skin
    "K": (66, 44, 28),                               # eyebrows
    "G": (20, 20, 22),                               # glasses
    "W": (245, 245, 245), "E": (90, 110, 80), "p": (30, 34, 28),  # eyes
    "B": (110, 76, 50), "b": (88, 60, 40),           # beard
    "m": (80, 30, 30), "M": (150, 70, 70), "T": (240, 238, 230),  # mouth, teeth
    "D": (110, 180, 255), "d": (200, 235, 255),      # sweat
    "R": (225, 115, 105),                            # red cheeks
}

# Order matters: it's the glyph order (\ue000 + index), matched by Poker.Mood.
MOODS = ["neutral", "smirk", "grin", "nervous", "frown", "shock", "angry", "think"]


def base():
    rows = [
        "HhHHHhHHHHhHHHhH",
        "HHHhHHHHhHHHHhHH",
        "HSShHSSSHSShSSSH",  # fringe
        "SSSSSSSSSSSSSSSS",  # raised brows go here
        "SSSSSSSSSSSSSSSS",  # brows go here
        "GGGGGGGGGGGGGGGG",  # glasses
        "GWWWWWWGGWWWWWWG",
        "GWWWWWWGGWWWWWWG",
        "GWWWWWWGGWWWWWWG",
        "SGGGGGGSSGGGGGGS",
        "BSSSSSSssSSSSSSB",
        "BBSSSSsSSsSSSSBB",
        "BBBBBBBBBBBBBBBB",
        "BBBBBBBBBBBBBBBB",  # mouth row
        "BBbBBBBBBBBBBbBB",
        "BBBBBBBbBBBBBBBB",
    ]
    return [list(r) for r in rows]


def put(g, x, y, ch):
    g[y][x] = ch


def row(g, y, text, x0=0):
    for i, ch in enumerate(text):
        if ch != " ":
            g[y][x0 + i] = ch


def eyes(g, dx=0, dy=0, wide=False):
    """Irises: 2x2, green on top, pupil below. dx/dy shift where he's looking."""
    for lx in (3, 11):
        x, y = lx + dx, 6 + dy
        if wide:  # small pupils, lots of white
            put(g, x, y + 1, "p")
            put(g, x + 1, y + 1, "p")
            continue
        put(g, x, y, "E")
        put(g, x + 1, y, "E")
        put(g, x, y + 1, "p")
        put(g, x + 1, y + 1, "E")


def brows(g, style):
    if style == "flat":
        row(g, 4, " KKKKKK  KKKKKK ")
    elif style == "raised":
        row(g, 3, " KKKKKK  KKKKKK ")
    elif style == "one":     # right brow up
        row(g, 4, " KKKKKK         ")
        row(g, 3, "         KKKKKK ")
    elif style == "worried":  # inner ends up
        row(g, 3, "     KK  KK     ")
        row(g, 4, " KKKK      KKKK ")
    elif style == "angry":    # inner ends down
        row(g, 3, " KK          KK ")
        row(g, 4, "   KKKK  KKKK   ")
    elif style == "low":
        row(g, 4, "  KKKKK  KKKKK  ")


def draw(mood):
    g = base()
    if mood == "neutral":      # poker face
        brows(g, "flat")
        eyes(g)
        row(g, 13, "      mmmm      ")
    elif mood == "smirk":      # confident
        brows(g, "one")
        eyes(g, dx=1)
        row(g, 13, "     mmmmm      ")
        row(g, 12, "          m     ")
    elif mood == "grin":       # can't hide it
        brows(g, "raised")
        eyes(g)
        row(g, 12, "    mmmmmmmm    ")
        row(g, 13, "    mTTTTTTm    ")
        row(g, 14, "     mmmmmm     ")
    elif mood == "nervous":    # the tell: sweating, eyes darting
        brows(g, "worried")
        put(g, 12, 3, "S")
        eyes(g, dx=-2)
        row(g, 13, "     m m m      ")
        row(g, 12, "      m m m     ")
        row(g, 2, "              d ")
        row(g, 3, "             dD ")
        row(g, 4, "             DD ")
    elif mood == "frown":
        brows(g, "low")
        eyes(g, dy=1)
        row(g, 13, "     mmmmmm     ")
        row(g, 14, "    m      m    ")
    elif mood == "shock":
        brows(g, "raised")
        eyes(g, wide=True)
        row(g, 12, "      mmmm      ")
        row(g, 13, "     mmMMmm     ")
        row(g, 14, "      mmmm      ")
    elif mood == "angry":
        brows(g, "angry")
        eyes(g, dy=1)
        row(g, 12, "    mmmmmmmm    ")
        row(g, 13, "    mTmTmTmm    ")
        row(g, 10, " RR          RR ")
    elif mood == "think":      # working out his odds
        brows(g, "one")
        eyes(g, dx=2)
        row(g, 13, "        mmm     ")
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            img.putpixel((x, y), PAL[g[y][x]] + (255,))
    return img


def main():
    tex = os.path.join(PACK, "textures/font")
    os.makedirs(tex, exist_ok=True)
    providers = []
    imgs = []
    for i, mood in enumerate(MOODS):
        img = draw(mood)
        img.save(os.path.join(tex, "alex_" + mood + ".png"))
        imgs.append(img)
        providers.append({"type": "bitmap", "file": "friendnpcs:font/alex_" + mood + ".png",
                          "ascent": 7, "height": 32, "chars": [chr(0xE000 + i)]})
    os.makedirs(os.path.join(PACK, "font"), exist_ok=True)
    with open(os.path.join(PACK, "font/faces.json"), "w") as f:
        json.dump({"providers": providers}, f, indent=2, ensure_ascii=True)
        f.write("\n")
    if len(sys.argv) > 1:
        scale = 12
        sheet = Image.new("RGBA", (len(imgs) * (16 * scale + 16), 16 * scale + 16), (40, 40, 40, 255))
        for i, img in enumerate(imgs):
            sheet.paste(img.resize((16 * scale, 16 * scale), Image.NEAREST), (i * (16 * scale + 16) + 8, 8))
        sheet.save(sys.argv[1])


if __name__ == "__main__":
    main()

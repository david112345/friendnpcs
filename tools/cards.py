"""Draws the playing cards (32x32) for Alex's cash game and writes their item model files.

Four-colour deck to match the poker screens: spades black, hearts red, diamonds blue, clubs green.
Run from the repo root: python3 tools/cards.py [preview.png]
"""
import json
import os
import sys
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PACK = os.path.join(ROOT, "src/main/resources/pack/assets/friendnpcs")
RANKS = "23456789TJQKA"
SUITS = "shdc"
COLOURS = {"s": (25, 25, 30), "h": (205, 30, 40), "d": (30, 90, 210), "c": (25, 140, 60)}

# 3x5 glyphs
GLYPHS = {
    "A": ["010", "101", "111", "101", "101"], "2": ["110", "001", "010", "100", "111"],
    "3": ["110", "001", "010", "001", "110"], "4": ["101", "101", "111", "001", "001"],
    "5": ["111", "100", "110", "001", "110"], "6": ["011", "100", "110", "101", "010"],
    "7": ["111", "001", "010", "010", "010"], "8": ["010", "101", "010", "101", "010"],
    "9": ["010", "101", "011", "001", "110"], "J": ["011", "001", "001", "101", "010"],
    "Q": ["010", "101", "101", "110", "011"], "K": ["101", "110", "100", "110", "101"],
    "1": ["010", "110", "010", "010", "111"], "0": ["010", "101", "101", "101", "010"],
}
# 7x7 suit pips (big) and 5x5 (small)
BIG = {
    "s": ["...#...", "..###..", ".#####.", "#######", "#######", "..#.#..", ".#####."],
    "h": [".##.##.", "#######", "#######", "#######", ".#####.", "..###..", "...#..."],
    "d": ["...#...", "..###..", ".#####.", "#######", ".#####.", "..###..", "...#..."],
    "c": ["..###..", "..###..", "#.###.#", "#######", "#.#.#.#", "...#...", "..###.."],
}
SMALL = {
    "s": ["..#..", ".###.", "#####", "#####", ".#.#."],
    "h": [".#.#.", "#####", "#####", ".###.", "..#.."],
    "d": ["..#..", ".###.", "#####", ".###.", "..#.."],
    "c": [".###.", ".###.", "#####", "#.#.#", "..#.."],
}
X0, Y0, X1, Y1 = 5, 1, 26, 30  # card body


def body(img, face=(250, 250, 246), edge=(40, 40, 45)):
    px = img.load()
    for y in range(Y0, Y1 + 1):
        for x in range(X0, X1 + 1):
            corner = (x in (X0, X1)) and (y in (Y0, Y1))
            if corner:
                continue
            border = x in (X0, X1) or y in (Y0, Y1) or ((x in (X0 + 1, X1 - 1)) and (y in (Y0 + 1, Y1 - 1)) and False)
            px[x, y] = (edge if border else face) + (255,)
    # rounded corners: soften the next pixel in
    for (x, y) in ((X0 + 1, Y0 + 1), (X1 - 1, Y0 + 1), (X0 + 1, Y1 - 1), (X1 - 1, Y1 - 1)):
        px[x, y] = edge + (255,)
    return px


def stamp(px, rows, x, y, c, flip=False):
    rows = rows[::-1] if flip else rows
    for j, row in enumerate(rows):
        r = row[::-1] if flip else row
        for i, ch in enumerate(r):
            if ch in "#1":
                px[x + i, y + j] = c + (255,)


def rank_glyphs(rank):
    return ["1", "0"] if rank == "T" else [rank]


def card(rank, suit):
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    px = body(img)
    c = COLOURS[suit]
    gl = rank_glyphs(rank)
    # top-left index
    x = X0 + 2
    for g in gl:
        stamp(px, GLYPHS[g], x, Y0 + 2, c)
        x += 4
    stamp(px, SMALL[suit], X0 + 2, Y0 + 8, c)
    # bottom-right index, upside down
    w = 4 * len(gl) - 1
    x = X1 - 1 - w
    for g in reversed(gl):
        stamp(px, GLYPHS[g], x, Y1 - 6, c, flip=True)
        x += 4
    stamp(px, SMALL[suit], X1 - 6, Y1 - 12, c, flip=True)
    # big centre pip (face cards get a gold frame)
    if rank in "JQK":
        for xx in range(X0 + 7, X1 - 6):
            px[xx, Y0 + 9] = (215, 175, 60, 255)
            px[xx, Y1 - 9] = (215, 175, 60, 255)
        for yy in range(Y0 + 9, Y1 - 8):
            px[X0 + 7, yy] = (215, 175, 60, 255)
            px[X1 - 7, yy] = (215, 175, 60, 255)
    stamp(px, BIG[suit], 13, 12, c)
    return img


def back():
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    px = body(img, face=(160, 25, 35))
    for y in range(Y0 + 2, Y1 - 1):
        for x in range(X0 + 2, X1 - 1):
            if (x + y) % 4 == 0 or (x - y) % 4 == 0:
                px[x, y] = (230, 200, 120, 255)
    for x in range(X0 + 1, X1):
        px[x, Y0 + 1] = (250, 245, 235, 255)
        px[x, Y1 - 1] = (250, 245, 235, 255)
    for y in range(Y0 + 1, Y1):
        px[X0 + 1, y] = (250, 245, 235, 255)
        px[X1 - 1, y] = (250, 245, 235, 255)
    # an emerald in the middle
    stamp(px, BIG["d"], 13, 12, (40, 200, 90))
    return img


def write(name, img):
    os.makedirs(os.path.join(PACK, "textures/item/cards"), exist_ok=True)
    os.makedirs(os.path.join(PACK, "models/item/cards"), exist_ok=True)
    os.makedirs(os.path.join(PACK, "items"), exist_ok=True)
    img.save(os.path.join(PACK, "textures/item/cards", name + ".png"))
    with open(os.path.join(PACK, "models/item/cards", name + ".json"), "w") as f:
        json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": "friendnpcs:item/cards/" + name}}, f)
    with open(os.path.join(PACK, "items", "card_" + name + ".json"), "w") as f:
        json.dump({"model": {"type": "minecraft:model", "model": "friendnpcs:item/cards/" + name}}, f)


if __name__ == "__main__":
    imgs = []
    for s in SUITS:
        for r in RANKS:
            im = card(r, s)
            write(r.lower() + s, im)
            imgs.append(im)
    b = back()
    write("back", b)
    imgs.append(b)
    if len(sys.argv) > 1:
        sc = 6
        sheet = Image.new("RGBA", (14 * 32 * sc, 4 * 32 * sc), (40, 110, 60, 255))
        for i, im in enumerate(imgs):
            sheet.alpha_composite(im.resize((32 * sc, 32 * sc), Image.NEAREST), ((i % 13) * 32 * sc, (i // 13) * 32 * sc))
        sheet.save(sys.argv[1])
    print("wrote", len(imgs), "cards")

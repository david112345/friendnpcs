#!/usr/bin/env python3
"""Draws the friends' skins (64x64, classic wide arms) and a preview sheet.

Faces are hand-placed pixel art; outfits are themed per friend.
Output: src/main/resources/pack/assets/friendnpcs/textures/entity/friends/<id>.png
Run: python3 tools/skins.py [preview.png]
"""
import os
import sys
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src/main/resources/pack/assets/friendnpcs/textures/entity/friends")

# Box UV origins (u, v, w, h, d) for base parts and their overlays.
HEAD, HAT = (0, 0, 8, 8, 8), (32, 0, 8, 8, 8)
BODY, JACKET = (16, 16, 8, 12, 4), (16, 32, 8, 12, 4)
RARM, RSLEEVE = (40, 16, 4, 12, 4), (40, 32, 4, 12, 4)
LARM, LSLEEVE = (32, 48, 4, 12, 4), (48, 48, 4, 12, 4)
RLEG, RPANTS = (0, 16, 4, 12, 4), (0, 32, 4, 12, 4)
LLEG, LPANTS = (16, 48, 4, 12, 4), (0, 48, 4, 12, 4)


def faces(box):
    """Rectangles (x, y, w, h) of each face of a box."""
    u, v, w, h, d = box
    return {
        "top": (u + d, v, w, d),
        "bottom": (u + d + w, v, w, d),
        "right": (u, v + d, d, h),
        "front": (u + d, v + d, w, h),
        "left": (u + d + w, v + d, d, h),
        "back": (u + 2 * d + w, v + d, w, h),
    }


class Skin:
    def __init__(self, palette):
        self.img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        self.pal = {".": None, **palette}

    def fill(self, box, face, color):
        x, y, w, h = faces(box)[face]
        c = self.pal[color] if isinstance(color, str) else color
        for i in range(w):
            for j in range(h):
                self.img.putpixel((x + i, y + j), c if c else (0, 0, 0, 0))

    def fill_all(self, box, color):
        for f in ("top", "bottom", "right", "front", "left", "back"):
            self.fill(box, f, color)

    def draw(self, box, face, rows):
        x, y, w, h = faces(box)[face]
        assert len(rows) == h, (face, len(rows), h)
        for j, row in enumerate(rows):
            assert len(row) == w, (face, row, w)
            for i, ch in enumerate(row):
                c = self.pal[ch]
                if c is not None:
                    self.img.putpixel((x + i, y + j), c)

    def draw_band(self, box, rows_by_height, faces_=("front", "right", "left", "back")):
        """Paint the same vertical colour pattern around a limb/body: rows_by_height is one char per row."""
        for f in faces_:
            x, y, w, h = faces(box)[f]
            for j in range(h):
                c = self.pal[rows_by_height[j]]
                if c is None:
                    continue
                for i in range(w):
                    self.img.putpixel((x + i, y + j), c)

    def save(self, name):
        os.makedirs(OUT, exist_ok=True)
        self.img.save(os.path.join(OUT, name + ".png"))
        return self.img


SKIN = (233, 190, 160, 255)
SKIN_SH = (211, 163, 132, 255)
WHITE = (245, 245, 245, 255)
MOUTH = (150, 70, 70, 255)
TEETH = (250, 250, 245, 255)


def side_head(s, hair_rows_right, hair_rows_left=None):
    s.draw(HEAD, "right", hair_rows_right)
    s.draw(HEAD, "left", hair_rows_left or [r[::-1] for r in hair_rows_right])


def plain_limbs(s, sleeve, hand, pants, shoe, sleeve_rows=11, shoe_rows=2, cuff=None):
    arm = sleeve * sleeve_rows + hand * (12 - sleeve_rows)
    if cuff:
        arm = sleeve * (sleeve_rows - 1) + cuff + hand * (12 - sleeve_rows)
    for box in (RARM, LARM):
        s.draw_band(box, arm)
        s.fill(box, "top", sleeve)
        s.fill(box, "bottom", hand)
    leg = pants * (12 - shoe_rows) + shoe * shoe_rows
    for box in (RLEG, LLEG):
        s.draw_band(box, leg)
        s.fill(box, "top", pants)
        s.fill(box, "bottom", shoe)


# ---------------------------------------------------------------- Luke: smiling, dark curly hair,
# dark rectangular glasses, clean-shaven. Outfit: black gaming hoodie and a headset.

def luke():
    s = Skin({"S": SKIN, "s": SKIN_SH, "W": WHITE, "E": (70, 50, 35, 255), "G": (25, 25, 28, 255),
              "H": (58, 38, 26, 255), "h": (82, 56, 38, 255), "M": MOUTH, "T": TEETH,
              "K": (32, 32, 36, 255), "k": (48, 48, 54, 255), "R": (200, 40, 40, 255), "J": (60, 70, 95, 255),
              "j": (48, 56, 78, 255), "O": (235, 235, 235, 255), "P": (40, 40, 44, 255)})
    s.draw(HEAD, "front", [
        "HHhHHHhH",
        "HhHHhHHH",
        "HSSSSShH",
        "SGGSSGGS",
        "GWEGGEWG",
        "SSSssSSS",
        "SsTTTTsS",
        "SSsMMsSS",
    ])
    side_head(s, [
        "HHhHHHHH",
        "HHHHhHHH",
        "HhHHHSSS",
        "HHHHGGGG",
        "HHHssSSS",
        "HHHsSSSS",
        "HHSSSSSS",
        "HSSSSSSS",
    ])
    s.fill(HEAD, "top", "H")
    s.draw(HEAD, "top", ["HhHHhHHH", "HHHhHHhH", "hHHHHHHH", "HHhHHhHH", "HHHHHHhH", "HhHHHHHH", "HHHhHHHH", "HHHHHhHH"])
    s.draw(HEAD, "back", ["HHhHHHhH", "HhHHhHHH", "HHHHHHHH", "HHhHHHhH", "HHHHHHHH", "hHHHhHHH", "HHHHHHHH", "HHHHHHHH"])
    s.fill(HEAD, "bottom", "S")
    # headset on the hat layer: band over the top, cups over the ears, mic on his right
    s.draw(HAT, "top", ["...KK...", "...KK...", "...KK...", "...KK...", "...KK...", "...KK...", "...KK...", "...KK..."])
    s.draw(HAT, "right", ["........", "...KK...", "...KK...", "..KkkK..", "..KkRK..", "..KkkK..", "...KK.KK", "........"])
    s.draw(HAT, "left", ["........", "...KK...", "...KK...", "..KkkK..", "..KRkK..", "..KkkK..", "...KK...", "........"])
    # black hoodie with a red logo, jeans
    s.draw_band(BODY, "K" * 12)
    s.draw(BODY, "front", [
        "KkKKKKkK",
        "KKOKKOKK",
        "KKOKKOKK",
        "KKKKKKKK",
        "KKRRRRKK",
        "KKRKKRKK",
        "KKRRRRKK",
        "KKKKKKKK",
        "kkkkkkkk",
        "KKKKKKKK",
        "kKKKKKKk",
        "kkkkkkkk",
    ])
    s.fill(BODY, "top", "K")
    s.fill(BODY, "bottom", "J")
    plain_limbs(s, "K", "S", "J", "P", cuff="k")
    s.draw_band(JACKET, "............")
    s.draw(JACKET, "back", ["kkkkkkkk", "kKKKKKKk", "kKKKKKKk", "kKKKKKKk"] + ["........"] * 8)  # hood
    return s.save("luke")


# ---------------------------------------------------------------- Alex: messy brown hair, black glasses,
# full brown beard. Outfit: olive bomber, white tee, jeans.

def alex():
    s = Skin({"S": SKIN, "s": SKIN_SH, "W": WHITE, "E": (90, 110, 80, 255), "G": (20, 20, 22, 255),
              "H": (100, 70, 45, 255), "h": (125, 90, 58, 255), "B": (110, 76, 50, 255), "b": (88, 60, 40, 255),
              "M": MOUTH,
              "A": (88, 96, 60, 255), "a": (70, 77, 48, 255), "O": (238, 238, 232, 255), "J": (52, 62, 92, 255),
              "P": (235, 235, 235, 255), "p": (40, 40, 40, 255)})
    s.draw(HEAD, "front", [
        "HHhHHHHH",
        "HhHHHhHH",
        "HSSHSSSH",
        "SGGSSGGS",
        "GWEGGEWG",
        "BSSssSSB",
        "BbBBBBbB",
        "BBBMMBBB",
    ])
    side_head(s, [
        "HHHhHHHH",
        "HhHHHHhH",
        "HHHHHSSS",
        "HHHHGGGG",
        "HHHssSSS",
        "HHHBBSSB",
        "HHBBBBBB",
        "HBBBBBBB",
    ])
    s.fill(HEAD, "top", "H")
    s.draw(HEAD, "top", ["HhHHHhHH", "HHHhHHHH", "hHHHHHhH", "HHHHhHHH", "HhHHHHHH", "HHHHHhHH", "HHhHHHHH", "HHHHHHHh"])
    s.draw(HEAD, "back", ["HHhHHHHH", "HHHHHhHH", "HhHHHHHH", "HHHHhHHH", "HHHHHHHH", "HHhHHHHH", "HHHHHHHH", "HHHHHHHH"])
    s.fill(HEAD, "bottom", "B")
    # messy hair sticking out on the hat layer
    s.draw(HAT, "front", ["h..H.h.H", ".H.....h"] + ["........"] * 6)
    s.draw(HAT, "top", ["H.h..H..", "..H.h..H", ".h....H.", "H..H....", "..h..H.h", ".H......", "...h.H..", "h.....H."])
    s.draw(HAT, "right", ["H.h.H...", ".H..h..."] + ["........"] * 6)
    s.draw(HAT, "left", ["...H.h.H", "...h..H."] + ["........"] * 6)
    # olive bomber open over a white tee
    s.draw_band(BODY, "AAAAAAAAAAaa")
    s.draw(BODY, "front", [
        "AAOOOOAA",
        "AAOOOOAA",
        "AaOOOOaA",
        "AAOOOOAA",
        "AAOOOOAA",
        "AAOOOOAA",
        "AaOOOOaA",
        "AAOOOOAA",
        "AAOOOOAA",
        "AAOOOOAA",
        "aaaaaaaa",
        "aaaaaaaa",
    ])
    s.fill(BODY, "top", "A")
    s.fill(BODY, "bottom", "J")
    plain_limbs(s, "A", "S", "J", "P", cuff="a")
    for box in (RLEG, LLEG):
        s.draw(box, "bottom", ["pppp"] * 4)
    return s.save("alex")


# ---------------------------------------------------------------- Derek: curly auburn hair, clear glasses,
# short ginger beard, stud earring. Outfit: red Mustang racing jacket with white stripes.

def derek():
    s = Skin({"S": SKIN, "s": SKIN_SH, "W": WHITE, "E": (85, 120, 150, 255), "G": (175, 180, 190, 255),
              "H": (138, 82, 50, 255), "h": (165, 104, 64, 255), "d": (110, 64, 40, 255),
              "B": (176, 104, 62, 255), "b": (150, 86, 50, 255), "M": MOUTH, "Y": (220, 220, 230, 255),
              "R": (175, 28, 30, 255), "r": (140, 20, 24, 255), "O": (240, 240, 240, 255), "K": (30, 30, 32, 255),
              "J": (40, 42, 48, 255), "P": (240, 240, 240, 255)})
    s.draw(HEAD, "front", [
        "HhHdHhHH",
        "hHHhHHdH",
        "HSShSSSH",
        "SGGSSGGS",
        "GWEGGEWG",
        "SSSssSSS",
        "BSbMMbSB",
        "SBBBBBBS",
    ])
    side_head(s, [
        "HhHHdHHh",
        "HHdHHhHH",
        "hHHHHSSS",
        "HHHHGGGG",
        "HHHsYSSS",
        "HHHssSSS",
        "HHSSSSSB",
        "HSSBBBBB",
    ], [
        "hHHdHHhH",
        "HHhHHdHH",
        "SSSHHHHh",
        "GGGGHHHH",
        "SSSsHHHH",
        "SSSssHHH",
        "BSSSSSHH",
        "BBBBBSSH",
    ])
    s.fill(HEAD, "top", "H")
    s.draw(HEAD, "top", ["HhdHhHdH", "dHHhHHhH", "HhHdHhHd", "hHdHHdHh", "HdHhHhHH", "hHHdHHhd", "HhHHdHhH", "dHhHHhHH"])
    s.draw(HEAD, "back", ["HhHdHhHH", "dHhHHdHh", "HHdHhHHd", "hHHHdHhH", "HdHhHHdH", "HHhHdHHH", "hHHHHhHd", "HHHHHHHH"])
    s.fill(HEAD, "bottom", "B")
    # curls on the hat layer for volume
    s.draw(HAT, "front", ["hHd.hH.d", "d..h...H"] + ["........"] * 6)
    s.draw(HAT, "top", ["hHd.Hh.d", "H.hH..dH", ".dH.hH.h", "Hh..dHh.", "d.hH.H.d", "hH.dH.hH", ".Hd.h.H.", "dH.hHd.h"])
    s.draw(HAT, "right", ["hHdHh.d.", "dH.hH...", "H.d....."] + ["........"] * 5)
    s.draw(HAT, "left", [".d.hHdHh", "...Hh.Hd", ".....d.H"] + ["........"] * 5)
    s.draw(HAT, "back", ["hHdHhHdH", "dH.hHd.h", "h.d..H.d"] + ["........"] * 5)
    # red racing jacket, white double stripe, black collar; dark jeans, white sneakers
    s.draw_band(BODY, "RRRRRRRRRRrr")
    s.draw(BODY, "front", [
        "KKRRRRKK",
        "RRKRRKRR",
        "ROKRRKOR",
        "RORRRROR",
        "RORrrROR",
        "RORRRROR",
        "RORrrROR",
        "RORRRROR",
        "RORrrROR",
        "RORRRROR",
        "rrrrrrrr",
        "KKKKKKKK",
    ])
    s.draw(BODY, "back", ["KKKKKKKK", "RRROORRR", "RRROORRR", "RRROORRR", "RRROORRR", "RRROORRR",
                          "RRROORRR", "RRROORRR", "RRROORRR", "RRRRRRRR", "rrrrrrrr", "KKKKKKKK"])
    s.fill(BODY, "top", "R")
    s.fill(BODY, "bottom", "J")
    plain_limbs(s, "R", "S", "J", "P", cuff="K")
    for box in (RARM, LARM):
        s.draw_band(box, "ROORRRRRRRKS")
    s.draw(RARM, "front", ["RRRR", "OOOO", "RRRR", "RRRR", "RRRR", "RRRR", "RRRR", "RRRR", "RRRR", "RRRR", "KKKK", "SSSS"])
    return s.save("derek")


# ---------------------------------------------------------------- Cooper: farm kid. Straw hat, flannel,
# denim overalls, boots. Just a guy.

def cooper():
    s = Skin({"S": SKIN, "s": SKIN_SH, "W": WHITE, "E": (90, 70, 50, 255), "H": (150, 110, 60, 255),
              "h": (175, 135, 80, 255), "M": MOUTH, "T": TEETH,
              "Y": (220, 190, 110, 255), "y": (190, 160, 85, 255), "n": (120, 60, 40, 255),
              "F": (170, 40, 40, 255), "f": (40, 30, 30, 255), "D": (70, 95, 140, 255), "d": (55, 75, 115, 255),
              "Q": (200, 180, 90, 255), "P": (95, 65, 40, 255), "p": (70, 48, 30, 255)})
    s.draw(HEAD, "front", [
        "HHHHHHHH",
        "HhHHhHHH",
        "SSSSSSSS",
        "SSSSSSSS",
        "SWESSEWS",
        "SSSssSSS",
        "SSTTTTSS",
        "SSSSSSSS",
    ])
    side_head(s, ["HHHHHHHH", "HHhHHHHH", "HHHHSSSS", "HHHSSSSS", "HHssSSSS", "HHHSSSSS", "HHSSSSSS", "HSSSSSSS"])
    s.fill(HEAD, "top", "H")
    s.fill(HEAD, "back", "H")
    s.fill(HEAD, "bottom", "S")
    # straw hat
    s.draw(HAT, "front", ["YyYYyYYY", "nnnnnnnn"] + ["........"] * 6)
    s.draw(HAT, "right", ["YYyYYYyY", "nnnnnnnn"] + ["........"] * 6)
    s.draw(HAT, "left", ["YyYYYyYY", "nnnnnnnn"] + ["........"] * 6)
    s.draw(HAT, "back", ["YYYyYYYY", "nnnnnnnn"] + ["........"] * 6)
    s.draw(HAT, "top", ["YyYYYyYY", "YYYyYYYy", "yYYYYYYY", "YYyYYyYY", "YYYYyYYY", "yYYYYYyY", "YYyYYYYY", "YYYYYyYY"])
    # red flannel under denim overalls
    flannel = ["FfFFfFFf"[i % 8] for i in range(12)]
    s.draw_band(BODY, "".join(flannel))
    s.draw(BODY, "front", [
        "FfDFFDfF",
        "FFDFfDFF",
        "fFDDDDFf",
        "FDDQQDDF",
        "FDDDDDDF",
        "DDDDDDDD",
        "DDDddDDD",
        "DDDDDDDD",
        "DDDDDDDD",
        "DDDDDDDD",
        "dDDDDDDd",
        "DDDDDDDD",
    ])
    s.draw(BODY, "back", ["FfDFFDfF", "FFFDDFFF", "fFFDDFFf", "FfFDDFfF", "FFDDDDFF", "DDDDDDDD",
                          "DDDDDDDD", "DDDDDDDD", "DDDDDDDD", "DDDDDDDD", "dDDDDDDd", "DDDDDDDD"])
    s.fill(BODY, "top", "F")
    s.fill(BODY, "bottom", "D")
    plain_limbs(s, "F", "S", "D", "P", shoe_rows=3)
    for box in (RARM, LARM):
        s.draw_band(box, "FfFFfFFfFfFS")
    return s.save("cooper")


# ---------------------------------------------------------------- Landon: emo black hair with a side fringe
# over one eye. Outfit: black hoodie, pink drawstrings, black skinny jeans, checkered shoes.

def landon():
    s = Skin({"S": (238, 205, 182, 255), "s": (218, 180, 155, 255), "W": WHITE, "E": (60, 60, 70, 255),
              "H": (16, 16, 20, 255), "h": (38, 38, 46, 255), "M": (170, 95, 100, 255),
              "K": (22, 22, 26, 255), "k": (40, 40, 46, 255), "L": (240, 120, 180, 255),
              "J": (28, 28, 34, 255), "O": (235, 235, 235, 255)})
    s.draw(HEAD, "front", [
        "HHHHHHHH",
        "HhHHHHHH",
        "HHHHHHSH",
        "HHHHHSSH",
        "HHHHSEWS",
        "HhHSSssS",
        "HHSSSSSS",
        "HSSSMMSS",
    ])
    side_head(s, [
        "HHHHHHHH",
        "HHhHHHHH",
        "HHHHHHHH",
        "HHHHHHSS",
        "HHHHsSSS",
        "HHHHSSSS",
        "HHHSSSSS",
        "HHSSSSSS",
    ], [
        "HHHHHHHH",
        "HHHHHhHH",
        "HHHHHHHH",
        "HHHHHHHH",
        "HHHHHHHH",
        "HHHHHHHH",
        "SHHHHHHH",
        "SSHHHHHH",
    ])
    s.fill(HEAD, "top", "H")
    s.draw(HEAD, "top", ["HHHhHHHH", "HHHHHHhH", "HhHHHHHH", "HHHHhHHH", "HHHHHHHH", "HHhHHHHH", "HHHHHHHh", "HHHHHHHH"])
    s.fill(HEAD, "back", "H")
    s.fill(HEAD, "bottom", "S")
    # the fringe sweeps past his face on the hat layer
    s.draw(HAT, "front", ["HHHHHHHH", "HHHHHHH.", "HHHHH...", "HHHH....", "HHH.....", "HH......", "H.......", "........"])
    s.draw(HAT, "left", ["HHHHHHHH", "HHHHHHHH", "HHHHHHHH", "HHHHHHHH", "HHHHHHH.", ".HHHHH..", "..HH....", "........"])
    s.draw(HAT, "back", ["HHHHHHHH", "HHHHHHHH", "HHHHHHHH", "HHhHHHHH", "HHHHHHHH", ".HHHHHH.", "..H..H..", "........"])
    s.draw(HAT, "top", ["HHHHHHHH"] * 8)
    s.draw_band(BODY, "K" * 12)
    s.draw(BODY, "front", [
        "KKKKKKKK",
        "KKLkkLKK",
        "KKLKKLKK",
        "KKKKKKKK",
        "KKKKKKKK",
        "KKKKKKKK",
        "KKkkkkKK",
        "KkKKKKkK",
        "KkKKKKkK",
        "KkkkkkkK",
        "kKKKKKKk",
        "kkkkkkkk",
    ])
    s.fill(BODY, "top", "K")
    s.fill(BODY, "bottom", "J")
    plain_limbs(s, "K", "S", "J", "O", cuff="k")
    for box in (RLEG, LLEG):
        s.draw(box, "front", ["JJJJ"] * 10 + ["OKOK", "KOKO"])
        s.draw(box, "right", ["JJJJ"] * 10 + ["KOKO", "OKOK"])
        s.draw(box, "left", ["JJJJ"] * 10 + ["OKOK", "KOKO"])
    s.draw(JACKET, "back", ["kkkkkkkk", "kKKKKKKk", "kKKKKKKk", "kKKKKKKk"] + ["........"] * 8)
    return s.save("landon")


# ---------------------------------------------------------------- Landon's boyfriend: hood up, face in shadow.
# Nobody knows what he looks like. That's the point.

def boyfriend():
    s = Skin({"S": (200, 170, 150, 255), "X": (18, 18, 22, 255), "x": (30, 30, 36, 255), "e": (90, 90, 100, 255),
              "G": (95, 95, 105, 255), "g": (75, 75, 85, 255), "J": (60, 75, 105, 255), "P": (230, 230, 230, 255)})
    s.draw(HEAD, "front", [
        "XXXXXXXX",
        "XXXXXXXX",
        "XxxxxxxX",
        "XxxxxxxX",
        "XxexxexX",
        "XxxxxxxX",
        "XxxxxxxX",
        "XXxxxxXX",
    ])
    s.fill(HEAD, "right", "X")
    s.fill(HEAD, "left", "X")
    s.fill(HEAD, "top", "X")
    s.fill(HEAD, "back", "X")
    s.fill(HEAD, "bottom", "x")
    # hood
    s.draw(HAT, "front", ["GGGGGGGG", "Gg....gG", "G......G", "G......G", "G......G", "G......G", "G......G", "Gg....gG"])
    s.fill(HAT, "top", "G")
    s.fill(HAT, "back", "G")
    s.draw(HAT, "right", ["GGGGGGGG", "GGGgGGGG", "GGGGGGGG", "GGgGGGGG", "GGGGGGGG", "GGGGgGGG", "GGGGGGGG", "GGGGGGGG"])
    s.draw(HAT, "left", ["GGGGGGGG", "GGGGgGGG", "GGGGGGGG", "GGGGGgGG", "GGGGGGGG", "GGGgGGGG", "GGGGGGGG", "GGGGGGGG"])
    s.draw_band(BODY, "GGGGGGGGGGgg")
    s.draw(BODY, "front", ["GGGGGGGG", "GGGggGGG", "GGGGGGGG", "GGGGGGGG", "GGGGGGGG", "GGGGGGGG",
                           "GGggggGG", "GgGGGGgG", "GgGGGGgG", "GggggggG", "gggggggg", "gggggggg"])
    s.fill(BODY, "top", "G")
    s.fill(BODY, "bottom", "J")
    plain_limbs(s, "G", "S", "J", "P", cuff="g")
    return s.save("landon_bf")


# ---------------------------------------------------------------- Alex's little followers: three
# looks (hair / top / bottoms), long hair down the back.

GIRLS = {
    "girl1": dict(H=(235, 205, 120, 255), h=(205, 170, 90, 255), T=(240, 130, 180, 255), t=(210, 100, 150, 255),
                  B=(70, 90, 140, 255), E=(70, 120, 190, 255)),
    "girl2": dict(H=(110, 70, 40, 255), h=(80, 50, 28, 255), T=(160, 110, 210, 255), t=(130, 85, 180, 255),
                  B=(40, 40, 48, 255), E=(90, 70, 40, 255)),
    "girl3": dict(H=(25, 22, 28, 255), h=(45, 40, 50, 255), T=(70, 190, 180, 255), t=(50, 150, 145, 255),
                  B=(230, 230, 235, 255), E=(60, 140, 80, 255)),
}


def girl(name):
    c = GIRLS[name]
    s = Skin({"S": SKIN, "s": SKIN_SH, "W": WHITE, "M": (200, 90, 110, 255), "K": (40, 30, 30, 255), "P": (250, 250, 250, 255),
              **{k: v for k, v in c.items()}})
    s.draw(HEAD, "front", [
        "HHHHHHHH",
        "HHHHHHHH",
        "HhSSSShH",
        "HSSSSSSH",
        "HSEWSEWH",
        "HSSSSSSH",
        "HSSMMSSH",
        "HHSSSSHH",
    ])
    hair = ["HHHHHHHH"] * 8
    side_head(s, hair)
    s.fill(HEAD, "top", "H")
    s.fill(HEAD, "back", "H")
    s.fill(HEAD, "bottom", "s")
    # long hair hanging down the back (jacket overlay, back face, top rows)
    s.draw(JACKET, "back", ["HHHHHHHH", "HHHHHHHH", "HHHHHHHH", "HhHHHHhH", "hHHHHHHh", ".hHHHHh.",
                            "..hHHh..", "........", "........", "........", "........", "........"])
    s.draw_band(BODY, "TTTTTTTttBBB")
    s.draw(BODY, "front", ["TTSSSSTT", "TTTSSTTT", "TTTTTTTT", "TTTTTTTT", "TTTTTTTT", "TTTTTTTT",
                           "tTTTTTTt", "tttttttt", "BBBBBBBB", "BBBBBBBB", "BBBBBBBB", "BBBBBBBB"])
    s.fill(BODY, "top", "T")
    s.fill(BODY, "bottom", "B")
    plain_limbs(s, "T", "S", "B", "P", sleeve_rows=4)
    return s.save(name)



# ---------------------------------------------------------------- the dealer at Alex's cash game
# (named Jynxzi in config.yml): messy brown hair, black suit, white shirt, black bow tie.

def dealer():
    s = Skin({"S": SKIN, "s": SKIN_SH, "W": WHITE, "E": (60, 45, 30, 255), "M": MOUTH, "T": TEETH,
              "H": (92, 60, 36, 255), "h": (70, 44, 26, 255), "K": (24, 24, 28, 255), "k": (40, 40, 46, 255),
              "P": (238, 238, 240, 255), "B": (12, 12, 14, 255), "G": (200, 170, 60, 255), "O": (20, 20, 22, 255)})
    s.draw(HEAD, "front", [
        "HhHHhHHH",
        "HHhHHHhH",
        "HSSSSSSh",
        "SSSSSSSS",
        "SWESSWES",
        "SSSssSSS",
        "SSMTTMSS",
        "SSSSSSSS",
    ])
    side_head(s, ["HHhHHHHH", "HhHHHhHH", "HHHHHHHS", "HHHHHSSS", "HHHSSSSS", "HHSSSSSS", "HSSSSSSS", "SSSSSSSS"])
    s.fill(HEAD, "top", "H")
    s.draw(HEAD, "back", ["HHhHHhHH", "HhHHHHhH", "HHHHhHHH", "HHhHHHHH", "HHHHHHHH", "hHHHHHHh", "SHHHHHHS", "SSSSSSSS"])
    s.fill(HEAD, "bottom", "s")
    # messy tufts sticking up (hat overlay, top rows only)
    s.draw(HAT, "front", ["h.H..h.H", "........", "........", "........", "........", "........", "........", "........"])
    # suit: black jacket open over a white shirt, bow tie, gold chip pin
    s.draw_band(BODY, "KKKKKKKKKKKK")
    s.draw(BODY, "front", ["KKPPPPKK", "KKBBBBKK", "KKPBBPKK", "KkPPPPkK", "KkPPPPkK", "KGkPPkkK",
                           "KkkPPkkK", "KkkPPkkK", "KkkPPkkK", "KkkkkkkK", "KKkkkkKK", "KKKKKKKK"])
    s.fill(BODY, "top", "K")
    s.fill(BODY, "bottom", "K")
    plain_limbs(s, "K", "S", "K", "O", cuff="P")
    return s.save("dealer")


# ---------------------------------------------------------------- Jacked Pig: fierce pink muscular boar
# in a black gym stringer, lifting belt, wrist wraps, gym shorts and lifting shoes.

def jackedpig():
    s = Skin({
        "P": (240, 158, 168, 255), "p": (214, 124, 138, 255), "d": (182, 92, 108, 255),
        "N": (250, 178, 186, 255), "n": (122, 48, 60, 255), "T": (248, 245, 232, 255),
        "W": (252, 252, 250, 255), "E": (196, 36, 48, 255), "B": (40, 24, 28, 255),
        "K": (28, 28, 34, 255), "k": (48, 48, 56, 255), "S": (196, 200, 210, 255),
        "R": (204, 42, 54, 255), "C": (236, 236, 240, 255), "V": (202, 104, 122, 255),
    })
    # Fierce pig head: angry brows, red-hot eyes, protruding shaded snout, tusks
    s.draw(HEAD, "front", [
        "PPpPPpPP",
        "PpPPPPpP",
        "BBPPPPBB",
        "BWEPPWEB",
        "PdNNNNdP",
        "PNnNNnNP",
        "TdNNNNdT",
        "ppddddpp",
    ])
    s.draw(HEAD, "right", [
        "PPpPPpPP",
        "pPPPPPPp",
        "PPPPPPBB",
        "PPPPPPBW",
        "pPPPPpdN",
        "pPPPPPpN",
        "ppPPPPdT",
        "pppdddpp",
    ])
    s.draw(HEAD, "left", [
        "PPpPPpPP",
        "pPPPPPPp",
        "BBPPPPPP",
        "WBPPPPPP",
        "NdPPPPpp",
        "NpPPPPpp",
        "TdPPPPpp",
        "ppdddppp",
    ])
    s.draw(HEAD, "top", ["PPpPPpPP", "pPPPPPPp", "PPPPPPPP", "PPpPPpPP", "PPPPPPPP", "pPPpPPpP", "PPpPPpPP", "PpPPPPpP"])
    s.draw(HEAD, "back", ["PPpPPpPP", "pPPPPPPp", "PPpPPpPP", "pPPpPPpP", "PPPPPPPP", "ppPPPPpp", "pddPPddp", "ppddddpp"])
    s.fill(HEAD, "bottom", "d")
    # Floppy pig ears + angry headband on HAT layer
    s.draw(HAT, "front", ["........", "KKKKKKKK", "........", "........", "........", "........", "........", "........"])
    s.draw(HAT, "back",  ["........", "KKRKKRKK", "........", "........", "........", "........", "........", "........"])
    s.draw(HAT, "right", ["..PPp...", ".pPPp...", ".pddp...", "........", "........", "........", "........", "........"])
    s.draw(HAT, "left",  ["...pPP..", "...pPPp.", "...pddp.", "........", "........", "........", "........", "........"])
    # Shredded pink torso with black stringer straps, 6-pack abs, and lifting belt
    s.draw_band(BODY, "PPPPPPPPPPKK")
    s.draw(BODY, "front", [
        "PKPPPPKP",
        "PKdPPdKP",
        "PKPPPPKP",
        "pKPPPPKp",
        "ddKPPKdd",
        "pPppppPp",
        "pPdppdPp",
        "pPppppPp",
        "dPdppdPd",
        "KKKKKKKK",
        "KKkSSkKK",
        "kkkkkkkk",
    ])
    s.draw(BODY, "back", [
        "PKPPPPKP",
        "PPKPPKPP",
        "dPPKKPPd",
        "pPdKKdPp",
        "PPpKKpPP",
        "pPdKKdPp",
        "pPPddPPp",
        "ppPddPpp",
        "dppddppd",
        "KKKKKKKK",
        "kkkkkkkk",
        "kkkkkkkk",
    ])
    s.fill(BODY, "top", "P")
    s.fill(BODY, "bottom", "K")
    # Veined buff arms with black wrist wraps and chalked hands
    for box in (RARM, LARM):
        s.draw_band(box, "PPpPPpPPKKCC")
        s.draw(box, "front", ["PPpP", "PPVP", "PPpP", "pPPp", "dVVd", "pPPp", "PPPP", "pddp", "KKKK", "kKKk", "CCCC", "CCdC"])
        s.fill(box, "top", "P")
        s.fill(box, "bottom", "C")
    # Black gym shorts and red-trimmed lifting shoes
    for box in (RLEG, LLEG):
        s.draw_band(box, "KKKKKKpPPpRR")
        s.draw(box, "front", ["KKKK", "kKKk", "KKKK", "kKKk", "KKKK", "kkkk", "pPPp", "pVPp", "ppPp", "RRKR", "KKKK", "RRRR"])
        s.fill(box, "top", "K")
        s.fill(box, "bottom", "R")
    return s.save("jackedpig")


# ---------------------------------------------------------------- PCT Demon: whimsical crimson-violet
# endocrine imp in a white lab coat, purple shirt, crooked magenta bow tie, glowing cyan goggles.

def pctdemon():
    s = Skin({
        "C": (186, 46, 86, 255), "c": (146, 28, 66, 255), "V": (122, 42, 138, 255),
        "v": (92, 28, 108, 255), "W": (244, 244, 250, 255), "w": (212, 212, 224, 255),
        "G": (245, 198, 68, 255), "g": (196, 148, 36, 255), "B": (72, 232, 248, 255),
        "b": (40, 178, 204, 255), "M": (255, 86, 196, 255), "Y": (255, 242, 140, 255),
        "K": (32, 26, 42, 255), "k": (52, 42, 68, 255), "T": (250, 248, 244, 255),
    })
    # Mischievous grin + glowing yellow eyes
    s.draw(HEAD, "front", [
        "cCCCCCCc",
        "CCcCCcCC",
        "CCCCCCCC",
        "CKYCCYKC",
        "CCCCCCCC",
        "CcTTTTcC",
        "CTcTTcTC",
        "ccCCCCcc",
    ])
    side_head(s, [
        "cCCCCCCc",
        "CCcCCCCC",
        "CCCCCCCC",
        "CCCCCCCK",
        "CCCCCCCC",
        "CCCCCcTT",
        "CCCCCCCT",
        "ccCCCCcc",
    ])
    s.fill(HEAD, "top", "C")
    s.draw(HEAD, "back", ["cCCCCCCc", "CCcCCcCC", "CCCCCCCC", "cCCCCCCc", "CCCCCCCC", "ccCCCCcc", "cCCCCCCc", "ccCCCCcc"])
    s.fill(HEAD, "bottom", "c")
    # Tiny golden horns + glowing cyan lab goggles on HAT layer
    s.draw(HAT, "front", ["G......G", "g......g", ".KbKKbK.", ".KBBBBK.", ".KbKKbK.", "........", "........", "........"])
    s.draw(HAT, "top",  ["G......G", "........", "........", "........", "........", "........", "........", "........"])
    s.draw(HAT, "right", ["........", "........", "..KKKKKK", "..KKKKbK", "..KKKKKK", "........", "........", "........"])
    s.draw(HAT, "left",  ["........", "........", "KKKKKK..", "KbKKKK..", "KKKKKK..", "........", "........", "........"])
    # White lab coat open over purple shirt + crooked magenta bow tie
    s.draw_band(BODY, "WWWWWWWWWWww")
    s.draw(BODY, "front", [
        "WWVVVVWW",
        "WWMvvMWW",
        "WWMMMMWW",
        "WWVVVVWW",
        "WwVVVVwW",
        "WwVvVVwW",
        "WWVVVVWW",
        "WwVVVVwW",
        "WwVVVVwW",
        "WWVVVVWW",
        "wwKKKKww",
        "wwkkkkww",
    ])
    s.draw(BODY, "back", ["WWWWWWWW", "WwWWWWwW", "WWWWWWWW", "WwWWWWwW", "WWWWWWWW", "wwWWWWww", "WWWWWWWW", "WwWWWWwW", "WWWWWWWW", "WwWWWWwW", "wwWWWWww", "wwwwwwww"])
    s.fill(BODY, "top", "W")
    s.fill(BODY, "bottom", "K")
    # Coat sleeves + crimson mischievous hands
    plain_limbs(s, "W", "C", "K", "M", sleeve_rows=10, shoe_rows=2, cuff="w")
    for box in (RLEG, LLEG):
        s.fill(box, "bottom", "c")
    return s.save("pctdemon")


# ---------------------------------------------------------------- preview

def front_view(img, scale):
    """A flat front view: head, body, arms, legs, with overlays on top."""
    canvas = Image.new("RGBA", (16, 32), (0, 0, 0, 0))

    def paste(box, at):
        x, y, w, h = faces(box)["front"]
        part = img.crop((x, y, x + w, y + h))
        canvas.alpha_composite(part, at)

    paste(HEAD, (4, 0)); paste(HAT, (4, 0))
    paste(BODY, (4, 8)); paste(JACKET, (4, 8))
    paste(RARM, (0, 8)); paste(RSLEEVE, (0, 8))
    paste(LARM, (12, 8)); paste(LSLEEVE, (12, 8))
    paste(RLEG, (4, 20)); paste(RPANTS, (4, 20))
    paste(LLEG, (8, 20)); paste(LPANTS, (8, 20))
    return canvas.resize((16 * scale, 32 * scale), Image.NEAREST)


def head_views(img, scale):
    out = Image.new("RGBA", (8 * 3 + 2, 8), (0, 0, 0, 0))
    for i, f in enumerate(("right", "front", "left")):
        x, y, w, h = faces(HEAD)[f]
        part = img.crop((x, y, x + w, y + h))
        hx, hy, _, _ = faces(HAT)[f]
        part.alpha_composite(img.crop((hx, hy, hx + w, hy + h)))
        out.alpha_composite(part, (i * 9, 0))
    return out.resize((out.width * scale, 8 * scale), Image.NEAREST)


if __name__ == "__main__":
    skins = [("Luke", luke()), ("Alex", alex()), ("Derek", derek()), ("Cooper", cooper()),
             ("Landon", landon()), ("???", boyfriend())] + [(n, girl(n)) for n in GIRLS] + [
                 ("Dealer", dealer()), ("JackedPig", jackedpig()), ("PCTDemon", pctdemon())]
    if len(sys.argv) > 1:
        sc = 10
        col_w = 26 * 8 + 20
        sheet = Image.new("RGBA", (col_w * len(skins), 32 * sc + 8 * 8 + 30), (190, 200, 215, 255))
        for i, (_, img) in enumerate(skins):
            x0 = i * col_w + 10
            sheet.alpha_composite(head_views(img, 8), (x0, 10))
            sheet.alpha_composite(front_view(img, sc), (x0 + (col_w - 20 - 16 * sc) // 2, 8 * 8 + 20))
        sheet.save(sys.argv[1])
    print("wrote", len(skins), "skins to", OUT)

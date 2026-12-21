"""Draws the pack's item textures (16x16). Run from the repo root: python3 tools/items.py"""
from PIL import Image

OUT = "src/main/resources/pack/assets/friendnpcs/textures/item/"

def tin():
    """A little round nicotine-pouch tin seen from slightly above: coloured lid, white side band."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    lid, lid_hi, lid_lo = (60, 150, 215), (120, 195, 240), (35, 105, 165)
    side, side_lo, edge = (235, 238, 240), (185, 190, 195), (25, 40, 60)
    cx, cy, rx, ry = 7.5, 6.0, 7.0, 4.2
    for y in range(16):
        for x in range(16):
            dx, dy = (x - cx) / rx, (y - cy) / ry
            top = dx * dx + dy * dy
            dyb = (y - (cy + 4)) / ry
            bottom = dx * dx + dyb * dyb
            if top <= 1.0:
                c = lid_hi if top < 0.25 and x < cx else lid
                if top > 0.72:
                    c = lid_lo
                px[x, y] = c + (255,)
            elif abs(dx) <= 1.0 and cy <= y and bottom <= 1.0:
                px[x, y] = (side if x < 12 else side_lo) + (255,)
    # outline
    a = img.copy().load()
    for y in range(16):
        for x in range(16):
            if a[x, y][3] == 0 and any(0 <= x + i < 16 and 0 <= y + j < 16 and a[x + i, y + j][3]
                                       for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                px[x, y] = edge + (255,)
    # the seam between lid and band
    for x in range(16):
        y = int(round(cy + ry * (1 - ((x - cx) / rx) ** 2) ** 0.5)) if abs(x - cx) <= rx else None
        if y is not None and 0 <= y < 16 and a[x, y][3]:
            px[x, y] = lid_lo + (255,)
    img.save(OUT + "nic_tin.png")
    return img

def outline(img, edge):
    px = img.load()
    a = img.copy().load()
    for y in range(16):
        for x in range(16):
            if a[x, y][3] == 0 and any(0 <= x + i < 16 and 0 <= y + j < 16 and a[x + i, y + j][3]
                                       for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                px[x, y] = edge + (255,)

def dipper():
    """A wooden honey dipper held like a tool: handle bottom-left, grooved head top-right, dripping."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    wood, wood_hi, wood_lo = (196, 140, 80), (226, 176, 112), (140, 92, 48)
    honey, honey_hi, honey_lo = (240, 166, 20), (255, 214, 90), (196, 112, 10)
    sx, sy = 1.5, 14.5                       # start of the handle
    ax, ay = 0.7071, -0.7071                 # along the tool
    for y in range(16):
        for x in range(16):
            dx, dy = x + 0.5 - sx, y + 0.5 - sy
            t = dx * ax + dy * ay            # distance along
            s = dx * -ay + dy * ax           # sideways (positive = lower right)
            if 0 <= t <= 9.0 and abs(s) <= 0.75:
                px[x, y] = (wood_hi if s < 0 else wood) + (255,)
            elif 9.0 < t <= 17.0:
                k = (t - 9.0) / 8.0
                half = 1.0 + 2.1 * (1 - (2 * k - 1) ** 2) ** 0.5
                if abs(s) <= half:
                    groove = int((t - 9.0) * 1.1) % 2 == 1
                    c = wood_lo if groove else wood
                    if s > 0.2:              # honey coats the lower side
                        c = honey_lo if groove else honey
                    if s < -half + 0.8 and not groove:
                        c = wood_hi
                    if s > half - 0.7:
                        c = honey_hi if not groove else honey
                    px[x, y] = c + (255,)
    for x, y, c in ((13, 7, honey), (13, 8, honey), (13, 9, honey_hi), (13, 11, honey), (14, 8, honey_lo)):
        px[x, y] = c + (255,)
    outline(img, (70, 40, 15))
    img.save(OUT + "honey_dipper.png")
    return img

def royal_jelly():
    """A small glass jar of pale royal jelly with a gold lid and a tiny crown."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    glass, glass_hi = (200, 225, 235), (245, 252, 255)
    jelly, jelly_hi, jelly_lo = (250, 236, 176), (255, 250, 222), (226, 200, 130)
    gold, gold_hi, gold_lo = (238, 186, 40), (255, 226, 110), (180, 128, 20)
    for y in range(6, 15):
        for x in range(4, 12):
            if (x in (4, 11)) and y in (6, 14):
                continue
            c = jelly
            if y == 6:
                c = glass                    # the gap above the jelly
            if x == 4 or y == 14:
                c = jelly_lo
            if x == 5 and 7 <= y <= 12:
                c = jelly_hi
            if x == 10:
                c = glass_hi if y < 10 else glass
            px[x, y] = c + (255,)
    for x in range(4, 12):                  # label band
        px[x, 10] = (gold if 5 < x < 10 else gold_lo) + (255,)
    for y in (4, 5):                         # lid
        for x in range(4, 12):
            px[x, y] = (gold_hi if y == 4 and 5 <= x <= 7 else gold if y == 4 else gold_lo) + (255,)
    for x, y in ((5, 2), (7, 2), (9, 2), (5, 3), (6, 3), (7, 3), (8, 3), (9, 3)):  # crown
        px[x, y] = (gold_hi if y == 2 else gold) + (255,)
    outline(img, (90, 60, 20))
    img.save(OUT + "royal_jelly.png")
    return img

if __name__ == "__main__":
    import sys
    imgs = [tin(), dipper(), royal_jelly()]
    if len(sys.argv) > 1:
        sheet = Image.new("RGBA", (16 * len(imgs) + 4 * (len(imgs) - 1), 16), (60, 60, 60, 255))
        for i, im in enumerate(imgs):
            sheet.alpha_composite(im, (i * 20, 0))
        sheet.resize((sheet.width * 10, 160), Image.NEAREST).save(sys.argv[1])

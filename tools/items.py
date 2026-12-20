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

if __name__ == "__main__":
    import sys
    t = tin()
    if len(sys.argv) > 1:
        t.resize((160, 160), Image.NEAREST).save(sys.argv[1])

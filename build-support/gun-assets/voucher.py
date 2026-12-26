"""The arsenal voucher of both styles: a flat ticket, printed with the sign of the pack's own picture."""
from PIL import Image, ImageDraw

WINGS = """......a......
.....aaa.....
w....aaa....w
www..aka..www
.wwwwkkkwwww.
..www.a.www..
...w.aaa.w...
..a..aaa..a..
...a..a..a...
....a...a....
.....aaa.....
......a......""".split()
GEM = "..g.. .grg. grhrg .grg. ..g..".split()


def stamp(im, rows, x, y, colors):
    for j, row in enumerate(rows):
        for i, c in enumerate(row):
            if c in colors:
                im.putpixel((x+i, y+j), (*bytes.fromhex(colors[c]), 255))


def modern():
    im = Image.new("RGBA", (32, 32))
    d = ImageDraw.Draw(im)
    edge = "#1b2016"
    d.rectangle((1, 7, 30, 24), fill=edge)
    d.rectangle((2, 8, 29, 23), fill="#65744a")
    d.line((2, 8, 29, 8), fill="#8fa069")
    d.line((2, 8, 2, 23), fill="#8fa069")
    d.line((2, 23, 29, 23), fill="#48552f")
    d.rectangle((4, 10, 20, 21), fill="#2b3323")
    stamp(im, WINGS, 6, 10, dict(w="f5e4c0", a="ffb027", k="10150f"))
    # The stub: a row of holes and two chevrons.
    d.rectangle((23, 8, 29, 23), fill="#f0a02c")
    d.line((23, 8, 29, 8), fill="#ffd27a")
    d.line((23, 23, 29, 23), fill="#b06d18")
    for y in range(8, 24, 2):
        d.point((22, y), edge)
    for y, w in ((11, 0), (12, 1), (13, 2), (16, 0), (17, 1), (18, 2)):
        d.line((26-w, y, 26+w, y), fill="#40290c")
    # A bite out of both ends, and no corners.
    for x, inner in ((1, 2), (30, 29)):
        d.line((x, 14, x, 17), fill=(0, 0, 0, 0))
        d.line((inner, 14, inner, 17), fill=edge)
        d.point((x, 7), (0, 0, 0, 0))
        d.point((x, 24), (0, 0, 0, 0))
    return im


def vanilla():
    im = Image.new("RGBA", (16, 16))
    d = ImageDraw.Draw(im)
    edge = "#5a3d22"
    d.rectangle((0, 3, 15, 12), fill=edge)
    d.rectangle((1, 4, 14, 11), fill="#ecd9a8")
    d.line((1, 4, 14, 4), fill="#fff4d2")
    d.line((1, 11, 14, 11), fill="#c4a671")
    stamp(im, GEM, 3, 5, dict(g="8e2a1e", r="e33b2c", h="ffd9c0"))
    for y in (5, 7, 9, 11):
        d.point((10, y), "#8c683e")
    for y in (6, 8):
        d.line((12, y, 13, y), fill="#a5824f")
    for x, inner in ((0, 1), (15, 14)):
        d.line((x, 7, x, 8), fill=(0, 0, 0, 0))
        d.line((inner, 7, inner, 8), fill=edge)
        d.point((x, 3), (0, 0, 0, 0))
        d.point((x, 12), (0, 0, 0, 0))
    return im


def model():
    """Held and lying like the paper it is made of."""
    return dict(parent="minecraft:item/generated", textures=dict(layer0="ironroost_gear:item/ammo/voucher"))

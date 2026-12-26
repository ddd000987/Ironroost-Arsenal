"""The drone controller of the modern style: a rugged tablet between two control boxes. Python 3.11+ and Pillow."""
from math import cos, sin
import random

from PIL import Image, ImageDraw

DARK, RUBBER, STEEL, EDGE, BODY, PLATE, TRIM, LIGHT, SIGNAL, WHITE, RED, BRASS, SCREEN, GLOW, VENT, BOLT = range(16)
PAINT = {DARK: "0e1216", RUBBER: "1f2429", STEEL: "3a4046", EDGE: "8b949b", BODY: "6d7378", PLATE: "383e43", LIGHT: "c9ced1",
         RED: "d32f22"}


def paint(sheet):
    """Plain dark plastic in place of the units' field paint, on the 32 x 32 sheet."""
    for k, colour in PAINT.items():
        for y in range(8):
            for x in range(8):
                d = 16 if y == 0 or x == 0 else -14 if y == 7 or x == 7 else 0
                if k == RUBBER:
                    d += 7 if (x+y) % 2 else -4
                sheet.putpixel((k % 4*8+x, k//4*8+y), tuple(max(0, min(255, v+d)) for v in bytes.fromhex(colour)))
    return sheet


def screens():
    """The picture on the screen in tiles of 32 x 32, the largest texture the pack uses for items."""
    whole = screen()
    return {"screen_%d" % (3*j+i+1): whole.crop((32*i, 32*j, 32*i+32, 32*j+32)) for j in range(2) for i in range(3)}


def screen():
    """A contour map with the drone and its route, a tool strip on the left and the drone's camera in the corner."""
    im = Image.new("RGB", (96, 64))
    d, r = ImageDraw.Draw(im), random.Random(9)
    for x in range(96):
        for y in range(64):
            h = sin(x/15+y/19)+cos(y/10-x/24)+.6*sin((x+y)/7.5)
            k, n = int((h+2.6)*2.2), r.randrange(-3, 4)
            ground = (30+k*4+n, 52+k*5+n, 58+k*3+n)
            im.putpixel((x, y), ground if (h*2.2) % 1 > .16 else (74+k*4, 104+k*4, 98+k*3))
    route = [(8, 54), (26, 46), (33, 33), (52, 27), (61, 14), (80, 9)]
    d.line(route, fill="#ffa339")
    for x, y in route[1:4]:
        d.rectangle((x-1, y-1, x+1, y+1), fill="#ffd9a3")
    d.ellipse((50, 3, 72, 25), outline="#ffa339")
    d.polygon([(61, 9), (66, 18), (61, 15), (56, 18)], fill="#f4fbff")
    d.rectangle((0, 0, 6, 63), fill="#141c22")
    for i, colour in enumerate(("#ffa339", "#8b98a0", "#8b98a0", "#8b98a0", "#54d08a")):
        d.rectangle((2, 5+i*12, 4, 8+i*12), fill=colour)
    d.rectangle((62, 37, 93, 60), fill="#f0f4f5")
    d.rectangle((63, 38, 92, 49), fill="#7fb2d8")
    d.rectangle((63, 50, 92, 59), fill="#56724a")
    d.polygon([(63, 50), (70, 44), (77, 49), (84, 43), (92, 50)], fill="#48606f")
    d.line((75, 49, 80, 49), fill="#ffa339")
    d.line((77, 47, 77, 51), fill="#ffa339")
    for i in range(9):
        d.line((28+i*3, 1, 28+i*3, 3 if i % 4 == 0 else 2), fill="#f4fbff")
    d.rectangle((87, 2, 93, 5), fill="#54d08a")
    return im


def slab(m, x, y, z, w, h, d, c, k):
    """A box whose four corners are cut by c."""
    m.box(x, y, z, w, h-2*c, d, k)
    m.box(x, y, z, w-2*c, h, d-.02, k)
    for s in (-1, 1):
        for t in (-1, 1):
            m.box(x+s*(w/2-c), y+t*(h/2-c), z, c*1.42, c*1.42, d-.04, k, "z", 45)


def build(m):
    """The screen faces -z. Seen from there, +x is on the left."""
    b = m.box
    slab(m, 0, 0, 0, 12.2, 9.4, 1.9, .8, PLATE)
    slab(m, 0, 0, .2, 12.6, 9.8, 1.2, .9, RUBBER)
    slab(m, 0, .1, -.98, 11.2, 8.1, .3, .5, BODY)
    slab(m, 0, .45, -1.12, 10.5, 6.9, .12, .4, DARK)
    for i in range(6):   # left to right is from +x to -x
        b(3.3*(1-i % 3), .45+1.6*(1-i//3*2), -1.2, 3.3, 3.2, .1, DARK)
        m.parts[-1]["faces"] = dict(north=dict(uv=[0, 0, 16, 16], texture="#screen_%d" % (i+1)))
    for x in (-1, 1):
        b(x*5.2, 4.75, .1, 1.5, .6, 1.7, STEEL)
        b(x*4.6, -4.75, 0, 2.4, .55, 1.75, STEEL)
        b(x*1.7, 5, .2, .5, .8, .75, STEEL)
    b(0, 5.35, .2, 3.6, .4, .7, EDGE)
    for i in range(-2, 3):
        b(i*1.35, -3.4, -1.15, .95, .42, .2, DARK if i else SIGNAL)
    for s in (-1, 1):
        x = s*7.55
        slab(m, x, -.35, .15, 3.7, 7.4, 2, 1, STEEL)
        slab(m, x+s*.12, -.35, .5, 3.75, 7.6, 1.1, 1.05, RUBBER)
        slab(m, x, 1.35, -.92, 2.8, 2.8, .3, .82, EDGE)
        slab(m, x, 1.35, -1.02, 2.4, 2.4, .3, .7, DARK)
        b(x, 1.35, -1.5, .75, .75, .9, STEEL)
        slab(m, x, 1.35, -2, 1.35, 1.35, .4, .4, LIGHT)
        b(x, 1.35, -2.22, .6, .6, .1, STEEL)
        slab(m, x, -.4, 1.4, 2.4, 5.2, 1.2, .6, RUBBER)
        for i in (-1, 1):
            b(x+i*.6, -3.1, -.95, .8, .45, .3, DARK)
    # A dial on one side, the fire button on the other: a domed red cap in a raised ring on a yellow plate.
    slab(m, 7.55, -1.5, -1.05, 1.75, 1.75, .5, .5, EDGE)
    b(7.55, -1.05, -1.32, .25, .75, .1, DARK)
    slab(m, -7.55, -1.35, -.9, 1.8, 1.8, .24, .4, BRASS)
    slab(m, -7.55, -1.35, -1.06, 1.48, 1.48, .5, .43, DARK)
    slab(m, -7.55, -1.35, -1.28, 1.15, 1.15, .62, .34, RED)
    slab(m, -7.55, -1.35, -1.61, .8, .8, .2, .24, RED)
    b(7.3, 3.75, .5, 1.1, 1, 1.1, STEEL)
    b(7.3, 4.6, .5, .75, 1, .75, LIGHT)
    b(7.3, 7.1, .5, .8, 4.6, .8, RUBBER)
    b(7.3, 10.4, .5, .55, 2.4, .55, RUBBER)
    b(7.3, 11.75, .5, .66, .5, .66, STEEL)
    for i in range(4):
        b(0, 1.6-i*.9, .98, 5, .4, .16, VENT)


def pose(views):
    """In the hands the screen faces the player, tilted up like a tablet. Others see it held by its right grip, in front of
    the body, with the arm half raised as the game holds a spear (see hand_pose in editions.py)."""
    views["gui"]["rotation"] = (18, 155, 0)
    views["fixed"]["rotation"] = (0, 0, 0)
    for hand in ("righthand", "lefthand"):
        views["firstperson_"+hand] = dict(rotation=(-22, 180, 0), translation=(-1.5, 3.2, -1), scale=[.52]*3)
        views["thirdperson_"+hand] = dict(rotation=(167.71, 3.03, -175.14), translation=(-4.975, -1.76, -.465), scale=[.55]*3)
    return views

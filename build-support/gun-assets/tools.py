"""The thrown weapons and the stim of the modern style. They stand upright; -Z is the front.
In the inventory -X is on the right, where the grenades have their lever."""
from PIL import Image
import math
import random

# Swatches of the sheet, in reading order.
(STEEL, GUN, EDGE, DARK, BORE, OLIVE, MOSS, BRASS,
 ORANGE, RED, PALE, BLUE, LAMP, EMBER, GLASS, SLATE) = range(16)
COLORS = ("6f7a84 505a64 98a2ab 343b43 171b20 6f7551 474c35 dba643 "
          "dd8a38 c93a32 fbeea0 62c6f5 e4f7ff ffc65a a9c9c4 5e6872").split()
# The stim is a white pen: its shell and label take the places of the two greens.
SHELL, LABEL = OLIVE, MOSS
MEDICAL = {SHELL: "e3dacb", LABEL: "1f6338"}
SIDES = (-1, 1)


def paint(name):
    """Worn blocks of colour with a lit upper left edge, as on the guns."""
    im = Image.new("RGB", (32, 32))
    rng = random.Random(name)
    for k, color in enumerate(COLORS):
        rgb = tuple(bytes.fromhex(MEDICAL.get(k, color) if name == "stim" else color))
        patches = [[rng.choice((-9, -4, 0, 0, 4, 9)) for _ in range(4)] for _ in range(4)]
        for y in range(8):
            for x in range(8):
                d = patches[y//2][x//2] + rng.randrange(-3, 4)
                if y == 0 or x == 0:
                    d += 22
                elif y == 7 or x == 7:
                    d -= 17
                im.putpixel((k % 4*8+x, k//4*8+y), tuple(max(0, min(255, c+d)) for c in rgb))
    return im


class Tool:
    def __init__(self, mesh):
        self.box = mesh.box

    def drum(self, k, y0, y1, r, skin="skin"):
        """Eight sides around the upright axis. Each bar is a little shorter, so no two ends share a plane."""
        for i, (w, d, turn) in enumerate(((2*r, .828*r, 0), (.828*r, 2*r, 0), (2*r, .828*r, 45), (.828*r, 2*r, 45))):
            self.box(0, (y0+y1)/2, 0, w, y1-y0-i*.04, d, k, "y" if turn else None, turn, skin=skin)

    def studs(self, k, y0, y1, r, width):
        """Eight plates standing out around the axis."""
        for i, (w, d, turn) in enumerate(((2*r, width, 0), (width, 2*r, 0), (2*r, width, 45), (width, 2*r, 45))):
            self.box(0, (y0+y1)/2, 0, w, y1-y0-i*.04, d, k, "y" if turn else None, turn)

    def around(self, r, count=8, start=0):
        for i in range(count):
            a = math.radians(start+i*360/count)
            yield r*math.cos(a), r*math.sin(a)

    def fuse(self, y, reach, drop, shell=STEEL):
        """The family's head: neck, cap with a nose and the lever down the side."""
        b = self.box
        self.drum(GUN, y, y+1, 1.75)
        b(.1, y+1.7, 0, 2.7, 1.8, 2.5, SLATE)
        b(-.15, y+2.95, 0, 4.3, 1.1, 3.1, shell)
        b(-.35, y+3.55, 0, 3.2, .4, 2.5, shell)
        b(2.35, y+2.5, 0, 1.3, .9, 2, GUN)
        # Lever: out over the shoulder, then straight down.
        run = reach-1.6
        b(-1.9-run/2, y+2.75, 0, run+.5, .85, 1.9, shell)
        b(-reach-.1, y+2.75-drop/2, 0, .85, drop+.75, 1.94, shell)
        b(-reach-.16, y+2.5-drop, 0, .95, .7, 2.02, GUN)


def grenade(t):
    # Rows of thick plates over a darker core, widest below the middle.
    y = -6.2
    t.drum(MOSS, y-.5, y+.3, 2)
    for r, h in ((3, 1.7), (3.85, 2), (3.95, 2), (3.2, 1.6)):
        half = r*.68
        t.box(0, y+h/2, 0, 2*half, h+.1, 2*half, MOSS)
        t.box(0, y+h/2, 0, 2*half, h+.06, 2*half, MOSS, "y", 45)
        t.studs(OLIVE, y+.16, y+h-.16, r, r*.64)
        y += h
    t.drum(MOSS, y-.1, y+.4, 2.3)
    t.drum(BRASS, y+.4, y+.75, 1.95)
    t.drum(RED, y+.75, y+1.3, 2)
    t.fuse(y+1.3, 4, 6, OLIVE)


def cluster(t):
    t.drum(GUN, -6.9, -6.3, 3.6)
    t.drum(STEEL, -6.3, -4.6, 4.15)
    t.studs(SLATE, -6.1, -4.75, 4.4, 1.7)
    t.drum(ORANGE, -4.6, -4.1, 4.2)
    t.drum(DARK, -4.1, .3, 2.2)
    # Eight small charges between the plates.
    for i, (x, z) in enumerate(t.around(3.15)):
        axis, turn = ("y", 45) if i % 2 else (None, 0)
        t.box(x, -2.1, z, 1.75, 3.6, 1.75, OLIVE, axis, turn)
        t.box(x, -.15, z, 1.1, .8, 1.1, GUN, axis, turn)
        for y in (-3.3, -1.05):
            t.box(x, y, z, 1.85, .45, 1.85, ORANGE, axis, turn)
    t.drum(ORANGE, .2, .7, 4.2)
    t.drum(STEEL, .7, 2.1, 4.15)
    t.studs(SLATE, .85, 1.95, 4.4, 1.7)
    t.drum(GUN, 2.1, 2.7, 3)
    t.fuse(2.7, 4.75, 5.6)


def bomblet(t):
    """One of the small charges of the cluster grenade on its own, seen flying: nose up, filling the model's space."""
    t.drum(GUN, -6.2, -5.5, 2.3)
    t.drum(STEEL, -5.5, -4.6, 2.95)
    t.drum(OLIVE, -4.6, 3, 2.7)
    for y in (-3, 1.6):
        t.drum(ORANGE, y-.55, y+.55, 2.9)
    for i, (x, z) in enumerate(t.around(2.62, 4)):
        t.box(x, -.7, z, *((.5, 2.2, 1.5) if i % 2 == 0 else (1.5, 2.2, .5)), MOSS)
    t.drum(GUN, 3, 4.4, 2.1)
    t.drum(STEEL, 4.4, 5.1, 1.5)


def flashbang(t):
    t.drum(GUN, -7.6, -7.1, 2.6)
    t.drum(STEEL, -7.1, -5.4, 3)
    t.drum(PALE, -5.4, -5, 3.05)
    # Light behind a cage of posts and hoops.
    t.drum(PALE, -5, .9, 2.1, "pulse")
    for y in (-4.7, -2.95, -1.2, .55):
        t.drum(GUN, y-.24, y+.24, 2.3)
    for i, (x, z) in enumerate(t.around(2.45, 8, 22.5)):
        t.box(x, -2.05, z, .62, 5.9, .62, STEEL, "y", 22.5 if i % 2 else -22.5)
    t.drum(PALE, .8, 1.15, 3.05)
    t.drum(STEEL, 1.15, 2.8, 3)
    t.drum(GUN, 2.8, 3.3, 2.4)
    t.fuse(3.3, 3.65, 6.2)


def emp(t):
    t.drum(DARK, -7, -6.4, 3)
    t.drum(STEEL, -6.4, -4.7, 3.7)
    t.drum(GUN, -4.7, -4.3, 3.2)
    # A glowing core wound with bright coils.
    t.drum(BLUE, -4.4, .6, 2.1, "pulse")
    for y in (-3.6, -2.45, -1.3, -.15):
        t.drum(LAMP, y-.2, y+.2, 2.55)
    t.drum(GUN, .4, .8, 3.2)
    t.drum(STEEL, .8, 2.4, 3.7)
    # Four posts with a light strip and a lamp at either end.
    for s in SIDES:
        for q in SIDES:
            def post(r, y, w, h, d, k, skin="skin"):
                t.box(s*r*.7071, y, q*r*.7071, w, h, d, k, "y", 45 if s*q > 0 else -45, skin=skin)
            post(3.35, -1.95, 1.5, 6.2, 1.1, SLATE)
            post(3.95, -1.95, .55, 3.2, .2, BLUE, "pulse")
            for y in (-5.4, 1.5):
                post(3.7, y, 1.9, 1.7, 1, GUN)
                post(4.25, y, .8, .8, .2, BLUE, "pulse")
    t.drum(GUN, 2.4, 3, 2.7)
    t.fuse(3, 4.3, 6)
    t.box(.35, 4.7, -1.3, .7, .7, .2, BLUE, skin="pulse")


def airstrike(t):
    t.drum(BRASS, -8, -7.4, 1.75)
    t.drum(STEEL, -7.4, -5.5, 2.25)
    t.drum(OLIVE, -5.5, 1.5, 1.75)
    for y in (-4.7, .8):
        t.drum(RED, y-.35, y+.35, 1.84)
    # Warning stripes on both flanks.
    for s in SIDES:
        t.box(s*1.72, -1.95, 0, .2, 3.9, 1.15, DARK)
        for y in (-3.2, -1.95, -.7):
            t.box(s*1.8, y, 0, .16, .45, 1.2, ORANGE, "x", 22.5)
    t.drum(STEEL, 1.5, 3.3, 2.25)
    t.drum(RED, 3.3, 4, 1.55)
    # The burning tip: white at the root, then yellow, with red tongues around it and a lean to one side.
    t.box(0, 4.45, 0, 2.2, 1, 2.2, LAMP)
    t.box(0, 5.35, 0, 2.45, 1, 2.45, EMBER)
    t.box(-.1, 6.35, 0, 2, 1.2, 2, ORANGE)
    t.box(-.4, 7.4, .05, 1.45, 1.2, 1.45, RED, skin="pulse")
    t.box(-.8, 8.45, .1, .8, 1.2, .8, RED, skin="pulse")
    for x, y, z, h in ((1.15, 5.4, -1.05, 2.4), (-1.2, 5.7, -1.1, 2.9), (-1.1, 5.2, 1.15, 2.1), (1.2, 5.9, 1.1, 3)):
        t.box(x, y, z, .75, h, .75, RED, skin="pulse")


def stim(t):
    b = t.box
    # A short thick needle in a dark tip.
    b(0, -7.6, 0, .9, 2.4, .9, EDGE)
    b(0, -5.7, 0, 2.2, 2, 2.2, GUN)
    b(0, -4.5, 0, 3.5, 1.5, 3.5, SHELL)
    for s in SIDES:
        b(0, -5.7, 1.15*s, .9, .9, .3, BRASS)
        for q in SIDES:
            b(1.65*s, -4.45, 1.65*q, 1.25, 1.9, 1.25, GUN)
    # Green liquid between white rails.
    b(0, -1.45, 0, 2.7, 5, 2.7, BLUE, skin="pulse")
    for s in SIDES:
        for q in SIDES:
            b(1.5*s, -1.45, 1.5*q, .9, 4.9, .9, SHELL)
    # Label section with a white cross on every side.
    b(0, 1.15, 0, 4.1, .7, 4.1, GUN)
    b(0, 3.2, 0, 3.8, 3.6, 3.8, SHELL)
    for s in SIDES:
        b(0, 3.2, 1.95*s, 2.7, 2.7, .3, LABEL)
        b(0, 3.2, 2.12*s, 1.8, .6, .2, LAMP)
        b(0, 3.2, 2.13*s, .6, 1.8, .2, LAMP)
        b(1.95*s, 3.2, 0, .3, 2.7, 2.7, LABEL)
        b(2.12*s, 3.2, 0, .2, .6, 1.8, LAMP)
        b(2.13*s, 3.2, 0, .2, 1.8, .6, LAMP)
        # Finger rests.
        b(2.55*s, 5.2, 0, 2.2, 1.7, 2.1, GUN)
        b(3.75*s, 5.2, 0, .5, 1.2, 1.5, STEEL)
    b(0, 5.25, 0, 3.6, 1.1, 3.6, SHELL)
    b(0, 5.95, 0, 2.4, .5, 2.4, GUN)
    # Plunger with a broad thumb bar.
    b(0, 7, 0, 1.6, 2, 1.6, SHELL)
    b(0, 8.5, 0, 5, 1.4, 2.4, SHELL)


BUILD = {"grenade": grenade, "cluster-grenade": cluster, "flashbang": flashbang, "airstrike": airstrike,
         "stim": stim, "emp-grenade": emp}


def build(mesh, name):
    BUILD[name](Tool(mesh))

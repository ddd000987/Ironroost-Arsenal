"""The eleven guns of the modern style. The muzzle points to -Z and the grip sits in the hand near y -2.4, z 2.35.
SIGHT is the height of the line of sight, which stays empty: the poses in editions.py put it in the middle of the screen.
ASIDE is how far it lies beside the barrel."""
from PIL import Image
import random

# Swatches of the sheet, in reading order.
(STEEL, GUN, EDGE, DARK, BORE, GRIP, RIDGE, PAINT,
 SHADE, AMBER, BRASS, RED, COPPER, WOOD, NUGGET, LENS) = range(16)
COLORS = ("66717c 4a535d 98a2ab 333a42 171b20 2c3035 40464d 000000 "
          "000000 ffa339 dba643 c93434 c8713f 7a4c2c c9d0d4 000000").split()
COATS = {"pistol": "57626d", "revolver": "8b97a2", "smg": "46586d", "rifle": "63743b", "shotgun": "57616b",
         "lmg": "5f7040", "marksman-rifle": "94805c", "sniper": "5d6d3d", "rocket-launcher": "56615f",
         "rivet-gun": "6f767c", "guided-launcher": "69704c"}
SIGHT = {"pistol": 3.2, "revolver": 3.68, "smg": 3.79, "rifle": 3.79, "shotgun": 3.3, "lmg": 3.79,
         "marksman-rifle": 4.70, "sniper": 5.15, "rocket-launcher": 4.15, "rivet-gun": 3.2,
         "guided-launcher": 2.5}
ASIDE = {"guided-launcher": -5.4}
SIDES = (-1, 1)


def paint(name):
    """Worn blocks of colour with a lit upper left edge, as on the ammunition."""
    im = Image.new("RGB", (32, 32))
    rng = random.Random(name)
    colors = [tuple(bytes.fromhex(c)) for c in COLORS]
    colors[PAINT] = tuple(bytes.fromhex(COATS[name]))
    colors[SHADE] = tuple(round(c*.74) for c in colors[PAINT])
    if name == "guided-launcher":   # the night lens; the other guns leave the last swatch black
        colors[LENS] = tuple(bytes.fromhex("3c8f9e"))
    for k, color in enumerate(colors):
        patches = [[rng.choice((-8, -4, 0, 0, 4, 9)) for _ in range(4)] for _ in range(4)]
        for y in range(8):
            for x in range(8):
                d = patches[y//2][x//2] + rng.randrange(-3, 4)
                if y == 0 or x == 0:
                    d += 22
                elif y == 7 or x == 7:
                    d -= 17
                im.putpixel((k % 4*8+x, k//4*8+y), tuple(max(0, min(255, c+d)) for c in color))
    return im


class Gun:
    def __init__(self, mesh, name):
        self.mesh = mesh
        self.sight = SIGHT[name]

    def box(self, k, x, y, z, w, h, l, axis=None, angle=0):
        self.mesh.box(x, y, z, w, h, l, k, axis, angle)

    def span(self, k, y0, y1, z0, z1, w, x=0):
        """A block given by its lower and upper edge and its front and back end."""
        self.box(k, x, (y0+y1)/2, (z0+z1)/2, w, y1-y0, z1-z0)

    def tube(self, k, y, r, z0, z1, x=0):
        """A round part as a cross with its corners off. The ends are staggered so that no two caps share a plane."""
        z, l = (z0+z1)/2, z1-z0
        self.box(k, x, y, z, 2*r, 1.32*r, l)
        self.box(k, x, y, z, 1.32*r, 2*r, l-.06)

    def grip(self, w=1.75, h=5.2, l=2.3, k=GRIP, ridge=RIDGE):
        self.box(k, 0, -2.4, 2.45, w, h, l, "x", -22.5)
        for j in range(3):
            self.box(ridge, 0, -1.9-j*1.05, 2.24+j*.43, w+.16, .5, l+.1, "x", -22.5)
        self.box(DARK, 0, -4.86, 3.47, w+.2, .7, l+.3, "x", -22.5)

    def guard(self, front=-1.5, y=-2.1):
        self.span(DARK, y, y+.4, front, 1.7, .7)
        self.span(DARK, y+.05, -.3, front+.02, front+.42, .68)
        self.box(EDGE, 0, -1.05, .05, .42, 1.3, .4, "x", 22.5)

    def rail(self, z0, z1, y):
        self.span(DARK, y, y+.3, z0, z1, 1.5)
        n = int((z1-z0)/1.1)
        for j in range(n):
            z = z0+(j+.5)*(z1-z0)/n
            self.span(GUN, y+.12, y+.55, z-.28, z+.28, 1.62)

    def irons(self, front, rear, y0, y1, half=.62):
        """A post between two ears in front, a notch behind. Both stay under or beside the line of sight."""
        top = self.sight-.24
        self.span(DARK, y0, top-.35, front-.35, front+.35, .5)
        self.span(AMBER, top-.4, top, front-.38, front+.3, .4)
        self.span(DARK, y1, max(y1+.2, top-.55), rear-.5, rear+.5, 2*half+.4)
        for s in SIDES:
            self.span(DARK, y1+.02, self.sight+.18, rear-.42, rear+.42, .42, s*half)
            self.span(AMBER, self.sight-.2, self.sight+.06, rear+.4, rear+.48, .2, s*half)

    def ears(self, z, y, half=.75):
        self.span(GUN, y, y+.5, z-.5, z+.5, 2*half+.5)
        for s in SIDES:
            self.span(GUN, y+.1, self.sight+.45, z-.4, z+.4, .4, s*half)

    def scope(self, z0, z1, r, base):
        """An open tube of eight bars with a wide front lens, rings and turrets."""
        h, mid = self.sight, (z0+z1)/2
        def ring(k, a, b, rad, t):
            z, l = (a+b)/2, b-a
            for s in SIDES:
                self.box(k, 0, h+s*rad, z, rad*.9, t, l)
                self.box(k, s*rad, h, z, t, rad*.9, l)
                for q in SIDES:
                    self.box(k, s*rad*.707, h+q*rad*.707, z, rad*.86, t, l-.04, "z", -45*s*q)
        ring(GUN, z0+1, z1-.6, r, .34)
        ring(DARK, z0, z0+2.4, r+.24, .44)
        ring(EDGE, z0-.16, z0+.2, r+.28, .48)
        ring(DARK, z1-1.7, z1, r+.14, .42)
        for z in (mid-1.5, mid+1.7):
            self.span(DARK, base-.06, h-r+.1, z-.45, z+.45, 1.15)
            ring(STEEL, z-.38, z+.38, r+.09, .42)
        self.span(DARK, h+r, h+r+.7, mid-.45, mid+.65, .95)
        self.span(EDGE, h+r+.65, h+r+.88, mid-.35, mid+.55, .8)
        self.box(DARK, -r-.4, h, mid+.1, .7, .85, .9)
        self.box(AMBER, -r-.77, h, mid+.1, .1, .4, .4)

    def bipod(self, y, z, length):
        self.span(DARK, y-.5, y+.5, z-.7, z+.7, 2.2)
        for s in SIDES:
            self.box(GUN, s*(.75+length*.19), y-length*.46, z, .75, length, .8, "z", 22.5*s)
            self.box(DARK, s*(.8+length*.38), y-length*.93, z, 1.2, .6, 1.4)


def pistol(g):
    g.span(STEEL, .95, 2.6, -6.1, 4.1, 2.35)
    g.span(EDGE, 2.5, 2.72, -5.9, 3.9, 1.5)
    g.span(PAINT, -.05, 1.05, -5.6, 3.7, 2.05)
    g.span(DARK, -.5, .05, -5.1, -2.2, 1.7)
    g.tube(EDGE, 1.8, .62, -6.7, -6)
    g.span(BORE, 1.45, 2.15, -6.78, -6.6, .7)
    # The port reaches over the top; three broad serrations behind it.
    g.span(DARK, 1.85, 2.78, -2.1, .3, 1.55, -.45)
    for z in (1.5, 2.4, 3.3):
        g.span(DARK, 1.15, 2.5, z, z+.4, 2.47)
    g.span(PAINT, .15, .95, 3.5, 4.7, 1.8)
    g.box(DARK, 0, 2, 4.35, .6, 1.3, .7, "x", 22.5)
    g.guard(-2.2)
    g.grip(1.9, 5.3, 2.8)
    for s in SIDES:
        g.box(EDGE, 1.07*s, .5, -.6, .12, .4, 1.3)
    g.irons(-5.4, 3.3, 2.55, 2.55, .56)


def revolver(g):
    g.span(PAINT, .95, 2.85, -8.9, -2, 1.75)
    g.span(EDGE, 2.75, 3.1, -8.8, -2, .9)
    g.span(STEEL, .1, 1.05, -8.3, -2, 1.45)
    g.span(BORE, 1.45, 2.35, -8.98, -8.8, .9)
    # The drum: eight sides that stand out from the frame, with a deep flute in each visible one.
    for i, (w, h, turn) in enumerate(((4.3, 1.78, 0), (1.78, 4.3, 0), (4.3, 1.78, 45), (1.78, 4.3, 45))):
        g.box(PAINT, 0, 1.05, .05, w, h, 3.9-i*.03, "z" if turn else None, turn)
    for s in SIDES:
        g.box(BORE, s*2.12, 1.05, -.4, .16, .75, 2.7)
        for q in SIDES:
            g.box(BORE, s*1.5, 1.05+q*1.5, -.4, .16, .75, 2.7, "z", 45*s*q)
    g.span(GUN, 2.75, 3.26, -2.8, 3.5, 1.3)
    g.span(GUN, -1.3, -.6, -2.7, 3.4, 1.6)
    g.span(GUN, -1.14, 3.02, -3, -1.8, 2.1)
    g.span(GUN, -1.2, 3.04, 1.9, 3.8, 2.2)
    g.box(DARK, 0, 2.7, 4.3, .7, .8, 1.7, "x", -22.5)
    g.guard(-2, -2.8)
    g.box(GRIP, 0, -2, 3.7, 1.9, 4.4, 2.3, "x", -22.5)
    g.box(GRIP, 0, -4.3, 4.65, 2.05, 1.9, 2.8, "x", -22.5)
    for j in range(3):
        g.box(RIDGE, 0, -1.4-j*1.05, 3.45+j*.43, 2.06, .45, 2.1, "x", -22.5)
    g.irons(-8.2, 3.1, 3, 3.1, .56)


def smg(g):
    g.span(PAINT, -.4, 2.5, -4.4, 3.2, 2.35)
    g.span(SHADE, 2.4, 2.85, -4.6, 3, 1.7)
    g.span(SHADE, -.2, 2.1, -8, -4.3, 2.55)
    for z in (-7.3, -6.2, -5.1):
        g.span(BORE, .55, 1.4, z-.3, z+.3, 2.7)
    g.tube(DARK, 1.2, .72, -10.2, -7.9)
    g.span(BORE, .85, 1.55, -10.28, -10.1, .7)
    g.span(BORE, 1.5, 1.95, -2.6, -.2, 2.45)
    g.box(EDGE, -1.35, 2.2, -3.6, .7, .45, .8)
    g.box(AMBER, -1.2, .4, 1.6, .1, .45, .45)
    g.span(SHADE, -2, -.3, -3.9, -1.4, 1.95)
    g.span(STEEL, -7.1, -1.9, -3.5, -1.8, 1.45)
    for y in (-5.9, -4.6, -3.3):
        g.span(GUN, y-.2, y+.2, -3.56, -1.74, 1.55)
    g.span(DARK, -7.6, -7, -3.7, -1.6, 1.65)
    # An open stock of thick bars.
    g.span(DARK, .6, 2.3, 3.1, 4, 1.7)
    g.span(GUN, 1.35, 2.25, 3.9, 9.8, 1.1)
    g.box(GUN, 0, -.35, 6.7, 1.05, .9, 6.1, "x", 22.5)
    g.span(GRIP, -2.6, 2.6, 9.5, 10.5, 1.7)
    g.guard()
    g.grip()
    g.irons(-7, 2.2, 2.05, 2.8)
    g.ears(-7, 2.05)


def rifle(g):
    g.span(PAINT, -.7, 1.1, -3.6, 3, 2.15)
    g.span(STEEL, 1, 2.5, -3.9, 3.3, 2.3)
    g.rail(-3.7, 3, 2.45)
    g.span(DARK, 0, 2.75, -4.4, -3.8, 2.75)
    g.span(PAINT, .1, 2.6, -9.6, -4.3, 2.5)
    g.span(SHADE, 2.5, 2.85, -9.4, -4.4, 1.6)
    for z in (-8.7, -7.5, -6.3, -5.1):
        g.span(BORE, 1.7, 2.15, z-.35, z+.35, 2.6)
        g.span(SHADE, .3, 1.2, z-.25, z+.25, 2.7)
    g.tube(GUN, 1.3, .55, -13, -9.5)
    g.span(DARK, .6, 2.4, -11, -10, 1.5)
    g.tube(DARK, 1.3, .8, -14.6, -12.6)
    g.span(BORE, 1.1, 1.5, -14.2, -13.1, 1.7)
    g.span(BORE, .95, 1.65, -14.68, -14.5, .7)
    g.span(BORE, 1.45, 2, -2.2, .1, 2.42)
    g.box(AMBER, -1.1, .3, 1.7, .1, .45, .45)
    g.span(PAINT, -1.7, -.5, -3.5, -1.2, 1.95)
    g.span(STEEL, -3, -1.6, -3.35, -1.35, 1.5)
    g.box(STEEL, 0, -4.2, -2.98, 1.48, 3.1, 2, "x", 22.5)
    g.box(GUN, 0, -3.9, -2.85, 1.6, .4, 2.08, "x", 22.5)
    g.box(DARK, 0, -5.7, -3.6, 1.7, .6, 2.25, "x", 22.5)
    g.tube(DARK, 1.35, .8, 3.2, 6)
    stock(g, PAINT, SHADE, 5.4, 12.2)
    g.guard()
    g.grip()
    g.irons(-10.5, 2.2, 2.3, 2.95)


def stock(g, k, shade, z0, z1):
    """A solid stock that gets deeper in steps towards the shoulder."""
    third = (z1-z0)/3
    g.span(k, .2, 2.35, z0, z1, 2)
    g.span(k, -1, .3, z0+third, z1-.05, 1.94)
    g.span(k, -2.2, -.9, z0+2*third, z1-.1, 1.88)
    g.span(shade, .55, 1.1, z0+.7, z1-1, 2.12)
    g.span(GRIP, -2.6, 2.55, z1-.1, z1+.9, 2.1)


def shotgun(g):
    g.tube(STEEL, 1.75, .88, -13.6, -2.8)
    g.span(BORE, 1.3, 2.2, -13.68, -13.5, .9)
    g.tube(GUN, -.05, .7, -12.6, -2.8)
    g.span(DARK, -.8, 2.5, -12, -11.2, 1.3)
    g.span(PAINT, 2.55, 2.75, -13, -2.8, .6)
    g.span(GRIP, -1.05, .85, -9.7, -4.9, 2.4)
    for j in range(5):
        g.span(RIDGE, -1.15, .75, -9.35+j*.95, -8.9+j*.95, 2.55)
    g.span(PAINT, -.7, 2.6, -3, 3.4, 2.4)
    g.span(EDGE, 2.5, 2.72, -2.8, 3.2, 1.4)
    g.span(DARK, -1.1, -.6, -2.6, 1.8, 1.7)
    # Four shells in a carrier on either side: red over brass, as the ammunition.
    for s in SIDES:
        g.span(BORE, .35, 1.25, -2.6, 2.5, .3, s*1.3)
        for z in (-2, -.7, .6, 1.9):
            g.span(RED, .45, 2.2, z-.48, z+.48, .85, s*1.6)
            g.span(BRASS, -.25, .5, z-.53, z+.53, .95, s*1.6)
    g.box(GRIP, 0, .2, 4.4, 1.85, 2.3, 3.2, "x", 22.5)
    g.span(GRIP, -1.5, 1.1, 5.3, 12, 2)
    g.span(GRIP, -2.6, -1.4, 7.6, 11.95, 1.94)
    g.span(GRIP, -3.6, -2.5, 9.8, 11.9, 1.88)
    g.span(RIDGE, -.7, .1, 6.3, 10.8, 2.12)
    g.span(DARK, -3.9, 1.3, 11.9, 12.8, 2.15)
    g.guard()
    g.box(GRIP, 0, -1.7, 3.4, 1.7, 3.1, 1.9, "x", -22.5)
    g.irons(-12.6, 2.6, 2.6, 2.6, .56)


def lmg(g):
    g.span(STEEL, -.6, 2.4, -4.8, 3.4, 2.7)
    g.span(GUN, 2.3, 2.85, -4.4, 3, 2.3)
    g.rail(-3, 1.4, 2.8)
    g.span(GUN, -.4, 2.2, -9.3, -4.7, 2.5)
    for z in (-8.5, -7.2, -5.9):
        g.span(BORE, 1.1, 1.7, z-.4, z+.4, 2.62)
    g.span(DARK, -.7, .1, -9.1, -4.8, 2.62)
    g.tube(DARK, 1.35, .5, -14, -9.2)
    g.tube(GUN, .1, .36, -11.5, -9.2)
    g.span(GUN, -.25, 2.3, -11.6, -10.8, 1.15)
    g.tube(DARK, 1.35, .66, -15.4, -13.8)
    g.span(BORE, 1.18, 1.52, -15.05, -14.3, 1.4)
    g.span(BORE, 1.08, 1.62, -15.47, -15.3, .54)
    # The carrying handle lies to the side of the sights.
    g.span(DARK, 2.2, 4.3, -5.2, -4.5, .6, 1.4)
    g.span(GRIP, 3.9, 4.8, -8.2, -4.4, .9, 1.4)
    # Ammunition box and the belt that climbs out of it on the left.
    g.span(PAINT, -6.4, -1.5, -5, -.6, 4.3)
    g.span(SHADE, -2, -1.2, -5.2, -.4, 4.5)
    g.span(SHADE, -5.6, -2.7, -4.3, -1.3, 4.45)
    g.span(EDGE, -2.6, -1.5, -3.2, -2.4, 4.7)
    for j in range(5):
        y = -1+j*.68
        g.span(BRASS, y, y+.5, -4.1, -1.7, .7, -1.75+j*.1)
        g.span(EDGE, y+.06, y+.44, -4.6, -4, .5, -1.75+j*.1)
    g.span(DARK, -1.1, 2.45, -2.95, -2.5, .84, -1.6)
    g.bipod(-.6, -10.6, 5.6)
    g.span(DARK, -.2, 1.75, 3.3, 5, 1.7)
    g.span(GRIP, -.1, 1.8, 4.6, 11.8, 2.1)
    g.span(GRIP, -2, 0, 7.2, 11.75, 2.04)
    g.span(GRIP, -3.1, -1.9, 9.2, 11.7, 1.98)
    g.span(RIDGE, .3, 1, 5.6, 10.6, 2.22)
    g.span(DARK, -3.4, 2, 11.7, 12.6, 2.25)
    g.guard()
    g.grip()
    g.irons(-11.1, 2.4, 2.2, 2.8)


def marksman(g):
    g.span(PAINT, -.7, 1.1, -3.4, 3.2, 2.15)
    g.span(STEEL, 1, 2.5, -4, 3.5, 2.3)
    g.rail(-9.4, 3.2, 2.5)
    # A long slab-sided fore end.
    g.span(PAINT, .1, 2.55, -10.2, -3.9, 2.45)
    g.span(SHADE, -.35, .2, -9.6, -4.4, 1.8)
    for z in (-9, -7.1, -5.2):
        g.span(BORE, 1.2, 1.8, z-.65, z+.65, 2.57)
    g.tube(GUN, 1.3, .55, -16, -10.1)
    g.span(DARK, .5, 2.2, -12.4, -11.6, 1.5)
    g.tube(DARK, 1.3, .85, -17.6, -14.9)
    for z in (-17, -16.2, -15.4):
        g.span(BORE, 1.05, 1.55, z-.2, z+.2, 1.8)
    g.span(BORE, .95, 1.65, -17.68, -17.5, .7)
    g.span(BORE, 1.45, 2, -2.2, .1, 2.42)
    g.box(EDGE, -1.4, 2.1, 1.6, .7, .45, .9)
    g.span(PAINT, -1.6, -.5, -3.3, -.9, 1.95)
    g.span(STEEL, -3.5, -1.5, -3.15, -1.05, 1.5)
    g.span(DARK, -3.9, -3.3, -3.3, -.9, 1.7)
    g.tube(DARK, 1.35, .8, 3.4, 6)
    stock(g, PAINT, SHADE, 5.6, 13)
    g.span(SHADE, 2.25, 3.05, 7.2, 11.4, 1.7)
    g.guard()
    g.grip(k=SHADE, ridge=PAINT)
    g.scope(-4.6, 3.8, .82, 2.9)


def sniper(g):
    g.span(STEEL, -.3, 2.4, -4.4, 4.2, 2.35)
    g.rail(-9.5, 3.6, 2.4)
    g.span(GUN, .3, 2.45, -10.4, -4.3, 2.3)
    for z in (-9.3, -7.4, -5.5):
        g.span(BORE, 1.35, 1.95, z-.65, z+.65, 2.42)
    g.span(PAINT, -1, .5, -9.8, -1.4, 2.5)
    g.span(PAINT, -.95, .2, -1.5, 3.4, 2.44)
    g.tube(GUN, 1.4, .62, -17, -10.3)
    # A big square brake with three slots.
    g.span(DARK, .3, 2.5, -20.2, -16.8, 2.2)
    for z in (-19.4, -18.5, -17.6):
        g.span(BORE, .75, 2.05, z-.22, z+.22, 2.32)
    g.span(EDGE, 2.4, 2.62, -20, -17, 1.4)
    g.span(BORE, .95, 1.85, -20.28, -20.1, .9)
    g.span(STEEL, -2.7, -.9, -3.6, -.9, 1.8)
    g.span(DARK, -3.1, -2.6, -3.8, -.7, 1.95)
    # Bolt handle.
    g.span(EDGE, 1.45, 2, .6, 3, .3, -1.25)
    g.box(EDGE, -2, 1, 2.6, 1.9, .55, .6, "z", 22.5)
    g.box(DARK, -3, .55, 2.6, 1, 1, 1)
    g.bipod(-.8, -9, 6.2)
    # Open stock: spine, strut, cheek rest and shoulder pad.
    g.span(GUN, .7, 2.1, 4.1, 13.4, 1.5)
    g.span(GUN, -2.3, -1.3, 7.8, 13.4, 1.4)
    g.span(GUN, -2.2, 1, 7.6, 8.8, 1.46)
    g.span(PAINT, 2, 3.2, 7, 12, 2.1)
    g.span(DARK, -2.9, 2.7, 13.3, 14.2, 1.9)
    g.span(GRIP, -3.1, 2.9, 14.1, 15.1, 2.2)
    g.guard()
    g.grip()
    g.scope(-5.2, 4.8, .9, 2.8)


def launcher(g):
    y = 1
    g.tube(PAINT, y, 2, -11.6, 8.6)
    for z in (-6.6, 1.6, 5.4):
        g.tube(DARK, y, 2.18, z-.5, z+.5)
    # An open mouth: a collar around a dark bore. The round stays out of sight.
    g.tube(BORE, y, 2, -13.2, -11.5)
    for k, r, a, b in ((STEEL, 2.45, -13.4, -10.2), (EDGE, 2.56, -13.7, -13.1)):
        l, z = b-a, (a+b)/2
        for s in SIDES:
            g.box(k, 0, y+s*(r-.3), z, 1.32*r, .6, l)
            g.box(k, s*(r-.3), y, z, .6, 1.32*r, l)
            for q in SIDES:
                g.box(k, s*(r-.72), y+q*(r-.72), z, .7, .7, l-.06)
    # The blast cone opens in steps.
    for r, a, k in ((2.25, 7.8, GUN), (2.65, 9, STEEL), (3.05, 10.1, GUN)):
        g.tube(k, y, r, a, a+1.4)
    g.tube(BORE, y, 2.3, 11.4, 11.58)
    g.span(AMBER, .6, 1.4, -4.6, -1.6, .2, -2)
    # Sight box on the left, clear of the open sights.
    g.span(DARK, 1.6, 3, -2.2, -.4, 1.2, -2.2)
    g.span(GUN, 2.7, 4.7, -3.6, .8, 1.7, -2.5)
    g.span(BORE, 3.1, 4.3, -3.68, -3.5, 1.1, -2.5)
    g.span(EDGE, 4.6, 4.85, -3.2, .4, 1.2, -2.5)
    g.span(GUN, -1.6, -.8, -1.9, 3.2, 1.6)
    g.guard(-1.5, -3)
    g.box(GRIP, 0, -3.1, 2.5, 1.75, 4.2, 2.2, "x", -22.5)
    for j in range(2):
        g.box(RIDGE, 0, -2.9-j*1.05, 2.42+j*.43, 1.9, .5, 2.3, "x", -22.5)
    g.span(GRIP, -4.4, -.8, -6.4, -4.7, 1.6)
    g.span(RIDGE, -3.6, -3, -6.5, -4.6, 1.72)
    g.span(RIDGE, -2.5, -1.9, -6.5, -4.6, 1.72)
    g.span(GRIP, -2, -.7, 4.4, 8, 2.4)
    g.irons(-8.6, 3.6, 2.8, 2.8, .7)


def rivet(g):
    g.span(PAINT, -.4, 2.35, -2.8, 3.6, 2.6)
    g.span(EDGE, 2.25, 2.5, -2.6, 3.3, 1.7)
    for s in SIDES:
        for z in (-2.1, 2.9):
            g.box(EDGE, s*1.35, 1, z, .2, .6, .6)
    g.tube(STEEL, 1.25, .85, -7, -2.7)
    g.span(GUN, .1, 2.45, -4.9, -4, 1.95)
    g.tube(DARK, 1.25, 1.25, -8.2, -6.2)
    g.tube(EDGE, 1.25, 1, -8.5, -8.1)
    g.span(BORE, .85, 1.65, -8.58, -8.4, .8)
    # Copper air tank slung under the barrel.
    g.tube(COPPER, -1.6, 1.55, -6.6, -2)
    g.tube(COPPER, -1.6, 1.15, -7.1, -1.5)
    for z in (-5.6, -3):
        g.tube(DARK, -1.6, 1.68, z-.3, z+.3)
    g.tube(EDGE, -1.6, .5, -7.8, -7)
    g.span(DARK, -1.4, .3, -7.6, -7.1, .7)
    # The hopper stands left of the sights, heaped with iron and copper nuggets.
    x, z = -2, -.6
    g.box(DARK, x, 2, z, 1.9, 1.3, 2.4)
    g.box(STEEL, x, 3.1, z, 2.7, 1.3, 3.6)
    g.box(EDGE, x, 3.85, z, 3, .4, 4)
    g.box(BORE, x, 4, z, 2.3, .2, 3.2)
    for dx, dy, dz, k in ((-.6, 0, -1, NUGGET), (.45, .1, -.95, COPPER), (-.45, .15, .1, COPPER),
                          (.55, .05, .15, NUGGET), (-.55, 0, 1.1, NUGGET), (.4, .1, 1.05, NUGGET), (0, .55, -.35, NUGGET)):
        g.box(k, x+dx, 4.3+dy, z+dz, .85, .7, .85, "y", 22.5)
    g.box(DARK, 0, 2, 4, .7, 1.3, .7, "x", 22.5)
    g.guard(-1.3)
    g.grip(1.85, 5.2, 2.4, WOOD, DARK)
    g.irons(-7.2, 2.9, 2.2, 2.45, .56)


def guided(g):
    y = .7
    # A thick tube between two fat end caps: the shape everybody knows it by.
    g.tube(PAINT, y, 2.45, -12.6, 10.6)
    for z in (-7.4, 6.6):
        g.tube(SHADE, y, 2.62, z-.55, z+.55)
    for a, b, e in ((-15.6, -12.2, -15.9), (10.2, 13.6, 13.4)):
        g.tube(DARK, y, 3.3, a, b)
        g.tube(GUN, y, 3.48, (a+b)/2-.5, (a+b)/2+.5)
        g.tube(EDGE, y, 3, e, e+.5)
    g.tube(BORE, y, 2.3, -16.02, -15.7)
    g.tube(BORE, y, 2.3, 13.7, 14.02)
    # Yellow bands of a live round and a stencil plate.
    for s in SIDES:
        g.span(AMBER, .1, 1.3, -10.9, -10.1, .2, s*2.46)
        g.span(SHADE, -.1, 1.5, -3.6, 3, .2, s*2.46)
    g.span(AMBER, 3.06, 3.2, -10.9, -10.1, 2.4)
    # The sight unit hangs on the left of the tube: a housing one looks through, a night lens under the window,
    # a hood in front and a rubber eyepiece behind.
    c, h = ASIDE["guided-launcher"], g.sight

    def frame(k, z0, z1, r, t):
        for q in SIDES:
            g.span(k, h+q*(r+t/2)-t/2, h+q*(r+t/2)+t/2, z0, z1, 2*r+2*t, c)
            g.span(k, h-r, h+r, z0, z1-.04, t, c+q*(r+t/2))

    for z in (-3.2, .6):
        g.span(DARK, .5, 1.7, z-.6, z+.6, 1.6, -3)
    frame(PAINT, -4.4, 2.4, 1.3, .7)
    frame(DARK, -5.6, -4.3, 1.4, .8)
    frame(EDGE, -5.75, -5.55, 1.48, .45)
    frame(GRIP, 2.3, 3.9, 1.1, .75)
    g.span(PAINT, -2.6, .45, -4.2, 1.9, 3.7, c)
    g.span(DARK, -2.75, .2, -5.4, -4.1, 3.5, c)
    g.span(EDGE, -2.45, -.1, -5.52, -5.35, 2.9, c)
    g.span(LENS, -2.2, -.35, -5.6, -5.4, 2.4, c)
    g.span(GUN, -2.3, .1, 1.8, 2.7, 3, c)
    g.span(RED, -.9, -.4, 2.65, 2.85, .5, c-.8)
    g.span(AMBER, -.9, -.4, 2.65, 2.85, .5, c+.1)
    g.span(GUN, -1.9, 2.9, -2.4, 1, .8, c-2.2)                 # battery
    g.span(EDGE, -1.5, 2.5, -1.9, -1.5, .9, c-2.25)
    # Grip and trigger, a front handle and the shoulder pad.
    g.span(GUN, -2.5, -1.6, -2.2, 3.8, 1.7)
    g.guard(-1.6, -4.3)
    g.box(GRIP, 0, -4.4, 2.7, 1.8, 4.4, 2.3, "x", -22.5)
    for j in range(3):
        g.box(RIDGE, 0, -3.9-j*.95, 2.5+j*.39, 1.95, .45, 2.4, "x", -22.5)
    g.span(GUN, -2.4, -1.6, -7.3, -4.3, 1.7)
    g.span(GRIP, -5.6, -2.3, -6.6, -5, 1.6)
    for j in range(3):
        g.span(RIDGE, -5.1+j*.95, -4.65+j*.95, -6.7, -4.9, 1.74)
    g.span(GRIP, -3, -1.6, 6, 10, 2.8)
    g.span(RIDGE, -3.2, -2.9, 6.4, 9.6, 2.4)


def missile(box, colors):
    """The guided launcher's missile, nose up: long narrow wings amidships, four tail fins, a glass dome.
    Both styles build it, each with its own colours."""
    body, dark, edge, lens, glow, band = colors
    box(body, 0, -1.4, 0, 3, 11, 3)
    box(body, 0, -1.4, 0, 2.85, 10.9, 2.85, "y", 45)
    box(band, 0, 3.2, 0, 3.3, .7, 3.3)
    box(dark, 0, 4.5, 0, 2.8, 2, 2.8)
    box(edge, 0, 5.6, 0, 2.5, .5, 2.5)
    box(lens, 0, 6.4, 0, 1.9, 1.2, 1.9)
    box(lens, 0, 7.2, 0, 1.1, .7, 1.1)
    box(band, 0, -4, 0, 3.3, .6, 3.3)
    for s in SIDES:
        box(edge, s*2.5, .2, 0, 2.2, 3.4, .35)
        box(edge, 0, .2, s*2.5, .35, 3.4, 2.2)
        box(dark, s*2.6, -6, 0, 2.4, 2.2, .45)
        box(dark, 0, -6, s*2.6, .45, 2.2, 2.4)
    box(dark, 0, -7.1, 0, 2.3, .6, 2.3)
    box(glow, 0, -7.6, 0, 1.5, .5, 1.5)


BUILD = {"pistol": (pistol, 1.04), "revolver": (revolver, .91), "smg": (smg, .73), "rifle": (rifle, .526),
         "shotgun": (shotgun, .568), "lmg": (lmg, .508), "marksman-rifle": (marksman, .47), "sniper": (sniper, .43),
         "rocket-launcher": (launcher, .52), "rivet-gun": (rivet, 1.04),
         "guided-launcher": (guided, .44)}
NAMES = list(BUILD)


def build(mesh, name):
    """Adds the gun to the mesh and returns its size in an item frame."""
    make, size = BUILD[name]
    make(Gun(mesh, name))
    return size

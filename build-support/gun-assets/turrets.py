"""The large turret models of the optional resource pack; units.py writes them. Python 3, standard library.

Each bundled turret is three models or more that share one texture (see BukkitVisuals for how they are put together):
  <role>_shell  stands still and hides the turret's block completely
  <role>_base   the turntable and yoke, which only turns sideways
  <role>        the gun, which turns sideways and up and down around the middle of its model
The rapid-fire turret's barrels and the machine-gun turret's rotor are further models (MOVING), turned with the gun.
One texture pixel is one sixteenth of a block, as in the game. Every face gets its own painted rectangle.
"""
import json, math, random, struct, zlib

# Heights above the bottom of the block, in sixteenths. Visuals.HeadStyle.LARGE_HEIGHT is PIVOT / 16.
PIVOT = 26.4
SHELL_MIDDLE = 14.4
# Players without the pack see the item of the shell and the base this small and this far below the pivot (in blocks),
# inside the turret's own block; the models undo both (BukkitVisuals.BASE_SCALE, BASE_DROP).
BASE_SCALE, BASE_DROP = .25, 1.2
SHEET = 256

ROLES = dict(rapid='edb654', machine_gun='f35e56', siege='ef783c', healing='67da92', slowness='9cdeff')
PLATES = dict(rapid=('4b5663', '36404b', '7d8b96'), machine_gun=('5a6150', '3d4337', '8f9882'),
              siege=('4a4a50', '34343a', '85837f'),
              healing=('d5dedb', '8fa19e', 'f6f9f4'), slowness=('5b7690', '3e556d', 'b9d5e6'))


# How far the barrels of the rapid-fire turret are from its middle (TurretHeads.BARREL_SIDE * 16).
RAPID_SIDE = 3.2


def rgb(h):
    return tuple(bytes.fromhex(h))


def mix(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


class Paint:
    """Packs one painted rectangle per kind of face into the sheet."""

    def __init__(self, role):
        plate, dark, light = map(rgb, PLATES[role])
        accent = rgb(ROLES[role])
        self.colours = dict(plate=plate, dark=dark, light=light, accent=accent, steel=rgb('8b98a1'), black=rgb('1b2129'),
                            bore=rgb('080a0d'), glow=mix(accent, (255, 255, 255), .55), brass=rgb('c69a49'))
        self.pixels = [[(0, 0, 0)] * SHEET for _ in range(SHEET)]
        self.spots, self.x, self.y, self.row = {}, 0, 0, 0

    def face(self, w, h, colour, style, side):
        pw, ph = max(1, math.ceil(w - .01)), max(1, math.ceil(h - .01))
        key = (pw, ph, colour, style, side)
        if key not in self.spots:
            if self.x + pw > SHEET:
                self.x, self.y, self.row = 0, self.y + self.row, 0
            assert self.y + ph <= SHEET, 'the sheet is full'
            self.spots[key] = self.x, self.y
            self.draw(self.x, self.y, pw, ph, colour, style, side)
            self.x, self.row = self.x + pw, max(self.row, ph)
        x, y = self.spots[key]
        k = 16 / SHEET
        return [round(v * k, 4) for v in (x, y, x + min(w, pw), y + min(h, ph))]

    def draw(self, left, top, w, h, colour, style, side):
        base = self.colours[colour]
        rng = random.Random(f'{w} {h} {colour} {style} {side}')
        for y in range(h):
            for x in range(w):
                c = mix(base, (0, 0, 0), .07 * y / max(1, h - 1)) if side != 'up' else base
                n = rng.randrange(-5, 6)
                if style != 'glow' and w > 2 and h > 2:
                    if y == 0 or x == 0:
                        n += 20
                    elif y == h - 1 or x == w - 1:
                        n -= 22
                    if style == 'plate' and w >= 8 and h >= 6 and x in (2, w - 3) and y in (2, h - 3):
                        n += 34
                    if style == 'plate' and w >= 8 and h >= 6 and (x in (2, w - 3)) and y in (3, h - 2):
                        n -= 26
                    if style == 'plate' and w >= 14 and h >= 10 and y == h // 2 and 1 < x < w - 2:
                        n -= 24
                if style == 'vent' and 0 < x < w - 1 and 0 < y < h - 1:
                    n += -40 if y % 2 else 10
                if style == 'ribs' and x % 2:
                    n -= 26
                if style == 'hazard':
                    c = self.colours['accent'] if (x + y) % 4 < 2 else self.colours['black']
                    n //= 2
                if style == 'glow':
                    edge = min(x, y, w - 1 - x, h - 1 - y)
                    c = mix(base, (255, 255, 255), .35 if edge > 0 or min(w, h) < 3 else 0)
                self.pixels[top + y][left + x] = tuple(max(0, min(255, v + n)) for v in c)

    def png(self):
        data = b''.join(b'\0' + bytes(v for p in row for v in p) for row in self.pixels)

        def chunk(k, v):
            return struct.pack('>I', len(v)) + k + v + struct.pack('>I', zlib.crc32(k + v))
        return (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', SHEET, SHEET, 8, 2, 0, 0, 0))
                + chunk(b'IDAT', zlib.compress(data, 9)) + chunk(b'IEND', b''))


class Shape:
    """Boxes given by their middle and size. Positive z is where the gun points, y counts from ``zero``."""

    def __init__(self, paint, zero=0):
        self.paint, self.zero, self.parts = paint, zero, []

    def box(self, x, y, z, w, h, d, colour='plate', style='edge', turn=None, front=None):
        """``turn`` is (axis, degrees) around the box's own middle; ``front`` is another (colour, style) for the front."""
        middle = [8 - x, 8 + y - self.zero, 8 - z]
        lo = [round(m - s / 2, 3) for m, s in zip(middle, (w, h, d))]
        hi = [round(m + s / 2, 3) for m, s in zip(middle, (w, h, d))]
        assert min(lo) >= -16 and max(hi) <= 32, (lo, hi)
        sizes = dict(up=(w, d), down=(w, d), north=(w, h), south=(w, h), east=(d, h), west=(d, h))
        faces = {}
        if self.zero == SHELL_MIDDLE and y - h / 2 < .2:
            del sizes['down']                                           # on the ground: nobody sees it
        for name, (a, b) in sizes.items():
            c, s = front if front and name == 'north' else (colour, style)
            faces[name] = dict(uv=self.paint.face(a, b, c, s, 'up' if name == 'up' else 'side'), texture='#skin')
        part = {'from': lo, 'to': hi, 'faces': faces}
        if turn:
            axis, angle = turn
            part['rotation'] = dict(origin=[round(m, 3) for m in middle], axis=axis, angle=angle if axis == 'y' else -angle)
        self.parts.append(part)

    def pair(self, x, *rest, **more):
        for s in (-1, 1):
            self.box(s * x, *rest, **more)

    def octagon(self, y, size, h, colour, style='edge'):
        """An eight-sided plate: two crossed boxes and the same turned by 45 degrees, a hair lower."""
        side = size * .4142
        self.box(0, y, 0, size, h, side, colour, style)
        self.box(0, y, 0, side, h - .06, size, colour, style)
        self.box(0, y, 0, size, h - .12, side, colour, style, turn=('y', 45))
        self.box(0, y, 0, side, h - .18, size, colour, style, turn=('y', 45))

    def barrel(self, x, y, start, end, w, colour='black'):
        self.box(x, y, (start + end) / 2, w, w, end - start, colour)
        self.box(x, y, (start + end) / 2, w * .72, w * .72, end - start - .02, colour, turn=('z', 45))


def shell(paint, role):
    s = Shape(paint, SHELL_MIDDLE)
    s.box(0, 8.4, 0, 17.4, 16.8, 17.4, 'dark', 'plate')                 # covers the block on every side and on top
    s.box(0, 1.5, 0, 23.6, 3, 15, 'dark', 'edge')                       # feet
    s.box(0, 1.45, 0, 15, 2.9, 23.6, 'dark', 'edge')
    for x in (-1, 1):
        for z in (-1, 1):
            s.box(x * 9.3, 9.2, z * 9.3, 4.2, 17.2, 4.2, 'plate', 'edge')
            s.box(x * 9.3, 2, z * 9.3, 5.4, 4, 5.4, 'steel', 'edge')
            s.box(x * 9.3, 14.2, z * 9.3, 4.6, 1.6, 4.6, 'accent', 'edge')
    # leaning armour between the pillars
    s.box(0, 9.6, 10.1, 13, 13.4, 1.8, 'plate', 'plate', turn=('x', -9), front=('plate', 'plate'))
    s.box(0, 9.6, -10.1, 13, 13.4, 1.8, 'plate', 'plate', turn=('x', 9))
    for x in (-1, 1):
        s.box(x * 10.1, 9.6, 0, 1.8, 13.4, 13, 'plate', 'plate', turn=('z', x * 9))
    s.box(0, 4.6, 11.55, 11, 3, .8, 'accent', 'hazard')
    s.box(0, 8.6, -11.4, 8, 5.6, .9, 'dark', 'vent', turn=('x', 9))
    if role == 'healing':
        for x in (-1, 1):
            s.box(x * 11.35, 9.4, 0, .8, 7.2, 2.4, 'accent', 'glow', turn=('z', x * 9))
            s.box(x * 11.3, 9.4, 0, .8, 2.4, 7.2, 'accent', 'glow', turn=('z', x * 9))
    elif role == 'slowness':
        for x in (-1, 1):
            for z, h in ((-3.4, 6), (0, 8.4), (3.4, 6)):
                s.box(x * 11.5, 9, z, 1.6, h, 1.8, 'glow', 'glow', turn=('z', x * 9))
    elif role == 'siege':
        for x in (-1, 1):
            for z in (-3.9, 0, 3.9):                                    # spare shells
                s.box(x * 12, 8, z, 2.6, 7.4, 2.6, 'steel', 'edge')
                s.box(x * 12, 12.5, z, 1.8, 1.7, 1.8, 'accent', 'edge')
            s.box(x * 11.9, 6.6, 0, 3.2, 1.1, 12.2, 'black', 'edge')
    else:
        for x in (-1, 1):                                               # ammunition boxes
            s.box(x * 11.9, 8.2, 0, 2.8, 6.6, 9.4, 'dark', 'edge')
            s.box(x * 11.9, 11.8, 0, 3.2, .8, 9.8, 'accent', 'edge')
            s.box(x * 13.4, 8.2, 0, .5, 1, 4, 'steel', 'edge')
            if role == 'rapid':
                for z in (-3.4, -1.1, 1.1, 3.4):                        # the shells in them
                    s.box(x * 12, 12.6, z, 1.5, 1.5, 1.5, 'brass', 'edge')
    s.box(0, 17.5, 0, 20.4, 1.5, 20.4, 'plate', 'plate')                # deck
    s.octagon(18.6, 16.4, 1.1, 'steel')
    # turned by 45 degrees, so the block stays covered when the turret faces diagonally (last: the sheet keeps its spots)
    s.box(0, 8.1, 0, 16.2, 16.2, 16.2, 'dark', 'plate', turn=('y', 45))
    return s


def yoke(paint, role):
    s = Shape(paint, PIVOT)
    s.octagon(19.7, 13.6, 1.3, 'dark')
    s.octagon(20.6, 10.6, .9, 'black')
    s.box(0, 21.5, 0, 14.6, 1.6, 7.6, 'plate')
    wide = 7.7 if role == 'siege' else 7.2
    s.pair(wide, 24.8, 0, 2, 8, 7, 'plate', 'edge')
    s.pair(wide, 26.4, 0, 2.3, 5, 5, 'dark', 'edge')
    s.pair(wide + .1, 26.4, 0, 3, 3, 3, 'accent', 'edge', turn=('x', 45))
    s.pair(wide + .1, 26.4, 0, 3.4, 1.4, 1.4, 'steel', 'edge')
    s.box(0, 23, -4.4, 8, 3.2, 1.6, 'dark', 'vent')
    return s


def rapid(g):
    """The body; its two barrels are models of their own (see rapid_barrel)."""
    g.box(0, .2, -1.5, 13, 8.2, 13, 'plate', 'plate')
    g.box(0, 5, -2.5, 9, 1.6, 9, 'light', 'edge')
    g.box(0, .2, -8.6, 9.4, 5.8, 1.6, 'dark', 'vent')
    g.box(0, .1, 5.4, 13.2, 7.2, 1.6, 'dark', 'edge')
    g.box(0, -4.3, .5, 6, 1.6, 7, 'dark', 'edge')
    for x in (-RAPID_SIDE, RAPID_SIDE):
        g.box(x, .1, 8.7, 5.4, 5.4, 5.4, 'dark', 'ribs')                # the sleeve its barrel slides into
        g.box(x, .1, 11.2, 5.7, 5.7, 1, 'accent', 'edge')
        g.box(x, 3.6, 6.4, 1.9, 1.7, 7.6, 'steel', 'edge')              # recoil cylinder
        g.box(x, 3.6, 10.5, 1.2, 1.1, 1.2, 'accent', 'edge')
    g.box(0, 7, .4, 3.4, 2.6, 5, 'dark', 'edge')                        # sight
    g.box(0, 7.1, 3, 2.2, 1.5, .4, 'glow', 'glow')
    g.pair(4.4, 6.4, -4, 2.2, 2.2, 5.4, 'brass', 'ribs')                # shell feeds


def rapid_barrel(x):
    """One of its barrels. The plugin pushes it back into the sleeve when it fires (TurretHeads.BARREL_KICK)."""
    def draw(g):
        g.barrel(x, .1, 4.4, 21.2, 3.5)
        g.box(x, .1, 13.9, 4.2, 4.2, 1.2, 'steel', 'edge')
        g.box(x, .1, 19.3, 4.9, 4.9, 3.4, 'steel', 'edge')              # muzzle brake
        g.box(x, .1, 18.7, 5.1, 1.5, .8, 'bore', 'edge')
        g.box(x, .1, 20, 5.1, 1.5, .8, 'bore', 'edge')
        g.box(x, .1, 21.2, 2.5, 2.5, .12, 'bore', 'flat')
    return draw


def machine_gun(g):
    """The body; the barrels are a model of their own (see machine_gun_rotor)."""
    g.box(0, 0, -2.2, 10, 7.8, 12, 'plate', 'plate')
    g.box(0, 4.6, -3, 7, 1.6, 8.4, 'light', 'edge')
    g.box(0, 0, -8.8, 7.6, 5.4, 1.4, 'dark', 'vent')
    for n in range(4):                                                  # the eight-sided ring the barrels turn in
        g.box(0, 0, 4.6, 9.8, 4.06, 1.9 - n * .04, 'dark', 'edge', turn=('z', 45 * n + .01))
        g.box(0, 0, 5.6, 8.6, 3.56, .8 - n * .04, 'accent', 'edge', turn=('z', 45 * n + .01))
    g.box(0, -4.6, -.6, 4.6, 2, 7.4, 'dark', 'edge')                    # motor
    g.box(0, -4.6, 3.3, 3.4, 1.5, .8, 'steel', 'edge')
    g.box(0, 6.5, -1, 2.6, 2.4, 5, 'dark', 'edge')                      # sight
    g.box(0, 6.6, 1.6, 1.7, 1.4, .4, 'glow', 'glow')
    g.box(-5.6, .4, -2.6, 1.6, 5.4, 6, 'dark', 'edge')                  # belt feed
    g.box(-5.6, 4.2, -2.6, 2.4, 2.4, 3.6, 'brass', 'ribs', turn=('z', 45))
    g.box(5.5, .3, -2.6, 1.2, 4, 7, 'accent', 'hazard')


def machine_gun_rotor(g):
    """Six barrels around the middle of the model, about which the plugin turns them."""
    g.box(0, 0, 12.6, 1.7, 1.7, 15.4, 'dark', 'edge')
    for n in range(6):
        a = math.radians(60 * n)
        x, y = 2.55 * math.cos(a), 2.55 * math.sin(a)
        g.box(x, y, 13, 1.55, 1.55, 16.4, 'black', 'edge', turn=('z', 60 * n))
        g.box(x, y, 21.2, .8, .8, .12, 'bore', 'flat', turn=('z', 60 * n))
    for z, d, colour in ((7.6, 1.6, 'steel'), (13.6, .9, 'steel'), (19.2, 1.5, 'accent')):
        for n, size in enumerate((7.3, 7.24, 7.18)):                    # clamps with twelve sides
            g.box(0, 0, z, size, size * .52, d - n * .04, colour, 'edge', turn=('z', 60 * n + .01))


def siege(g):
    g.box(0, 0, -1.2, 11.6, 9.4, 10, 'plate', 'plate')
    g.box(0, .4, -6.8, 8, 7.2, 1.8, 'dark', 'edge')                     # short, to clear the deck when it aims high
    g.box(0, .8, -7.8, 3, 3, .8, 'steel', 'edge', turn=('z', 45))
    g.box(0, 0, 5.2, 12, 9.8, 3.6, 'dark', 'edge')
    g.barrel(0, 0, 6, 17.6, 8.2, 'dark')
    g.box(0, 0, 9.6, 9.4, 9.4, 1.3, 'accent', 'edge')
    g.box(0, 0, 17.4, 10.2, 10.2, 3.4, 'steel', 'edge')
    g.box(0, 0, 17.4, 7.6, 7.6, 3.44, 'steel', 'edge', turn=('z', 45))
    g.box(0, 0, 19.2, 6.4, 6.4, .2, 'bore', 'flat')
    for x in (-1, 1):                                                   # recoil cylinders
        g.box(x * 3.4, 5.6, 5.5, 2.2, 2.2, 12, 'steel', 'edge')
        g.box(x * 3.4, 5.6, 11.9, 1.4, 1.4, 1.4, 'accent', 'edge')
    g.box(0, 5.5, -2.4, 4.2, 2, 6, 'dark', 'vent')


def healing(g):
    g.box(0, .2, -2, 10.8, 8, 12, 'plate', 'plate')
    g.box(0, 4.8, -2.5, 7.4, 1.4, 8.6, 'light', 'edge')
    g.box(0, .2, 4.8, 11.6, 9.4, 1.8, 'dark', 'edge')
    g.box(0, .2, 7, 9.6, 9.6, 3, 'light', 'edge')                       # emitter
    g.box(0, .2, 7.2, 8.4, 8.4, 3, 'black', 'edge')
    g.box(0, .2, 8.75, 2.4, 7, .6, 'accent', 'glow')
    g.box(0, .2, 8.72, 7, 2.4, .6, 'accent', 'glow')
    for x in (-1, 1):
        for y in (-1, 1):                                               # prongs around the light
            g.box(x * 4.6, .2 + y * 4.6, 10, 1.6, 1.6, 7, 'steel', 'edge')
            g.box(x * 4.6, .2 + y * 4.6, 13.6, 1.8, 1.8, 1, 'accent', 'glow')
    for z in (-5.4, -1.4):                                              # medicine tanks
        g.pair(3, 6.9, z, 2.8, 3, 3, 'accent', 'glow')
        g.pair(3, 8.6, z, 1.8, .6, 1.8, 'steel', 'edge')
    g.box(0, .2, -8.4, 7, 5, 1, 'dark', 'vent')


def slowness(g):
    g.box(0, .2, -2.5, 10.8, 7.8, 12, 'plate', 'plate')
    g.box(0, 5.4, -3.4, 6, 3, 9, 'light', 'edge')                       # frost tank
    g.box(0, 5.4, -3.4, 6.4, 3.3, 1.2, 'steel', 'edge')
    g.box(0, 5.4, 1.3, 3.4, 1.6, .6, 'glow', 'glow')
    g.box(0, .2, 4.4, 11.6, 8.8, 2, 'dark', 'edge')
    g.box(0, .2, 8, 5.4, 5.4, 6, 'dark', 'ribs')
    g.box(0, .2, 12.6, 3.2, 3.2, 4, 'glow', 'glow', turn=('z', 45))
    for x in (-1, 1):                                                   # crystal jaws
        g.box(x * 4.5, .2, 8.4, 2.2, 5.6, 7, 'steel', 'edge')
        g.box(x * 4.5, .2, 13.6, 1.8, 4.2, 6, 'glow', 'glow', turn=('y', x * -10))
        g.box(x * 3.8, .2, 17.8, 1.2, 2.6, 4.4, 'glow', 'glow', turn=('y', x * -18))
    for y in (-1, 1):
        g.box(0, .2 + y * 4, 11.4, 3.4, 1.5, 6.4, 'glow', 'glow', turn=('x', y * 10))
    g.pair(5.9, .4, -4, 1.4, 4, 5, 'accent', 'edge')
    g.box(0, .2, -9, 7, 5, 1, 'dark', 'vent')


def check(name, parts):
    """Fails when two boxes show paint on the same plane: the game flickers between them."""
    flat = [p for p in parts if 'rotation' not in p]
    names = {(0, 'from'): 'west', (0, 'to'): 'east', (1, 'from'): 'down', (1, 'to'): 'up', (2, 'from'): 'north', (2, 'to'): 'south'}
    for i, b in enumerate(flat):
        for a in flat[:i]:
            for axis in range(3):
                for side in ('from', 'to'):
                    face = names[axis, side]
                    if abs(a[side][axis] - b[side][axis]) > .004 or face not in a['faces'] or face not in b['faces']:
                        continue
                    u, v = [k for k in range(3) if k != axis]
                    lo = [max(a['from'][k], b['from'][k]) for k in (u, v)]
                    hi = [min(a['to'][k], b['to'][k]) for k in (u, v)]
                    if min(h - l for l, h in zip(lo, hi)) < .01:
                        continue
                    plane = b[side][axis] + (.01 if side == 'to' else -.01)
                    covers = [c for c in flat if c['from'][axis] < plane < c['to'][axis]]
                    for n in range(1600):
                        p = [l + (h - l) * (q + .5) / 40 for l, h, q in zip(lo, hi, divmod(n, 40))]
                        if not any(c['from'][u] < p[0] < c['to'][u] and c['from'][v] < p[1] < c['to'][v] for c in covers):
                            raise SystemExit(f'{name}: boxes {parts.index(a)} and {parts.index(b)} share a visible plane: '
                                             f'{a["from"]}-{a["to"]} and {b["from"]}-{b["to"]}, axis {axis} {side}')


# Parts that move on their own, turned with the gun: their names are those of Visuals.HeadStyle.moving().
MOVING = dict(rapid=dict(left=rapid_barrel(RAPID_SIDE), right=rapid_barrel(-RAPID_SIDE)),
              machine_gun=dict(rotor=machine_gun_rotor))


def models(role):
    """The three models of a turret and the bytes of their texture."""
    paint = Paint(role)
    gun = Shape(paint)
    dict(rapid=rapid, machine_gun=machine_gun, siege=siege, healing=healing, slowness=slowness)[role](gun)
    parts = dict(gun=gun, base=yoke(paint, role), shell=shell(paint, role))
    for part, draw in MOVING.get(role, {}).items():
        parts[part] = Shape(paint)
        draw(parts[part])
    name = 'ironroost:item/turret/' + role
    out = {}
    for part, shape in parts.items():
        check(role + ' ' + part, shape.parts)
        if part == 'gun' or part in MOVING.get(role, {}):
            display = dict(head=dict(translation=[0, 0, 0], scale=[1, 1, 1]), gui=dict(rotation=[24, 145, 0], scale=[.44] * 3))
        else:  # undoes the tiny scale and the drop; the shell's middle is lower than the pivot
            lift = BASE_DROP - (0 if part == 'base' else (PIVOT - SHELL_MIDDLE) / 16)
            display = dict(fixed=dict(translation=[0, round(lift / BASE_SCALE * 16, 3), 0], scale=[1 / BASE_SCALE] * 3))
        out[role + ('' if part == 'gun' else '_' + part)] = dict(
            credit='Ironroost-Arsenal contributors, GPL-3.0', textures=dict(skin=name, particle=name), elements=shape.parts,
            display=display)
    return out, paint.png()


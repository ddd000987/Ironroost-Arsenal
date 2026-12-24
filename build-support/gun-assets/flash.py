"""The fires at a gun's muzzle: tongues ahead of it (up) and a star around it. Both styles share the shapes."""
from math import atan2, cos, hypot

from PIL import Image

# From the hot middle to the edge
COLOURS = {
    'modern': ('fffbe6', 'ffe58a', 'ffb02e', 'f2661a'),
    'vanilla': ('ffffff', 'fff27a', 'ffa61f', 'd9480f'),
}
# Pixels along a tongue or a star
SIZE = {'modern': 32, 'vanilla': 16}
# Each shot shows one of these. They differ in outline, so that a fast gun's fire flickers; ShotDisplays.FLASHES counts them.
#   tongues: (lean to the side, length, width) of each, from the root
#   second: the tongues of the picture that crosses the first one, if they differ
#   star: rays, how thin they are, how far in the notches between them go; stars: (height, half its width, turn) of each
KINDS = [
    # a tall tongue with two short ones
    dict(tongues=[(0, 1, .40), (-.62, .55, .22), (.62, .55, .22)], star=(6, 5, .34), stars=[(2, 7, 0), (5, 4, 45)]),
    # a wide fork
    dict(tongues=[(-.62, .86, .30), (.62, .86, .30), (0, .42, .34)], second=[(0, .62, .42)],
         star=(4, 3, .40), stars=[(2, 6, 45)]),
    # a round burst, hardly longer than it is wide
    dict(tongues=[(0, .56, .74), (-.95, .46, .26), (.95, .46, .26)], star=(8, 2, .62), stars=[(2, 8, 0), (5, 6, 22.5)]),
    # a needle
    dict(tongues=[(0, 1, .22), (0, .34, .46)], star=(4, 9, .22), stars=[(1, 5, 0)]),
    # thrown to one side
    dict(tongues=[(.42, .94, .32), (-.75, .40, .28)], second=[(-.30, .70, .34), (.80, .36, .22)],
         star=(3, 3, .36), stars=[(2, 7, 0), (4, 4, 45)]),
    # jets out of the sides of a muzzle brake
    dict(tongues=[(0, .72, .28), (-1.5, .60, .20), (1.5, .60, .20)], second=[(0, .72, .28)],
         star=(2, 6, .30), stars=[(3, 8, 0)]),
]


def names():
    return ['flash_%d' % (n+1) for n in range(len(KINDS))]


def tongue(style, tongues):
    n = SIZE[style]
    image = Image.new('RGBA', (n, n))
    for y in range(n):
        for x in range(n):
            u, v = (x+.5)/n*2-1, 1-(y+.5)/n
            depth = 9
            for lean, length, width in tongues:
                t = v/length
                if t < .98:
                    half = width*min(1, t/.16)**.6*(1-t)**.75+.03
                    off = abs(u-lean*v)/half
                    if off < 1:
                        depth = min(depth, off*(.55+.45*t))
            dot(image, style, x, y, depth)
    return image


def star(style, rays, thin, notch):
    n = SIZE[style]
    image = Image.new('RGBA', (n, n))
    for y in range(n):
        for x in range(n):
            u, v = (x+.5)/n*2-1, (y+.5)/n*2-1
            ray = abs(cos(atan2(v, u)*rays/2))
            dot(image, style, x, y, hypot(u, v)/(notch+(.96-notch)*ray**thin))
    return image


def dot(image, style, x, y, depth):
    """depth: 0 in the middle of the fire, 1 at its edge."""
    if depth < 1:
        image.putpixel((x, y), tuple(bytes.fromhex(COLOURS[style][min(3, int(depth*4))]))+(255,))


def sheets(style):
    """The pictures of all flashes by name."""
    made = {}
    for name, kind in zip(names(), KINDS):
        made[name] = tongue(style, kind['tongues'])
        if 'second' in kind:
            made[name+'_side'] = tongue(style, kind['second'])
        made[name+'_star'] = star(style, *kind['star'])
    return made


def models():
    """The models by name. Their root is at 8, 8, 8 and they reach sixteen units ahead of it: a block at size 1."""
    def element(start, end, sides, texture, turn=0):
        made = {'from': start, 'to': end, 'shade': False, 'light_emission': 15,
                'faces': {side: {'uv': [0, 0, 16, 16], 'texture': texture} for side in sides}}
        if turn:
            made['rotation'] = {'origin': [8, 8, 8], 'axis': 'y', 'angle': turn}
        return made
    made = {}
    for name, kind in zip(names(), KINDS):
        art = 'ironroost:item/projectile/'+name
        textures = {'flash': art, 'star': art+'_star', 'particle': art}
        side = '#flash'
        if 'second' in kind:
            textures['side'] = art+'_side'
            side = '#side'
        made[name] = {'textures': textures, 'elements': [
            element([2, 8, 8], [14, 24, 8], ('north', 'south'), '#flash'),
            element([8, 8, 2], [8, 24, 14], ('east', 'west'), side),
        ]+[element([8-half, 8+up, 8-half], [8+half, 8+up, 8+half], ('up', 'down'), '#star', turn)
           for up, half, turn in kind['stars']]}
    return made

"""The healing beam, the ring at the feet of whoever it is on and the small plus signs that rise from them. Both styles share the shapes."""
from math import cos, exp, hypot, pi

from PIL import Image

PALE, LIGHT, MAIN = ((244, 255, 247), (180, 255, 208), (92, 255, 138))
# A frame of the beam: along it, and from its middle outwards. In one lower than 16 the game would blur all items less from afar
LONG, WIDE, FRAMES = 64, 16, 8
RING, PLUS = 64, 16
HALF = 2.9
# The vanilla style's pixels are this many times as large, in as many steps of transparency
COARSE, SHADES = 2, 9


def names():
    return ['heal_beam', 'heal_ring', 'heal_plus']


def mix(a, b, share):
    return tuple(p*(1-share)+q*share for p, q in zip(a, b))


def smooth(x):
    x = min(1, max(0, x))
    return x*x*(3-2*x)


def beam(x, out, frame):
    """``out`` from 0 in the middle of the beam to 1 at its edge; the light moves on by 4 pixels a frame."""
    s = x/LONG
    out /= .45+.55*smooth(s/.25)
    if out >= 1:
        return MAIN, 0
    fade = smooth((s-.008)/.075)*smooth((.99-s)/.11)
    wave = (.5+.5*cos(2*pi*(x-4*frame)/32))**2
    core, mint = exp(-(out/.2)**2), exp(-(out/.48)**2)
    alpha = core*(125+70*wave)+mint*(1-core)*(58+52*wave)+(1-out)**.8*(36+14*wave)
    return mix(mix(MAIN, LIGHT, mint), PALE, core), alpha*fade


def ring(r):
    if r > .998:
        return MAIN, 0
    line, soft = exp(-((r-.95)/.014)**2), exp(-((r-.95)/.05)**2)
    haze = 46*max(0, (r-.55)/.4)**1.8 if r < .95 else 0
    return mix(mix(MAIN, LIGHT, soft), PALE, line), max(line*200, soft*105, haze)


def plus(u, v):
    u, v = abs(u-PLUS/2), abs(v-PLUS/2)
    if min(u, v) <= 2 and max(u, v) <= 5:
        return (PALE, 245) if min(u, v) <= 1 and max(u, v) <= 4 else (LIGHT, 215)
    off = min(hypot(max(0, u-2), max(0, v-5)), hypot(max(0, u-5), max(0, v-2)))
    return MAIN, 130*(1-off/2.6)**1.2 if off < 2.6 else 0


def paint(width, height, colour, coarse):
    image = Image.new('RGBA', (width, height))
    for y in range(height):
        for x in range(width):
            tone, alpha = colour((x//coarse+.5)*coarse, (y//coarse+.5)*coarse)
            if coarse > 1:
                alpha = round(alpha/255*SHADES)*255/SHADES
            if alpha >= 27: # the game shows nothing fainter
                image.putpixel((x, y), tuple(round(c) for c in tone)+(int(min(alpha, 255)),))
    return image


def sheets(style):
    """The pictures by name. The ring is a quarter of one, its middle at the top left."""
    coarse = COARSE if style == 'vanilla' else 1
    return {
        'heal_beam': paint(LONG, WIDE*FRAMES, lambda x, y: beam(x, y % WIDE/WIDE, int(y//WIDE)), coarse),
        'heal_ring': paint(RING, RING, lambda x, y: ring(hypot(x, y)/RING), coarse),
        'heal_plus': paint(PLUS, PLUS, plus, 1),
    }


def animations():
    """What goes into the ``.png.mcmeta`` of a picture, by name."""
    return {'heal_beam': {'animation': {'width': LONG, 'height': WIDE, 'frametime': 2, 'interpolate': True}}}


def plane(start, end, faces, angle=0):
    made = {'from': start, 'to': end, 'shade': False, 'light_emission': 15,
            'faces': {face: dict(uv=uv, texture='#art', **({'rotation': 90} if angle and face in ('up', 'down') else {}))
                      for face, uv in faces.items()}}
    if angle:
        made['rotation'] = {'origin': [8, 8, 8], 'axis': 'z', 'angle': angle}
    return made


def models():
    """
    The models by name: a beam a block long whose light runs to its north end (an item display looks the other way),
    a flat ring a block wide around 8, 8, 8, and an upright plus.
    """
    low, high = round(8-HALF, 3), round(8+HALF, 3)
    # four half planes from the middle, so that none cuts through another
    beams = [plane([8, 8, 0], [8, high, 16], {'east': [0, 16, 16, 0], 'west': [16, 16, 0, 0]}, 45),
             plane([8, low, 0], [8, 8, 16], {'east': [0, 0, 16, 16], 'west': [16, 0, 0, 16]}, 45),
             plane([8, 8, 0], [high, 8, 16], {'up': [16, 16, 0, 0], 'down': [0, 16, 16, 0]}, 45),
             plane([low, 8, 0], [8, 8, 16], {'up': [16, 0, 0, 16], 'down': [0, 0, 16, 16]}, 45)]
    rings = []
    for x in (8, 0):
        for z in (8, 0):
            u, v = [0, 16] if x else [16, 0], [0, 16] if z else [16, 0]
            rings.append(plane([x, 8, z], [x+8, 8, z+8], {'up': [u[0], v[0], u[1], v[1]], 'down': [u[0], v[1], u[1], v[0]]}))
    signs = [plane([0, 0, 8], [16, 16, 8], {'north': [0, 0, 16, 16], 'south': [0, 0, 16, 16]})]
    made = {}
    for name, elements in zip(names(), (beams, rings, signs)):
        art = 'ironroost:item/projectile/'+name
        made[name] = {'textures': {'art': art, 'particle': art}, 'elements': elements}
    return made

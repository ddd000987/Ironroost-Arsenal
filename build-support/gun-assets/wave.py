"""The ring an electromagnetic pulse spreads in, in three steps from bright to faint. Both styles share the shape."""
from math import cos, hypot, pi, tan

from PIL import Image

# From the front of the wave to what it leaves behind
COLOURS = {
    'modern': ('d2f0ff', '86cfff', '58aefa'),
    'vanilla': ('dcf6ff', '8fd6f8', '66b4ee'),
}
SIZE = {'modern': 128, 'vanilla': 64}
# How much is left of it in each step; ShotDisplays.WAVES counts them
STEPS = (1, .7, .35)
SIDES = 16


def names():
    return ['wave_%d' % (n+1) for n in range(len(STEPS))]


def ring(style, left):
    """Seen from above: a thin bright front with a faint haze behind it, clear in the middle."""
    n = SIZE[style]
    image = Image.new('RGBA', (n, n))
    for y in range(n):
        for x in range(n):
            out = hypot((x+.5)/n*2-1, (y+.5)/n*2-1)
            if out > .985 or out < .55:
                continue
            if out > .955:
                tone, alpha = 0, 170
            elif out > .91:
                tone, alpha = 1, 115
            else:
                tone, alpha = 2, 70*((out-.55)/.36)**2
            put(image, style, x, y, tone, alpha*left)
    return image


def wall(style, left):
    """One side of the low wall that runs with the front, brightest along its middle."""
    image = Image.new('RGBA', (16, 16))
    for y in range(16):
        level = 1-abs(y-7.5)/8
        for x in range(16):
            put(image, style, x, y, 0 if level > .85 else 1, 120*level**1.5*left)
    return image


def put(image, style, x, y, tone, alpha):
    image.putpixel((x, y), tuple(bytes.fromhex(COLOURS[style][tone]))+(int(alpha),))


def sheets(style):
    """The pictures by name."""
    made = {}
    for name, left in zip(names(), STEPS):
        made[name] = ring(style, left)
        made[name+'_wall'] = wall(style, left)
    return made


def models():
    """The models by name: a disc a block wide around 8, 8, 8 with a wall around it."""
    reach = 7.9*cos(pi/SIDES)
    half = round(reach*tan(pi/SIDES), 4)
    near, far = round(8-reach, 4), round(8+reach, 4)

    def side(start, end, faces, angle):
        made = {'from': start, 'to': end, 'shade': False, 'light_emission': 15,
                'faces': {face: {'uv': [0, 0, 16, 16], 'texture': '#wall'} for face in faces}}
        if angle:
            made['rotation'] = {'origin': [8, 8, 8], 'axis': 'y', 'angle': angle}
        return made
    made = {}
    for name in names():
        art = 'ironroost:item/projectile/'+name
        elements = [{'from': [0, 8, 0], 'to': [16, 8, 16], 'shade': False, 'light_emission': 15,
                     'faces': {face: {'uv': [0, 0, 16, 16], 'texture': '#wave'} for face in ('up', 'down')}}]
        for angle in (-45, -22.5, 0, 22.5):
            for z in (near, far):
                elements.append(side([8-half, 4, z], [8+half, 12, z], ('north', 'south'), angle))
            for x in (near, far):
                elements.append(side([x, 4, 8-half], [x, 12, 8+half], ('east', 'west'), angle))
        made[name] = {'textures': {'wave': art, 'wall': art+'_wall', 'particle': art}, 'elements': elements}
    return made

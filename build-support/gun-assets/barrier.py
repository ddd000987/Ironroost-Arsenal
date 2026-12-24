"""The hexagon a shielded player's hit lands on, in three steps from bright to faint. Both styles share the shape."""
from math import hypot, sqrt

from PIL import Image

# From the rim to the middle
COLOURS = {
    'modern': ('eaffff', '7fe3ff', '3fb4f2', '2a86d8'),
    'vanilla': ('ffffff', 'a8ecff', '5fc3f0', '4aa3e0'),
}
SIZE = {'modern': 32, 'vanilla': 16}
# How much is left of it in each step; ShotDisplays.BARRIERS counts them
STEPS = (1, .72, .38)


def names():
    return ['barrier_%d' % (n+1) for n in range(len(STEPS))]


def edge(u, v):
    """0 in the middle of a hexagon that stands on a corner, 1 on its rim."""
    u, v = abs(u), abs(v)
    return max(u, u/2+v*sqrt(3)/2)/(sqrt(3)/2)


def cell(u, v, size):
    """The same for the honeycomb cell the point is in."""
    w, h = size*sqrt(3), size*1.5
    best = None
    for row in range(int(v//h)-1, int(v//h)+3):
        for column in range(int(u//w)-1, int(u//w)+3):
            du, dv = u-(column+(row % 2)/2)*w, v-row*h
            if best is None or hypot(du, dv) < best[0]:
                best = (hypot(du, dv), edge(du/size, dv/size))
    return best[1]


def picture(style, left):
    n = SIZE[style]
    image = Image.new('RGBA', (n, n))
    for y in range(n):
        for x in range(n):
            u, v = (x+.5)/n*2-1, (y+.5)/n*2-1
            out = edge(u, v)
            if out > 1:
                continue
            if style == 'modern':
                if out > .92:
                    tone, alpha = 0, 245
                elif out > .84:
                    tone, alpha = 1, 190
                elif cell(u, v, .27) > .80:
                    tone, alpha = 1, 90+int(80*out)
                else:
                    tone, alpha = (2 if out > .5 else 3), 50+int(60*out)
            else:
                if out > .86:
                    tone, alpha = 0, 235
                elif out > .70:
                    tone, alpha = 1, 190
                elif x+y in (n-5, n-4, n+3) and out < .62:  # the glints of the game's glass
                    tone, alpha = 0, 170
                else:
                    tone, alpha = (2 if y < n/2 else 3), 95
            image.putpixel((x, y), tuple(bytes.fromhex(COLOURS[style][tone]))+(int(alpha*left),))
    return image


def sheets(style):
    """The pictures by name."""
    return {name: picture(style, left) for name, left in zip(names(), STEPS)}


def models():
    """The models by name: a sheet a block wide and high around 8, 8, 8 that faces north and south."""
    made = {}
    for name in names():
        art = 'ironroost:item/projectile/'+name
        face = {'uv': [0, 0, 16, 16], 'texture': '#barrier'}
        made[name] = {'textures': {'barrier': art, 'particle': art}, 'elements': [
            {'from': [0, 0, 8], 'to': [16, 16, 8], 'shade': False, 'light_emission': 15,
             'faces': {side: dict(face) for side in ('north', 'south')}}]}
    return made

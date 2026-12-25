"""Drones without power: the same models with their rotors standing still and their lights out."""
from math import cos, pi, sin

from PIL import Image, ImageDraw

SUFFIX = '_off'


def drones(names):
    """The models that are shown in the world: the machine-gun drone comes without its gun's rotor there."""
    return ['machine_gun_body' if name == 'machine_gun' else name for name in names]


def model(name, data, folder):
    """The model that takes the place of drone {name}, whose own is {data}. {folder}: where the still pictures are."""
    still = {key: 'ironroost:'+folder+('/rotor_off' if key == 'rotor' else '/light_off')
             for key in data['textures'] if key == 'rotor' or key.startswith('pulse')}
    return dict({'parent': 'ironroost:item/drone/'+name}, **({'textures': still} if still else {}))


def rotor(edge, blade, tip):
    image = Image.new('RGBA', (16, 16))
    draw = ImageDraw.Draw(image)
    for angle in (pi/4, pi*5/4):
        def end(r):
            return round(7.5+r*cos(angle)), round(7.5+r*sin(angle))
        draw.line((end(0), end(7.4)), fill=edge, width=3)
        draw.line((end(0), end(6)), fill=blade, width=1)
        draw.line((end(6), end(7.4)), fill=tip, width=2)
    return image


def light():
    image = Image.new('RGB', (16, 16))
    for y in range(16):
        for x in range(16):
            level = 26 if min(x, y, 15-x, 15-y) < 2 else 40 if x+y > 9 else 54
            image.putpixel((x, y), (level, level+6, level+14))
    return image

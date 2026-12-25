"""Static camera overlays for manual drone flight. The client supplies the reticle."""
from math import hypot

from PIL import Image, ImageDraw


def controller(model):
    return dict(model=dict(type='minecraft:select', property='minecraft:display_context',
                           cases=[dict(when=['gui', 'ground', 'fixed'], model=model)],
                           fallback=dict(type='minecraft:empty')))


def lens(size, alert, modern):
    w, h = size
    image = Image.new('RGBA', size)
    colour = (142, 7, 12) if alert else (5, 16, 29) if modern else (34, 18, 14)
    pixels = image.load()
    for y in range(h):
        v = (y+.5)*2/h-1
        for x in range(w):
            u = abs((x+.5)*2/w-1)
            edge = max(0, (hypot(u, v)-.72)/.7)
            # Fade out below the horizon across the status line and hotbar.
            clear = min(1, max(0, (v-.5)*4)) * min(1, max(0, (.85-u)*4))
            alpha = edge**1.5 * (190 if modern else 150)
            if modern and y%4 == 1:
                alpha += 6
            pixels[x, y] = colour + (round(alpha*(1-clear)),)
    return image


def feed(alert):
    image = lens((1024, 576), alert, True)
    w, h = image.size
    draw = ImageDraw.Draw(image)
    ink = (255, 78, 62) if alert else (193, 239, 255)
    def line(points, width, opacity):
        path = [(x if sx == 1 else w-1-x, y if sy == 1 else h-1-y) for x, y in points]
        draw.line([(x, y+1) for x, y in path], (5, 16, 24, 85), width+1)
        draw.line(path, ink+(opacity,), width)

    for sx in (-1, 1):
        for sy in (-1, 1):
            line([(34, 76), (34, 42), (42, 34), (106, 34)], 3, 235)
            line([(114, 34), (126, 34)], 2, 175)
            line([(34, 84), (34, 92)], 2, 175)
        for i in range(-6, 7):
            if i:
                length = 15 if i%3 == 0 else 7
                line([(150, 288-i*18), (150+length, 288-i*18)], 1, 200 if length == 15 else 145)
        line([(150, 288), (171, 288)], 2, 215)
        line([(177, 284), (181, 288), (177, 292)], 2, 215)
    return image


# Stepped copper cheek with a recessed crystal and two brass fasteners.
PLATE = (
    'dddddddddddddddddd',
    'dhhhhhhhhhhhhhhhhd',
    'dhcccccccccsccrrsd',
    'dhcccdddcccscrHrsd',
    'dhccdaabdccsccsssd',
    'dhcdabbbbdcssssssd',
    'dhcdbbbbedcddddddd',
    'dhcdbbbeedsd',
    'dhccdeeedsd',
    'dhcccdddssd',
    'dhcccssssd',
    'dhsssdddd',
    'dhccsd',
    'dhrcsd',
    'dhrHsd',
    'dhrrsd',
    'dhcssd',
    'dddddd',
)


def copper(alert):
    image = lens((256, 144), alert, False)
    w, h = image.size
    paint = dict(d='#2e1c18', h='#ffc87e', c='#b06937', s='#71372b', r='#453029', H='#ffe197')
    paint.update(dict(a='#ffec97', b='#ff482b', e='#c71521') if alert else
                 dict(a='#dcffff', b='#62f2da', e='#24968b'))
    draw = ImageDraw.Draw(image)
    for y in range(h):
        for x in range(w):
            u, v = min(x, w-1-x), min(y, h-1-y)
            depth = min(u, v)
            along = max(u, v)
            if depth < 4 and (y < h//2 or u < 44-depth*2):
                wood = '#644937' if (along//5+along//11)%3 else '#54392e'
                draw.point((x, y), (paint['d'], '#99603a', wood, paint['d'])[depth])
            if v < len(PLATE) and u < len(PLATE[v]):
                draw.point((x, y), paint[PLATE[v][u]])
    return image


def sheets(style):
    draw = feed if style == 'modern' else copper
    return {'drone_view': draw(False), 'drone_view_alert': draw(True)}

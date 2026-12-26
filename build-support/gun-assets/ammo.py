"""The ten inventory supplies of the modern style: cartridges, shells, the cell, the endless box and the two carriers."""
from PIL import Image
import random

# Swatches of the sheet, in reading order.
(BRASS, RIM, IRON, GREY, EDGE, DARK, ACCENT, BRIGHT,
 RED, WINE, CLOTH, FOLD, STRAP, STITCH, GREEN, OLIVE) = range(16)
COLORS = ("dba643 b07e30 464e59 636d78 98a2ab 1d2229 000000 000000 "
          "c93434 8a2026 a98b53 8f7341 5c492f e6cf9c 63743b 4b5a2e").split()
NAMES = "pistol-round rifle-round shotgun-shell light-shell heavy-shell rocket energy-cell infinite-box ammo-bag ammo-crate".split()


def paint(name, accent):
    """Worn blocks of colour with a lit top left edge."""
    step = 8
    im = Image.new("RGB", (4*step, 4*step))
    rng = random.Random(name)
    tint = tuple(bytes.fromhex(accent))
    colors = [tuple(bytes.fromhex(c)) for c in COLORS]
    colors[ACCENT] = tint
    colors[BRIGHT] = tuple(round(c+(255-c)*(.5 if name == "energy-cell" else .18)) for c in tint)
    for k, color in enumerate(colors):
        patches = [[rng.choice((-9, -4, 0, 0, 4, 10)) for _ in range(8)] for _ in range(8)]
        for y in range(step):
            for x in range(step):
                d = patches[y*4//step*2][x*4//step*2] + rng.randrange(-3, 4)
                if k in (CLOTH, FOLD, STRAP):
                    d += 5 if (x+y) % 2 else -4
                if y == 0 or x == 0:
                    d += 24
                elif y == step-1 or x == step-1:
                    d -= 20
                im.putpixel((k % 4*step+x, k//4*step+y), tuple(max(0, min(255, c+d)) for c in color))
    return im


def column(b, x, y, layers, notched=False):
    """Stack (height, width, colour) layers upwards. A notched one is a cross, which takes the corners off."""
    for h, w, k in layers:
        if notched:
            b(x, y+h/2, 0, w, h, w*.66, k)
            b(x, y+h/2-.03, 0, w*.66, h, w, k)
        else:
            b(x, y+h/2, 0, w, h, w, k)
        y += h
    return y


def cartridge(b, name):
    if name == "pistol-round":
        for x in (-3.5, 0, 3.5):
            column(b, x, -4.6, [(.9, 3.3, BRASS), (.4, 2.4, RIM), (4.8, 2.9, BRASS), (1.6, 2.4, IRON), (1.4, 1.6, GREY)])
    elif name == "rifle-round":
        for x in (-2.2, 2.2):
            column(b, x, -8, [(.9, 3.4, BRASS), (.4, 2.4, RIM), (7.6, 3, BRASS), (.5, 2.55, RIM), (1.7, 2.1, BRASS),
                              (1.4, 1.95, IRON), (1.2, 1.5, GREY), (1.1, 1.05, IRON), (1, .6, GREY)])
    elif name == "shotgun-shell":
        for x in (-2.9, 2.9):
            top = column(b, x, -5.6, [(.9, 5.2, BRASS), (2.3, 4.6, BRASS), (7, 4.3, RED)], True)
            # The folded mouth: a raised lip around a dark crimp.
            for s in (-1, 1):
                b(x, top+.2, s*1.65, 2.76, .7, .95, RED)
                b(x+s*1.65, top+.18, 0, .95, .7, 2.76, RED)
            b(x, top, 0, 2.6, .3, 2.6, WINE)
            b(x, top+.1, 0, 1, .4, 1, RED)
    elif name == "light-shell":
        for x in (-2.6, 2.6):
            column(b, x, -7, [(.9, 4.6, GREY), (.5, 3.7, DARK), (1, 4.2, ACCENT), (3.9, 4, IRON), (1, 4.2, ACCENT),
                              (1.1, 4, IRON), (1.1, 3.3, GREY), (1, 2.6, IRON), (1.1, 2, ACCENT), (1, 1.2, BRIGHT)], True)
    else:
        column(b, 0, -8.8, [(1.2, 8.7, GREY), (.6, 7.5, DARK), (1.3, 8.25, ACCENT), (6.2, 8, IRON), (1.3, 8.25, ACCENT),
                          (1.3, 8, IRON), (1.2, 6.9, GREY), (1.2, 5.7, IRON), (1.1, 4.4, GREY), (1.3, 3.1, ACCENT),
                          (1.1, 1.8, BRIGHT)], True)


def rocket(b):
    column(b, 0, -8, [(.9, 2.2, RIM), (7.2, 3, IRON), (.7, 3.5, EDGE), (2.3, 4.3, IRON), (1.2, 4.5, ACCENT),
                      (1, 4.3, IRON), (1.1, 3.3, GREY), (1.2, 2.3, ACCENT), (1.1, 1.3, BRIGHT)], True)
    # Four broad swept fins: a sloping leading edge, a filled root and an upright tip.
    for s in (-1, 1):
        b(s*2.5, -4.9, 0, 4.3, 1.9, .8, GREY, "z", -45*s)
        b(s*2.1, -5.9, 0, 2, 2.2, .76, IRON)
        b(s*3.95, -7.1, 0, 1.5, 3.2, .9, GREY)
        b(0, -4.9, s*2.5, .8, 1.9, 4.3, GREY, "x", 45*s)
        b(0, -5.9, s*2.1, .76, 2.2, 2, IRON)
        b(0, -7.1, s*3.95, .9, 3.2, 1.5, GREY)


def cell(b):
    b(0, 0, 0, 4.6, 9.6, 4.6, ACCENT, skin="pulse")
    for y in (-3, -1, 1, 3):
        b(0, y, 0, 4.8, .8, 4.8, BRIGHT)
    for s in (-1, 1):
        b(0, 5.7*s, 0, 6.4, 1.9, 6.4, IRON)
        b(0, 4.6*s, 0, 5.4, .6, 5.4, DARK)
        for x in (-1, 1):
            b(2.45*x, 0, 2.45*s, 1.1, 9.6, 1.1, IRON)
            for z in (-1, 1):
                b(2.6*x, 5.65*s, 2.6*z, 2.1, 2.3, 2.1, GREY)
                b(2.6*x, 5.65*s, 3.7*z, .8, .8, .2, EDGE)
                b(3.7*x, 5.65*s, 2.6*z, .2, .8, .8, EDGE)
        b(0, 5.7*s, 3.25*s, 1.2, .8, .3, DARK)
        b(0, 5.7*s, -3.25*s, 1.2, .8, .3, DARK)
    b(0, 7, 0, 3.6, 1.1, 3.6, GREY)
    b(0, 7.4, 0, 2.2, .4, 2.2, DARK)


def endless(b):
    b(0, -1, 0, 12, 7, 8, IRON)
    b(0, 3.2, 0, 12.3, 1.9, 8.3, IRON)
    b(0, 2.2, 0, 12.1, .5, 8.1, DARK)
    for s in (-1, 1):
        # Bands over the lid, feet, the sunken end panels and capped corners.
        b(3.4*s, 3.35, 0, 1.7, 2.3, 8.8, GREY)
        b(3.4*s, -4.7, 0, 1.7, .9, 7, DARK)
        b(6.02*s, -1, 0, .3, 3.6, 4, DARK)
        b(6.1*s, -1, 0, .3, 2.8, 3.2, IRON)
        for z in (-1, 1):
            for y in (-3.6, 3):
                b(5.4*s, y, 3.4*z, 2.2, 2.4, 2.2, GREY)
                b(5.4*s, y, 4.55*z, .8, .8, .2, EDGE)
        # A dark screen on both long sides, with the endless sign in light.
        b(0, -.95, 4.05*s, 8, 5, .3, GREY)
        b(0, -.95, 4.15*s, 7.2, 4.3, .3, DARK)
        for x in (-1, 1):
            for y in (-2.8, .9):
                b(3.7*x, y, 4.35*s, .5, .5, .15, EDGE)
            for y in (-1, 1):
                b(1.75*x, -.95+1.4*y, 4.35*s, 1.8, .7, .2, ACCENT, skin="pulse")
            b(2.9*x, -.95, 4.35*s, .7, 2.2, .24, ACCENT, skin="pulse")
            for y in (-1, 1):
                b(.62*x, -.95+.75*y, 4.35*s, .65, .75, .16, ACCENT, skin="pulse")
        b(0, -.95, 4.35*s, .8, .85, .22, ACCENT, skin="pulse")


def bag(b):
    b(0, -1.2, 0, 10, 8, 6, CLOTH)
    b(0, -5.2, 0, 9.2, .9, 5.3, FOLD)
    # The lid folds over the front, with a row of stitches along its hem.
    b(0, 3.4, 0, 10.6, 1.8, 6.8, CLOTH)
    b(0, 4.35, .2, 9.6, .5, 5.6, CLOTH)
    b(0, 1.5, -3.35, 10.5, 3.4, .9, CLOTH)
    b(0, -.45, -3.3, 9.4, .8, .8, FOLD)
    for x in (-4, -1.35, 0, 1.35, 4):
        b(x, .3, -3.83, .8, .28, .12, STITCH)
    for s in (-1, 1):
        for y in (1.4, 2.7):
            b(4.75*s, y, -3.83, .28, .8, .12, STITCH)
        # Closing straps with their buckles.
        b(2.7*s, -1.6, -3.55, 1.5, 7.4, .9, STRAP)
        b(2.7*s, 1.9, -3.95, 2, 1.7, .3, STRAP)
        b(2.7*s, -1.6, -4.05, 2.2, 2, .4, EDGE)
        b(2.7*s, -1.6, -4.2, 1.1, .9, .25, STRAP)
        # Side pocket, and the carrying strap lying straight along the bag.
        b(5.25*s, -3, 0, 1.1, 3.6, 4.2, FOLD)
        b(5.35*s, -1.3, 0, 1.2, .8, 4.5, CLOTH)
        b(5.35*s, .4, 0, .7, 8.6, 1.7, STRAP)
        b(5.55*s, 1.2, 0, .6, 1.3, 2.3, EDGE)
        b(4.2*s, 4.9, 0, 2.9, .7, 1.78, STRAP)
    b(0, 5.2, 0, 6, .7, 1.7, STRAP)


def crate(b):
    b(0, -2, 0, 12, 7.4, 8.4, GREEN)
    b(0, 2.6, 0, 12.7, 2, 9.1, GREEN)
    b(0, 3.7, 0, 11.2, .5, 7.6, GREEN)
    b(0, 1.5, 0, 12.2, .4, 8.6, OLIVE)
    b(0, 6.6, 0, 6.4, 1.1, 1.7, OLIVE)
    for s in (-1, 1):
        b(2.75*s, 5.2, 0, 1.1, 2.9, 1.6, OLIVE)
        b(3.1*s, 4.1, 0, 2.2, .7, 2.2, OLIVE)
        # A raised frame on both ends.
        for y in (-4.4, .2):
            b(6.05*s, y, 0, .4, .6, 5.6, OLIVE)
        for z in (-2.6, 2.6):
            b(6.04*s, -2.1, z, .4, 4.2, .6, OLIVE)
        for z in (-1, 1):
            b(5.75*s, 3, 3.95*z, 1.7, 1.7, 1.7, EDGE)
            b(5.45*s, -5.1, 3.65*z, 1.7, 1.7, 1.7, EDGE)
            b(5.75*s, 3, 4.85*z, .6, .6, .2, GREY)
            b(5.45*s, -5.1, 4.55*z, .6, .6, .2, GREY)
            # Latches hang from the lid.
            b(3*s, 2.4, 4.65*z, 2, 1.7, .5, GREY)
            b(3*s, .7, 4.55*z, 1.3, 3, .8, EDGE)
            b(3*s, -.4, 4.7*z, 1.7, 1.2, .8, GREY)


def build(m, name):
    b = m.box
    if name == "rocket":
        rocket(b)
    elif name == "energy-cell":
        cell(b)
    elif name == "infinite-box":
        endless(b)
    elif name == "ammo-bag":
        bag(b)
    elif name == "ammo-crate":
        crate(b)
    else:
        cartridge(b, name)

"""The menu pictures of the bundled resource packs: button icons and page backgrounds.
Run with python -B build-support/gun-assets/menus.py (Python 3.11+, Pillow).

Icons are 12 x 12 drawings in menu_icons.txt ("#" main colour, "+" second colour), one per entry of icons: in menus.yml;
each style puts them on its own tile. An icon of a switch or a tab has a second picture, <icon>_on. Backgrounds are drawn
at the size of the game's own chest window and shown by a character of the ironroost:menu font at the start of the
page's title. The pieces of the ammo bar are drawn here too. Rewrites the menu files of every style, its index.txt and the rows about them in its CREDITS.md.
"""
import json
import math
import re
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
RES = HERE.parents[1] / "src/main/resources"
ART = "assets/ironroost/"
ICONS = "textures/item/menu/"
PAGES = "textures/gui/menu/"
SWITCHES = "turrets drones guns ammo players monsters animals others split peace infinite park pack trust self town pets power fire_rate range flight_speed durability".split()
BACKGROUNDS = {"panel": 6, "list": 6, "small": 3}
GAUGE = 4  # parts of one piece of the ammo bar: gauge_0 is empty, gauge_4 full
ORIGIN = "menus.py / original pixel art"
RED, GREEN = "bad", "good"
MEANING = {"remove": RED, "cancel": RED, "upgrade_denied": RED, "repair_denied": RED, "none": "dim", "inactive": "dim",
           "active": GREEN, "confirm": GREEN, "add": GREEN, "upgrade": "accent", "upgrade_max": "accent",
           "shop": GREEN, "infinite": "accent", "admin": "accent"}

STYLES = {
    "resourcepack": dict(
        name="modern", edge="#163961", rim="#84abce", body="#e1efff", plate="#eef8ff", sky="#c2e3ff",
        tile="#155ce1", teal="#0079ad", accent="#126cea", nav="#384f81", shine="#05b7e9", detail="#092e72",
        good="#00795c", bad="#bf2441", dim="#586979", warn="#a55300", go="#6b3fc9"),
    # Chest slots, copper rivets and green toggle indicators.
    "resourcepack-vanilla": dict(
        name="vanilla", edge="#291c19", rim="#f4bb77", body="#99603a", low="#603721", card="#453029", line="#dfaf74",
        plate="#fff1c9", plate_low="#d9b582", accent="#ffb144", ink="#fff1bd", second="#86e3d5", dim="#bca994",
        bad="#ff7762", good="#88f093", tile="#876343", tile_low="#4b3529", slot="#95816c"),
}


def drawings():
    lines = (HERE / "menu_icons.txt").read_text(encoding="utf-8").split("\n")
    out = {}
    for i in range(0, len(lines) - 12, 13):
        rows = lines[i + 1:i + 13]
        assert all(len(r) == 12 and set(r) <= set(".#+") for r in rows), lines[i]
        out[lines[i]] = rows
    menus = (RES / "menus.yml").read_text(encoding="utf-8")
    wanted = re.findall(r"^  (\w+): [A-Z_]+$", menus[menus.index("\nicons:"):menus.index("\n# ---")], re.M)
    wanted = {w for w in wanted if not w.startswith("gauge_")}
    assert wanted == set(out), wanted ^ set(out)
    return out


def rgb(c):
    return tuple(int(c[i:i + 2], 16) for i in (1, 3, 5))


def mix(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(rgb(a) if isinstance(a, str) else a, rgb(b) if isinstance(b, str) else b))


# Alternate tablet pictograms on the same 12 x 12 grid as menu_icons.txt.
MODERN_GLYPHS = {
    "turrets": (
        "............", "..++++......", ".#######....", ".##++#######",
        ".##++#######", ".#######....", "..#####.....", "....##......",
        "...####.....", "..##++##....", ".########...", "............",
    ),
    "drones": (
        "............", ".##......##.", "#..#....#..#", "#..#....#..#",
        ".##########.", "....#++#....", "....#++#....", ".##########.",
        "#..#....#..#", "#..#....#..#", ".##......##.", "............",
    ),
    "shop": (
        "....####....", "...#....#...", "...#....#...", ".##########.",
        ".##########.", ".##+####+##.", ".###+##+###.", ".####++####.",
        ".##########.", ".##########.", "..########..", "............",
    ),
    "settings": (
        "..##........", ".#####+++++.", "..##........", "............",
        ".......##...", ".++++######.", ".......##...", "............",
        "...##.......", ".+######+++.", "...##.......", "............",
    ),
}


def cut(d, x, y, width, height, radius, fill):
    """Pixel corners, with no antialiasing or translucent edge pixels."""
    for row in range(height):
        inset = max(0, radius - row, radius - (height - 1 - row))
        d.line((x + inset, y + row, x + width - 1 - inset, y + row), fill=fill)


def icon(c, name, rows, on):
    if c["name"] == "vanilla":
        from vanilla.art import icon as vanilla_icon
        return vanilla_icon(c, name, rows, on, MEANING)

    # Every button owns its entire face and state. A new glyph needs no slot or page information.
    im = Image.new("RGBA", (16, 16))
    d = ImageDraw.Draw(im)
    roles = {"turrets": "tile", "drones": "teal", "shop": "tile", "admin": "nav",
             "settings": "nav", "back": "nav", "home": "nav", "next": "nav", "prev": "nav",
             "partly": "warn", "upgrade_max": "warn", "prune": "bad", "repair_bench": "teal",
             "confirm": "go", "add": "go"}  # not green: that means switched on
    role = roles.get(name, MEANING.get(name, "tile"))
    base = c["good"] if on else c[role]
    cut(d, 0, 0, 16, 16, 3, c["edge"])
    cut(d, 0, 0, 16, 15, 3, "#ffffff")
    cut(d, 1, 1, 14, 13, 2, base)
    highlight = c["shine"] if role in ("tile", "teal", "nav", "accent") and not on else "#ffffff"
    for y in range(2, 14):
        left = 2 if y in (2, 13) else 1
        d.line((left, y, 15 - left, y), fill=mix(base, highlight, (14 - y) * .029))
    if on:
        second = "#04362f"
    elif role in ("tile", "teal", "accent") or name in ("admin", "settings"):
        second = c["detail"]
    else:
        second = mix(base, "#ffffff", .67)
    for y, row in enumerate(MODERN_GLYPHS.get(name, rows), start=2):
        for x, ch in enumerate(row, start=2):
            if ch != ".":
                d.point((x, y), fill="#ffffff" if ch == "#" else second)
    if on:
        # A continuous light and a square end stop distinguish the selected state even in greyscale.
        d.rectangle((3, 14, 12, 15), fill=c["edge"])
        d.line((4, 14, 11, 14), fill="#74ffde")
        d.rectangle((10, 14, 12, 15), fill="#ffffff")
    return im


def gauge(c, lit):
    """A complete four-cell meter per item, independent of its neighbours."""
    im = Image.new("RGBA", (16, 16))
    d = ImageDraw.Draw(im)
    if c["name"] == "vanilla":
        d.rectangle((0,2,15,13),fill="#312019")
        for k in range(4):
            x=k*4
            d.rectangle((x,3,x+2,12),fill="#a0201a" if k<lit else "#654235")
            d.rectangle((x,5,x+2,10),fill="#ff5630" if k<lit else "#422a22")
            d.line((x+1,5,x+1,8),fill="#ffe680" if k<lit else "#75503d")
            for y in (2,13):
                d.line((x,y,x+2,y),fill="#db985c")
        return im
    cut(d, 0, 1, 16, 14, 2, c["edge"])
    cut(d, 1, 2, 14, 12, 1, "#ffffff")
    for k in range(GAUGE):
        x = 3 * k + 2
        d.rectangle((x, 4, x + 1, 11), fill=c["rim"])
        d.line((x, 5, x, 10), fill=c["body"])
        if k < lit:
            for y in range(3, 13):
                d.line((x, y, x + 1, y), fill=mix(c["shine"], c["tile"], (y - 3) / 9))
    return im


def to_oklab(colour):
    r, g, b = (v / 3294.6 if v <= 10 else ((v / 255 + .055) / 1.055) ** 2.4 for v in colour)
    l = (.4122214708 * r + .5363325363 * g + .0514459929 * b) ** (1 / 3)
    m = (.2119034982 * r + .6806995451 * g + .1073969566 * b) ** (1 / 3)
    s = (.0883024619 * r + .2817188376 * g + .6299787005 * b) ** (1 / 3)
    return (.2104542553 * l + .793617785 * m - .0040720468 * s, 1.9779984951 * l - 2.428592205 * m + .4505937099 * s,
            .0259040371 * l + .7827717662 * m - .808675766 * s)


def from_oklab(light, a, b):
    l = (light + .3963377774 * a + .2158037573 * b) ** 3
    m = (light - .1055613458 * a - .0638541728 * b) ** 3
    s = (light - .0894841775 * a - 1.291485548 * b) ** 3
    linear = (4.0767416621 * l - 3.3077115913 * m + .2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s,
              -.0041960863 * l - .7034186147 * m + 1.707614701 * s)
    return tuple(max(0, min(255, round(255 * (12.92 * v if v <= .0031308 else 1.055 * v ** (1 / 2.4) - .055)))) for v in linear)


def soften(im, inv):
    """
    Turns the large light areas a pale blue, so a page isn't a glaring white at night. White highlights mostly stay, or
    the page would look grey; the two title plates change less, as the game writes on them. inv: top of the inventory.
    """
    for y in range(im.height):
        for x in range(im.width):
            *colour, alpha = im.getpixel((x, y))
            if not alpha:
                continue
            light, a, b = to_oklab(colour)
            t = max(0, min(1, (light - .78) / .17))  # outlines and accents are darker than this and stay as they are
            t *= t * (3 - 2 * t)
            if 5 <= x <= 170 and (4 <= y <= 15 or inv - 12 <= y <= inv - 2):
                t *= .45
            elif min(colour) >= 250:
                t *= .25
            im.putpixel((x, y), (*from_oklab(light - .045 * t, a - .01 * t, b - .022 * t), alpha))
    return im


def tablet(c, kind, rows):
    """The rails group whole rows. Only list and inventory cells use fixed slot borders."""
    inv = rows * 18 + 30
    nav = inv - 32  # divider above the last row
    h = inv + 84
    im = Image.new("RGBA", (176, h))
    d = ImageDraw.Draw(im)
    blue, navy, white = c["accent"], c["edge"], "#ffffff"

    def line(x0, x1, y, colour):
        d.line((x0, y, x1, y), fill=colour)

    def vertical(x, y0, y1, colour):
        d.line((x, y0, x, y1), fill=colour)

    def gradient(x0, y0, x1, y1, top, bottom):
        for y in range(y0, y1 + 1):
            line(x0, x1, y, mix(top, bottom, (y - y0) / (y1 - y0)))

    # Reinforced case. Keep all hardware outside the 16 x 16 item faces.
    for i, colour in enumerate((navy, "#89b2d4", white, "#719dc4", "#d1e4f5")):
        cut(d, i, i, 176 - 2 * i, h - 2 * i, max(1, 5 - i), colour)
    for x in (1, 173):
        for y, end in ((12, 28), (nav - 12, nav - 4), (inv + 7, inv + 43), (h - 21, h - 10)):
            d.rectangle((x, y, x + 1, end), fill=navy)
            vertical(1 if x == 1 else 174, y + 1, end - 1, "#40d6ff")
    for y in (1, h - 3):
        line(63, 112, y, navy)
        line(70, 105, y, "#48caff")
        for x in (10, 140):
            line(x, x + 25, y, "#537da1")

    # Light plates for the game's title and inventory label.
    for y, end in ((4, 15), (inv - 12, inv - 2)):
        gradient(5, y, 170, end, white, "#e6f3ff")
        line(6, 169, y, white)
        line(6, 169, end, "#729abe")
        d.rectangle((5, y + 1, 6, end - 1), fill=blue)
    # Static signal and battery at the right of the title plate.
    for k, height in enumerate((1, 2, 4, 5)):
        vertical(143 + 2 * k, 13 - height, 12, navy)
    d.rectangle((153, 7, 164, 12), outline=navy)
    vertical(165, 9, 10, navy)
    d.rectangle((155, 9, 161, 10), fill=blue)

    # Place the five diagonal accents at the end of the inventory label.
    for n, colour in enumerate(("#dfedfa", "#cde2f8", "#abcaf1", "#71b3ff", blue)):
        for j in range(7):
            x = 140 + 5 * n + (6 - j) // 2
            line(x, x + 2, inv - 11 + j, colour)

    # The wave belongs to the background, independent of every item texture.
    d.rectangle((4, 16, 171, inv - 13), fill="#698eb5")
    gradient(5, 17, 170, nav - 1, "#f5fbff", "#d1ecff")
    if kind == "panel":
        for x in range(5, 171):
            # Each line is blended over the rows it touches, so its shallow parts have no steps.
            wave = 58.5 + math.sin((x - 5) / 165 * 3 * math.pi) * 2.5
            for j, (colour, thick) in enumerate((("#a9d6fb", 2), (white, 1.5), ("#a9d6fb", 1))):
                top = wave + j * 3
                for y in range(math.floor(top), math.ceil(top + thick)):
                    cover = min(y + 1, top + thick) - max(y, top)
                    d.point((x, y), fill=mix(im.getpixel((x, y))[:3], rgb(colour), cover))
    for x in range(9, 170, 6):
        for y in range(19, nav, 6):
            d.point((x, y), fill="#acd1ec")

    if kind != "list":
        # Mirrored wing insignia around the equipment preview in slot 4.
        def pair(left, right, y, colour):
            line(left, right, y, colour)
            line(175 - right, 175 - left, y, colour)

        for i, colour in enumerate(("#498eda", "#35b5e9", "#82c9f1")):
            x0, y0 = 54 + 6 * i, 21 + 4 * i
            for j in range(3):
                pair(x0 + j, 75 - j, y0 + j, colour)
        for x in (45, 49):
            for j in range(3):
                pair(x + j, x + j + 1, 21 + j, "#97bfe8")
        pair(13, 42, 22, "#a8cceb")
        for j in range(5):
            pair(42 + j, 42 + j, 22 + j, "#a8cceb")
        pair(46, 55, 26, "#a8cceb")
        for x, y0, y1, colour in ((55, 25, 27, "#87b4df"), (77, 21, 29, "#519cdf"), (78, 23, 27, "#92ddf8")):
            vertical(x, y0, y1, colour)
            vertical(175 - x, y0, y1, colour)
        # A faint sight remains visible on pages with no equipment in the centre.
        for k, colour in ((4, "#69abe7"), (6, "#92caef")):
            d.polygon(((87, 25 - k), (88, 25 - k), (88 + k, 25),
                       (88, 25 + k), (87, 25 + k), (87 - k, 25)), outline=colour)
        line(86, 89, 25, "#438bdb")

    def rail(y):
        cut(d, 5, y - 1, 166, 22, 3, white)
        cut(d, 5, y, 166, 20, 2, "#4979a7")
        cut(d, 6, y + 1, 164, 18, 2, "#95bee2")
        gradient(8, y + 2, 167, y + 17, "#aed5f3", "#c8e9ff")
        line(8, 167, y + 17, "#d6f3ff")
        for x in (5, 169):
            d.rectangle((x, y + 4, x + 1, y + 15), fill=blue)
            vertical(6 if x == 5 else 169, y + 6, y + 13, "#55e0ff")
        for x in (8, 156):
            line(x, x + 11, y, blue)
            line(x, x + 11, y + 19, blue)

    if kind == "list":
        # Graduated side scales flank the 7 x 4 catalogue.
        for x, step in ((9, 1), (166, -1)):
            vertical(x, 36, 103, "#a2caed")
            for row in range(4):
                y = 44 + row * 18
                for offset in (-6, -3, 0, 3, 6):
                    length = 6 if offset == 0 else 3 if abs(offset) == 6 else 2
                    xa, xb = sorted((x, x + step * length))
                    line(xa, xb, y + offset, "#438bdb" if offset == 0 else "#94c1e6")
                vertical(x + 6 * step, y - 1, y + 1, "#438bdb")
        cut(d, 23, 34, 130, 73, 2, "#4979a7")
        for row in range(4):
            y = 35 + 18 * row
            for x in range(25, 151, 18):
                cut(d, x, y, 18, 18, 1, "#95bee2")
                gradient(x + 1, y + 1, x + 16, y + 16, "#d1eaff", "#f3fbff")
                line(x + 1, x + 16, y + 17, white)
                vertical(x + 17, y + 1, y + 16, white)
            for x in (22, 152):
                d.rectangle((x, y + 3, x + 1, y + 14), fill=blue)
                vertical(23 if x == 22 else 152, y + 5, y + 12, "#55e0ff")
        for x in (26, 138):
            line(x, x + 11, 34, blue)
    else:
        rail(34)
        if kind == "panel":
            rail(70)

    # On short pages the control strip shares its lower border with navigation.
    divider = nav + 1 if kind == "small" else nav
    line(6, 169, divider, "#5381ab")
    gradient(5, divider + 1, 170, inv - 14, "#eefaff", "#bedaf4")
    line(6, 169, divider + 1, white)
    for x in (10, 142):
        line(x, x + 23, divider, blue)
    for x in range(73, 104, 5):
        line(x, x + 2, divider, "#98bedb")

    if kind == "panel":
        # Index marks beneath the lower control rail.
        for x in range(34, 143, 3):
            length = 3 if (x - 34) % 18 == 0 else 1
            vertical(x, 97, 97 + length - 1, "#80b2db" if length == 3 else "#9fc8e8")
        d.polygon(((85, 93), (90, 93), (88, 95), (87, 95)), fill="#3887dc")

    for dy in (0, 18, 36, 58):
        y = inv + dy
        for x in range(7, 169, 18):
            cut(d, x, y, 18, 18, 1, "#8eafd0")
            cut(d, x + 1, y + 1, 16, 16, 1, "#edf7ff" if dy < 58 else "#d8edff")
            line(x + 2, x + 15, y + 1, white)
            line(x + 1, x + 16, y + 17, "#bdd5ea")
            vertical(x + 17, y + 1, y + 16, "#bdd5ea")
            if dy == 58:
                line(x + 6, x + 11, y + 17, blue)
    line(7, 168, inv + 55, "#8cb2d4")
    line(7, 168, inv + 56, white)
    cut(d, 71, h - 7, 34, 3, 1, "#85abcd")
    line(74, 101, h - 6, white)
    for x in (2, 169):
        for y in (2, divider - 2, inv - 5, h - 7):
            cut(d, x, y, 5, 5, 1, navy)
            d.rectangle((x + 1, y + 1, x + 3, y + 3), fill="#90b7db")
            line(x + 1, x + 3, y + 1, white)
            d.point((x + 2, y + 2), fill=navy)
    return soften(im, inv)


def background(c, kind, rows):
    if c["name"] == "modern":
        return tablet(c, kind, rows)

    w, h = 176, 114 + rows * 18
    im = Image.new("RGBA", (w, h))
    d = ImageDraw.Draw(im)

    def cut(x0, y0, x1, y1, k, fill):
        for y in range(y0, y1 + 1):
            inset = max(0, k - (y - y0), k - (y1 - y))
            d.line((x0 + inset, y, x1 - inset, y), fill=fill)

    cut(0, 0, w - 1, h - 1, 3, rgb(c["edge"]))
    cut(1, 1, w - 2, h - 2, 3, rgb(c["rim"]))
    cut(2, 2, w - 3, h - 3, 3, mix(c["rim"], "#000000", .55))
    cut(3, 3, w - 4, h - 4, 2, rgb(c["body"]))
    for y in range(5, h - 5):
        for x in range(4, w - 4):
            shade = mix(c["body"], c["low"], y / h)
            if y%9 in (0,1):
                shade=mix(shade,"#301c16" if y%9==0 else "#ffbd71",.38)
            elif (x+23*(y//9))%58==0:
                shade=mix(shade,"#391e15",.53)
            elif (x//7+y*11)%9 < 2:
                shade=mix(shade,"#392318",.18)
            im.putpixel((x, y), (*shade, 255))

    def plate(y0, y1):  # light, because the game writes on it in dark grey
        for y in range(y0, y1 + 1):
            d.line((5, y, w - 6, y), fill=mix(c["plate"], c["plate_low"], (y - y0) / (y1 - y0) * .8))
        d.line((5, y0, w - 6, y0), fill=mix(c["plate"], "#ffffff", .5))
        d.line((5, y1, w - 6, y1), fill=mix(c["plate_low"], "#000000", .35))
        d.rectangle((5, y0, 6, y1), fill=rgb(c["accent"]))

    def card(x0, y0, x1, y1):
        d.rectangle((x0, y0, x1, y1), fill=rgb(c["card"]), outline=rgb(c["line"]))
        d.line((x0, y0, x1, y0), fill=mix(c["line"], "#000000", .4))
        for x, y in ((x0, y0), (x1, y0), (x0, y1), (x1, y1)):
            im.putpixel((x, y), (*rgb(c["accent"]), 255))

    def slot(x, y):
        d.rectangle((x, y, x + 17, y + 17), fill=rgb(c["slot"]))
        d.line((x, y, x + 17, y), fill=mix(c["slot"], "#000000", .5))
        d.line((x, y, x, y + 17), fill=mix(c["slot"], "#000000", .5))
        d.line((x + 1, y + 17, x + 17, y + 17), fill=rgb(c["line"]))
        d.line((x + 17, y + 1, x + 17, y + 17), fill=rgb(c["line"]))
        d.line((x+1,y+1,x+16,y+1),fill="#76604e")
        d.line((x+1,y+2,x+1,y+16),fill="#76604e")
        d.line((x+2,y+16,x+16,y+16),fill="#ad9579")

    def cell(s):
        slot(7 + 18 * (s % 9), 17 + 18 * (s // 9))

    plate(4, 15)
    foot = 17 + 18 * (rows - 1)
    d.line((6, foot - 1, w - 7, foot - 1), fill=mix(c["line"], c["accent"], .25))
    if kind == "small":
        card(6, 34, 169, 53)
    if kind == "panel":
        card(6, 34, 169, 53)
        card(6, 70, 169, 89)
    if kind == "panel":
        cell(4)
    if kind == "list":
        card(23, 33, 152, foot - 3)
        for r in range(1, 5):
            for k in range(1, 8):
                cell(r * 9 + k)
    inv = rows * 18 + 30
    plate(inv - 12, inv - 2)
    for r in range(3):
        for k in range(9):
            slot(7 + 18 * k, inv + 18 * r)
    for k in range(9):
        slot(7 + 18 * k, inv + 58)
    # Hardware lives in the gutters so neither text nor item positions move.
    for y in (4,inv-12):
        for x in (154,163):
            d.polygon([(x,y+1),(x+4,y+5),(x,y+9),(x-4,y+5)],fill="#7b4126")
            d.polygon([(x,y+2),(x+3,y+5),(x,y+8),(x-3,y+5)],fill="#b32918")
            d.line((x-1,y+5,x,y+4),fill="#ffcb71")
    for x in (2,169):
        for y in (2,foot-2,inv-5,h-7):
            d.rectangle((x,y,x+4,y+4),fill=c["edge"])
            d.rectangle((x+1,y+1,x+3,y+3),fill="#d3894e")
            d.line((x+1,y+1,x+3,y+1),fill="#ffdf83")
            d.point((x+2,y+2),fill=c["edge"])
    for x in (10,160):
        for y in range(39,foot-3,18):
            if kind!="list":
                continue
            d.line((x+2,y-5,x+2,y+12),fill="#58251b",width=2)
            d.rectangle((x,y,x+5,y+5),fill="#48261b")
            d.rectangle((x+1,y+1,x+4,y+4),fill="#b53723")
            d.line((x+2,y+1,x+2,y+3),fill="#ff9b52")
    return im


def font():
    """Backgrounds as characters: each starts 8 pixels to the left of the title and ends where it began."""
    space = {"\ue000": -8, "\ue001": -169}
    providers = [dict(type="space", advances=space)]
    for i, (kind, rows) in enumerate(BACKGROUNDS.items()):
        providers.append(dict(type="bitmap", file=f"ironroost:gui/menu/{kind}.png", height=114 + rows * 18, ascent=13,
                              chars=[chr(0xe100 + i)]))
    return dict(providers=providers)


def write(root, files):
    menu = re.compile(r"assets/ironroost/(textures/(item|gui)/menu/|font/menu\.json)")
    index = [p for p in (root / "index.txt").read_text(encoding="utf-8").split("\n") if p and not menu.match(p)]
    for old in list((root / ART / ICONS).glob("*.png")) + list((root / ART / PAGES).glob("*.png")):
        if old.relative_to(root).as_posix() not in files:
            old.unlink()
    for path, data in files.items():
        dest = root / path
        dest.parent.mkdir(parents=True, exist_ok=True)
        if isinstance(data, Image.Image):
            data.save(dest, "PNG", optimize=True)
        else:
            dest.write_text(data, encoding="utf-8", newline="\n")
    (root / "index.txt").write_text("\n".join(sorted(index + list(files))) + "\n", encoding="utf-8", newline="\n")
    lines = (root / "CREDITS.md").read_text(encoding="utf-8").rstrip("\n").split("\n")
    first = next(i for i, line in enumerate(lines) if line.startswith("| `"))
    rows = [line for line in lines[first:] if not menu.match(line[3:])] + [f"| `{p}` | {ORIGIN} |" for p in files]
    rows.sort(key=lambda line: line.split("`")[1])
    (root / "CREDITS.md").write_text("\n".join(lines[:first] + rows) + "\n", encoding="utf-8", newline="\n")
    for code in ("en_us", "zh_tw"):
        path = root / ART / "lang" / (code + ".json")
        texts = json.loads(path.read_text(encoding="utf-8"))
        for i, kind in enumerate(BACKGROUNDS):
            texts["ironroost.menu.background." + kind] = "\ue000" + chr(0xe100 + i) + "\ue001"
        text = json.dumps(texts, ensure_ascii=False, indent=2)
        text = re.sub("[\ue000-\uf8ff]", lambda m: "\\u%04x" % ord(m[0]), text)  # invisible in an editor otherwise
        path.write_text(text + "\n", encoding="utf-8", newline="\n")


def main(only=None):
    icons = drawings()
    for folder, c in STYLES.items():
        if only is not None and folder != only:
            continue
        if not (RES / folder / "index.txt").is_file():
            print(folder, "has no index.txt yet, skipped")
            continue
        files = {}
        for name, rows in icons.items():
            files[ART + ICONS + name + ".png"] = icon(c, name, rows, False)
            if name in SWITCHES:
                files[ART + ICONS + name + "_on.png"] = icon(c, name, rows, True)
        for lit in range(GAUGE + 1):
            files[ART + ICONS + f"gauge_{lit}.png"] = gauge(c, lit)
        for kind, rows in BACKGROUNDS.items():
            files[ART + PAGES + kind + ".png"] = background(c, kind, rows)
        files[ART + "font/menu.json"] = json.dumps(font(), indent=2) + "\n"
        write(RES / folder, files)
        print(folder, len(files))


if __name__ == "__main__":
    main()

"""The menu pictures of the bundled resource packs: button icons and page backgrounds.
Run with python -B build-support/gun-assets/menus.py (Python 3.11+, Pillow).

Icons are 12 x 12 drawings in menu_icons.txt ("#" main colour, "+" second colour), one per entry of icons: in menus.yml;
each style puts them on its own tile. An icon of a switch or a tab has a second picture, <icon>_on. Backgrounds are drawn
at the size of the game's own chest window and shown by a character of the ironroost:menu font at the start of the
page's title. The pieces of the ammo bar are drawn here too. Rewrites the menu files of every style, its index.txt and the rows about them in its CREDITS.md.
"""
import json
import random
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
        name="modern", edge="#0b1117", rim="#8ba1af", body="#2c3b49", low="#19232f", card="#14212b", line="#536b7b",
        plate="#e7edea", plate_low="#a2b7c4", accent="#ffb446", ink="#e9f6ff", second="#72c4d6", dim="#8293a3",
        bad="#ff7663", good="#64e6ad", tile="#405667", tile_low="#202c3a", slot="#26323c"),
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


def icon(c, name, rows, on):
    if c["name"] == "vanilla":
        from vanilla.art import icon as vanilla_icon
        return vanilla_icon(c, name, rows, on, MEANING)
    im = Image.new("RGBA", (16, 16))
    d = ImageDraw.Draw(im)
    top, low = (mix(c["accent"], "#ffffff", .12), mix(c["accent"], "#000000", .14)) if on else (rgb(c["tile"]), rgb(c["tile_low"]))
    for y in range(16):
        d.line((0, y, 15, y), fill=mix(top, low, y / 15))
    border = mix(c["accent"], "#ffffff", .45) if on else rgb(c["line"])
    d.rectangle((0, 0, 15, 15), outline=border)
    d.line((1, 15, 14, 15), fill=mix(border, "#000000", .35))
    for x, y in ((0, 0), (15, 0), (0, 15), (15, 15)):
        im.putpixel((x, y), (0, 0, 0, 0))
    if c["name"] == "modern":
        for x, y in ((1, 1), (14, 1), (1, 14), (14, 14)):
            im.putpixel((x, y), (*mix(border, "#000000", .25), 255))
    main = rgb(c["edge"]) if on else rgb(c[MEANING.get(name, "ink")])
    second = mix(c["edge"], c["accent"], .3) if on else mix(main, c["second"], .75)
    shadow = mix(c["accent"], "#ffffff", .5) if on else mix(c["tile_low"], "#000000", .45)
    marks = [(x + 2, y + 2, ch) for y, row in enumerate(rows) for x, ch in enumerate(row) if ch != "."]
    taken = {(x, y) for x, y, _ in marks}
    for x, y, _ in marks:
        if (x, y + 1) not in taken and y + 1 < 15:
            im.putpixel((x, y + 1), (*shadow, 255))
    for x, y, ch in marks:
        colour = main if ch == "#" else second
        if not on and ch == "#":
            colour = mix(colour, "#000000", .16 * (y - 2) / 11)
        im.putpixel((x, y), (*colour, 255))
    d.line((2,0,8,0),fill="#fff2ba" if on else "#8ca8b9")
    d.line((10,15,14,15),fill="#ffdd90" if on else "#0e1921")
    if on:
        d.line((3,14,12,14),fill="#7b420e")
        d.line((4,14,10,14),fill="#fff0bc")
    else:
        d.line((14,1,14,3),fill=c["accent"] if name in SWITCHES else "#6e8b9f")
    return im


def gauge(c, lit):
    """One piece of the ammo bar: GAUGE upright cells, the first lit ones glowing."""
    im = Image.new("RGBA", (16, 16))
    d = ImageDraw.Draw(im)
    if c["name"]=="vanilla":
        d.rectangle((0,2,15,13),fill="#312019")
        for k in range(4):
            x=k*4
            d.rectangle((x,3,x+2,12),fill="#a0201a" if k<lit else "#654235")
            d.rectangle((x,5,x+2,10),fill="#ff5630" if k<lit else "#422a22")
            d.line((x+1,5,x+1,8),fill="#ffe680" if k<lit else "#75503d")
            for y in (2,13):
                d.line((x,y,x+2,y),fill="#db985c")
        return im
    d.rectangle((0, 1, 15, 14), fill=rgb(c["slot"]))
    d.line((0, 1, 15, 1), fill=mix(c["slot"], "#000000", .55))
    d.line((0, 14, 15, 14), fill=rgb(c["line"]))
    for k in range(GAUGE):
        x = 4 * k
        for y in range(3, 13):
            if k < lit:
                shade = mix("#fff1bb", "#f69022", (y - 3) / 9)
            else:
                shade = mix(c["slot"], c["tile"], .55)
            for dx in range(3):
                if y==8 or (y, dx) in ((3, 2), (12, 0)):
                    continue
                light = .3 if k < lit and dx == (0 if c["name"] == "modern" else 1) else 0
                im.putpixel((x + dx, y), (*mix(shade, "#ffffff", light), 255))
    return im


def background(c, kind, rows):
    w, h = 176, 114 + rows * 18
    im = Image.new("RGBA", (w, h))
    d = ImageDraw.Draw(im)
    style = c["name"]
    noise = random.Random("Ironroost menu " + style + kind)

    def cut(x0, y0, x1, y1, k, fill):
        for y in range(y0, y1 + 1):
            inset = max(0, k - (y - y0), k - (y1 - y))
            d.line((x0 + inset, y, x1 - inset, y), fill=fill)

    cut(0, 0, w - 1, h - 1, 3, rgb(c["edge"]))
    cut(1, 1, w - 2, h - 2, 3, rgb(c["rim"]))
    cut(2, 2, w - 3, h - 3, 3, mix(c["rim"], "#000000", .55))
    cut(3, 3, w - 4, h - 4, 2, rgb(c["body"]))
    for y in range(5, h - 5):  # the body darkens downwards, with a little grain
        for x in range(4, w - 4):
            shade = mix(c["body"], c["low"], y / h)
            if style == "modern" and noise.random() < .10:
                shade = mix(shade, "#ffffff", .035)
            if style=="vanilla":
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
            im.putpixel((x, y), (*(rgb(c["accent"]) if style != "modern" else rgb(c["rim"])), 255))

    def slot(x, y):
        d.rectangle((x, y, x + 17, y + 17), fill=rgb(c["slot"]))
        d.line((x, y, x + 17, y), fill=mix(c["slot"], "#000000", .5))
        d.line((x, y, x, y + 17), fill=mix(c["slot"], "#000000", .5))
        d.line((x + 1, y + 17, x + 17, y + 17), fill=rgb(c["line"]))
        d.line((x + 17, y + 1, x + 17, y + 17), fill=rgb(c["line"]))
        if style=="modern":
            d.line((x+1,y+1,x+4,y+1),fill="#4f6371")
            d.line((x+1,y+2,x+1,y+4),fill="#4f6371")
        else:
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
        for x0 in (8, 156):  # the sides of the list
            for y in range(40, foot - 8):
                if style == "modern" and y % 9 < 5:
                    d.line((x0 + 3, y, x0 + 8, y), fill=mix(c["body"], "#000000", .25 if y % 9 else .5))
    inv = rows * 18 + 30
    plate(inv - 12, inv - 2)
    for r in range(3):
        for k in range(9):
            slot(7 + 18 * k, inv + 18 * r)
    for k in range(9):
        slot(7 + 18 * k, inv + 58)
    # Hardware lives in the gutters so neither text nor item positions move.
    for y in (4,inv-12):
        if style=="vanilla":
            for x in (154,163):
                d.polygon([(x,y+1),(x+4,y+5),(x,y+9),(x-4,y+5)],fill="#7b4126")
                d.polygon([(x,y+2),(x+3,y+5),(x,y+8),(x-3,y+5)],fill="#b32918")
                d.line((x-1,y+5,x,y+4),fill="#ffcb71")
        else:
            d.line((6,y+1,6,y+9),fill="#ffab37")
            for x in range(142,166,6):
                for i in range(8):
                    u=x+(7-i)//2
                    d.line((u,y+1+i,u+2,y+1+i),fill=c["accent"] if x==142 else "#35485c")
    for x in (2,169):
        for y in (2,foot-2,inv-5,h-7):
            d.rectangle((x,y,x+4,y+4),fill=c["edge"])
            d.rectangle((x+1,y+1,x+3,y+3),fill="#d3894e" if style=="vanilla" else "#7893a7")
            d.line((x+1,y+1,x+3,y+1),fill="#ffdf83" if style=="vanilla" else "#bccad5")
            d.point((x+2,y+2),fill=c["edge"])
    for x in (10,160):
        for y in range(39,foot-3,18):
            if kind!="list":
                continue
            if style=="vanilla":
                d.line((x+2,y-5,x+2,y+12),fill="#58251b",width=2)
                d.rectangle((x,y,x+5,y+5),fill="#48261b")
                d.rectangle((x+1,y+1,x+4,y+4),fill="#b53723")
                d.line((x+2,y+1,x+2,y+3),fill="#ff9b52")
            else:
                d.line((x,y,x+5,y),fill="#91adba")
                d.line((x,y+3,x+3,y+3),fill="#6b889d")
                d.line((x,y+6,x+2,y+6),fill="#faaf42")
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

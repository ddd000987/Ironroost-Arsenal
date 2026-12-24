"""Arcane Epoch. Run with python -B build-support/gun-assets/arcane.py [--verify].
Python 3.11+, Pillow, NumPy, FFmpeg with libvorbis. No temporary files.
Build in memory, check the whole pack, then publish only missing files.
To regenerate changed art, move the previous arcane pack aside first.
"""
import argparse
import hashlib
import io
import itertools
import json
import math
from pathlib import Path
import re
import subprocess

import numpy as np
from PIL import Image, ImageDraw

RES = Path(__file__).resolve().parents[2] / "src/main/resources"
REF = RES / "resourcepack-laser"
OUT = RES / "resourcepack-arcane"
ART = "assets/ironroost/"
LANG = {ART + "lang/" + code + ".json" for code in ("en_us", "zh_tw")}
CREDIT = "Original work made for Ironroost-Arsenal"
GUNS = "pistol revolver smg rifle marksman-rifle shotgun sniper lmg rocket-launcher".split()
TOOLS = "grenade flashbang cluster-grenade airstrike stim".split()
AMMO = "pistol-round rifle-round shotgun-shell light-shell heavy-shell rocket energy-cell infinite-box ammo-bag ammo-crate".split()
TOWERS = "rapid machine_gun siege slowness healing".split()
DRONES = "machine_gun laser healing mortar faf_missile shield_generator".split()
FILES = {}


def check(ok, detail):
    if not ok:
        raise ValueError(detail)


# The menu pictures of all styles are made by menus.py (run it after this script); this one leaves them alone.
MENU = re.compile(ART + r"(textures/(item|gui)/menu/|font/menu\.json)")


def files(root):
    paths = {p.relative_to(root).as_posix() for p in root.rglob("*") if p.is_file()}
    return {p for p in paths if not MENU.match(p)}


def without_menus(path, data):
    """A file of the finished pack as this script writes it: without what menus.py adds."""
    if path in LANG:
        texts = {k: v for k, v in json.loads(data).items() if not k.startswith("ironroost.menu.")}
        return (json.dumps(texts, ensure_ascii=False, indent=2) + "\n").encode()
    if path in ("index.txt", "CREDITS.md"):
        return "".join(line for line in data.decode().splitlines(True) if not MENU.match(line.removeprefix("| `"))).encode()
    return data


def put(path, data):
    check(path not in FILES, path)
    if isinstance(data, Image.Image):
        stream = io.BytesIO()
        data.save(stream, "PNG")
        data = stream.getvalue()
    elif isinstance(data, dict):
        data = json.dumps(data, ensure_ascii=False, indent=2 if path in LANG else None,
                          separators=(",", ": " if path in LANG else ":")) + "\n"
    FILES[path] = data.encode() if isinstance(data, str) else data


def reference(path):
    return json.loads((REF / path).read_bytes())


def seed(key):
    return int.from_bytes(hashlib.sha256(("Arcane Epoch/" + key).encode()).digest()[:4], "big")


# Each tile is a distinct surface. Dark and light crystal facets carry their
# own light levels so that the empty state can switch them off independently.
INK, STEEL, EDGE, BRONZE, GOLD, SUN, OAK, WRAP, DEEP, GEM, LIT, STAR, IVORY, VELVET, SIGIL, ENAMEL = range(16)
COLORS = dict(zip(GUNS + TOOLS + AMMO, (
    "c46aff f69040 40eeca 995aff 60d5ff ff9b3b 54bdff b251fa ff4a27 "
    "ff5726 ffe681 e76cff ffab41 46ea93 "
    "c46aff 7964ff ff9b3b ff7040 ff3926 ff5627 4df2ff c969ff 40eeca ff8a3d").split(), strict=True))
TINT = dict(zip(TOWERS, "ff653b a570ff ff401d 5ce5ff 48f189".split()))
SPIRIT = dict(zip(DRONES, "55f2c1 50ceff 53fa91 ff641b b464ff ffd75c".split()))


def rgb(code):
    return np.array(list(bytes.fromhex(code)), dtype=float)


def atlas(key, color, size):
    c = rgb(color)
    palette = [rgb(v) for v in "171326 332d49 60567a 885130 e9a643 ffe699 663824 41202a".split()]
    palette += [c*.46, c, .52*c+120, .24*c+190, rgb("ffe4b0"), rgb("5c244d"), rgb("382249"), c*.33]
    rng = np.random.default_rng(seed(key))
    tile = size // 4
    y, x = np.mgrid[0:tile, 0:tile] * 8 // tile
    im = Image.new("RGB", (size, size))
    for i, base in enumerate(palette):
        f = 1.05 - .018*y + .035*(x < 3)
        if i in (GEM, LIT, DEEP, STAR):
            f += np.where(x*2+y < 9, .26, np.where(x+2*y > 12, -.21, .04))
            f += .18*(x == y//2+1)
        elif i == OAK:
            f += .13*np.sin(y*2+x//4)
        elif i == WRAP:
            f += .15*((x+y) % 4 == 0) - .22*((x+y) % 4 == 3)
        elif i in (BRONZE, GOLD, SUN, STEEL, EDGE):
            f += .18*(y == 1) - .16*(y == 7) + .09*((x+y) % 7 == 1)
        elif i == IVORY:
            f -= .38*((y % 2 == 0) & (x > 0) & (x < 7) & (y > 0))
        data = f[..., None]*base + rng.normal(0, 4, (tile, tile, 1))
        if i in (SIGIL, ENAMEL):
            mask = (abs(2*x-7)+abs(2*y-7) == 6) | ((x == 3) & (y < 5))
            if i == ENAMEL:
                mask = (x == 1) | (x == 6) | ((x+y) % 7 == 0)
            data[mask] = .45*c+133 if i == SIGIL else palette[GOLD]
        im.paste(Image.fromarray(data.clip(0, 255).astype("uint8")), (i % 4*tile, i//4*tile))
    return im


def emblem():
    # Pixel-painted astrolabe, six gilded points and a cut amethyst.
    y, x = np.mgrid[-48:48, -48:48]
    r = np.hypot(x, y)
    glow = np.maximum(0, 1-r/58)**1.6
    sky = rgb("100e24") + glow[..., None]*[99, 39, 154]
    im = Image.fromarray(sky.astype("uint8"))
    d = ImageDraw.Draw(im)
    gold, light, copper = "#edac48", "#fff2ad", "#864338"
    def pts(rad, n, a=0):
        return [(48+round(rad*math.sin(math.tau*i/n+a)),
                 48-round(rad*math.cos(math.tau*i/n+a))) for i in range(n)]
    for i in range(115):
        u, v = (seed(str(i)+s) % 96 for s in "xy")
        d.point((u, v), ["#6f4289", "#ae71d4", "#fcedce"][i % 3])
    for rad, hue in [(44, copper), (41, gold), (38, copper), (32, "#ac72ff"), (25, "#cd83ff")]:
        d.ellipse((48-rad, 48-rad, 48+rad, 48+rad), outline=hue)
    for p, q in zip(pts(35, 36), pts(37, 36)):
        d.line([p, q], light)
    for a in (0, math.pi):
        tri = pts(42, 3, a)
        d.line(tri + tri[:1], copper, 3)
        d.line(tri + tri[:1], gold)
    for u, v in pts(41, 6):
        d.polygon([(u, v-5), (u+4, v), (u, v+5), (u-4, v)], "#8e58ff", light)
    top, bot, left, right, mid = (48, 16), (48, 80), (30, 44), (66, 44), (48, 51)
    d.polygon([top, left, bot, right], "#36125a", light, 2)
    for face, hue in [([top,left,mid],"#b983ff"), ([top,right,mid],"#8640e0"),
                      ([left,bot,mid],"#6833d9"), ([mid,right,bot],"#402197"),
                      ([top,(39,43),mid],"#f1dfff"), ([top,mid,(57,43)],"#db90ff"),
                      ([mid,(39,43),bot],"#9462ff"), ([mid,(57,43),bot],"#7438ff")]:
        d.polygon(face, hue)
    d.line([bot,left,top,right,bot], light)
    for u, v, k in [(39,34,6), (58,54,4), (18,48,3), (78,48,3)]:
        d.line((u-k,v,u+k,v), "white")
        d.line((u,v-k-1,u,v+k+1), "white")
        d.rectangle((u-1,v-1,u+1,v+1), "white")
    return im.resize((192,192), Image.Resampling.NEAREST)


def glyphs():
    # Eight successive orientations of a four-pointed orbit.
    im = Image.new("RGBA", (32, 256))
    d = ImageDraw.Draw(im)
    for j in range(8):
        def dot(r, n, k):
            a = math.tau*k/n + j*math.pi/16
            return round(15.5+r*math.cos(a)), 32*j+round(15.5+r*math.sin(a))
        d.ellipse((3,3+j*32,28,28+j*32), outline="#ffe2a0")
        d.ellipse((7,7+j*32,24,24+j*32), outline="#b67bff")
        for k in range(4):
            d.line([dot(10,4,k),dot(10,4,k+1)], "#f6c661")
            d.polygon([dot(15,4,k),dot(12,16,k*4+1),dot(10,4,k),dot(12,16,k*4-1)], "#fffad5")
            d.line([dot(12,8,k*2+1),dot(14,8,k*2+1)], "#e3c3ff")
    path = ART+"textures/item/drone/rotor.png"
    put(path, im)
    put(path+".mcmeta", {"animation":dict(width=32,height=32,frametime=2)})


def pose(rotation=(0,0,0), translation=(0,0,0), scale=1):
    return dict(rotation=rotation, translation=translation, scale=[scale]*3)


def turn(points, axis, degrees):
    a = math.radians(degrees)
    i, j = (axis+1)%3, (axis+2)%3
    points[:, [i,j]] = points[:, [i,j]] @ np.array([[math.cos(a),math.sin(a)],[-math.sin(a),math.cos(a)]])


def corners(e):
    p = np.array(list(itertools.product(*zip(e["from"], e["to"]))), float)
    if "rotation" in e:
        rot = e["rotation"]
        p -= rot["origin"]
        turn(p, "xyz".index(rot["axis"]), rot["angle"])
        p += rot["origin"]
    return p-8


def fit(parts, rotation):
    p = np.concatenate([corners(e) for e in parts])
    for axis in (2,1,0):
        turn(p, axis, rotation[axis])
    lo, hi = p[:,:2].min(0), p[:,:2].max(0)
    scale = round(14.65/max(hi-lo), 5)
    return pose(rotation, [*np.round(-(lo+hi)*scale/2, 4), 0], scale)


class Mesh:
    def __init__(self, state=""):
        self.parts = []
        self.state = state

    def box(self, x,y,z, w,h,l, tile, axis="z", angle=0):
        center = [round(a+8,4) for a in (x,y,z)]
        dim = (w,h,l)
        def point(s):
            return [round(a+s*b/2,4) for a,b in zip(center,dim)]
        e = {"from":point(-1), "to":point(1)}
        if angle:
            e["rotation"] = dict(origin=center,axis=axis,angle=angle)
        if tile == "rotor":
            e["faces"] = {s:dict(texture="#rotor",uv=[0,0,16,16]) for s in ("up","down")}
            e.update(shade=False,light_emission=11)
        else:
            if self.state == "empty":
                tile = {GEM:STEEL, LIT:EDGE, STAR:BRONZE, DEEP:INK, SIGIL:VELVET}.get(tile,tile)
            u, v = tile%4*4, tile//4*4
            e["faces"] = {s:dict(texture="#skin",uv=[u,v,u+4,v+4])
                          for s in ("up","down","north","south","west","east")}
            if tile in (GEM,LIT,STAR,SIGIL):
                e.update(shade=False,light_emission={GEM:7,LIT:12,STAR:15,SIGIL:9}[tile])
        self.parts.append(e)

    def ring(self, z, r, t, tile=GOLD, x=0, y=0, flat=False):
        for i in range(8):
            a = i*math.pi/4
            dx, dy = r*math.sin(a), r*math.cos(a)
            w, h = (t,.84*r) if i%4 == 2 else (.84*r,t)
            angle = [0,-45,0,45][i%4]
            hue = SUN if tile == GOLD and i%4 == 0 else tile
            if flat:
                self.box(x+dx,y,z+dy,w,1.3*t,h,hue,"y",-angle)
            else:
                self.box(x+dx,y+dy,z,w,h,1.3*t,hue,"z",angle)

    def jewel(self, x,y,z, r, axis="z"):
        # Facets share a spine. Narrow caps form the two points.
        for i, (offset, length, width, hue) in enumerate([
                (-.98,.48,.44,STAR),(-.56,.50,.78,LIT),(0,.75,1,GEM),
                (.56,.44,.77,DEEP),(.94,.4,.45,GEM)]):
            s = width*r
            if axis == "z":
                self.box(x,y,z+offset*r,s,s,r*length,hue,"z",45)
            else:
                self.box(x,y-offset*r,z,s,length*r,s,hue,"y",45)

    def save(self, path, sheet, color, rotation, display=None):
        ns, rel = path.split(":")
        tex = ns+":item/"+sheet
        textures = dict(particle=tex,skin=tex)
        if rel.startswith("drone/"):
            textures["rotor"] = "ironroost:item/drone/rotor"
        filename = f"assets/{ns}/models/item/{rel}.json"
        if display is None:
            display = reference(filename)["display"]
        display["gui"] = fit(self.parts, rotation)
        put(filename,dict(credit=CREDIT,textures=textures,display=display,elements=self.parts))
        png = f"assets/{ns}/textures/item/{sheet}.png"
        if png not in FILES:
            put(png, atlas(tex, color, 256 if sheet.startswith("turret/") else 32))


def wand(name, state):
    m = Mesh(state)
    b = m.box
    length = dict(zip(GUNS, (6,8,9,13,15,10,17,12,13)))[name]
    z = -length
    end = 4 if name in ("pistol","revolver") else 7
    # Shaft, segmented leather grip, pommel and gold filigree.
    b(0,0,(end+z)/2,1.55,1.55,end-z,OAK,"z",45)
    b(0,0,1,1.74,1.74,4.6,WRAP)
    for p in (-1.34,3.32,end-.1,z+3,z+1):
        b(0,0,p,2.04,2.04,.48,GOLD,"z",45)
    b(0,0,end+.55,1.32,1.32,1.2,GEM,"z",45)
    for s in (-1,1):
        b(.93*s,0,(z-1)/2,.26,.38,-z-1,GOLD)
        if length > 8:
            b(.84*s,.58,-5,.29,.32,5,GEM)
            b(0,0,-5.6,2.35,2.35,1.68,ENAMEL,"z",45)
    # A removable prism, with a separate collar visible while recharging.
    b(0,-1,-2.9,2.2,1.1,2.3,BRONZE)
    b(0,-1.61,-2.9,2.36,.38,2.42,GOLD)
    dx, dy = (2.45,-4.4) if state == "reload" else (0,-2.36)
    m.jewel(dx,dy,-2.9,1.12,"y")
    if state == "reload":
        m.ring(-2.9,1.55,.24,LIT,dx,dy,True)
    if name == "pistol":
        m.ring(z,2.12,.47)
        for s in (-1,1):
            b(s*1.37,0,z+.86,.56,.78,3.24,GOLD,"y",-s*22.5)
        m.jewel(0,0,z-1.4,1.73)
    elif name == "revolver":
        m.ring(z+2,3,.6,BRONZE)
        m.ring(z+1.4,2.95,.27)
        for i in range(6):
            a = i*math.pi/3
            x,y = 2.74*math.sin(a),2.74*math.cos(a)
            b(x,y,z+2,1.45,1.45,1.7,SIGIL,"z",45)
            b(x,y,z+.32,.93,.93,2,GEM,"z",45)
            b(x,y,z-.86,.62,.62,.66,STAR,"z",45)
        m.jewel(0,0,z-1,1.4)
    elif name == "smg":
        for s in (-1,1):
            for j in range(3):
                b(s*(2+j*1.23),.6-j*.7,z+3+j*.74,.55,.8,7.4-j,GOLD if j==0 else GEM,"y",s*45)
            b(s*1.3,0,z,.58,1,4.3,LIT,"y",-s*22.5)
        m.jewel(0,0,z-1,1.26)
    elif name == "rifle":
        for p,r in ((z+4,2.36),(z,3.25)):
            m.ring(p,r,.48)
            for s in (-1,1):
                b(s*r,0,p,1.21,1.21,1.66,SIGIL,"z",45)
                b(0,s*r,p,.72,.72,.96,LIT,"z",45)
        for s in (-1,1):
            b(2.4*s,0,z+2,.53,.6,5,EDGE,"y",-s*22.5)
        m.jewel(0,0,z-1.24,2.04)
    elif name == "marksman-rifle":
        for s in (-1,1):
            b(s*1.26,0,z+4,.44,.6,13,GOLD)
            b(s*1.26,.4,z+4,.28,.26,13,LIT)
        for j in range(3):
            p=z+1+j*3.48
            b(0,0,p,2.15,2.15,.84,ENAMEL,"z",45)
            m.jewel(0,1.87,p,1.25-j*.14,"y")
        m.jewel(0,0,z-1.67,1.74)
    elif name == "shotgun":
        for i in range(4):
            b(0,0,z+4-i,2.6+i*.7,2.6+i*.7,1.17,[GOLD,BRONZE,STEEL,ENAMEL][i],"z",45)
        m.ring(z,3.2,.82,BRONZE)
        for x,y in [(-2,0),(2,0),(0,2),(0,-2),(0,0)]:
            m.jewel(x,y,z-1.75 if x==y else z-.62,2 if x==y else 1.44)
    elif name == "sniper":
        b(0,0,z+6,1.99,1.99,10.6,STEEL,"z",45)
        for p in (z+10,z+6,z+2):
            b(0,0,p,2.25,2.25,.5,GOLD,"z",45)
        for p,r,t in ((z,3.55,.48),(z,2.6,.25),(-5,1.74,.32)):
            m.ring(p,r,t)
        for s in (-1,1):
            b(s*3.6,0,z,.8,.8,1.7,LIT,"z",45)
            b(0,3.6*s,z,.6,2,.6,SUN)
            b(s*1.32,0,z+5,.34,.42,10,GEM)
        m.jewel(0,0,z-2.1,1.6)
    elif name == "lmg":
        # Gilt corners and a two-page spread tilted about the binding.
        for s in (-1,1):
            for x,y,w,h,l,t in [(3.34,.32,7,.54,8.5,VELVET),(3.15,.94,6.5,.8,7.8,IVORY),
                                (3,1.4,3.6,.16,3.74,SIGIL)]:
                b(s*x,y,-6,w,h,l,t,"z",s*22.5)
            for p in (-9.8,-2.2):
                b(6.23*s,1.65,p,1.2,.77,1.2,GOLD,"z",s*22.5)
            b(1.86*s,0,z,.83,1.22,5.3,ENAMEL)
        m.ring(z,3.23,.52)
        m.jewel(0,0,z-1.8,2.35)
    else:
        # Horned dragon skull with an open jaw and a molten breath stone.
        b(0,0,z+3,5.2,4.8,7,STEEL)
        b(0,1.5,z-1,4.1,1.4,4.72,BRONZE)
        b(0,-1.92,z-1,3.6,.86,5.5,GOLD,"x",-22.5)
        for s in (-1,1):
            b(2*s,2.91,z+5,1.16,1.2,6.6,GOLD,"x",-45)
            b(2.62*s,1,z+1.2,.4,1.05,1.9,LIT,"x",-22.5)
            b(2.67*s,1.91,z+1,.6,.68,3.35,GOLD,"x",-22.5)
            b(1.85*s,.23,z-2,.58,1.44,.62,IVORY)
            b(2.7*s,-.3,z+4,.73,2.5,3.55,ENAMEL,"x",-22.5)
        m.jewel(0,-.53,z-4.68,2.18)
    if state == "aim":
        m.ring(z-6.5,2.34,.19,LIT,y=2.55)
        for s in (-1,1):
            b(s*2,2.55,z-6.5,1.1,.21,.25,STAR)
    path = "gun/"+name+("_"+state if state else "")
    m.save("ironroost:"+path,"gun/"+name,COLORS[name],(48,129,30) if name=="lmg" else (34,126,15))


def accessory(name):
    m=Mesh()
    b=m.box
    if name in ("grenade","stim"):
        for y,w,h,t in [(-3.6,3.5,.65,BRONZE),(-2.8,5,1,GOLD),(-.65,5.45,3.36,GEM),
                        (1.26,4.6,.6,LIT),(1.98,3,.85,BRONZE),(2.62,3.52,.55,GOLD),
                        (3.4,2.09,1.1,OAK),(4,2.3,.33,SUN)]:
            b(0,y,0,w,h,w,t,"y",45 if name=="grenade" else 0)
        for s in (-1,1):
            b(2.55*s,-.7,0,.52,4.25,.69,BRONZE,"z",s*22.5)
        if name=="stim":
            b(0,-.6,-2.84,1,3,.35,STAR)
            b(0,-.6,-2.83,3,1,.39,STAR)
            b(-1.94,.1,-2.8,.36,1.85,.21,LIT)
        else:
            b(0,-.65,-3.8,2.26,2.26,.47,SIGIL,"z",45)
            b(0,4.69,0,.6,1.5,.6,WRAP,"z",-45)
            m.jewel(.73,5.72,0,.73,"y")
    elif name in ("flashbang","energy-cell","controller"):
        m.ring(0,3.86,.55)
        m.jewel(0,0,0,2.8,"y")
        m.ring(0,3.28,.39,GOLD,flat=True)
        if name=="flashbang":
            for i in range(8):
                a=i*math.pi/4
                b(4.33*math.cos(a),4.33*math.sin(a),0,.97,.97,.98,STAR,"z",45)
        elif name=="controller":
            b(0,-5.72,0,1.2,4.9,1.16,WRAP)
            for y in (-4,-7.65):
                b(0,y,0,1.57,.5,1.5,GOLD)
            b(0,0,-1.97,2.1,2.1,.4,SIGIL,"z",45)
        else:
            m.ring(0,2.76,.3,LIT)
    elif name=="airstrike":
        b(0,0,0,7,9,.46,IVORY)
        b(0,0,-.28,4.6,4.6,.24,SIGIL,"z",45)
        m.ring(-.48,2.02,.25)
        b(0,0,-.58,1.37,1.37,.37,LIT,"z",45)
        for s in (-1,1):
            b(0,4.57*s,0,8.6,1.5,1.55,IVORY)
            b(s*3.2,0,-.25,.25,8.2,.18,BRONZE)
            for k in (-1,1):
                b(4.4*k,s*4.57,0,.7,1.81,1.83,GOLD)
        b(1.64,-3.1,-.62,1.7,1.7,.56,VELVET,"z",45)
    elif name in ("cluster-grenade","shotgun-shell"):
        m.jewel(0,0,0,2.65,"y")
        for j in range(5 if name=="cluster-grenade" else 3):
            a=j*math.tau/5
            m.jewel(2.22*math.cos(a),-.67,2.22*math.sin(a),1.31+j*.09,"y")
        m.ring(0,3,.46,flat=True,y=-1.4)
    elif name=="infinite-box":
        b(0,0,0,8,5,5,VELVET)
        b(0,2.2,0,8.35,1.88,5.3,ENAMEL)
        for s in (-1,1):
            b(s*3.36,.3,0,.68,5.8,5.57,GOLD)
            m.ring(-2.76,1.13,.42,LIT,x=s*1.31)
            b(0,2.7*s,0,8.52,.53,5.56,BRONZE)
    elif name=="ammo-bag":
        # A velvet rune pouch: gathered neck, golden cord and crystals peeping out.
        for y,w,h,d in [(-5.6,6.6,1,4.6),(-4,9,2.3,6),(-1.6,9.8,2.6,6.4),(.6,8.4,1.8,5.6),(2,6.6,1.1,4.6)]:
            b(0,y,0,w,h,d,VELVET)
            b(0,y,0,d*.78,h*.94,d*.78,VELVET,"y",45)
        b(0,2.9,0,7,.9,5,GOLD)
        for x in (-3,-1,1,3):
            for z in (-2.5,2.5):
                b(x,3.9,z,1.8,1.5,.75,VELVET,"z",-22.5 if x>0 else 22.5)
        for x in (-3.8,3.8):
            b(x,3.8,0,.75,1.5,4.4,VELVET)
        for s in (-1,1):
            b(s*1.2,1,-3.55,.55,3,.45,SUN,"z",s*22.5)
            b(s*2,-.55,-3.75,1,1,.8,GOLD,"z",45)
        b(0,-2.9,-3.6,4,4,.35,GOLD,"z",45)
        b(0,-2.9,-3.85,3.3,3.3,.35,SIGIL,"z",45)
        for x,y,z,r in [(-2.2,5.1,0,1.6),(.2,6.3,.4,2.1),(2.4,4.8,-.3,1.45)]:
            m.jewel(x,y,z,r,"y")
    elif name=="ammo-crate":
        # An open oak coffer bound in gold, its lid stood up behind rows of crystals.
        b(0,-2.6,0,11,7,8,OAK)
        for s in (-1,1):
            for z in (-4,4):
                b(s*5.5,-2.6,z,1.4,7.6,1.4,GOLD)
                b(s*5.5,1.4,z,1.7,.8,1.7,SUN)
            b(0,.6,s*4.05,11.2,1.3,.7,BRONZE)
            b(0,-5.8,s*4.05,11.2,1,.7,BRONZE)
        b(0,1.05,0,10,.4,7,INK)
        b(0,4.6,5,11.6,7.4,1.2,OAK,"x",22.5)
        b(0,4.6,4.3,9,5.2,.5,VELVET,"x",22.5)
        b(0,8.1,6.45,12,1.1,1.5,GOLD,"x",22.5)
        for x in (-3.2,0,3.2):
            for z,r in ((1.5,2.1),(-1.8,1.6)):
                m.jewel(x,1.2+r,z,r,"y")
        b(0,-2.6,-4.2,4.2,4.2,.35,GOLD,"z",45)
        b(0,-2.6,-4.45,3.5,3.5,.35,SIGIL,"z",45)
        b(0,-2.6,-4.68,1.1,1.1,.3,LIT,"z",45)
    elif name in ("light-shell","heavy-shell"):
        r=4.6 if name=="heavy-shell" else 3.3
        b(0,0,0,r,r,r,STEEL,"z",45)
        b(0,0,-r*.51,.73*r,.73*r,.34,GOLD,"z",45)
        b(0,0,-r*.58,.62*r,.62*r,.39,SIGIL,"z",45)
        b(0,0,-r*.66,.32*r,.32*r,.36,LIT,"z",45)
        for s in (-1,1):
            b(0,s*.37*r,0,.68*r,.62,r+.17,GEM)
        if name=="heavy-shell":
            m.ring(0,3.78,.36,BRONZE)
    else:
        r={"rocket":3.81,"pistol-round":2.14,"rifle-round":3.08}[name]
        m.jewel(0,0,0,r,"y")
        m.ring(0,.65*r,.36,GOLD,flat=True,y=-.4*r)
        if name=="rocket":
            for s in (-1,1):
                b(2.39*s,-1.33,0,1.03,5.14,1.55,BRONZE,"z",-s*22.5)
                b(2.88*s,-3.2,0,1,2,1.2,SUN,"z",-s*22.5)
        if name=="pistol-round":
            m.jewel(1.6,-1.2,-.28,1.07,"y")
    folder = "gun/" if name in TOOLS else "ammo/" if name in AMMO else ""
    ns = "ironroost:" if name in TOOLS else "ironroost_gear:"
    m.save(ns+folder+name,folder+name,COLORS.get(name,"a852ff"),(19,151,0))


def tower(name):
    kit=Mesh()
    pieces={"rapid":["left","right"],"machine_gun":["rotor"]}.get(name,[])
    for part in ["","base","shell"]+pieces:
        m=Mesh()
        b=m.box
        if part=="shell":
            # World displays place the shell twelve units below the head.
            b(0,-6,0,14.8,14.5,14.8,STEEL)
            for y,w,h,t in [(-13.5,19,2,INK),(-12,18,1,BRONZE),(.45,17,1.1,GOLD),(1.73,18,1.5,EDGE)]:
                b(0,y,0,w,h,w,t)
            for s in (-1,1):
                for k in (-1,1):
                    b(7.6*s,-5.85,7.6*k,2.5,12.8,2.5,INK,"y",45)
                    for y in (-10,-1.6):
                        b(7.6*s,y,7.6*k,2.92,.88,2.92,GOLD,"y",45)
                for size,offset,t in [(7,7.65,BRONZE),(5.9,8.1,SIGIL),(2.5,8.52,LIT)]:
                    b(0,-5.8,offset*s,size,size,.58,t,"z",45)
                    b(offset*s,-5.8,0,.58,size,size,t,"x",45)
        elif part=="base":
            for y,w,h,t in [(-8,15,2.6,STEEL),(-6.22,13.65,1.08,GOLD),(-5.04,11,1.42,INK)]:
                b(0,y,0,w,h,w,t)
            m.ring(0,7.28,.48,LIT,y=-4.78,flat=True)
            for s in (-1,1):
                b(s*6.65,-2,0,1.85,7.46,4.38,BRONZE)
                b(s*7.64,0,0,.66,3.67,3.67,ENAMEL,"x",45)
                b(s*8.15,0,0,.58,2,2,LIT,"x",45)
        elif part in ("left","right"):
            x=3.1 if part=="right" else -3.1
            b(x,0,-8,2.94,2.94,7,ENAMEL,"z",45)
            m.ring(-11,2.37,.67,x=x)
            m.jewel(x,0,-14.16,3.27)
            m.ring(-16.3,2,.41,LIT,x=x)
        elif part=="rotor":
            for z in (-7,-14):
                m.ring(z,3.74,.66)
            for i in range(6):
                x,y=3.54*math.sin(i*math.pi/3),3.54*math.cos(i*math.pi/3)
                b(x,y,-10,1.64,1.64,9.4,ENAMEL,"z",45)
                m.jewel(x,y,-16.19,1.77)
            m.jewel(0,0,-12,3.3)
        else:
            b(0,0,1,9.85,6.02,10,STEEL)
            b(0,2.91,1,10.56,1.35,10.66,BRONZE)
            b(0,3.7,1,8.86,.55,9,GOLD)
            b(0,0,6.18,4,4,.78,SIGIL,"z",45)
            for s in (-1,1):
                b(s*4.76,.55,2,1.1,5.78,6.85,ENAMEL)
            if name=="rapid":
                for s in (-1,1):
                    m.jewel(s*3.1,4.73,1,2.23,"y")
                    m.ring(-4,2.55,.72,x=s*3.1)
            elif name=="machine_gun":
                m.ring(-4.7,4.66,1.15)
                m.ring(0,4.46,.49,GEM,y=4.91,flat=True)
                m.jewel(0,5.21,0,2.11,"y")
            elif name=="siege":
                for p,r,t in [(-5,4.81,BRONZE),(-11,6.48,STEEL),(-14,6,GOLD)]:
                    m.ring(p,r,1.42,t)
                for s in (-1,1):
                    b(4.81*s,0,-9,2.28,3.18,12.24,INK,"y",-s*22.5)
                    b(3.54*s,5,3,2.76,7.45,2.51,STEEL,"x",22.5)
                    b(3.54*s,8,4.46,2.1,2.1,2.1,LIT,"z",45)
                m.jewel(0,0,-14.35,5.16)
            elif name=="healing":
                m.ring(-5.5,5.46,.79)
                for s in (-1,1):
                    b(s*4,5.28,1,2.87,7,3.61,GOLD,"z",-s*45)
                    b(s*3.71,5.81,1,2,6.5,3.76,GEM,"z",-s*45)
                m.jewel(0,6.73,1,3.88,"y")
                b(0,0,-6.34,2.38,7.4,2.1,LIT)
                b(0,0,-6.38,7.4,2.38,2.12,LIT)
            else:
                for i in (-1,0,1):
                    m.jewel(i*3.55,6,1,5.7-abs(i)*2.29,"y")
                m.jewel(0,0,-9.76,4.88)
                m.ring(-9,5.37,.61)
                for i in range(8):
                    a=i*math.pi/4
                    b(5*math.cos(a),5*math.sin(a),-9,1.66,1.66,2.36,LIT,"z",45)
        rel="turret/"+name
        m.save("ironroost:"+rel+("_"+part if part else ""),rel,TINT[name],(25,138,0))
        if part!="shell":
            kit.parts.extend(m.parts)
    kit.box(0,-9.7,0,16.75,1.73,16.75,BRONZE)
    kit.box(0,-11,0,17.5,1.3,17.5,INK)
    kit.save("ironroost_gear:"+rel,rel,TINT[name],(25,137,0))


def familiar(name):
    m=Mesh()
    b=m.box
    b(0,-5.82,0,17,.06,17,"rotor")
    b(0,0,0,5.77,5.77,5.34,STEEL,"z",45)
    b(0,0,2.71,4.1,4.1,.82,ENAMEL,"z",45)
    m.ring(-2.33,3.17,.63)
    b(0,0,-2.77,3.32,3.32,1.83,GEM,"z",45)
    if name=="laser":
        m.ring(0,6.1,.55)
        b(0,0,-3.79,1.62,3.1,.4,INK)
        b(-.48,.75,-4.05,.8,.8,.18,STAR)
        for s in (-1,1):
            b(s*6.2,0,0,2.1,2.1,1.41,LIT,"z",45)
            b(0,6*s,0,1.42,2.51,1.3,GOLD,"z",45)
    elif name=="shield_generator":
        for w,h,z,t in [(8,7,-3,BRONZE),(7,6,-3.55,GOLD),(6,5,-4.1,SIGIL)]:
            b(0,0,z,w,h,.68,t)
            b(0,-1,z+.03,w*.66,w*.66,.65,t,"z",45)
        b(0,0,-4.6,2.3,2.3,.43,STAR,"z",45)
        m.ring(0,4.76,.44,y=4.74,flat=True)
    elif name=="healing":
        b(0,0,-3.87,3.85,1.17,.48,STAR)
        b(0,0,-3.88,1.17,3.85,.49,STAR)
        m.jewel(0,4.06,0,1.91,"y")
        m.ring(0,3.1,.37,GOLD,y=5,flat=True)
    elif name=="mortar":
        m.ring(-4,3,.98,BRONZE)
        m.jewel(0,0,-5,2.42)
        b(0,3,0,6,2.64,4.96,EDGE)
    elif name=="faf_missile":
        for s in (-1,1):
            m.jewel(2.26*s,3.5,1,2.11,"y")
        b(0,0,-3.76,3.41,.76,.34,STAR)
    else:
        for s in (-1,1):
            m.jewel(s*2.61,-1,-4.13,1.69)
            b(5.7*s,1.4,0,1.15,1.24,7.8,GOLD,"y",s*22.5)
    for s in (-1,1):
        b(s*4.05,0,0,2,2.35,2.61,BRONZE,"z",45)
        if name=="mortar":
            b(s*6,0,0,3.62,5,5.5,STEEL,"z",s*22.5)
            b(s*6,0,-2.88,2,2,.62,SIGIL,"z",45)
        elif name=="faf_missile":
            for j in range(3):
                b(s*(5.3+j*1.4),1-j,2+j,1.7,1.36,7.5-j,[GOLD,GEM,LIT][j],"y",s*45)
                b(s*(8.71+j),1-j,6+j,1,1,1,STAR,"z",45)
        else:
            for j in range(3):
                r=[8.5,6.42,4.36][j]
                b(s*(4+r*.34),2.42-j*1.94,0,r,1.52,2.2,
                  [GOLD,GEM,LIT][j] if name!="healing" else [DEEP,GEM,LIT][j],"z",s*45)
            if name=="healing":
                b(6.63*s,2,-1.2,5,.52,.52,SUN,"z",s*45)
    rel="drone/"+name
    m.save("ironroost:"+rel,rel,SPIRIT[name],(16,170,0))


def models():
    put("pack.png",emblem())
    glyphs()
    for name in GUNS:
        for state in ("","empty","reload","raised","sprint","aim"):
            wand(name,state)
    for name in TOOLS+AMMO+["controller"]:
        accessory(name)
    for name in TOWERS:
        tower(name)
    for name in DRONES:
        familiar(name)
    for path in files(REF):
        if path.startswith("assets/minecraft/items/"):
            put(path,(REF/path).read_bytes())
        elif path.startswith(ART+"items/"):
            rel=path.removeprefix(ART+"items/").removesuffix(".json")
            target="ironroost_gear:item/"+rel[5:] if rel.startswith("gear/") else "ironroost:item/"+rel
            put(path,dict(model=dict(type="minecraft:model",model=target)))


# Each pair is the English and Traditional Chinese text for a single ID.
# The final field for weapons and units is the tactical hint.
TEXT = {
"gun-types": """
pistol|Spark Wand|Tap to cast. Headshots deal heavy damage.|Wield a wand in each hand.|quick draws and precise shots
星火短杖|每次點擊射出一枚星火，命中頭部威力更強。|雙手可各持一杖。|迅速換杖、精準點射
revolver|Hexwheel|Each heavy bolt can ricochet off a wall once.|Load one crystal at a time. Can be dual-wielded.|bank shots around corners
六芒輪杖|輪轉蓄力的重彈可在牆面反彈一次。|逐顆填入魔晶，雙手可各持一杖。|借牆反彈、重擊強敵
smg|Gale Wand|A flurry of wind darts scatters at range.|Press F to switch to three-shot bursts.|close-quarters skirmishes
疾風魔杖|風刃連發迅速，距離越遠越分散。|按 F 切換為三連發。|近身遭遇戰
rifle|Arcane Repeater|Switch between a stream of bolts and single casts.|Strong upward recoil. Aim to tighten the spread.|mid-range combat
奧術連發杖|奧術飛彈可在連發與單發間切換。|魔力反衝會抬高杖尖，瞄準可集中彈道。|中距離全方位作戰
marksman-rifle|Starpiercer|Switch between three-shot volleys and single casts.|Each star bolt pierces through two targets.|foes lined up at medium to long range
穿星法杖|可切換三連發或單發術式。|每枚星芒可貫穿兩個目標。|中遠距離排成一線的敵人
shotgun|Earthshatter|Scatter a fan of stone shards with each cast.|Load one cluster at a time. Fire to interrupt.|powerful close-range bursts
碎岩戰杖|每次施法都會扇形射出一片碎岩。|逐簇裝填，開火即可中斷。|近距離爆發
sniper|Celestial Gazer|Each cast gathers starlight anew. The star lens has three zoom levels.|The lens fades after every shot.|distant priority targets
天穹觀星杖|每次施法後重新匯聚星光，星鏡可切換三段倍率。|星芒射出後，星鏡會隨之消散。|擊落遠處的關鍵目標
lmg|Grimoire of Convergence|A long belt of crystals feeds a continuous barrage.|Sustains fire for ages but takes time to reload.|holding lanes against crowds
永動咒典|長串魔晶驅動書頁，自動連續施法。|火力持久，重新裝填耗時較長。|壓制人群與狹道
rocket-launcher|Dragonfire|Launch a single dragon crystal that bursts on impact.|The blast reaches past thin cover and sets foes ablaze.|burning through groups
龍焰巨杖|一次射出一枚龍焰結晶，撞擊時爆炸。|爆風可穿過薄掩體，並點燃敵人。|重創密集敵群
grenade|Hellfire Vial|Right-click to throw. The vial bounces and rolls.|When its seal burns out, hellfire engulfs nearby foes.|driving enemies out of cover
獄火魔瓶|右鍵擲出，魔瓶落地後會彈跳滾動。|封印燃盡時獄火迸發，點燃附近敵人。|逼出躲在掩體後的敵人
flashbang|Dawn Orb|Throw the orb. It bounces before bursting into light.|Exposed foes are blinded, slowed and disoriented.|entering guarded rooms
曙光聖珠|擲出後彈跳數次，再迸發強光。|受強光照射的敵人會失明、緩速並迷失方向。|安全突入房間
cluster-grenade|Fracture Cluster|The thrown cluster bounces before it bursts.|Five smaller charges scatter across the ground.|covering open ground
裂變晶簇|擲出後會彈跳，接著炸裂。|碎裂時向四周撒出五枚小型爆晶。|大範圍封鎖空地
airstrike|Scroll of Judgment|Throw the scroll to brand the ground with a sigil of judgment.|Two waves of falling stars answer it. Keep clear!|calling ruin down on open ground
天罰卷軸|擲出卷軸，在落點烙下天罰印記。|兩波隕星將從天而降，請遠離印記！|以隕星洗禮開闊地形
stim|Elixir of Life|Right-click to heal and hasten recovery.|When wounded, briefly gain regeneration and speed.|emergency healing in battle
生命靈藥|右鍵飲用，立即治療並加快恢復。|受傷時可短暫獲得生命回復與加速。|戰鬥中緊急治療
""",
"ammo-items": """
pistol-round|Glimmer Shard|Powers Spark Wands, Hexwheels and Gale Wands.|One shard per shot.
微光魔晶|供星火短杖、六芒輪杖與疾風魔杖使用。|每次射擊消耗一顆。
rifle-round|Arcane Crystal|Feeds long wands, grimoires, Volley Wheels and Gale Wisps.|The Celestial Gazer consumes four per shot.
奧術魔晶|供奧術連發杖、穿星法杖、永動咒典、千咒法輪塔與疾風使魔使用。|天穹觀星杖每次射擊消耗四顆。
shotgun-shell|Stoneburst Cluster|Splinters inside Earthshatter to form a fan of shards.|One cluster per shot.
碎岩晶簇|裝入碎岩戰杖後，晶簇會裂成一片碎岩。|每次射擊消耗一簇。
light-shell|Burst Rune|Feeds the twin foci of the Twinflare Spire.|One rune per shot.
爆裂符石|為雙星爆裂塔的雙晶核供能。|每次射擊消耗一枚。
heavy-shell|Meteor Rune|Powers Meteor Altars and Cinder Wisps.|One rune per shot.
隕星符石|供隕星祭壇與隕火使魔使用。|每次射擊消耗一枚。
rocket|Dragonfire Crystal|Dragonfire consumes one crystal per shot.|Soulseekers also carry these crystals.
龍焰結晶|龍焰巨杖每次射擊消耗一枚結晶。|逐魂使魔也會使用此結晶。
energy-cell|Pure Mana Core|Powers Frost Spires, Star Eyes and Grove Wisps.|Also sustains Aegis Wisps.
純淨魔力核心|供永霜尖塔、星瞳使魔與森靈使魔使用。|也能為聖盾使魔供能。
infinite-box|Everfull Coffer|In an ammo bay, grants a tower or familiar endless ammo.|Carry it to reload your weapons without spending ammo.
無盡魔匣|置入彈藥槽，法塔或使魔的彈藥便取之不盡。|隨身攜帶時，武器裝填不消耗彈藥。
ammo-bag|Rune Pouch|While you carry it, your weapons reload from within.|Tuck ammo in as into a bundle; right-click draws out a stack.
符文囊|隨身攜帶時，武器直接取用囊中彈藥裝填。|如束口袋般放入彈藥，右鍵取出一組。
ammo-crate|Rune Coffer|While you carry it, your weapons reload from within.|Tuck ammo in as into a bundle; right-click draws out a stack.
符文寶匣|隨身攜帶時，武器直接取用匣中彈藥裝填。|如束口袋般放入彈藥，右鍵取出一組。
""",
"turret-types": """
rapid|Twinflare Spire|Twin foci launch explosive Burst Runes.|Small blasts leave blocks intact.|repelling repeated waves
雙星爆裂塔|雙晶核輪流發射爆裂符石。|小範圍爆炸不會破壞方塊。|抵禦接連湧來的敵群
machine_gun|Volley Wheel|Six revolving foci fire Arcane Crystals.|Rapid casting drains the crystal supply quickly.|cutting down single targets
千咒法輪塔|六根晶柱旋轉發射奧術魔晶。|施法極快，也會迅速耗盡魔晶。|集中火力擊破單一目標
siege|Meteor Altar|Hurls Meteor Runes in an arc for area damage.|Blasts spare blocks by default.|clearing dense groups
隕星祭壇|以弧線拋射隕星符石，造成範圍傷害。|預設爆炸不會破壞方塊。|掃蕩密集敵群
slowness|Frost Spire|A winter hex chills and slows foes.|Prefers targets still moving at full speed.|keeping foes in the line of fire
永霜尖塔|以寒霜咒凍傷敵人，使其移動變慢。|優先鎖定尚未受到緩速的敵人。|將敵人留在火力範圍內
healing|Sanctum of Life|Mends injured allies and pets nearby.|Needs no ammo. Right-click to open the menu.|defending a position
生命聖壇|翠光治療附近受傷的盟友與寵物。|無須彈藥，右鍵可開啟選單。|固守據點
poison-example|Blight Spire|Venomous runes poison foes on contact.|Hits may also knock enemies back.|wearing down tough foes
蝕魂毒塔|毒咒命中時使敵人中毒。|命中時另有機會擊退敵人。|消耗強敵的生命
""",
"drone-types": """
machine_gun|Gale Wisp|Fires a swift stream of Arcane Crystals.|Follows you and turns quickly to track foes.|steady close-range support
疾風使魔|振翅連續射出奧術魔晶。|緊隨主人，迅速轉向追蹤目標。|穩定的近距離支援
laser|Star Eye|A ray of starlight strikes its target instantly.|Higher ranks can knock foes back.|hitting fast targets
星瞳使魔|凝聚星光，瞬間以光束擊中目標。|升至較高等級後可擊退敵人。|精準打擊快速移動的目標
healing|Grove Wisp|Heals you, your allies and your pets.|Tends to the most severely wounded first.|enduring long battles
森靈使魔|以森林之息治療你、盟友與寵物。|優先照護傷勢最重的對象。|長時間作戰
mortar|Cinder Wisp|Lobs Meteor Runes high over distant cover.|Impact blasts can disorient players.|striking behind cover
隕火使魔|從遠處以高角度拋射隕星符石。|落地爆炸時可使玩家迷失方向。|轟擊掩體後的敵人
faf_missile|Soulseeker|Enchants Dragonfire Crystals to pursue a target.|Each crystal bursts on impact, damaging nearby foes.|hunting fast or distant foes
逐魂使魔|為龍焰結晶附上追魂咒，自動追擊目標。|結晶撞擊時爆炸，造成範圍傷害。|追擊高速或遠處的敵人
shield_generator|Aegis Wisp|A golden ward absorbs part of an incoming hit.|The ward needs time to recharge after blocking.|surviving sudden bursts of damage
聖盾使魔|金色結界可吸收單次攻擊的部分傷害。|抵擋後需等待結界重新充能。|抵禦突如其來的爆發傷害
"""
}


def translations():
    result={"en_us":{}, "zh_tw":{}}
    for section, data in TEXT.items():
        lines=data.strip().splitlines()
        for english, chinese in zip(lines[::2],lines[1::2],strict=True):
            key,english=english.split("|",1)
            prefix=f"ironroost.{section}.{key}."
            for code, row in zip(result,(english,chinese)):
                title,*lore=row.split("|")
                check(prefix+"name" not in result[code], key)
                result[code][prefix+"name"]=title
                if section!="ammo-items":
                    lore[-1]=("Good for: §e" if code=="en_us" else "適合：§e")+lore[-1]
                for i,line in enumerate(lore,1):
                    result[code][prefix+f"lore.{i}"]=line
    return {ART+"lang/"+code+".json":data for code,data in result.items()}


def expected_keys():
    # Only the four block-style mappings in the bundled file are needed.
    keys=set()
    section=key=None
    for line in (RES/"lang/en_us.yml").read_text(encoding="utf-8-sig").splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if not line.startswith(" "):
            section=line.partition(":")[0]
            key=None
        elif section in TEXT:
            match=re.fullmatch(r"  ([\w-]+):\s*",line)
            if match:
                key=f"ironroost.{section}.{match[1]}."
                number=0
            elif line.startswith("    name:"):
                keys.add(key+"name")
            elif line.startswith("      - "):
                number+=1
                keys.add(key+"lore."+str(number))
            else:
                check(line.strip()=="lore:",line)
    return keys


RATE=44100
# Fundamental, tail length, instrument. All envelopes and delays in seconds.
VOICES={
    "pistol":(659,.27,"spark"), "revolver":(294,.39,"wheel"),
    "smg":(988,.126,"wind"), "rifle":(494,.19,"bolt"),
    "marksman-rifle":(784,.31,"star"), "sniper":(1175,.91,"star"),
    "lmg":(247,.167,"book"), "shotgun":(147,.55,"stone"),
    "rocket-launcher":(110,.92,"dragon"), "dry":(392,.14,"wood"),
    "mag-out":(587,.32,"out"), "mag-in":(880,.33,"in"),
    "thump":(82,.88,"blast"), "jet":(330,.36,"wind"),
    "beam":(1568,.64,"bell"), "pulse":(523,.53,"chime"),
    "unit-rapid-shoot":(440,.238,"bolt"), "unit-rapid-hit":(175,.32,"blast"),
    "unit-machine_gun-shoot":(740,.128,"spark"),
    "unit-healing-shoot":(659,.55,"chime"), "unit-healing-hit":(880,.71,"chime"),
    "unit-slowness-shoot":(1047,.5,"ice"), "unit-slowness-hit":(1319,.41,"ice"),
    "unit-siege-shoot":(131,.67,"stone"), "unit-siege-hit":(73,.97,"blast"),
    "unit-laser-shoot":(988,.34,"star"), "unit-laser-hit":(523,.33,"bell"),
    "unit-mortar-shoot":(196,.55,"dragon"), "unit-mortar-hit":(98,.82,"blast"),
    "unit-faf_missile-shoot":(370,.68,"wind"), "unit-faf_missile-hit":(123,.69,"stone"),
    "unit-shield_generator-shoot":(392,.79,"ward")
}


def synth(name):
    f,duration,voice=VOICES[name]
    rng=np.random.default_rng(seed(name))
    t=np.arange(round(RATE*duration))/RATE
    mix=np.zeros_like(t)

    def tone(start,end,level,decay,at=0,attack=.002,mod=0):
        u=np.maximum(t-at,0)
        # Integrate an exponential pitch glide, then add a glassy FM transient.
        tau=decay*.32
        phase=math.tau*(end*u+(start-end)*tau*(-np.expm1(-u/tau)))
        phase+=mod*np.sin(math.tau*end*2.03*u)*np.exp(-u/tau)
        mix[:]+=level*np.sin(phase)*np.exp(-u/decay)*np.minimum(u/attack,1)

    def air(width,level,decay,at=0):
        noise=rng.normal(size=len(t))
        smooth=np.convolve(noise,np.ones(width)/math.sqrt(width),"same")
        u=np.maximum(t-at,0)
        mix[:]+=smooth*level*np.exp(-u/decay)*np.minimum(u/.004,1)

    def glass(freq,level,at,tail):
        for ratio,amp in [(1,1),(2.006,.34),(2.71,.19),(4.09,.11)]:
            tone(freq*ratio*1.01,freq*ratio,level*amp,tail/math.sqrt(ratio),at,.003,.3)

    tail=duration*.228
    if voice in ("chime","ward","bell","ice"):
        ratios={"chime":[1,1.25,1.5],"ward":[.5,1,1.5,2],
                "bell":[1,1.5,2],"ice":[1,2.32,1.5,2.71,1.19]}[voice]
        for i,ratio in enumerate(ratios):
            glass(f*ratio,.38/(1+i*.31),duration*.084*i,tail)
        if voice=="ice":
            for _ in range(9):
                air(2,.058,.009,rng.uniform(0,.18))
            tone(2*f,.61*f,.16,.061,mod=1.5)
        elif voice=="ward":
            tone(f/4,f/2,.38,.24,attack=.035,mod=1.1)
        else:
            tone(f*.49,f*.5,.23,tail,attack=.018)
    elif voice in ("stone","blast","dragon"):
        tone(2.25*f,.49*f,.85,tail*.79,mod=1.22)
        air(43,.39,tail)
        air(6,.19,.045)
        if voice=="dragon":
            for k in (1,1.04,1.51,2.01):
                tone(f*k*.62,f*k*1.54,.22,tail,.035,.054,2.3)
            air(9,.17,tail,.07)
        else:
            for j in range(8):
                at=rng.uniform(.006,.17)
                tone(f*rng.uniform(4,15),f*1.41,.154,.032,at,mod=2.2)
                air(12,.075,.018,at)
            glass(f*3,.19,.018,tail*.77)
    elif voice in ("wood","in","out"):
        tone(840,240,.39,.018,mod=1.45)
        air(7,.14,.01)
        if voice=="wood":
            tone(f,.53*f,.3,.032)
        else:
            ascend=voice=="in"
            tone(f*(.44 if ascend else 1.47),f,.22,.082,mod=.66)
            glass(f*(1.5 if ascend else .75),.29,.074,.054)
    elif voice=="wind":
        air(9,.145,tail)
        tone(f*.53,f*1.64,.42,tail,mod=.54)
        tone(f*2,f*.51,.29,tail*.86,.009,mod=1.2)
        glass(f*1.5,.19,duration*.17,tail*.69)
    else:
        tone(2.43*f,.48*f,.54,min(.073,tail),mod=1.26)
        tone(327,85,.47,min(.066,tail),mod=.52)
        glass(f,.28,.009,tail)
        air(4,.081,.024)
        if voice=="star":
            tone(.38*f,2*f,.23,.049,mod=.45)
            glass(f*1.5,.21,.04,tail)
            air(19,.13,.08)
        elif voice=="wheel":
            for j in range(6):
                glass(f*(2+.5*j),.14,.014*j,.043)
        elif voice=="book":
            air(11,.16,.02,.024)
            tone(3*f,1.5*f,.39,.038,.018,mod=2.18)
        else:
            glass(f*(1.5 if voice=="spark" else 2.01),.19,.017,tail*.86)
    # Sparse early reflections, DC rejection and a short tail fade.
    direct=mix.copy()
    for delay,level in [(.023,.18),(.047,-.115),(.079,.09),(.123,.048)]:
        n=round(delay*RATE)
        mix[n:]+=level*direct[:-n]
    mix=np.tanh(mix-mix.mean())
    mix*=np.minimum(t/.001,1)*np.minimum((t[-1]-t)/(.16*duration),1)
    return (.75*mix/np.abs(mix).max()).astype("<f4").tobytes()


def ffmpeg(data,*args):
    return subprocess.run(["ffmpeg","-v","error","-xerror","-nostdin",*args,"pipe:1"],
                          input=data,stdout=subprocess.PIPE,check=True).stdout


def audio():
    for name in VOICES:
        stream=ffmpeg(synth(name),"-f","f32le","-ar",str(RATE),"-ac","1","-i","pipe:0",
                      "-map_metadata","-1","-c:a","libvorbis","-q:a","5","-fflags","+bitexact",
                      "-serial_offset",str(seed(name)%1000000),"-f","ogg")
        put(ART+"sounds/"+name+".ogg",stream)
    # Keep all public event IDs and underlying sample bindings. Fresh mix and variations.
    events={}
    for key,binding in reference(ART+"sounds.json").items():
        entry=binding["sounds"][0]
        sample=entry["name"]
        volume=entry["volume"]*.92
        pitch={"feedback.hit":1.31,"feedback.headshot":1.22,"feedback.kill":1.08,
               "mechanism.equip":.85,"mechanism.open":.76,"mechanism.close":.77,
               "gun.cluster-grenade.explode":1.28,"gun.airstrike.explode":.8,
               "gun.rocket-launcher.explode":.89}.get(key,1)
        variants=(.969,1,1.036) if key.endswith((".hit",".shoot",".explode")) else (1,)
        events[key]=dict(sounds=[dict(type="file",name=sample,volume=round(volume,3),
                                      pitch=round(pitch*v,3)) for v in variants])
    put(ART+"sounds.json",events)


def inventory():
    paths=sorted(set(FILES)|{"index.txt","CREDITS.md"})
    put("index.txt","\n".join(paths)+"\n")
    lines=["# Ironroost-Arsenal / Arcane Epoch (arcane)","", "License: "+CREDIT, "",
           "The artwork, models, bilingual text and synthesized audio were created for this edition.",
           "Item routing and display anchors follow the Ironroost-Arsenal laser edition. No external media.",
           "", "## Third-party files", "", "None.", "", "## Asset inventory", "",
           "| Relative path | Origin |","| --- | --- |"]
    for path in paths:
        origin="arcane.py / original pixel art"
        if path.startswith("assets/minecraft/items/"):
            origin="Ironroost-Arsenal / unchanged item selector from resourcepack-laser"
        elif "/items/" in path:
            origin="arcane.py / Ironroost-Arsenal item binding"
        elif "/models/" in path:
            origin="arcane.py / original geometry with Ironroost-Arsenal display anchors"
        elif path in LANG:
            origin="arcane.py / original game text"
        elif path.endswith(".ogg"):
            origin="arcane.py / synthesized mono Vorbis"
        elif path.endswith("sounds.json"):
            origin="arcane.py / Ironroost-Arsenal sound events and Arcane mix"
        elif path.endswith(".mcmeta"):
            origin="arcane.py / spell circle animation"
        elif path in ("CREDITS.md","index.txt"):
            origin="arcane.py / pack inventory"
        lines.append("| "+chr(96)+path+chr(96)+" | "+origin+" |")
    put("CREDITS.md","\n".join(lines)+"\n")


def unique_pairs(pairs):
    data=dict(pairs)
    check(len(data)==len(pairs),"Duplicate JSON key")
    return data


def verify(data):
    expected=files(REF)|LANG
    check(set(data)==expected,("Path mismatch",set(data)^expected))
    check(data["index.txt"].decode().splitlines()==sorted(expected),"index.txt")
    credits=data["CREDITS.md"].decode()
    rows=[s.split(chr(96))[1] for s in credits.splitlines() if s.startswith("| "+chr(96))]
    check(rows==sorted(expected) and CREDIT in credits and "GPL" not in credits,"CREDITS.md")
    keys=expected_keys()
    routes=set()
    textures=set()
    sounds=set()
    media=set()
    translations_by_path=translations()
    documents={path:json.loads(buf.decode("utf-8"),object_pairs_hook=unique_pairs)
               for path,buf in data.items() if path.endswith((".json",".mcmeta"))}

    def check_refs(node):
        if isinstance(node,list):
            for child in node:
                check_refs(child)
        elif isinstance(node,dict):
            for key,value in node.items():
                if key=="model" and isinstance(value,str) and value.startswith(("ironroost:","ironroost_gear:")):
                    ns,rel=value.split(":")
                    dest=f"assets/{ns}/models/{rel}.json"
                    check(dest in documents,dest)
                    routes.add(dest)
                else:
                    check_refs(value)

    for path,buf in data.items():
        check(bool(buf),path)
        if path.endswith((".png",".ogg")):
            check(buf!=(REF/path).read_bytes(),("Media matches laser",path))
            digest=hashlib.sha256(buf).digest()
            check(digest not in media,("Repeated media",path))
            media.add(digest)
        if path.endswith(".png"):
            with Image.open(io.BytesIO(buf)) as im:
                check(im.format=="PNG",path)
                im.verify()
            with Image.open(io.BytesIO(buf)) as im:
                im.load()
                size=(192,192) if path=="pack.png" else (256,256) if "/turret/" in path else (32,32)
                if path.endswith("/rotor.png"):
                    frame=documents[path+".mcmeta"]["animation"]
                    size=(frame["width"],frame["height"]*8)
                    check(frame["frametime"]>0 and im.mode=="RGBA",path)
                    frames=[im.crop((0,i*32,32,(i+1)*32)) for i in range(8)]
                    check(all(f.getbbox() for f in frames) and len({f.tobytes() for f in frames})==8,path)
                check(im.size==size and im.getbbox() and len(im.getcolors(1000000))>2,path)
        elif path.endswith(".ogg"):
            pos=buf.find(b"\x01vorbis")
            check(buf[:4]==b"OggS" and 27<=pos<256 and buf[pos+11]==1,path)
            check(int.from_bytes(buf[pos+12:pos+16],"little")==RATE,path)
            pcm=np.frombuffer(ffmpeg(buf,"-i","pipe:0","-f","f32le"),"<f4")
            duration=VOICES[Path(path).stem][1]
            check(abs(len(pcm)/RATE-duration)<.04 and np.isfinite(pcm).all(),path)
            check(.01<pcm.std()<.39 and .15<np.abs(pcm).max()<.99,path)
        elif path in LANG:
            values=documents[path]
            check(set(values)==keys,(path,set(values)^keys))
            check(values==translations_by_path[path],path)
            for key,line in values.items():
                check(isinstance(line,str) and line.strip() and not re.search(r"[<>\r\n]|§(?![0-9a-f])",line),key)
        elif "/items/" in path:
            check(documents[path]==reference(path),path)
            if path.startswith("assets/minecraft/"):
                check(buf==(REF/path).read_bytes(),path)
            check_refs(documents[path])
        elif "/models/" in path:
            obj=documents[path]
            check(obj["elements"] and obj.get("credit")==CREDIT,path)
            refs=obj["textures"]
            for ref in refs.values():
                ns,rel=ref.split(":")
                tex=f"assets/{ns}/textures/{rel}.png"
                check(tex in data,(path,tex))
                textures.add(tex)
            for element in obj["elements"]:
                check(all(-16<=a<b<=32 for a,b in zip(element["from"],element["to"],strict=True)),path)
                if "rotation" in element:
                    rot=element["rotation"]
                    check(rot["axis"] in "xyz" and rot["angle"] in (-45,-22.5,0,22.5,45),path)
                check(0<=element.get("light_emission",0)<=15 and element["faces"],path)
                for face in element["faces"].values():
                    u,v,r,b=face["uv"]
                    check(face["texture"][1:] in refs and 0<=u<r<=16 and 0<=v<b<=16,path)
            display=obj["display"]
            original=reference(path)["display"]
            check(display.keys()==original.keys() and all(display[k]==v for k,v in original.items() if k!="gui"),path)
            gui=display["gui"]
            check(0<min(gui["scale"])<=max(gui["scale"])<=4,path)
            check(gui==json.loads(json.dumps(fit(obj["elements"],gui["rotation"]))),path)
    check(textures=={p for p in data if p.endswith(".png") and p!="pack.png"},"Unreferenced sheet")
    check(routes=={p for p in data if "/models/" in p and "/gun/" not in p},"Unit and gear references")
    events=documents[ART+"sounds.json"]
    bindings=reference(ART+"sounds.json")
    check(events.keys()==bindings.keys(),"Event ID mismatch")
    for key,event in events.items():
        entries=event["sounds"]
        check({e["name"] for e in entries}=={e["name"] for e in bindings[key]["sounds"]},key)
        for entry in entries:
            check(entry["type"]=="file" and 0<entry["volume"]<=1 and .5<=entry["pitch"]<=2,key)
            sound=ART+"sounds/"+entry["name"].split(":")[1]+".ogg"
            check(sound in data,sound)
            sounds.add(sound)
    check(sounds=={p for p in data if p.endswith(".ogg")},"Unreferenced audio")
    print(f"Verified {len(data)} files: {len(documents)} JSON/metadata, {len(textures)+1} PNG, "
          f"{len(sounds)} mono Ogg Vorbis, {len(events)} sound events, 2 manifests. "
          f"{len(keys)} translation keys per locale, {len(routes)} unit/gear models.")


def read_pack():
    return {p:without_menus(p,(OUT/p).read_bytes()) for p in files(OUT)}


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--verify",action="store_true",help="only check existing files")
    args=parser.parse_args()
    if args.verify:
        verify(read_pack())
        return
    models()
    for path,values in translations().items():
        put(path,values)
    audio()
    inventory()
    verify(FILES)
    # Never overwrite a file or follow an output link to another edition.
    for rel,buf in FILES.items():
        dest=OUT/rel
        check(dest.resolve()==dest and OUT in dest.parents,dest)
        check(not dest.exists() or without_menus(rel,dest.read_bytes())==buf,("Existing file differs",dest))
    check(not files(OUT)-FILES.keys(),"Unexpected file in output directory")
    for rel,buf in sorted(FILES.items(),key=lambda pair:pair[0]=="index.txt"):
        dest=OUT/rel
        if not dest.exists():
            dest.parent.mkdir(parents=True,exist_ok=True)
            with dest.open("xb") as stream:
                stream.write(buf)
    actual=read_pack()
    check(actual==FILES,"Read-back differs")
    verify(actual)


if __name__=="__main__":
    main()

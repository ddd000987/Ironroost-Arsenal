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
CREDIT = "Original work made for Ironroost"
GUNS = "pistol revolver smg rifle marksman-rifle shotgun sniper lmg rocket-launcher".split()
TOOLS = "grenade flashbang cluster-grenade airstrike stim".split()
AMMO = "pistol-round rifle-round shotgun-shell light-shell heavy-shell rocket energy-cell infinite-box".split()
TOWERS = "rapid machine_gun siege slowness healing".split()
DRONES = "machine_gun laser healing mortar faf_missile shield_generator".split()
FILES = {}


def check(ok, detail):
    if not ok:
        raise ValueError(detail)


def files(root):
    return {p.relative_to(root).as_posix() for p in root.rglob("*") if p.is_file()}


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
    "c46aff 7964ff ff9b3b ff7040 ff3926 ff5627 4df2ff c969ff").split(), strict=True))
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
        b(.93*s,0,(z-1)/2,.26,.38,-z-1,BRONZE)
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
                b(s*(2+j*.7),.6-j*.7,z+3+j*.74,.55,.8,5.9-j,GOLD if j==0 else GEM,"y",s*45)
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
        m.ring(z-7,2.34,.19,LIT,y=2.55)
        for s in (-1,1):
            b(s*2,2.55,z-7,1.1,.21,.25,STAR)
    path = "gun/"+name+("_"+state if state else "")
    m.save("ironroost:"+path,"gun/"+name,COLORS[name],(23,111,-24))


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
    elif name in ("light-shell","heavy-shell"):
        r=4.6 if name=="heavy-shell" else 3.3
        b(0,0,0,r,r,r,STEEL,"z",45)
        b(0,0,-r*.51,.73*r,.73*r,.34,GOLD,"z",45)
        b(0,0,-r*.55,.62*r,.62*r,.39,SIGIL,"z",45)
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
    m.save("ironroost:"+rel,rel,SPIRIT[name],(16,160,0))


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


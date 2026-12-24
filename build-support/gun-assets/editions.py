"""Author Ironroost-Arsenal's two asset sets. Python 3.11+, Pillow, numpy and ffmpeg (libvorbis).
Run from any folder. Does not rewrite the protected player head definition.
All geometry, pixel art and waveforms are constructed here without input media.
"""
from pathlib import Path
from PIL import Image, ImageDraw
import json
import math
from itertools import product
import random
from synthesis import soundbank

RES = Path(__file__).resolve().parents[2] / "src/main/resources"
GUNS = "pistol revolver smg rifle shotgun lmg marksman-rifle sniper rocket-launcher".split()
TOOLS = "grenade cluster-grenade flashbang airstrike stim".split()
TOWERS = "rapid machine_gun siege healing slowness".split()
DRONES = "machine_gun laser healing faf_missile mortar shield_generator".split()
AMMO = "pistol-round rifle-round shotgun-shell light-shell heavy-shell rocket energy-cell infinite-box ammo-bag ammo-crate".split()
ACCENTS = dict(zip(GUNS + TOOLS, "3dfaff ff764b 77ff94 35d7ff f76aff ffbc42 4affce b882ff ff547d ff683d ffb93a ffef88 ff4674 5affaf".split()))
ACCENTS.update(zip(AMMO, "3dfaff 35adff f76aff ffba3d ff6339 ff547d 62ffbb c175ff 45ffd0 ffd23d".split()))
ACCENTS.update(zip(TOWERS + DRONES, "ffb33b ff7044 ff414e 4cffaf 52a4ff ff7044 00f6fb 4cffaf ffad32 e678ff 5c99ff".split()))
DARK, RUBBER, STEEL, EDGE, BODY, PLATE, TRIM, LIGHT, SIGNAL, WHITE, RED, BRASS, SCREEN, GLOW, VENT, BOLT = range(16)
CREDIT = "Original Ironroost-Arsenal artwork / see CREDITS.md"


def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes((json.dumps(obj, separators=(",", ":")) + "\n").encode())


def png(path, img):
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, optimize=True)


def rgb(s):
    return tuple(bytes.fromhex(s))


def atlas(item, size):
    accent = ACCENTS.get(item, "38ffed")
    if laser:
        colors = "090c23 171e42 304372 7085bd 94b4d8 d9f5ff 5967ab f8ffff".split()
    else:
        paint = ["605f48 908965", "735944 b08d63", "44554b 79836a", "4b5961 84949a"]
        # The carriers pick their own cloth and paint and leave everybody else's place in the list alone.
        scheme = {"ammo-bag": 1, "ammo-crate": 0}.get(item)
        if scheme is None:
            scheme = (GUNS + TOOLS + TOWERS + DRONES + AMMO[:8] + ["controller"]).index(item) % 4
        colors = ("11161a 24292c 414c52 8d9ba0 " + paint[scheme] + " 363b34 bcc8bc").split()
        if item in GUNS or item == "controller":
            accent = "ffa339"
    colors += [accent] + "ebf9ff d33b32 e9af55 083145".split() + [accent, "192231", "a0a9ad"]
    im = Image.new("RGB", (size, size))
    rng = random.Random(item)
    step = size // 4
    for k, color in enumerate(colors):
        for y in range(step):
            for x in range(step):
                u, v = x * 16 // step, y * 16 // step
                d = rng.randrange(-4, 5) if laser else rng.randrange(-10, 11)
                if k in (BODY, PLATE) and not laser:
                    d += (int(math.sin(u//3 * 7 + v//3 * 13)*14))
                if k in (VENT, SCREEN):
                    d += 27 if v % 4 < 2 else -12
                if k in (SIGNAL, GLOW):
                    d += (118 if k == GLOW else 35) * (1 - abs(v-7.5)/8)
                elif v < 2 or u == 0:
                    d += 21
                elif v >= 14 or u == 15:
                    d -= 21
                if k == BOLT and 5 <= v <= 10:
                    d -= 98
                im.putpixel(((k%4)*step+x, (k//4)*step+y), tuple(max(0,min(255,int(c+d))) for c in rgb(color)))
    return im


def badge():
    # 32 px shield, swept wings and a split visor. The shape reads at list size.
    im = Image.new("RGB", (32,32), "#090e1a" if laser else "#151914")
    draw = ImageDraw.Draw(im)
    a,b,c,d = ("#16f4ff","#ecfeff","#6d62ff","#14204d") if laser else ("#ffa928","#f5e4bd","#8b916f","#363c2f")
    for y in range(32):
        draw.line((0,y,31,y), fill=tuple(int(n*(.68+.28*math.cos((y-13)/10))) for n in rgb(d[1:])))
    for x in range(1,31,4):
        draw.point((x,1),c)
        draw.point((31-x,30),c)
    if laser:
        draw.polygon([(16,2),(28,15),(16,29),(3,15)],fill="#0c112b",outline=c)
        draw.line([(6,10),(16,2),(25,10)],fill=a)
    else:
        draw.polygon([(5,6),(16,3),(26,6),(25,21),(16,29),(6,21)],fill="#151916",outline=c)
    for flip in (False, True):
        def poly(points, color):
            draw.polygon([(31-x if flip else x,y) for x,y in points],fill=color)
        poly([(1,8),(12,10),(15,14),(15,18),(4,12)],b)
        poly([(4,14),(11,17),(13,21),(7,18)],c)
        poly([(9,20),(15,23),(15,26)],a)
        poly([(12,8),(15,6),(15,12)], a)
        poly([(11,14),(15,16),(15,21),(13,17)],a)
    draw.rectangle((14,14,17,15),fill="#0b1021")
    return im


def transform(rotation=(0,0,0), at=(0,0,0), scale=1):
    return dict(rotation=rotation, translation=at, scale=[scale]*3)


def model_ref(path):
    return dict(type="minecraft:model", model=path)


class Mesh:
    # Coordinates relative to the item pivot. Negative Z faces the target.
    def __init__(self):
        self.parts = []

    def box(self, x,y,z, w,h,l, color, axis=None, angle=0, skin="skin"):
        center = [x+8,y+8,z+8]
        dims = [w,h,l]
        def corner(sign):
            return [round(a+sign*b/2,4) for a,b in zip(center,dims)]
        lo,hi = corner(-1),corner(1)
        assert min(lo) >= -16 and max(hi) <= 32 and min(dims)>0, (lo, hi)
        u,v = 4*(color%4),4*(color//4)
        faces = {side:dict(uv=[u,v,u+4,v+4],texture="#"+skin) for side in ("up","down","north","south","east","west")}
        if skin=="rotor":
            faces={side:dict(uv=[0,0,16,16],texture="#rotor") for side in ("up","down")}
        element = {"from":lo,"to":hi,"faces":faces}
        if axis:
            element["rotation"] = dict(origin=[round(v,4) for v in center],axis=axis,angle=angle)
        if laser and color in (SIGNAL, GLOW):
            element.update(light_emission=12,shade=False)
        self.parts.append(element)

    def halo(self,z,r,t,color,tilt=False,y=0):
        # Ring of eight bars with an open centre. Each side has its own pivot.
        for i in range(8):
            theta=i*math.pi/4
            x,h = r*math.sin(theta), y+r*math.cos(theta)
            paint = GLOW if tilt and i%2 == 0 else color
            if i%4 == 2:
                self.box(x,h,z,t,r*.85,t*1.35,paint)
            else:
                self.box(x,h,z,r*.85,t,t*1.35,paint,"z",[0,-45,0,45][i%4])

    def fit(self, pose):
        # Project all eight corners after local rotations. Keep a small margin on every side.
        def turn(point, axis, degrees):
            a=math.radians(degrees)
            i,j=(axis+1)%3,(axis+2)%3
            point[i],point[j]=(point[i]*math.cos(a)-point[j]*math.sin(a),
                                point[i]*math.sin(a)+point[j]*math.cos(a))
        points=[]
        for e in self.parts:
            for corner in product(*zip(e["from"],e["to"])):
                pt=[x-8 for x in corner]
                if "rotation" in e:
                    rot=e["rotation"]
                    center=[x-8 for x in rot["origin"]]
                    pt=[x-c for x,c in zip(pt,center)]
                    turn(pt,"xyz".index(rot["axis"]),rot["angle"])
                    pt=[x+c for x,c in zip(pt,center)]
                for axis in (2,1,0):
                    turn(pt,axis,pose["rotation"][axis])
                points.append(pt[:2])
        bounds=[(min(a),max(a)) for a in zip(*points)]
        scale=round(14.45/max(b-a for a,b in bounds),4)
        pose.update(scale=[scale]*3,translation=[round(-(a+b)*scale/2,4) for a,b in bounds]+[0])

    def save(self, group, name, display, sheet=None, rotor=False):
        self.fit(display["gui"])
        ns = "ironroost_gear" if group in ("kit","ammo") else "ironroost"
        path = ("turret/" if group=="kit" and name!="controller" else "" if group=="kit" else group+"/")
        sheet = sheet or name
        tex = ns+":item/"+path+sheet
        textures = dict(skin=tex,particle=tex)
        if rotor:
            textures["rotor"]="ironroost:item/drone/rotor"
        base = root/"assets"/ns
        write(base/("models/item/"+path+name+".json"),dict(credit=CREDIT,textures=textures,display=display,elements=self.parts))
        png(base/("textures/item/"+path+sheet+".png"),atlas(sheet,256 if path=="turret/" else 32))
        if group in ("kit","ammo","drone"):
            key = ("" if group=="drone" else "gear/")+path+name
            write(root/("assets/ironroost/items/"+key+".json"),dict(model=model_ref(ns+":item/"+path+name)))


def hand_pose(size, state="", tool=False):
    first = {"aim":((0,0,0),(-8.96,4.8,-1)), "raised":((0,0,0),(-1,2.2,-1.8)),
             "empty":((10,0,2),(-1,2,-1)), "reload":((8,28,32),(-2,2,-1)),
             "sprint":((16,40,-12),(-1,1,-2))}.get(state, ((0,0,0),(-1,2.2,-1.8)))
    third = {"aim":76,"raised":0,"sprint":48,"reload":95,"empty":57}.get(state,68)
    views = dict(gui=transform((18,108 if not tool else 146,0),(0,.35,0),size),
                 fixed=transform((0,90,0),scale=size),ground=transform(at=(0,2,0),scale=.4))
    for hand in ("righthand","lefthand"):
        views["firstperson_"+hand]=transform(*first,.68 if not tool else .58)
        views["thirdperson_"+hand]=transform((third,0,0),(0,2.8,-.7),.54)
    if state=="raised":
        # Counter the outstretched arm's yaw in the two-handed pose.
        for hand in ("righthand","lefthand"):
            views["thirdperson_"+hand]=transform((4,-34.38,0),(1.6,1.6,-2.6),.54)
    return views


def field(m, name, n):
    b=m.box
    sidearm=n<2
    reach=[7,9,10,14,13,15,16,18,13][n]
    if n==8:
        for z,l,w,k in [(0,23,3.8,BODY),(11,3,5,STEEL),(12.6,.4,4,RUBBER),(-11,2,4.6,STEEL),(-12.3,.6,3.7,DARK),
                          (6,5,4.1,RUBBER),(1,1,4.25,BRASS),(-7,1,4.25,BRASS),(-4,3,4.1,PLATE)]:
            b(0,1,z,w,w,l,k)
        b(0,-2.4,2,1.6,4,2,RUBBER,"x",-22.5)
        b(-2.6,2,-2,1.3,2,5,STEEL)
        b(-2.6,2,.58,.9,1.3,.25,SIGNAL)
        b(0,3.3,-5,1,.8,6,EDGE)
        return .52
    # Receiver, selector, trigger guard and grip.
    b(0,1,0,2.15,2.5,7,STEEL)
    b(0,1.9,0,2.25,.78,7.3,PLATE if sidearm else BODY)
    b(0,-2.4,2.35,1.7,5.25,2.25,RUBBER,"x",-22.5)
    b(0,-4.83,3.4,1.85,.67,2.45,STEEL,"x",-22.5)
    b(0,-1.9,.15,.6,.35,2.9,STEEL)
    b(0,-.9,-1.25,.6,2,.26,STEEL)
    b(0,-.65,.1,.4,1,.37,DARK,"x",22.5)
    for s in (-1,1):
        b(1.11*s,.8,1.75,.2,.58,1.14,BOLT)
        b(1.16*s,1.4,2,.15,.32,.45,RED)
        b(1.11*s,1.2,-1,.2,.65,2.7,DARK)
        b(1.22*s,1.25,-1.5,.12,.36,1,EDGE)
    if sidearm:
        b(0,1.16,-4.4,1.58,1.62,3.5 if n==0 else 6,STEEL)
        if n==0:
            b(0,1.65,-1,2.32,1.56,10.1,EDGE)
            for j in range(5):
                b(0,1.62,1.3+j*.49,2.36,1.2,.22,STEEL,"x",22.5)
            b(0,.12,-4,1.8,1,2.8,DARK)
            b(0,.12,-5.44,.65,.6,.2,SIGNAL)
        else:
            b(0,1,0,3.27,3.27,3.65,EDGE)
            b(0,1,0,3.13,3.13,3.7,STEEL,"z",45)
            for s in (-1,1):
                b(1.65*s,1,0,.24,.72,2.4,DARK)
            b(0,2.25,-4.6,1.2,.6,5,EDGE)
            b(0,2.45,3.6,.75,1.6,.8,RUBBER,"x",45)
        b(0,2.62,-5.3,.45,.55,.8,SIGNAL)
        b(0,2.62,3,1.6,.55,.55,DARK)
    else:
        end=[0,0,9,13,12,13,14,15][n]
        b(0,1,end/2+1,1.3,1.5,end-2,STEEL)
        if n!=2:
            b(0,1.22,end-3.05,2.23,2.22,5.9,BODY)
            b(0,2.4,end-3,1.95,.44,4.9,PLATE)
            b(0,-.45,end-2,1.4,1.2,4.5,BODY,"x",-22.5)
        b(0,.15,end,2.25,4.45,.85,RUBBER)
        fore=reach*.53
        b(0,1,-fore/2-1.6,2.1,2.12,fore+1,PLATE if n!=4 else STEEL)
        for j in range(3,int(fore+1)):
            b(0,1.25,-j,2.22,.74,.61,VENT)
        b(0,2.2,-fore*.42,1.6,.52,fore+6,RUBBER)
        for j in range(-3,int(fore+2)):
            b(0,2.52,-j,1.88,.25,.62,STEEL)
        if n==4:
            b(0,-.49,-7,1.14,1.12,10,RUBBER)
            b(0,-.66,-6,2.28,1.58,5,BODY)
            for j in range(6):
                b(0,-.7,-4.25-j*.68,2.4,1.45,.26,PLATE)
            for j in range(4):
                b(-1.2,.75,.3+j*.69,.48,1.85,.54,RED)
                b(-1.2,1.55,.3+j*.69,.52,.4,.58,BRASS)
        elif n==5:
            b(0,-2.9,-2.7,4.7,5.8,4.8,BODY)
            b(0,-5.44,-2.7,4.9,.9,5,RUBBER)
            b(0,-2.2,-2.7,4.82,.8,4.9,PLATE)
            for j in range(5):
                b(1.4+j*.4,.42-j*.36,-2,.56,.6,2,BRASS)
            for s in (-1,1):
                b(.92*s,-1.1,-9,.48,4.8,.62,STEEL,"z",22.5*s)
        else:
            h={2:5.7,3:5.1,6:3.75,7:2.9}[n]
            w=1.55 if n==2 else 2.62
            b(0,-h/2,-2.86,1.7,h+.6,w,STEEL,"x",22.5 if n==3 else 0)
            b(0,-h+.24,-3.72 if n==3 else -2.86,1.9,.73,w+.25,RUBBER)
            b(0,-1.3,-2.6,1.83,.66,w+.15,BODY)
        if n in (6,7):
            length=8 if n==7 else 6
            b(0,3.72,.25,1.7,1.74,length+1,RUBBER)
            for z in (-length/2,length/2):
                b(0,3.7,z,2.35,2.32,1.6,STEEL)
                b(0,3.7,z+(.87 if z>0 else -.87),1.67,1.6,.24,SCREEN)
            b(0,4.85,0,1.2,.85,1.1,EDGE)
            b(1.96,.75,2.9,2.1,.48,.55,EDGE)
            b(3,.75,2.9,.92,.92,.92,RUBBER)
        elif n!=4:
            b(0,2.97,.25,1.88,.6,2,RUBBER)
            for s in (-1,1):
                b(s*.8,3.6,.5,.31,1.46,1.25,STEEL)
            b(0,4.24,.5,1.8,.34,1.25,STEEL)
            b(0,3.57,.5,.24,.24,.25,SIGNAL)
    b(0,1.24,-(reach+3)/2,1.19,1.19,reach-3,STEEL)
    b(0,1.24,-reach+1,1.61,1.61,2.4,RUBBER)
    b(0,1.24,-reach-.26,.94,.94,.24,DARK)
    if not sidearm:
        b(0,1.24,-reach+2,1.68,1.68,.42,EDGE)
    return [1.04,.91,.73,.526,.568,.508,.47,.43][n]

def prism(m,n):
    # Levitating optical arrays. No stock, magazine, trigger, barrel or sights.
    b=m.box
    r=[2.6,3.6,2.7,3.4,4,3.6,3,3.35,4.6][n]
    length=[7,6,9,12,8,11,14,16,10][n]
    b(0,0,1,r*1.26,r*1.26,r*1.26,GLOW,"z",45)
    m.halo(1,r,1.1,PLATE,True)
    m.halo(2.35,r*.87,.45,SIGNAL)
    for s in (-1,1):
        b(s*r,0,2.3,1.25,2.65,4,STEEL)
        b(s*(r+.62),0,2.3,.24,.83,3,SIGNAL)
    if n in (1,4,8):
        # Petal fan, triad, supernova
        m.halo(-length*.63,r+.83,1.26,PLATE,True)
        for s in (-1,1):
            for k in (-1,1):
                b(s*r*.76,k*r*.8,-2,1.5,1.5,length,TRIM,"z",45)
                b(s*r*.76,k*r*.8,-length/2-2.36,.94,.94,.92,GLOW,"z",45)
        if n==1:
            m.halo(-1,r+1.45,.52,SIGNAL)
        elif n==4:
            for s in (-1,1):
                b(0,s*(r+1.1),-1,1.6,5,1.65,PLATE,"x",-45*s)
        else:
            m.halo(-length,r*.8,.8,SIGNAL)
            m.halo(5,r+1,1,PLATE,True)
    else:
        for s in (-1,1):
            y=(r-.34)*s
            b(0,y,-length/2+1,1.9,1.2,length-1,PLATE)
            b(0,y,-length+.5,1.45,.9,2.5,SIGNAL)
            b(0,y*.78,-length*.5,.72,.45,length-2,GLOW)
            b(0,y*.78,4,1.76,1.26,5.2,BODY,"x",22.5*s)
            if n in (3,5,7):
                b(0,y*.71,7,1.06,.78,3.6,SIGNAL)
        if n==0:
            m.halo(-3,1.63,.53,SIGNAL)
        if n==2:
            for z in (-2,-4,-6):
                b(0,0,z,2,2,1.3,SIGNAL,"z",45)
        if n==3:
            m.halo(-7,r+.7,.7,STEEL,True)
        if n==5:
            for z in (-2,-5,-8):
                m.halo(z,r+1.1,.9,PLATE,True)
        if n in (6,7):
            for z in (-5,-length+3):
                m.halo(z,r*.56,.7,SIGNAL)
            if n==7:
                m.halo(-8,r+1.45,.62,BODY,True)
                b(0,0,-14,.6,.6,7,GLOW)
    b(0,0,-length*.38,.59,.59,length*.7,SIGNAL,"z",45)
    return [.94,.87,.85,.68,.82,.67,.65,.55,.65][n]


def utility(m,n):
    b=m.box
    if laser:
        b(0,0,0,4.5,4.5,4.5,GLOW,"z",45)
        m.halo(0,4.6,1.2,PLATE,True)
        for s in (-1,1):
            if n==0:
                m.halo(s*2.6,3,.55,TRIM)
            elif n==1:
                b(s*5,3*s,0,2.8,2.8,2.8,SIGNAL,"z",45)
                b(-s*5,3*s,0,2,2,2,STEEL,"z",45)
            elif n==2:
                b(0,s*4,0,1,5,1,WHITE)
                b(s*4,0,0,5,1,1,WHITE)
            elif n==3:
                b(s*3,3,0,1,8,2,PLATE,"z",-s*45)
                b(0,-5*s,0,2.5,2.5,1.4,SIGNAL,"z",45)
            else:
                b(0,0,s*3.1,5,1.6,.86,SIGNAL)
                b(0,0,s*3.1,1.6,5,.86,SIGNAL)
        return
    if n==4:
        b(0,0,0,3.5,7,3.5,WHITE)
        b(0,.7,0,3.7,3.25,3.7,SCREEN)
        b(0,.8,0,3.81,2.5,3.81,SIGNAL)
        b(0,4,0,4.75,1.07,4.75,STEEL)
        b(0,5.4,0,1.6,2,1.6,EDGE)
        b(0,6.3,0,3.5,.61,3.5,SIGNAL)
        b(0,-4,0,2.75,1.55,2.75,STEEL)
        b(0,-5.5,0,.55,2,.55,EDGE)
    elif n==3:
        b(0,-1,0,6.4,9.2,4,STEEL)
        b(0,.7,0,6.68,3.6,4.3,SCREEN)
        b(0,.7,0,5.4,.5,4.6,RED)
        b(-2.1,4.95,0,.77,5.6,.77,DARK)
        b(1.45,4.25,0,1.75,1.5,1.75,RED)
        for x in (-1.55,0,1.55):
            b(x,-2.4,0,1,1,4.4,EDGE)
        b(0,-4.4,0,4.7,.7,4.2,VENT)
    else:
        w=[6,7,4.6][n]
        b(0,-1,0,w,7,w,[BODY,STEEL,EDGE][n])
        for y in (-4.4,2.35):
            b(0,y,0,w+.5,.94,w+.5,RUBBER)
        b(0,1.4,0,w+.1,.72,w+.1,BRASS if n==0 else RED if n==1 else LIGHT)
        b(0,3.64,0,3,2,3,STEEL)
        b(.5,4.81,0,6,.72,2,EDGE)
        b(w/2+.79,1.48,0,.67,7,1.88,EDGE,"z",22.5)
        for j in range(-1,2):
            for k in range(4 if n!=1 else 3):
                x=(k-(1.5 if n!=1 else 1))*w*.23
                b(x,-1.53+j*1.58,0,w*.19,1.24,w+.32,[PLATE,BODY,DARK][n])
                b(0,-1.53+j*1.58,x,w+.32,1.24,w*.19,[PLATE,BODY,DARK][n])


def pouch(m):
    """A soft drawstring pouch with its ammunition standing out of the open neck."""
    b=m.box
    cloth,fold,cord=(STEEL,BODY,SIGNAL) if laser else (BODY,PLATE,LIGHT)
    for y,w,h,d in [(-6,7.6,1,4.6),(-4.4,10,2.2,6),(-1.9,11,2.8,6.6),(.4,9.8,1.8,5.8),(1.9,8,1.2,4.8)]:
        b(0,y,0,w,h,d,cloth)
        b(0,y,0,d*.78,h*.94,d*.78,cloth,"y",45)
    # Drawstring, knot, hanging ends and the gathered rim.
    b(0,2.9,0,8.4,.9,5.2,cord)
    for x in (-3.6,-1.2,1.2,3.6):
        for z in (-2.7,2.7):
            b(x,4.1 if abs(x)>2 else 3.8,z,2.1,1.5,.8,fold,"z",-22.5 if x>0 else 22.5)
    for x in (-4.4,4.4):
        b(x,3.9,0,.8,1.5,4.8,fold)
    b(0,2.7,-3.2,1.6,1.4,.8,cord)
    for s in (-1,1):
        b(s*1.25,1,-3.75,.7,3,.45,cord,"z",s*22.5)
        b(s*5,-3.6,0,.8,3.6,4.6,fold,"z",s*22.5)
    b(0,-3.1,-3.75,5,3.6,.5,fold)
    if laser:
        b(0,-3.1,-4.15,1.9,1.9,.3,GLOW,"z",45)
        for x,h,z in [(-2.7,5.2,0),(0,6.8,.5),(2.7,4.4,-.3)]:
            b(x,3.6+h/2,z,1.9,h,1.9,SIGNAL,"y",45)
            b(x,3.9+h/2,z,1,h,1,GLOW)
            b(x,4.6,z,2.3,.8,2.3,PLATE,"y",45)
    else:
        for x in (-.95,.95):
            b(x,-3.45,-4.15,1.1,1.8,.3,BRASS)
            b(x,-2.15,-4.15,.7,.8,.3,RED)
        for x,y,z,w,case,tip in [(-2.9,5.3,-.2,1.9,BRASS,EDGE),(-.3,6.3,.5,1.9,BRASS,BRASS),(2.7,5,-.3,2.2,RED,BRASS)]:
            b(x,y,z,w,3.6,w,case)
            if case==RED:
                b(x,y+2,z,w+.2,.6,w+.2,tip)
            else:
                b(x,y+2.3,z,w*.76,1.2,w*.76,tip)
                b(x,y+3.3,z,w*.42,.9,w*.42,tip)


def crate(m):
    """An open, reinforced box: lid stood up behind, rows of ammunition inside."""
    b=m.box
    paint,band=(BODY,STEEL) if laser else (BODY,TRIM)
    b(0,-2.6,0,11,7,8,paint)
    for s in (-1,1):
        for z in (-4,4):
            b(s*5.5,-2.6,z,1.5,7.6,1.5,band)
            b(s*5.5,1.4,z,1.6,.7,1.6,EDGE)
        b(s*5.85,-2,0,.7,1.2,4.2,EDGE)
        b(0,.6,s*4.05,11.2,1.3,.7,PLATE)
        b(0,-5.8,s*4.05,11.2,1,.7,band)
    b(0,1.05,0,10,.4,7,DARK)
    # Open lid.
    b(0,4.6,5,11.6,7.4,1.2,paint,"x",22.5)
    b(0,4.6,4.3,9,5,.5,DARK,"x",22.5)
    b(0,8.1,6.45,12,1.1,1.5,band,"x",22.5)
    if laser:
        for x in (-3.3,0,3.3):
            for z,h in ((1.8,4.2),(-1.7,3.2)):
                b(x,1+h/2,z,2.1,h,2.1,SIGNAL,"y",45)
                b(x,1.3+h/2,z,1.1,h,1.1,GLOW)
                b(x,1.6,z,2.5,.9,2.5,PLATE,"y",45)
        b(0,-2.6,-4.2,6.6,3,.4,DARK)
        for x in (-2,0,2):
            b(x,-2.6,-4.5,1.1,2,.3,GLOW)
    else:
        for x in (-3.3,-1.1,1.1,3.3):
            for z in (-1.9,1.3):
                b(x,2.4,z,1.6,2.8,1.6,BRASS)
                b(x,4.3,z,1.15,1.1,1.15,RED if z>0 else EDGE)
                b(x,5.15,z,.65,.7,.65,RED if z>0 else EDGE)
        for x in (-2.4,0,2.4):
            b(x,-3.2,-4.15,1.3,2.4,.35,LIGHT)
            b(x,-1.5,-4.15,.8,1.1,.35,LIGHT)
            b(x,-4,-4.3,1.4,.45,.25,DARK)


def supply(m,n):
    b=m.box
    if n==8:
        pouch(m)
        return
    if n==9:
        crate(m)
        return
    if n==7:
        b(0,0,0,12,8,8,STEEL if laser else BODY)
        for s in (-1,1):
            b(0,3.65*s,0,12.6,1.2,8.6,PLATE)
            b(4.3*s,0,0,1.3,8.2,8.35,TRIM)
            b(4.3*s,2.5,0,1.58,1.78,8.75,EDGE)
            b(0,0,s*4.12,6,3.3,.43,DARK)
            for d in (-1,1):
                b(d*1.15,0,4.39*s,1.8,1.8,.29,GLOW if laser else BRASS,"z",45)
                b(d*1.15,0,4.58*s,.89,.89,.2,SCREEN,"z",45)
        b(0,4.83,0,4,1,1.4,EDGE)
        return
    if laser:
        # Crystals in insulated cradles; count, profile and colour encode the charge.
        for x in [[0],[-2,2],[0],[-3,0,3],[0],[-2.3,2.3],[0]][n]:
            w=[4,3,6,2.4,7,3,5][n]
            h=[6,8,6,5,8,10,9][n]
            b(x,0,0,w,h,w,SIGNAL,"y",45)
            b(x,0,0,w*.6,h+.9,w*.6,GLOW)
            for s in (-1,1):
                b(x,s*h/2,0,w+1,1.62,w+1,STEEL,"y",45)
                b(x,s*(h/2+.93),0,w-.15,.65,w-.15,PLATE,"y",45)
            if n in (2,4,6):
                for s in (-1,1):
                    b(s*(w*.59),0,0,1.4,h,2,PLATE)
                b(0,0,0,w+.56,.72,w+.56,WHITE,"y",45)
            if n==5:
                b(x,6.5,0,2,2,2,GLOW,"z",45)
        return
    if n==6:
        b(0,0,0,5.9,10,5.9,STEEL)
        b(0,0,0,6.1,7,6.1,SCREEN)
        for j in range(-1,2):
            b(0,j*2.05,0,6.3,1.38,6.3,GLOW)
        b(0,5.38,0,3,1.13,3,BRASS)
        return
    for x in ([-3,0,3] if n==0 else [-1.95,1.95] if n in (1,2,3) else [0]):
        w=[2.5,3,3.5,3.25,5.4,4.25][n]
        h=[5.7,7,8.5,6.5,8,9][n]
        y=-1.75 if n!=2 else 0
        b(x,y,0,w,h,w,[BRASS,BRASS,RED,BODY,STEEL,BODY][n])
        b(x,y-h/2,0,w+.45,1.02,w+.45,BRASS if n!=5 else STEEL)
        b(x,y-h/2+.85,0,w+.13,.36,w+.13,RUBBER)
        if n==2:
            b(x,y-h/2+1,0,w+.25,1.15,w+.25,BRASS)
            b(x,2,0,w+.1,.65,w+.1,LIGHT)
        else:
            y+=h/2
            b(x,y,0,w+.1,.8,w+.1,BRASS if n<2 else SIGNAL)
            b(x,y+1.26,0,w*.73,2.16,w*.73,EDGE if n==0 else PLATE if n==5 else RED)
            b(x,y+2.82,0,w*.43,1.19,w*.43,EDGE if n<2 else BRASS)
            if n==5:
                b(0,-4.5,0,8,3,.85,PLATE)
                b(0,-4.5,0,.85,3,8,PLATE)
                b(0,1,0,w+.17,.74,w+.17,RED)


def controller(m):
    b=m.box
    b(0,0,0,11,6,3,STEEL)
    b(0,.8,0,6.2,4.2,3.5,SCREEN)
    for s in (-1,1):
        b(s*5,-.83,0,2.6,7,3.35,PLATE if laser else RUBBER,"z",s*-22.5)
        b(s*4,0,0,1.7,1.7,4.4,EDGE,"z",45)
        b(s*4,0,0,1,1,4.7,SIGNAL)
        b(s*1.34,1.08,0,2,.5,3.7,GLOW,"z",s*45)
        if laser:
            b(s*3,4.92,0,1,3.6,1,SIGNAL,"z",s*45)
        else:
            b(s*3.5,4.8,0,.73,4.6,.73,EDGE)
            b(s*3.5,6.63,0,.9,.95,.9,RED)
    b(0,-1.95,0,4,.5,3.3,VENT)

def tower(m,n,part):
    b=m.box
    if part=="shell":
        # Fixed and rotating display pivots differ by twelve model units.
        b(0,-6,0,17.3,16.8,17.3,STEEL)
        b(0,-5.96,0,17,16.8,17,BODY,"y",45)
        for y in (-13,1.8):
            b(0,y,0,19.3,1.7,19.3,PLATE)
            b(0,y,0,19,1.58,19,TRIM,"y",45)
        for s in (-1,1):
            for k in (-1,1):
                b(s*8.45,-5.62,k*8.45,3,12.6,3,RUBBER)
                b(s*8.45,-5.25,k*8.45,3.12,1.1,3.12,SIGNAL)
            for x in (-5,5):
                b(x,-5.68,s*8.87,2.3,11,1,BODY)
                b(s*8.87,-5.68,x,1,11,2.3,BODY)
            for y in (-8,-6,-4):
                b(0,y,s*11.82,4.4,.97,.95,SIGNAL if laser else VENT)
                b(s*11.82,y,0,.95,.97,4.4,SIGNAL if laser else VENT)
        return
    if part=="base":
        b(0,-7.4,0,14.5,3.45,14.5,RUBBER)
        b(0,-6.8,0,13.8,2.34,13.8,STEEL,"y",45)
        b(0,-5.34,0,12,1.1,12,SIGNAL if laser else EDGE)
        b(0,-4.15,0,10,1.7,10,BODY)
        for s in (-1,1):
            b(s*6.6,-2.7,0,2.26,7.1,5.35,PLATE)
            b(s*7.9,0,0,.6,3.1,3.1,TRIM,"x",45)
            b(s*8.3,0,0,.42,1.7,1.7,SIGNAL,"x",45)
        return
    if part in ("left","right"):
        s=-1 if part=="left" else 1
        for z,l,w,k in [(-8,6,4,STEEL),(-11.5,2,3.2,PLATE),(-15,5,2.1,SIGNAL if laser else RUBBER),
                        (-18.1,2.2,3.5,PLATE),(-19.4,.5,2.4,GLOW if laser else DARK)]:
            b(3.1*s,0,z,w,w,l,k,"z",45 if laser else 0)
        if laser:
            for y in (-2,2):
                b(3.1*s,y,-16,1.4,.66,8,SIGNAL)
        else:
            b(3.1*s,0,-17,3.8,3.8,.68,BRASS)
        return
    if part=="rotor":
        if laser:
            for z in (-8,-13,-17):
                m.halo(z,3.34,1,PLATE,True)
            b(0,0,-12,2.55,2.55,14,GLOW,"z",45)
        else:
            for j in range(6):
                a=j*math.pi/3
                x,y=2.28*math.cos(a),2.28*math.sin(a)
                b(x,y,-12,1.42,1.42,15.6,STEEL)
                b(x,y,-19.9,.92,.92,.35,DARK)
            for z in (-7,-14,-18):
                b(0,0,z,6.34,6.34,1.35,RUBBER)
                b(0,0,z,6.14,6.14,1.29,EDGE,"z",45)
        return
    b(0,0,1,10.8,7.4,12,RUBBER)
    b(0,2.93,1.5,11.4,2.68,11,PLATE)
    b(0,4.57,1.5,7.2,1.3,8,STEEL)
    b(0,5.9,1,5.7,1.86,3.9,BODY)
    b(0,5.92,-1.07,4.4,1,.44,SIGNAL)
    for s in (-1,1):
        b(s*5.47,.8,4,1,5,6,BODY)
        b(s*5.99,1.56,4,.4,1,4,SIGNAL)
        b(s*3.47,0,7.3,3,4,1,VENT)
    if n in (0,1):
        if n==1:
            m.halo(-5.65,3.36,1.33,STEEL,laser)
        if not laser:
            b(-3,6.6,5,.48,5,.48,EDGE)
        return
    if n==2 and not laser:
        for z,l,w,k in [(-6,4,7,BODY),(-10,6,4.6,STEEL),(-13,2,5.4,BRASS),
                        (-15,4,4.5,RUBBER),(-18.5,4.1,6.1,PLATE),(-20.72,.5,4.5,DARK)]:
            b(0,0,z,w,w,l,k)
        for s in (-1,1):
            b(s*3.1,0,-18.6,.21,2,2.8,VENT)
    else:
        b(0,0,-6,6,6,3,STEEL,"z",45)
        for z in (-8,-11):
            m.halo(z,4.4,1.39,PLATE,True)
        if n==3:
            for w,h in ((6,2),(2,6)):
                b(0,0,-10,w,h,5,SIGNAL)
            b(0,4.8,2,1.6,.87,6,SIGNAL)
        elif n==4:
            b(0,0,-10,4.3,4.3,6,GLOW,"z",45)
            for s in (-1,1):
                b(s*4.3,0,-10,1.8,2.5,9,BODY)
                b(0,s*4.3,-10,2.5,1.8,9,TRIM)
        else:
            b(0,0,-12,3.2,3.2,10,GLOW,"z",45)
            m.halo(-14,5.5,1.72,STEEL,True)
            m.halo(-18,3.8,.73,SIGNAL)


def drone(m,n):
    b=m.box
    if laser:
        m.halo(0,4.14,1.25,PLATE,True)
        b(0,0,0,4.85,4.85,5,GLOW,"z",45)
        for s in (-1,1):
            b(5*s,0,0,3.4,3.4,4,STEEL,"z",45)
            b(8*s,1,0,2.15,6.2,4.3,PLATE,"z",-s*45)
            b(9.43*s,.53,0,.94,5.8,3,TRIM,"z",-s*45)
            b(10*s,2.5,0,2,2,2,SIGNAL,"z",45)
            b(6.5*s,-2,0,1.28,4,2.2,SIGNAL,"z",s*45)
    else:
        b(0,.2,0,7.1,4.8,9,STEEL)
        b(0,2.24,0,7.6,2.1,7.6,PLATE)
        b(0,.48,-4.5,5.8,2.8,1.39,RUBBER)
        b(0,.5,-5.36,3.6,1.13,.56,SIGNAL)
        for s in (-1,1):
            b(3.66*s,.24,1,.6,2.7,4,VENT)
            for k in (-1,1):
                b(s*5.31,1.37,k*3.6,7,1.23,1.85,BODY,"y",-s*k*22.5)
                b(s*8,1.74,k*5,2.6,2.45,2.6,STEEL)
                b(s*8,3.1,k*5,2.35,.65,2.35,SIGNAL)
                b(s*8,3.67,k*5,8,.26,8,0,skin="rotor")
                b(s*8,3.87,k*5,1.3,.41,1.3,EDGE)
            b(2.9*s,-3,0,.63,3.6,1,EDGE,"z",s*22.5)
            b(3.53*s,-4.53,0,.68,.58,6,STEEL)
    if laser and n==0:
        for s in (-1,1):
            b(s*2.5,-1.95,-4,1.15,1.15,4.6,SIGNAL,"y",-s*22.5)
            b(s*3.8,-1.95,-7,2,2,2,GLOW,"z",45)
    elif n==0:
        for s in (-1,1):
            b(s*2,-1.95,-4,1.7,1.7,7,STEEL)
            b(s*2,-1.95,-7.82,1.85,1.85,1.78,RUBBER)
            b(s*2,-1.95,-8.86,1,1,.4,DARK)
    elif n==1:
        m.halo(-5.4,2.33,.68,EDGE,True,y=-1.34)
        b(0,-1.34,-5.8,2,2,2.8,GLOW,"z",45)
    elif n==2:
        b(0,-1,-5.8,5,5,1.2,WHITE)
        b(0,-1,-6.53,1.45,4,.46,SIGNAL)
        b(0,-1,-6.54,4,1.45,.5,SIGNAL)
    elif n==3 and laser:
        for s in (-1,1):
            b(s*5,-1.3,-2,2.8,2.8,2.8,PLATE,"z",45)
            b(s*5,-1.3,-5,2.55,2.55,2.55,GLOW,"z",45)
    elif n==3:
        for s in (-1,1):
            b(s*5,-1.3,-1,3.7,3.5,7,BODY)
            for k in (-1,1):
                b(s*5+k*.86,-1.3,-5.23,1.38,1.38,2.5,EDGE,"z",45)
                b(s*5+k*.86,-1.3,-6.6,.93,.93,.83,RED)
    elif n==4 and laser:
        m.halo(-4.8,3.84,.82,SIGNAL,y=-3.7)
        b(0,-3.7,-4.8,3.6,3.6,3.6,GLOW,"z",45)
    elif n==4:
        b(0,-3.27,-.4,4.6,4.6,6.4,BODY,"x",-22.5)
        b(0,-4.45,-3.4,4.8,4.8,1,STEEL,"x",-22.5)
        b(0,-4.78,-4.14,3.15,3.15,.86,DARK,"x",-22.5)
    else:
        m.halo(-5.8,4.3,.83,PLATE,True)
        for s in (-1,1):
            b(s*1.1,0,-6.4,1.14,4,1,SIGNAL)
            b(s*.69,-2,-6.4,.95,1.8,1,GLOW,"z",-s*45)

def selectors():
    def select(prop, entries, fallback):
        return dict(type="minecraft:select", property="minecraft:"+prop,
                    cases=[dict(when=key,model=v) for key,v in entries.items()],fallback=fallback)

    def unit(material, parts, fallback, group="turret"):
        refs = {"ironroost:"+group+"/"+k:model_ref("ironroost:item/"+group+"/"+k) for k in parts}
        write(root/("assets/minecraft/items/"+material+".json"),
              dict(model=dict(index=0,**select("custom_model_data", refs, fallback))))

    def bow(suffix=""):
        return model_ref("minecraft:item/crossbow"+suffix)
    drawing = dict(type="minecraft:range_dispatch",property="minecraft:crossbow/pull",
                   fallback=bow("_pulling_0"),entries=[dict(threshold=.58,model=bow("_pulling_1")),
                                                     dict(threshold=1,model=bow("_pulling_2"))])
    idle = dict(type="minecraft:condition",property="minecraft:using_item",on_true=drawing,on_false=bow())
    unit("crossbow", TOWERS[:2], select("charge_type",dict(arrow=bow("_arrow"),rocket=bow("_firework")),idle))
    unit("blue_ice",["slowness"]+[k+"_"+p for k in TOWERS for p in ("base","shell")],model_ref("minecraft:block/blue_ice"))
    unit("air",["rapid_left","rapid_right","machine_gun_rotor"],dict(type="minecraft:empty"))
    unit("dispenser",["siege"],model_ref("minecraft:block/dispenser"))
    unit("golden_apple",["healing"],model_ref("minecraft:item/golden_apple"))
    if laser:
        head = dict(type="minecraft:special",base="minecraft:item/template_skull",model=dict(type="minecraft:player_head"),
                    transformation=dict(left_rotation=[1,0,0,0],right_rotation=[0,0,0,1],scale=[1]*3,translation=[.5,0,.5]))
        unit("player_head",DRONES,head,"drone")


def models():
    png(root/"pack.png",badge())
    for n,name in enumerate(GUNS):
        m=Mesh()
        zoom=prism(m,n) if laser else field(m,name,n)
        views=hand_pose(zoom)
        m.save("gun",name,views)
        for state in ("aim","empty","reload","sprint","raised"):
            write(root/("assets/ironroost/models/item/gun/"+name+"_"+state+".json"),
                  dict(credit=CREDIT,parent="ironroost:item/gun/"+name,display=dict(hand_pose(zoom,state),gui=views["gui"])))
    for n,name in enumerate(TOOLS):
        m=Mesh()
        utility(m,n)
        m.save("gun",name,hand_pose(1,tool=True))
    for n,name in enumerate(AMMO):
        m=Mesh()
        supply(m,n)
        m.save("ammo",name,hand_pose(.94 if n in (5,7,9) else 1.09,tool=True))
    m=Mesh()
    controller(m)
    m.save("kit","controller",hand_pose(1,tool=True))
    for n,name in enumerate(TOWERS):
        kit=Mesh()
        for part in ["head","base","shell"]+{0:["left","right"],1:["rotor"]}.get(n,[]):
            m=Mesh()
            tower(m,n,part)
            disp=dict(gui=transform((24,145,0),scale=.42))
            if part in ("base","shell"):
                disp["fixed"]=transform(at=(0,76.8 if part=="base" else 28.8,0),scale=4)
            m.save("turret",name+("_"+part if part!="head" else ""),disp,sheet=name)
            # The kit uses the assembled silhouette and a compact pedestal.
            if part!="shell":
                kit.parts.extend(m.parts)
        kit.box(0,-8.8,0,17,2,17,PLATE)
        kit.box(0,-10.5,0,18,1.5,18,STEEL)
        views=hand_pose(.42,tool=True)
        views["gui"]=transform((24,132,0),(1.35,.22,0),.51 if n<3 else .56)
        views["firstperson_lefthand"]=views["firstperson_righthand"]=transform((0,0,0),(-1,2,-1),.34)
        kit.save("kit",name,views)
    for n,name in enumerate(DRONES):
        m=Mesh()
        drone(m,n)
        m.save("drone",name,dict(head=transform(at=(0,5,0),scale=1.1),
                                fixed=dict(scale=[.5618]*3),gui=transform((24,155,0),scale=.6)),rotor=not laser)
    # Four 16 px frames laid out in a 2x2 grid.
    rot=Image.new("RGBA",(32,32))
    d=ImageDraw.Draw(rot)
    for j in range(4):
        cx,cy=7.5+j%2*16,7.5+j//2*16
        for a in (j*math.pi/4, j*math.pi/4+math.pi):
            def end(r):
                return (round(cx+r*math.cos(a)),round(cy+r*math.sin(a)))
            d.line((end(0),end(7.4)),fill="#a1ffff" if laser else "#79848b",width=3)
            d.line((end(0),end(6)),fill="#baffff" if laser else "#343e47",width=1)
            d.line((end(6),end(7.4)),fill="#59eaff" if laser else "#fac14c",width=2)
    rotor=root/"assets/ironroost/textures/item/drone/rotor.png"
    png(rotor,rot)
    write(Path(str(rotor)+".mcmeta"),dict(animation=dict(width=16,height=16,frametime=1)))
    selectors()


def register():
    assets=sorted(p.relative_to(root).as_posix() for p in (root/"assets").rglob("*") if p.is_file())+["pack.png"]
    (root/"index.txt").write_bytes(("\n".join(sorted(assets+["CREDITS.md"]))+"\n").encode())
    title="Prism Array (laser)" if laser else "Field Operations (modern)"
    text=f"""# Ironroost-Arsenal / {title}

New artwork and audio created exclusively for Ironroost-Arsenal. All rights reserved to the project owner.
No stock media, sampled recordings, extracted game files or third-party art were used.
The existing plugin code retains its own GPL-3.0 notice. This inventory does not change existing rights.

The modern and laser editions have separate asset trees and the same public paths.
Each row below covers both editions relative to 'resourcepack/' and 'resourcepack-laser/'.
'pack.mcmeta', inventory and gun selectors and the optional event mute list are build-time metadata.
The existing modern player_head selector is preserved as project routing metadata.
Minecraft identifiers refer to client resources. No client files are bundled.

## Third-party files

None added.

## Asset inventory

| Relative path | Origin |
| --- | --- |
"""
    for path in assets:
        origin="editions.py / original geometry and pixel art"
        if "/menu/" in path or path.endswith("font/menu.json"):
            origin="menus.py / original pixel art"
        elif path.endswith(".ogg") or path.endswith("sounds.json"):
            origin="synthesis.py / original procedural sound design (mono Vorbis)"
        elif "/lang/" in path:
            origin="hand-written names and lore (not generated; this script only lists it)"
        elif "/items/" in path:
            origin="editions.py / model bindings"
            if path.endswith("/player_head.json"):
                origin="Ironroost-Arsenal routing metadata (modern retained, laser generated)"
        text+="| `"+path+"` | "+origin+" |\n"
    (root/"CREDITS.md").write_bytes(text.encode())


if __name__=="__main__":
    for laser in (False,True):
        root=RES/("resourcepack-laser" if laser else "resourcepack")
        models()
        soundbank(root/"assets/ironroost",laser,GUNS,TOOLS,TOWERS,DRONES)
        register()


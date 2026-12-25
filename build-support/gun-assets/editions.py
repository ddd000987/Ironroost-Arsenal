"""Author the modern style of Ironroost-Arsenal's resource pack. Python 3.11+, Pillow, numpy and ffmpeg (libvorbis).
Run from any folder. Does not rewrite the protected player head definition.
All geometry, pixel art and waveforms are constructed here without input media.
"""
from pathlib import Path
from PIL import Image, ImageDraw
import json
import math
from itertools import product
import random
from pulse import pulse_sheet, rotor_sheet
import barrier
import flash
import wave
import pilot
import no_power
import anti_air
import rivet
import controller

RES = Path(__file__).resolve().parents[2] / "src/main/resources"
ORIGINAL_GUNS = "pistol revolver smg rifle shotgun lmg marksman-rifle sniper rocket-launcher".split()
ORIGINAL_TOOLS = "grenade cluster-grenade flashbang airstrike stim".split()
TOOLS = ORIGINAL_TOOLS + ["emp-grenade"]
ORIGINAL_TOWERS = "rapid machine_gun siege healing freeze".split()
TOWERS = ORIGINAL_TOWERS + ["anti_air", "rivet"]
ORIGINAL_DRONES = "machine_gun laser healing faf_missile mortar shield_generator".split()
GUNS = ORIGINAL_GUNS + ["rivet-gun"]
DRONES = ORIGINAL_DRONES + ["rivet"]
PROJECTILES = "rapid siege mortar missile rocket airstrike".split()
SHOTS = "casing_rifle casing_light casing_heavy".split()
AMMO = "pistol-round rifle-round shotgun-shell light-shell heavy-shell rocket energy-cell infinite-box ammo-bag ammo-crate".split()
ACCENTS = dict(zip(ORIGINAL_GUNS + ORIGINAL_TOOLS, "3dfaff ff764b 77ff94 35d7ff f76aff ffbc42 4affce b882ff ff547d ff683d ffb93a ffef88 ff4674 5affaf".split()))
ACCENTS["emp-grenade"] = "5cc8ff"
ACCENTS.update(zip(AMMO, "3dfaff 35adff f76aff ffba3d ff6339 ff547d 62ffbb c175ff 45ffd0 ffd23d".split()))
ACCENTS.update(zip(ORIGINAL_TOWERS + ["anti_air"] + ORIGINAL_DRONES, "ffb33b ff7044 ff414e 4cffaf 52a4ff ff7a2e ff7044 00f6fb 4cffaf ffad32 e678ff 5c99ff".split()))
ACCENTS.update(rivet="ffab22", missile="ff7a2e", casing="ffb14a")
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


# Spare drone swatches for the damaged lid, charred frame and exposed wiring.
BURNT_LID, CHAR, WIRE = TRIM, LIGHT, SCREEN


def scorched(clean, name):
    """Keep factory paint everywhere except the strike and replace lit glass with tinted lenses."""
    im = clean.copy()
    accent = rgb(ACCENTS[name])
    for y in range(8):
        for x in range(8):
            def put(k, color):
                im.putpixel((8*(k%4)+x, 8*(k//4)+y), tuple(map(int, color)))
            for k in (SIGNAL, GLOW):
                shade = (.36, .54, .68, .55, .51, .48, .42, .29)[y]
                put(k, [17+c*shade for c in accent])
            base = clean.getpixel((8+x, 8+y))
            distance = math.hypot(x-7, y-1) + (.4,-.3,0)[(x+2*y)%3]
            fade = min(1, max(0, (distance-1)/5))
            put(BURNT_LID, [c*fade+b*(1-fade) for c,b in zip(base,(39,29,28))])
            put(CHAR, [(c+base[0]*.08) for c in ((64,48,40) if y in (1,5) else (27,24,26))])
            put(WIRE, (214,100,45) if y<4 else (146,54,23))
    return im


def atlas(item, size):
    if item.endswith("_broken"):
        name = item.removesuffix("_broken")
        return scorched(atlas(name, size), name)
    accent = ACCENTS.get(item, "38ffed")
    paint = ["605f48 908965", "735944 b08d63", "44554b 79836a", "4b5961 84949a"]
    # The carriers and the missile pick their own cloth and paint and leave everybody else's place in the list alone.
    scheme = {"rivet": 3, "rivet-gun": 3, "anti_air": 3, "emp-grenade": 3,
              "ammo-bag": 1, "ammo-crate": 0, "missile": 3, "casing": 0}.get(item)
    if scheme is None:
        scheme = (ORIGINAL_GUNS + ORIGINAL_TOOLS + ORIGINAL_TOWERS + ORIGINAL_DRONES + AMMO[:8] + ["controller"]).index(item) % 4
    finishes = {"smg": "34515a 689499", "rifle": "414f44 899575",
                "sniper": "445568 99afbd", "marksman-rifle": "62583e b59a63",
                "healing": "c1d3cb f1faf4", "siege": "703e30 a46043",
                "laser": "385266 6894aa", "mortar": "4c4761 9189a9",
                "shield_generator": "2f4866 547ea5", "freeze": "436380 9bc4db"}
    colors = ("141c25 293039 596771 a8bdca " + finishes.get(item,paint[scheme]) + " 373e42 d9e3de").split()
    if item in GUNS or item == "controller":
        accent = "ffa339"
    colors += [accent] + "ebf9ff d33b32 e9af55 083145".split() + [accent, "192231", "a0a9ad"]
    if item in ("rivet", "rivet-gun"):
        colors[BODY], colors[PLATE], colors[BRASS] = "9c6134", "cd6537", "ffad70"
    if item == "emp-grenade":
        colors[BRASS] = "ef8546"
    im = Image.new("RGB", (size, size))
    rng = random.Random({"freeze": "slowness"}.get(item, item))  # its texture was drawn under its first name
    step = size // 4
    for k, color in enumerate(colors):
        for y in range(step):
            for x in range(step):
                u, v = x * 16 // step, y * 16 // step
                d = rng.randrange(-5, 6)
                if k in (BODY, PLATE):
                    d += (7,-7,2,0)[(u//4+v//6)%4]
                    if v in (2,12) and u in (4,6,10):
                        d += 28
                if k in (STEEL,EDGE,BRASS):
                    d += (22 if v in (2,4) else -12 if v>8 else 0)
                    if (u+v//2)%16 == 6 and v<7:
                        d += 22
                if k==RUBBER:
                    d += 13 if (u+v)%4==0 else -6
                if k in (VENT, SCREEN):
                    d += 27 if v % 4 < 2 else -12
                if k in (SIGNAL, GLOW):
                    d += (118 if k == GLOW else 35) * (1 - abs(v-7.5)/8)
                elif v < 2 or u == 0:
                    d += 35 if k!=RUBBER else 15
                elif v >= 14 or u == 15:
                    d -= 21
                if k == BOLT and 5 <= v <= 10:
                    d -= 98
                im.putpixel(((k%4)*step+x, (k//4)*step+y), tuple(max(0,min(255,int(c+d))) for c in rgb(color)))
    return controller.paint(im) if item=="controller" else im


def badge():
    # 32 px shield, swept wings and a split visor. The shape reads at list size.
    im = Image.new("RGB", (32,32), "#151914")
    draw = ImageDraw.Draw(im)
    a,b,c,d = "#ffa928","#f5e4bd","#8b916f","#363c2f"
    for y in range(32):
        draw.line((0,y,31,y), fill=tuple(int(n*(.68+.28*math.cos((y-13)/10))) for n in rgb(d[1:])))
    for x in range(1,31,4):
        draw.point((x,1),c)
        draw.point((31-x,30),c)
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
        # Each swatch has its own bevel. Crop the short dimension to keep the grain square.
        faces={}
        for side in ("up","down","north","south","east","west"):
            a,b=(w,l) if side in ("up","down") else (w,h) if side in ("north","south") else (l,h)
            du,dv=[max(.5,round(8*d/max(a,b))*.5) for d in (a,b)]
            x,y=u+2-du/2,v+2-dv/2
            faces[side]=dict(uv=[x,y,x+du,y+dv],texture="#"+skin)
        if skin=="pulse":
            faces={side:dict(uv=[0,0,16,16],texture="#pulse") for side in faces}
        if skin=="rotor":
            faces={side:dict(uv=[0,0,16,16],texture="#rotor") for side in ("up","down")}
        element = {"from":lo,"to":hi,"faces":faces}
        if axis:
            element["rotation"] = dict(origin=[round(v,4) for v in center],axis=axis,angle=angle)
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

    def save(self, group, name, display, sheet=None, rotor=False, item=True):
        self.fit(display["gui"])
        ns = "ironroost_gear" if group in ("kit","ammo") else "ironroost"
        path = ("turret/" if group=="kit" and name!="controller" else "" if group=="kit" else group+"/")
        sheet = sheet or name
        tex = ns+":item/"+path+sheet
        textures = dict(skin=tex,particle=tex)
        if any(f["texture"]=="#pulse" for e in self.parts for f in e["faces"].values()):
            textures["pulse"]="ironroost:item/pulse/"+sheet
            pulse_sheet(root, "item", sheet, ACCENTS.get(sheet, "ffad46"))
        if rotor:
            textures["rotor"]="ironroost:item/drone/rotor"
        for face in sorted({f["texture"] for e in self.parts for f in e["faces"].values() if f["texture"].startswith("#screen_")}):
            textures[face[1:]]=tex+"_"+face[1:]
        base = root/"assets"/ns
        write(base/("models/item/"+path+name+".json"),dict(credit=CREDIT,textures=textures,display=display,elements=self.parts))
        png(base/("textures/item/"+path+sheet+".png"),atlas(sheet,256 if path=="turret/" else 32))
        if item and group in ("kit","ammo","drone"):
            key = ("" if group=="drone" else "gear/")+path+name
            write(root/("assets/ironroost/items/"+key+".json"),dict(model=model_ref(ns+":item/"+path+name)))


def hand_pose(size, state="", tool=False, name=None):
    first = {"aim":((0,0,0),(-8.96,4.8,-1)), "raised":((0,0,0),(-1,2.2,-1.8)),
             "empty":((10,0,2),(-1,2,-1)), "reload":((8,28,32),(-2,2,-1)),
             "sprint":((16,40,-12),(-1,1,-2))}.get(state, ((0,0,0),(-1,2.2,-1.8)))
    # The game holds the guns' base item, a spear, with the arm .8 radians short of level and .1 inwards
    # (SpearAnimations.thirdPersonHandUse, 26.4.1); undoing both points the barrel ahead.
    level, turn = round(math.degrees(.8),2), -round(math.degrees(.1),2)
    third = (68,0,0) if tool else (round(level+{"sprint":-20,"reload":27,"empty":-11}.get(state,0),2),turn,0)
    if state=="aim":
        height={"sniper":5.15,"marksman-rifle":4.70,"rivet-gun":3.2,"pistol":3.2,"revolver":3.68,
                "shotgun":3.3,"rocket-launcher":4.15}.get(name,3.79)
        first=((0,0,0),(-8.96,round(8.32-.68*height,4),-1))
    angle=(21,147,0) if tool else (26,124,-18) if name in ("pistol","revolver","rivet-gun") else (38,138,-30)
    views = dict(gui=transform(angle,(0,.35,0),size),
                 fixed=transform((0,90,0),scale=size),ground=transform(at=(0,2,0),scale=.4))
    for hand in ("righthand","lefthand"):
        views["firstperson_"+hand]=transform(*first,.68 if not tool else .58)
        views["thirdperson_"+hand]=transform(third,(0,2.8,-.7),.54)
    if state=="raised":
        # Counter the outstretched arm's yaw in the two-handed pose.
        for hand in ("righthand","lefthand"):
            views["thirdperson_"+hand]=transform((4,-34.38,0),(1.6,1.6,-2.6),.54)
    return views


def pneumatic(m, part, broken=False):
    def box(mat,x,y,z,w,h,d,*turn):
        if mat=="rotor":
            m.box(x,y,z,w,h,d,0,skin="rotor")
        else:
            m.box(x,y,z,w,h,d,mat,*turn)
    rivet.build(part, box, (DARK,RUBBER,STEEL,EDGE,BODY,PLATE,BRASS,SIGNAL), broken)


def field(m, name, n):
    if name=="rivet-gun":
        pneumatic(m, "gun")
        return 1.04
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
        for s in (-1,1):
            b(s*2.23,1,-9,.24,1.8,3,BRASS)
            b(s*2.37,1,-9,.14,.58,2.55,DARK)
            b(s*2.16,1,5,.4,3.3,3.24,RUBBER)
        b(0,-1.8,-5,1.4,3.5,1.8,RUBBER,"x",22.5)
        b(0,1,-12.68,2.8,2.8,.22,DARK,"z",45)
        return .52
    # Receiver, selector, trigger guard and grip.
    b(0,1,0,2.15,2.5,7,STEEL)
    b(0,1.9,0,2.25,.78,7.3,PLATE if sidearm else BODY)
    b(0,-2.4,2.35,1.7,5.25,2.25,RUBBER,"x",-22.5)
    b(0,-4.83,3.4,1.85,.67,2.45,STEEL,"x",-22.5)
    b(0,-1.9,.15,.6,.35,2.9,STEEL)
    b(0,-.9,-1.25,.55,2,.26,STEEL)
    b(0,-.65,.1,.4,1,.37,DARK,"x",22.5)
    for j in range(3):
        b(0,-2.52-j*.72,2.4+j*.30,1.79,.24,2.32,TRIM,"x",-22.5)
    for s in (-1,1):
        b(1.11*s,.8,1.75,.2,.58,1.14,BOLT)
        b(1.16*s,1.4,2,.15,.32,.45,RED)
        b(1.11*s,1.2,-1,.2,.65,2.7,DARK)
        b(1.22*s,1.25,-1.5,.12,.36,1,EDGE)
        b(1.17*s,1.92,1.37,.15,.26,1.68,BRASS)
        b(1.18*s,.38,2.75,.21,.4,.4,EDGE,"x",45)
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
        h=2.81 if n==0 else 3.24
        b(0,h,-5.3,.45,.56,.8,SIGNAL)
        b(0,h-.3,-5.3,.55,.6,.73,STEEL)
        for s in (-1,1):
            b(.64*s,h,3,.42,1.04,.6,DARK)
            b(.64*s,h+.38,3,.46,.25,.66,LIGHT)
            if n==1:
                for y in (.25,1.75):
                    b(s*1.62,y,0,.35,.39,2.6,DARK)
            else:
                b(s*1.19,1.7,-3.2,.14,.24,4.2,LIGHT)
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
        for s in (-1,1):
            b(s*1.085,1.86,-fore*.65,.12,.18,fore*.83,EDGE)
            if n!=2:
                b(s*1.15,1.4,end-3,.18,.5,3.9,TRIM)
            if n==3:
                for j in range(3):
                    b(s*.91,-2.75,-3.96+j*.69,.14,3,.23,RUBBER,"x",22.5)
            if n==2:
                b(s*.78,.08,6.45,.37,.53,4.7,PLATE)
                b(s*1.19,1.09,-4.6,.18,.42,2.67,SIGNAL)
        if n==4:
            b(0,2.54,-10,.52,1.15,.64,STEEL)
            b(0,3.02,-10,.48,.26,.65,BRASS)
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
                b(1.4+j*.4,.44-j*.36,-2,.56,.6,2+.06*(j%2),BRASS)
            for s in (-1,1):
                b(.92*s,-1.1,-9,.48,4.8,.62,STEEL,"z",22.5*s)
        else:
            h={2:5.7,3:5.1,6:3.75,7:2.9}[n]
            w=1.55 if n==2 else 2.62
            b(0,-h/2,-2.86,1.7,h+.6,w,STEEL,"x",22.5 if n==3 else 0)
            b(0,-h+.24,-3.72 if n==3 else -2.86,1.9,.73,w+.25,RUBBER)
            b(0,-1.3,-2.6,1.83,.66,w+.15,BODY)
        if n in (6,7):
            # Leave the sight axis empty, including the adjustment dial.
            heavy=n==7
            h,r,length=(5.15,1.64,9.6) if heavy else (4.70,1.24,5.6)
            for z in (-1.6,1.6):
                b(0,3.08,z,1.28,1.17,.83,STEEL)
            for z,span,rad,t,color in [(0,length,r,.48,RUBBER),
                                       (-length/2,1.86,r+.16,.78,STEEL),
                                       (length/2,1.28,r+.11,.7,STEEL),
                                       (-length/2-.84,.26,r+.18,.85,BRASS if heavy else EDGE)]:
                for i in range(8):
                    ang=i*math.pi/4
                    width,height=(t,rad*.86) if i%4==2 else (rad*.86,t)
                    b(rad*math.sin(ang),h+rad*math.cos(ang),z,width,height,span,color,
                      "z",(0,-45,0,45)[i%4])
            b(0,h+r+.44,0,1.28,.77,1.36,EDGE)
            b(0,h+r+.84,0,1.36,.27,1.46,TRIM)
            if heavy:
                for s in (-1,1):
                    b(s*1.55,-1.44,-9,.65,5.35,.86,STEEL,"z",s*22.5)
                    b(s*2.5,-3.83,-9,1.22,.67,1.58,RUBBER)
                b(0,2.69,12,2.75,.95,5.4,PLATE)
                b(0,-.55,12,2.47,2.52,5.7,BODY)
                b(0,1.24,-16.3,2.01,2.01,4.5,RUBBER)
                for z in (-18,-17,-16):
                    b(0,1.24,z,2.12,2.12,.36,EDGE)
                b(0,1.24,-18.59,1.37,1.37,.2,DARK)
            b(1.96,.75,2.9,2.1,.48,.55,EDGE)
            b(3,.75,2.9,.92,.92,.92,RUBBER)
        elif n!=4:
            b(0,2.97,.25,1.88,.6,2,RUBBER)
            for s in (-1,1):
                b(s*.8,3.6,.5,.31,1.46,1.25,STEEL)
            b(0,4.24,.5,1.8,.34,1.32,STEEL)
            b(0,3.39,.5,.24,.24,.25,SIGNAL)
    b(0,1.24,-(reach+3)/2,1.19,1.19,reach-3,STEEL)
    if n!=7:
        b(0,1.24,-reach+1,1.61,1.61,2.4,RUBBER)
        b(0,1.24,-reach-.26,.94,.94,.24,DARK)
    if not sidearm:
        b(0,1.24,-reach+2,1.68,1.68,.42,EDGE)
    return [1.04,.91,.73,.526,.568,.508,.47,.43][n]


def utility(m,n):
    b=m.box
    if TOOLS[n]=="emp-grenade":
        # Exposed copper windings over a pulsing core, clamped between steel shoes.
        b(0,-1,0,5.32,8.9,5.32,DARK)
        b(0,-1,0,5.72,5.56,5.72,SIGNAL,skin="pulse")
        for y in (-3.4,-1.8,-.2,1.4):
            b(0,y,0,6.36,.65,6.36,BRASS)
        for s in (-1,1):
            y=-1+s*3.53
            b(0,y,0,7.2,1.74,7.2,RUBBER)
            b(0,y,0,5.29,1.62,5.29,BODY,"y",45)
            b(0,y+s*.59,0,7.34,.32,7.34,STEEL)
            for k in (-1,1):
                b(0,y-.14*s,k*3.76,3.86,.54,.38,GLOW,skin="pulse")
                b(k*3.76,y-.14*s,0,.38,.54,3.86,GLOW,skin="pulse")
        # Four insulated contacts around the emitter and a hinged spoon.
        b(0,3.82,0,3.2,1.15,3.2,STEEL)
        b(0,4.91,0,2.2,1.92,2.2,GLOW,skin="pulse")
        for x,z in product((-2.26,2.26),repeat=2):
            b(x,4.27,z,1.04,2.26,1.04,BODY)
            b(x,5.42,z,1.12,.65,1.12,BRASS)
        b(4.07,3.28,0,3.34,.76,1.64,EDGE)
        b(5.45,.17,0,.78,6.48,1.52,EDGE)
        b(3.4,3.33,0,.76,.72,1.98,BOLT)
    elif n==4:
        b(0,0,0,3.5,7,3.5,WHITE)
        b(0,.7,0,3.7,3.25,3.7,SCREEN)
        b(0,.8,0,3.81,2.5,3.81,SIGNAL,skin="pulse")
        for z in (-1.95,1.95):
            b(0,.8,z,1.9,.58,.16,WHITE)
            b(0,.8,z, .58,1.9,.18,WHITE)
        for j in range(3):
            b(-.85,-1.4-j*.64,-1.77,.94,.18,.12,STEEL)
        b(0,4,0,4.75,1.07,4.75,STEEL)
        b(0,5.4,0,1.6,2,1.6,EDGE)
        b(0,6.3,0,3.5,.61,3.5,SIGNAL)
        b(0,-4,0,2.75,1.55,2.75,STEEL)
        b(0,-5.5,0,.55,2,.55,EDGE)
    elif n==3:
        b(0,-1,0,6.4,9.2,4,STEEL)
        b(0,.7,0,6.68,3.6,4.3,SCREEN)
        b(0,.7,0,5.4,.5,4.6,RED,skin="pulse")
        b(0,.7,0,.46,2.85,4.55,RED)
        b(-2.1,7.67,0,.98,.63,.98,RED)
        b(-2.1,4.95,0,.77,5.6,.77,DARK)
        b(1.45,4.25,0,1.75,1.5,1.75,RED)
        for x in (-1.55,0,1.55):
            b(x,-2.4,0,1,1,4.4,EDGE)
        b(0,-4.4,0,4.7,.7,4.2,VENT)
    else:
        w=[6,7.8,4.2][n]
        if n==0:
            for j,width in enumerate((4.3,5.9,6.8,6.45,5.35,3.8)):
                y=-4.86+j*1.38
                b(0,y,0,width*.92,1.29,width*.92,BODY,"y",45)
                b(0,y,0,width,1.34,width,PLATE if j!=4 else BRASS)
                for s in (-1,1):
                    b(0,y,s*width*.501,.28,1.36,.16,TRIM)
        elif n==1:
            for s,k in product((-1,1),repeat=2):
                x,z=s*2.07,k*2.07
                b(x,-1.16,z,3.57,7.24,3.57,BODY)
                for y in (2.16,-4.56):
                    b(x,y,z,3.72,.87,3.72,RED)
                b(x,2.82,z,2.46,.63,2.46,STEEL)
            b(0,-1,0,8.02,1.45,8.02,TRIM)
            b(0,-1,0,8.15,.42,8.15,BRASS)
        else:
            b(0,-1.88,0,3.85,9.7,3.85,DARK)
            for j in range(4):
                b(0,-4.91+j*1.92,0,4.1,.99,4.1,WHITE)
            for s,k in product((-1,1),repeat=2):
                b(1.93*s,-1.89,1.93*k,.61,9.16,.61,STEEL)
            for y in (-6.3,2.38):
                b(0,y,0,4.83,1.46,4.83,EDGE)
                b(0,y,0,4.94,.54,4.94,BRASS)
        b(0,3.64,0,3,2,3,STEEL)
        b(.5,4.81,0,6,.72,2,EDGE)
        b(w/2+.79,1.48,0,.67,7,1.88,EDGE,"z",22.5)
        m.halo(-1.3,1.03,.34,EDGE,y=4.05)


def pouch(m):
    """A soft drawstring pouch with its ammunition standing out of the open neck."""
    b=m.box
    cloth,fold,cord=BODY,PLATE,LIGHT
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
    paint,band=BODY,TRIM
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
    for x in (-3.3,-1.1,1.1,3.3):
        for z in (-1.9,1.3):
            b(x,2.4,z,1.6,2.8,1.6,BRASS)
            b(x,4.3,z,1.15,1.1,1.15,RED if z>0 else EDGE)
            b(x,5.15,z,.65,.7,.65,RED if z>0 else EDGE)
    for x in (-2.4,0,2.4):
        b(x,-3.2,-4.15,1.3,2.4,.35,LIGHT)
        b(x,-1.5,-4.15,.8,1.1,.39,LIGHT)
        b(x,-4,-4.3,1.4,.45,.25,DARK)


def supply(m,n):
    b=m.box
    if n==8:
        pouch(m)
        b(0,-3.1,3.45,5,2.16,.52,TRIM)
        b(0,2.16,0,8.53,.47,5.44,BRASS)
        return
    if n==9:
        crate(m)
        for x in (-3.6,3.6):
            b(x,-2.7,-4.25,1.1,5.85,.62,TRIM)
            b(x,-1.3,-4.64,1.28,1.4,.46,BRASS)
        return
    if n==7:
        b(0,0,0,12,8,8,BODY)
        for s in (-1,1):
            b(0,3.65*s,0,12.6,1.2,8.6,PLATE)
            b(4.3*s,0,0,1.3,8.2,8.35,TRIM)
            b(4.3*s,2.5,0,1.58,1.78,8.75,EDGE)
            b(0,0,s*4.12,6,3.3,.43,DARK)
            for d in (-1,1):
                b(d*1.15,0,4.39*s,1.8,1.8,.29,BRASS,"z",45)
                b(d*1.15,0,4.58*s,.89,.89,.2,SCREEN,"z",45)
        b(0,4.83,0,4,1,1.4,EDGE)
        b(0,0,-4.46,5.8,.41,.36,GLOW,skin="pulse")
        return
    if n==6:
        b(0,0,0,5.9,10,5.9,STEEL)
        b(0,0,0,6.1,7,6.1,SCREEN)
        for j in range(-1,2):
            b(0,j*2.05,0,6.3,1.38,6.3,GLOW,skin="pulse")
        for x,z in product((-3,3),repeat=2):
            b(x,0,z,.68,9.63,.68,EDGE)
        b(0,5.38,0,3,1.13,3,BRASS)
        return
    for x in ([-3,0,3] if n==0 else [-2.06,2.06] if n in (1,2,3) else [0]):
        w=[2.5,3,3.5,3.25,5.4,4.25][n]
        h=[5.7,7,8.5,6.5,8,9][n]
        y=-1.75 if n!=2 else 0
        b(x,y,0,w,h,w,[BRASS,BRASS,RED,BODY,STEEL,BODY][n])
        b(x,y-h/2,0,w+.45,1.02,w+.45,BRASS if n!=5 else STEEL)
        b(x,y-h/2+.85,0,w+.13,.36,w+.13,RUBBER)
        b(x,y+h*.26,0,w+.16,.56,w+.16,[EDGE,RED,WHITE,BRASS,RED,BRASS][n])
        if n in (3,4):
            for j in range(n-2):
                b(x,y-.5-j,0,w+.19,.38,w+.19,TRIM)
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
                b(0,-4.5,0,.85,3.12,8,PLATE)
                b(0,1,0,w+.17,.74,w+.17,RED)


def tower(m,n,part):
    if TOWERS[n]=="rivet":
        return pneumatic(m, part)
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
                b(s*8.45,-5.25,k*8.45,3.12,1.1,3.12,RED if TOWERS[n]=="anti_air" else SIGNAL)
            for x in (-5,5):
                b(x,-5.68,s*8.87,2.3,11,1,BODY)
                b(s*8.87,-5.68,x,1,11,2.3,BODY)
            for y in (-8,-6,-4):
                b(0,y,s*11.82,4.4,.97,.95,VENT)
                b(s*11.82,y,0,.95,.97,4.4,VENT)
        return
    if TOWERS[n]=="anti_air":
        palette = (RUBBER, STEEL, EDGE, LIGHT, BODY, RED, RED, DARK)
        if part.startswith("missile_"):
            palette = (DARK, STEEL, EDGE, PLATE, BODY, RED, RED, DARK)
        elif part=="radar":
            palette = (DARK, STEEL, EDGE, BODY, LIGHT, RED, WHITE, DARK)
        def box(mat,x,y,z,w,h,d,*turn):
            m.box(x,y,z,w,h,d,mat,*turn)
        anti_air.build(part,box,palette)
        return
    if part=="base":
        b(0,-7.4,0,14.5,4.1,14.5,RUBBER)
        b(0,-6.8,0,13.8,2.34,13.8,STEEL,"y",45)
        b(0,-5.34,0,12,1.1,12,EDGE)
        b(0,-4.15,0,10,1.7,9.74,BODY)
        for s in (-1,1):
            b(s*6.6,-2.7,0,2.26,7.1,5.35,PLATE)
            b(s*7.9,0,0,.6,3.1,3.1,TRIM,"x",45)
            b(s*8.3,0,0,.42,1.7,1.7,SIGNAL,"x",45)
            if n==2:
                b(s*7.33,-5.74,0,2.75,3.82,11,STEEL)
                b(s*7.33,-5.72,-5.52,2.2,2.53,.42,BRASS)
            if n==3:
                b(s*7.92,-4,0,.58,2.87,3.8,WHITE)
                b(s*8.29,-4,0,.22,2.45,.84,SIGNAL)
                b(s*8.31,-4,0,.25,.84,2.45,SIGNAL)
        return
    if part in ("left","right"):
        s=-1 if part=="left" else 1
        for z,l,w,k in [(-8,6,4,STEEL),(-11.5,2,3.2,PLATE),(-15,5,2.1,RUBBER),
                        (-18.1,2.2,3.5,PLATE),(-19.4,.5,2.4,DARK)]:
            b(3.1*s,0,z,w,w,l,k,"z",0)
        b(3.1*s,0,-17,3.8,3.8,.68,BRASS)
        return
    if part=="rotor":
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
    b(0,2.93,1.5,11.4,2.68,11.24,PLATE)
    b(0,4.57,1.5,7.2,1.3,8,STEEL)
    b(0,5.9,1,5.7,1.86,3.9,BODY)
    b(0,5.92,-1.07,4.4,1,.44,SIGNAL,skin="pulse")
    if n==0:
        for s in (-1,1):
            b(s*4.65,4.45,1,1.86,1.26,9,STEEL)
            b(s*4.65,4.58,-3.25,1.96,.79,1.25,BRASS)
    elif n==1:
        b(-5.23,4.27,1,3.37,3.02,8,TRIM)
        for i in range(6):
            b(-6.85,4.78,3.62-i*1.12,1.67,2.52,.86,BRASS)
            b(-6.87,5.96,3.62-i*1.12,1.7,.52,.89,RED)
    elif n==2:
        for s in (-1,1):
            b(s*4.64,4.42,1,3.36,3.4,12.65,BODY)
            b(s*4.64,5.52,-4.1,3.47,1.58,2.64,PLATE)
            for j in range(4):
                b(s*4.64,6.1,-1+1.73*j,2.88,.45,.89,VENT)
    elif n==3:
        b(0,7.1,1.1,2,5.96,1.36,SIGNAL)
        b(0,7.55,1.1,5.64,1.97,1.42,SIGNAL)
        for s in (-1,1):
            b(s*4.52,4.23,1,2.24,2.36,8.3,WHITE)
            b(s*4.52,4.24,1,2.39,2.5,5.2,SIGNAL,skin="pulse")
    else:
        for s in (-1,1):
            for j in range(3):
                b(s*4.47,5.16+j*.44,-2+j*2.65,1.02,4.4+j*.86,1.66,EDGE,"z",-22.5*s)
                b(s*(5.33+.15*j),7.16+j*.83,-2+j*2.65,1.1,.84,1.78,SIGNAL,"z",-22.5*s)
    for s in (-1,1):
        b(s*5.47,.8,4,1,5,6.48,BODY)
        b(s*5.99,1.56,4,.4,1,4,SIGNAL)
        b(s*3.47,0,7.3,3,4,1,VENT)
    if n in (0,1):
        if n==1:
            m.halo(-5.65,3.36,1.33,STEEL)
        b(-3,6.6,5,.48,5,.48,EDGE)
        return
    if n==2:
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
                b(0,0,-10,w,h,5.09 if w==2 else 5,SIGNAL)
            b(0,4.8,2,1.6,.87,6,SIGNAL)
        else:
            b(0,0,-10,4.3,4.3,6,GLOW,"z",45,skin="pulse")
            for s in (-1,1):
                b(s*4.3,0,-10,1.8,2.5,9,BODY)
                b(0,s*4.3,-10,2.5,1.8,9,TRIM)


def projectile(m,n):
    """What flies: rapid, siege, mortar, missile, rocket, airstrike. Nose up, only the airstrike's bomb falls nose down."""
    down=-1 if n==5 else 1
    def b(x,y,z,w,h,l,k,axis=None,angle=0,skin="skin"):
        m.box(x,y*down,z,w,h,l,k,axis,angle,skin)
    if n in (3,4):
        # A slim missile, and a rocket with a thick warhead.
        w=[2.8,1.9][n-3]
        b(0,-1,0,w,11,w,[PLATE,STEEL][n-3])
        b(0,-1,0,w*.94,10.9,w*.94,[PLATE,STEEL][n-3],"y",45)
        for y in ([-3.4,2.6] if n==3 else [-4.8]):
            b(0,y,0,w+.4,.7,w+.4,SIGNAL)
        for y,k,h,c in ([(5.3,.8,1.8,EDGE),(6.8,.48,1.3,RED)] if n==3 else
                        [(1.6,1.6,1.4,EDGE),(3.4,2.5,2.6,BODY),(5.4,1.8,1.6,BODY),(6.8,.95,1.4,RED)]):
            b(0,y,0,w*k,h,w*k,c)
        for s in (-1,1):
            b(s*(w/2+1.1),-5.4,0,2.4,2.8,.5,BODY)
            b(0,-5.4,s*(w/2+1.1),.5,2.8,2.4,BODY)
        if n==3:
            for s in (-1,1):
                b(s*2,2.2,0,1.4,1.3,.4,BODY)
                b(0,2.2,s*2,.4,1.3,1.4,BODY)
        b(0,-6.9,0,w*.8,.9,w*.8,DARK)
        b(0,-7.4,0,w*.5,.5,w*.5,GLOW,skin="pulse")
        return
    w=[4.4,7,5.2,0,0,6.4][n]
    body,nose=[(BODY,PLATE),(STEEL,RED),(BODY,EDGE),(),(),(BODY,RED)][n]
    b(0,-2.4,0,w,6.4,w,body)
    b(0,-2.4,0,w*.94,6.3,w*.94,body,"y",45)
    if n<2:
        # Only the head of the round flies: the case stays at the gun (see shot).
        b(0,-5.85,0,w*.76,.9,w*.76,DARK)
    else:
        b(0,-5.7,0,w+.6,.9,w+.6,EDGE)
    b(0,.2,0,w+.3,.8,w+.3,SIGNAL)
    b(0,-4.42,0,w+.26,.51,w+.26,TRIM)
    b(0,2.1,0,w*.8,3,w*.8,nose)
    b(0,4.3,0,w*.52,1.8,w*.52,nose)
    b(0,5.5,0,w*.26,.9,w*.26,BRASS)
    if n:
        f=[0,9.6,7.4,0,0,10][n]
        for a in (0,45):
            b(0,-6.8,0,f,2.6,.8,EDGE,"y",a)
            b(0,-6.8,0,.8,2.6,f,EDGE,"y",a)


def shot(m,n):
    """Empty cases (rifle round, light and heavy shell), mouth up."""
    b=m.box
    def rod(y,w,h,k):
        b(0,y,0,w,h,w*.72,k)
        b(0,y,0,w*.72,h*.99,w,k)
        b(0,y,0,w*.76,h*.98,w*.76,k,"y",45)
    w,h=[(4,7.4),(5.2,7.2),(6.6,9)][n]
    low=-5 if n==0 else -h/2
    rod(low-.95,w+.7,1,BRASS)
    rod(low-.2,w*.8,.6,DARK)
    rod(low+h/2,w,h,BRASS)
    top=low+h
    if n==0:
        rod(top+.4,3.1,1,BRASS)
        rod(top+1.9,2.3,2.2,BRASS)
        b(0,top+3,0,1.5,.1,1.5,DARK)
        return
    rod(low+1.5,w+.16,.8,SIGNAL if n==1 else RED)
    rod(top-.4,w+.3,.6,BRASS)
    b(0,top,0,w*.7,.2,w*.7,DARK)


DRONE_GUN=-3.5 # height of the middle of the machine-gun drone's rotor: BukkitDroneBodies.Front.GUN


def drone_gun(m,y):
    """Boxes of the machine-gun drone's gun, whose middle is at height y: drawn large, and shrunk towards the nose."""
    k=.68
    def b(x,h,z,w,t,l,*paint):
        m.box(x*k,y+h*k,-4.4+(z+4.4)*k,w*k,t*k,l*k,*paint)
    return b


def drone_rotor(m,y=0):
    """Six barrels the plugin turns about the middle of the model while the drone fires."""
    b=drone_gun(m,y)
    b(0,0,-7,1.1,1.1,5.6,DARK)
    for j in range(6):
        a=j*math.pi/3
        x,h=1.24*math.cos(a),1.24*math.sin(a)
        b(x,h,-7.5,.86,.86,6.4,STEEL)
        b(x,h,-10.72,.52,.52,.12,DARK)
    for z,l,color in ((-5.3,.9,RUBBER),(-7.6,.6,BRASS),(-9.9,.9,RUBBER)):
        for k,angle in enumerate((0,45)):
            b(0,0,z,3.36-k*.1,3.36-k*.1,l-k*.06,color,"z",angle)


def drone(m,n,gun=True,broken=False):
    """The plugin supplies the wreck's tilt. All damage is local to the part that failed."""
    if DRONES[n]=="rivet":
        return pneumatic(m, "drone", broken)
    def b(x,y,z,w,h,l,color,axis=None,angle=0,skin="skin"):
        m.box(x,y,z,w,h,l,color,axis,angle,"skin" if broken else skin)
    b(0,.2,0,7.1,4.8,9,WHITE if n==2 else STEEL)
    b(0,2.24,0,7.6,2.1,7.6,PLATE)
    if broken:
        # The impact is on the upper front corner, not repeated on all six faces.
        lid = m.parts[-1]["faces"]
        lid["up"]["uv"] = [8,4,12,8]
        lid["north"]["uv"] = [12,4,8,5]
    b(0,.48,-4.5,5.8,2.8,1.39,RUBBER)
    b(0,.5,-5.36,3.6,1.13,.56,SIGNAL,skin="pulse")
    for s in (-1,1):
        b(3.66*s,.24,1,.6,2.7,4,VENT)
        for k in (-1,1):
            hit = broken and (s,k)==(1,-1)
            if hit and n==4:
                # The heavy side casing dragged its motor down with it.
                b(5.32,1.31,-3.6,5.65,1.23,1.85,CHAR,"y",22.5)
                b(8.07,.41,-4.86,3.5,1.09,1.65,BODY,"z",-45)
                b(9.47,-.88,-5,2.6,2.45,2.6,STEEL,"z",-45)
                b(10.53,.21,-5,2.35,.65,2.35,SIGNAL,"z",-45)
                b(10.98,.65,-5,1.31,.61,1.31,EDGE,"z",-45)
                continue
            if hit and n==0:
                # Sheared boom with a pair of exposed leads.
                b(4.64,1.3,-3.3,3.35,1.23,1.85,CHAR,"y",22.5)
                b(6.22,1.34,-4,.44,1.28,1.91,EDGE,"y",22.5)
                b(7.1,.61,-4.35,2.42,.37,.37,WIRE,"z",-45)
                b(6.66,.13,-3.58,.39,2.53,.39,RUBBER,"z",22.5)
                b(7.23,-1.09,-3.58,.29,.53,.29,BRASS,"z",22.5)
                continue
            b(s*5.31,1.37,k*3.6,7,1.23,1.85,CHAR if hit else BODY,"y",-s*k*22.5)
            if broken:
                b(s*8,1.74,k*5,2.6,2.45,2.6,CHAR if hit else STEEL)
                b(s*8,3.1,k*5,2.35,.65,2.35,RUBBER if hit else SIGNAL)
                if hit and n==2:
                    b(6.4,3.67,-5,3.9,.34,1.05,DARK)
                    b(9.42,2.51,-5,3.7,.34,1.05,DARK,"z",-45)
                    b(10.73,1.2,-5,.56,.36,1.06,BRASS,"z",-45)
                elif hit and n==1:
                    b(9.21,4.14,-5,3.41,.33,1.05,DARK,"z",22.5)
                elif not hit:
                    b(s*8,3.67,k*5,7.4,.3,1.05,DARK,"y",22.5*s*k)
                b(s*8,3.87,k*5,1.3,.41,1.3,EDGE)
                continue
            b(s*8,1.74,k*5,2.6,2.45,2.6,STEEL)
            b(s*8,3.1,k*5,2.35,.65,2.35,SIGNAL)
            b(s*8,3.67,k*5,8,.26,8,0,skin="rotor")
            b(s*8,3.87,k*5,1.3,.41,1.3,EDGE)
        if broken and s==1:
            if n==0:
                b(3.16,-2.42,-1.66,.73,1.39,.86,CHAR,"z",45)
                b(3.67,-2.94,-1.66,.58,.32,.69,EDGE,"z",45)
                b(3.15,-2.72,2.26,.72,1.98,.86,CHAR,"z",22.5)
                b(3.54,-3.65,2.26,.54,.37,.72,EDGE,"z",22.5)
            elif n==1:
                b(2.99,-2.52,0,.63,1.68,1,CHAR,"z",45)
                b(3.61,-3.14,0,.49,.32,.83,EDGE,"z",45)
            elif n==3:
                b(2.72,-2.67,0,.63,1.92,1,CHAR,"z",-22.5)
                b(2.34,-3.58,0,.51,.36,.78,EDGE,"z",-22.5)
                b(2.32,-3.83,.63,.64,.5,2.14,STEEL,"x",22.5)
            elif n==4:
                b(3.68,-3.48,0,.65,2.25,1,CHAR,"z",45)
                b(4.5,-4.3,0,.53,.35,.81,EDGE,"z",45)
            elif n==5:
                b(2.75,-2.62,.45,.63,1.76,1,CHAR,"x",-45)
                b(2.75,-3.27,1.1,.48,.34,.84,EDGE,"x",-45)
        elif n==0:
            # Splay the twin legs past the belt and turn up the runner tips.
            for z in (-1.66,2.26):
                b(3.21*s,-3.49,z,.72,3.7,.86,EDGE,"z",s*22.5)
            b(3.88*s,-5.15,.56,.76,.62,5.6,STEEL)
            b(3.88*s,-4.86,-2.68,.72,.58,1.33,STEEL,"x",22.5)
        else:
            b(2.9*s,-3,0,.63,3.6,1,EDGE,"z",s*22.5)
            b(3.53*s,-4.53,0,.68,.58,6,STEEL)
        b(s*2.56,.77,4.6,1.6,.78,.56,SIGNAL)
        if n==0:
            b(s*2.83,2.41,4.67,.71,3.8,3.57,BODY,"x",22.5)
            b(s*2.83,4.04,5.53,.8,.62,2.72,SIGNAL,"x",22.5)
        elif n==1:
            if broken and s==1:
                b(3.71,2.22,-2.68,2.3,.98,2.01,CHAR,"z",22.5)
                continue
            b(s*3.58,2.84,-2.68,.94,4.23,2.01,PLATE,"z",-22.5*s)
            b(s*4.33,4.71,-2.68,1.12,.87,2.13,GLOW,"z",-22.5*s)
        elif n==2:
            if broken and s==1:
                b(4.55,-.59,0,2.04,3.19,6.2,CHAR)
                for z in (-1.8,0,1.8):
                    b(5.61,-.55,z,.39,2.52,.61,BRASS)
                b(6.87,-.63,0,3.45,.46,5.9,WHITE,"z",-45)
                b(6.98,-.69,0,3.54,.57,1.55,SIGNAL,"z",-45)
                b(6.04,-2.04,-2.42,.36,3.77,.36,WIRE,"z",22.5)
                b(6.28,-4.05,-2.42,1.18,.36,.36,WIRE,"z",45)
                continue
            b(s*4.56,-.59,0,2.04,3.19,6.2,WHITE)
            b(s*4.56,-.51,0,2.16,3.3,2.51,SIGNAL)
        elif n==3:
            if broken and s==1:
                b(6.38,1.95,-1,3.94,.39,8.37,PLATE,"z",45)
                b(5,-1.4,-2.7,4.06,3.75,.81,CHAR)
                continue
            b(s*5, .47,-1,4.24,.85,8.37,STEEL)
            b(s*5,-1.4,-2.7,4.06,3.75,.81,BRASS)
        elif n==4:
            if broken and s==1:
                b(4.54,-1.03,.34,3.42,4.83,7.98,CHAR,"z",-22.5)
                for j in range(3):
                    b(4.57,-1+j*.91,-3.8,2.51,.48,.35,EDGE,"z",-22.5)
                b(6.66,-1.24,.56,.47,4.1,5.62,PLATE,"z",22.5)
                continue
            b(s*4.42,-.88,.34,3.42,4.83,7.98,PLATE)
            for j in range(3):
                b(s*4.42,-.77+j*.94,-3.76,2.5,.49,.34,VENT)
            b(s*6.14,-.84,.56,.33,3.62,5.32,BODY)
            for j in range(3):
                b(s*6.34,-.93,-1.14+j*1.49,.24,2.61,.48,EDGE,"x",22.5)
            b(s*6.35,.67,.45,.24,.39,4.6,SIGNAL)
        else:
            # Protective ducts below the rotor plane. Keep the vanes unobstructed.
            for z in (-5,5):
                for j in range(8):
                    if broken and (s,z)==(1,-5) and j in (2,3,4):
                        continue
                    a=j*math.pi/4
                    w,l=(.68,3.6) if j%4==2 else (3.6,.68)
                    b(s*8+4.12*math.sin(a),2.36,z+4.12*math.cos(a),
                      w,1.24,l,PLATE if j%2 else SIGNAL,"y",(0,45,0,-45)[j%4])
    if n==0:
        # The motor under the nose. Its rotor is a part of its own in the world.
        g=drone_gun(m,DRONE_GUN)
        g(0,0,-2.1,3.7,3.7,5.2,PLATE)
        g(0,0,-2.2,3.1,3.1,5.35,BODY,"z",45)
        g(0,0,-3.7,3.9,3.9,.7,SIGNAL)
        g(0,0,.75,2.6,2.6,.9,RUBBER)
        g(2.35,.9,-1.6,1.3,2.6,1.7,BRASS,"z",22.5) # belt
        if gun:
            drone_rotor(m,DRONE_GUN)
    elif n==1:
        m.halo(-5.4,2.33,.68,EDGE,True,y=-1.34)
        if broken:
            del m.parts[-7:-5]
            b(2.65,-2.03,-5.4,.67,1.19,.92,CHAR,"z",-22.5)
            b(1.06,-.07,-5.61,1.87,.36,.42,WIRE,"z",-45)
        b(0,-1.34,-5.8,2,2,2.8,GLOW,"z",45)
    elif n==2:
        b(0,3.44,0,5.72,.46,1.68,SIGNAL)
        b(0,3.47,0,1.68,.5,5.72,SIGNAL)
        b(0,-1,-5.8,5,5,1.2,WHITE)
        b(0,-1,-6.53,1.45,4,.46,SIGNAL)
        b(0,-1,-6.54,4,1.45,.5,SIGNAL)
    elif n==3:
        for s in (-1,1):
            b(s*5,-1.3,-1,3.7,3.5,7.24,BODY)
            for k in (-1,1):
                if broken and s==k==1:
                    b(5.86,-1.3,-5.04,1.64,1.64,1.13,STEEL)
                    b(5.86,-1.3,-5.63,1.27,1.27,.12,DARK)
                    continue
                b(s*5+k*.86,-1.3,-5.23,1.38,1.38,2.5,EDGE,"z",45)
                b(s*5+k*.86,-1.3,-6.6,.93,.93,.83,RED)
    elif n==4:
        # Closed armoured spine. Only the underslung tube has a muzzle.
        b(0,3.54,.18,4.22,1.06,6.96,BODY)
        for s in (-1,1):
            b(s*2.48,3.48,.18,1.46,.87,6.89,PLATE,"z",-22.5*s)
        for j in range(4):
            b(0,4.14,-.64+1.02*j,3.62,.46,.53,EDGE,"x",-22.5)
        b(0,4.11,-2.36,1.16,.25,1.72,SIGNAL)
        b(0,-3.27,-.4,4.6,4.6,6.4,BODY,"x",-22.5)
        b(0,-4.45,-3.4,4.8,4.8,1.15,STEEL,"x",-22.5)
        b(0,-4.72,-4.05,4.97,4.97,.51,EDGE,"x",-22.5)
        b(0,-4.85,-4.38,3.58,3.58,.32,DARK,"x",-22.5)
    else:
        m.halo(-5.8,4.3,.83,PLATE,True)
        if broken:
            del m.parts[-7:-5]
            b(4.61,-.99,-5.8,.83,2.54,1.12,CHAR,"z",-22.5)
            b(5.14,.23,-5.8,.86,.36,1.14,EDGE,"z",-22.5)
        for s in (-1,1):
            b(s*1.1,0,-6.4,1.14,4,1,SIGNAL)
            b(s*.69,-2,-6.4,.95,1.8,1,GLOW,"z",-s*45)
    if broken:
        # Long cuts, with a thin exposed lip beside the dark channel.
        cuts = (
            ((1.24,-1.27,5.43,45), (2.29,-.52,3.22,45)),
            ((1.09,-2.12,5.11,22.5),),
            ((2.32,-2.08,3.12,45),),
            ((1.66,-.96,5.04,45), (2.43,-.51,3.13,45)),
            ((1.22,-2.36,1.93,45),),
            ((.53,-1.74,6.16,22.5), (2.13,-1.26,2.87,22.5)),
        )
        for x,z,length,angle in cuts[n]:
            height = 4.1 if n==4 else 3.32
            a = math.radians(angle)
            b(x,height,z,length,.12,.46,CHAR,"y",angle)
            b(x+.2*math.sin(a),height+.07,z+.2*math.cos(a),length-.32,.08,.19,EDGE,"y",angle)


def selectors():
    def select(prop, entries, fallback):
        return dict(type="minecraft:select", property="minecraft:"+prop,
                    cases=[dict(when=key,model=v) for key,v in entries.items()],fallback=fallback)

    def unit(material, parts, fallback, group="turret"):
        refs = {"ironroost:"+k:model_ref("ironroost:item/"+k) for k in (k if "/" in k else group+"/"+k for k in parts)}
        write(root/("assets/minecraft/items/"+material+".json"),
              dict(model=dict(index=0,**select("custom_model_data", refs, fallback))))

    def bow(suffix=""):
        return model_ref("minecraft:item/crossbow"+suffix)
    drawing = dict(type="minecraft:range_dispatch",property="minecraft:crossbow/pull",
                   fallback=bow("_pulling_0"),entries=[dict(threshold=.58,model=bow("_pulling_1")),
                                                     dict(threshold=1,model=bow("_pulling_2"))])
    idle = dict(type="minecraft:condition",property="minecraft:using_item",on_true=drawing,on_false=bow())
    unit("crossbow", TOWERS[:2]+["rivet"], select("charge_type",dict(arrow=bow("_arrow"),rocket=bow("_firework")),idle))
    unit("blue_ice",["freeze"]+[k+"_"+p for k in TOWERS for p in ("base","shell")],model_ref("minecraft:block/blue_ice"))
    unit("air",["rapid_left","rapid_right","machine_gun_rotor"]+["projectile/"+k for k in SHOTS+flash.names()+barrier.names()+wave.names()]+["drone/machine_gun_rotor"]+["anti_air_"+p for p in anti_air.MOVING],dict(type="minecraft:empty"))
    unit("lightning_rod",PROJECTILES[:5],model_ref("minecraft:block/lightning_rod"),"projectile")
    unit("tnt",PROJECTILES[5:],model_ref("minecraft:block/tnt"),"projectile")
    unit("dispenser",["siege","anti_air"],model_ref("minecraft:block/dispenser"))
    unit("golden_apple",["healing"],model_ref("minecraft:item/golden_apple"))


def models():
    png(root/"pack.png",badge())
    for n,name in enumerate(GUNS):
        m=Mesh()
        zoom=field(m,name,n)
        views=hand_pose(zoom,name=name)
        m.save("gun",name,views)
        for state in ("aim","empty","reload","sprint","raised"):
            write(root/("assets/ironroost/models/item/gun/"+name+"_"+state+".json"),
                  dict(credit=CREDIT,parent="ironroost:item/gun/"+name,display=dict(hand_pose(zoom,state,name=name),gui=views["gui"])))
    for n,name in enumerate(TOOLS):
        m=Mesh()
        utility(m,n)
        m.save("gun",name,hand_pose(1,tool=True))
    for n,name in enumerate(AMMO):
        m=Mesh()
        supply(m,n)
        views=hand_pose(.94 if n in (5,7,9) else 1.09,tool=True)
        if n<6:
            views["gui"]=transform((19,157,-26 if n!=4 else -14))
        m.save("ammo",name,views)
    m=Mesh()
    controller.build(m)
    m.save("kit","controller",controller.pose(hand_pose(1,tool=True)))
    for name,image in controller.screens().items():
        png(root/("assets/ironroost_gear/textures/item/controller_"+name+".png"),image)
    for n,name in enumerate(TOWERS):
        kit=Mesh()
        for part in ["head","base","shell"]+{"rapid":["left","right"],"machine_gun":["rotor"],"anti_air":anti_air.MOVING}.get(name,[]):
            m=Mesh()
            tower(m,n,part)
            disp=dict(gui=transform((24,145,0),scale=.42))
            if part in ("base","shell"):
                disp["fixed"]=transform(at=(0,76.8 if part=="base" else 28.8,0),scale=4)
            m.save("turret",name+("_"+part if part!="head" else ""),disp,sheet=name)
            # The kit uses the assembled silhouette and a compact pedestal.
            if part!="shell":
                kit.parts.extend(m.parts)
        if name!="anti_air":
            kit.box(0,-8.8,0,17,2,17,BODY if name=="rivet" else PLATE)
            kit.box(0,-10.5,0,18,1.5,18,STEEL)
        views=hand_pose(.42,tool=True)
        views["gui"]=transform((24,132,0),(1.35,.22,0),.51 if n<3 else .56)
        views["firstperson_lefthand"]=views["firstperson_righthand"]=transform((0,0,0),(-1,2,-1),.34)
        if name=="anti_air":
            views["gui"]=transform((12,109,0))
        kit.save("kit",name,views)
    for n,name in enumerate(PROJECTILES):
        m=Mesh()
        projectile(m,n)
        m.save("projectile",name,dict(fixed=transform((-20,-30,40)),gui=transform((24,145,0))))
    for n,name in enumerate(SHOTS):
        m=Mesh()
        shot(m,n)
        m.save("projectile",name,dict(gui=transform((24,145,-35))),sheet="casing")
    for name,image in (flash.sheets("modern")|barrier.sheets("modern")|wave.sheets("modern")).items():
        png(root/("assets/ironroost/textures/item/projectile/"+name+".png"),image)
    for name,data in (flash.models()|barrier.models()|wave.models()).items():
        write(root/("assets/ironroost/models/item/projectile/"+name+".json"),dict(credit=CREDIT,**data))
    for name,image in pilot.sheets("modern").items():
        png(root/("assets/ironroost/textures/misc/"+name+".png"),image)
    write(root/"assets/ironroost/items/gear/controller_view.json",pilot.controller(model_ref("ironroost_gear:item/controller")))
    for n,name in enumerate(DRONES):
        m=Mesh()
        drone(m,n)
        m.save("drone",name,dict(head=transform(at=(0,5,0),scale=1.1),
                                fixed=dict(scale=[.5618]*3),gui=transform((29,161,0),scale=.6)),rotor=True)
    # In the world the machine gun's rotor turns: the drone without it, and the rotor.
    for name in ("body","rotor"):
        m=Mesh()
        if name=="body":
            drone(m,0,gun=False)
        else:
            drone_rotor(m)
        m.save("drone","machine_gun_"+name,dict(fixed=dict(scale=[.5618]*3),gui=transform((29,161,0),scale=.6)),
               sheet="machine_gun",rotor=name=="body",item=False)
    folder="item/drone"
    for name in no_power.drones(DRONES):
        whole=json.loads((root/("assets/ironroost/models/item/drone/"+name+".json")).read_bytes())
        write(root/("assets/ironroost/models/item/drone/"+name+no_power.SUFFIX+".json"),dict(credit=CREDIT,**no_power.model(name,whole,folder)))
    png(root/("assets/ironroost/textures/"+folder+"/rotor_off.png"),no_power.rotor("#79848b","#343e47","#fac14c"))
    png(root/("assets/ironroost/textures/"+folder+"/light_off.png"),no_power.light())
    # The wrecks: posed exactly like the drones, the plugin tilts the display of one lying on the ground.
    for n,name in enumerate(DRONES):
        m=Mesh()
        drone(m,n,broken=True)
        m.save("drone",name+"_broken",dict(head=transform(at=(0,5,0),scale=1.1),
                                          fixed=dict(scale=[.5618]*3),gui=transform((29,161,0),scale=.6)))
    rotor_sheet(root/"assets/ironroost/textures/item/drone/rotor.png","#79848b","#343e47","#fac14c")
    selectors()


def register():
    assets=sorted(p.relative_to(root).as_posix() for p in (root/"assets").rglob("*") if p.is_file())+["pack.png"]
    (root/"index.txt").write_bytes(("\n".join(sorted(assets+["CREDITS.md"]))+"\n").encode())
    title="Field Operations (modern)"
    text=f"""# Ironroost-Arsenal / {title}

New artwork and audio created exclusively for Ironroost-Arsenal. All rights reserved to the project owner.
No stock media, sampled recordings, extracted game files or third-party art were used.
The existing plugin code retains its own GPL-3.0 notice. This inventory does not change existing rights.

The paths below are relative to 'resourcepack/'.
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
        if "/rivet" in path and "/models/" in path:
            origin="rivet.py / original pneumatic tools"
        elif path.startswith("assets/ironroost_gear/") and "/item/controller" in path:
            origin="controller.py / original geometry and pixel art"
        elif "projectile/flash" in path:
            origin="flash.py / original pixel art"
        elif "projectile/barrier" in path:
            origin="barrier.py / original pixel art"
        elif "projectile/wave" in path:
            origin="wave.py / original pixel art"
        elif "misc/drone_view" in path or path.endswith("/controller_view.json"):
            origin="pilot.py / drone camera overlay and controller binding"
        elif "_off." in path and "/drone/" in path:
            origin="no_power.py / original pixel art"
        elif "/pulse/" in path:
            origin="pulse.py / animated instrument light"
        elif "/menu/" in path or path.endswith("font/menu.json"):
            origin="menus.py / original pixel art"
        elif path.endswith("sounds.json"):
            origin="sounds.py / procedural sounds and client event references"
        elif "/sounds/menu-" in path:
            origin="tablet_sounds.py / original procedural sound design (mono Vorbis)"
        elif path.endswith(".ogg"):
            origin="sounds.py / original procedural sound design (mono Vorbis)"
        elif "/lang/" in path:
            origin="hand-written names and lore (not generated; this script only lists it)"
        elif "/items/" in path:
            origin="editions.py / model bindings"
            if path.endswith("/player_head.json"):
                origin="Ironroost-Arsenal routing metadata (kept by hand)"
        text+="| `"+path+"` | "+origin+" |\n"
    (root/"CREDITS.md").write_bytes(text.encode())


if __name__=="__main__":
    root=RES/"resourcepack"
    models()
    register()


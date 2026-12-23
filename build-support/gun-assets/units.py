"""Generate the optional Ironroost unit models and their vanilla item selectors. Python 3, standard library."""
import json, math, random, zlib, struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2] / 'src/main/resources/resourcepack/assets'
TURRETS = dict(burst='crossbow', siege='dispenser', healing='golden_apple', slowness='blue_ice')
DRONES = 'machine_gun rocket faf_missile mortar laser lightning flamethrower healing shield_generator teleport'.split()
# Drone displays use the FIXED item transform at BukkitDroneBodies.DISPLAY_SCALE, sized for the vanilla player head.
# The bodies are drawn at half a block per 16 units, so their own transform takes the rest of that scale back out.
DRONE_DISPLAY_SCALE = .89
DRONE_SCALE = .5
# A turret stands on its own display, which only turns sideways. Players without the pack get a tiny block of blue ice
# inside the turret's own block instead; the model undoes that scale and drop (BukkitVisuals.BASE_SCALE, BASE_DROP).
BASE_SCALE, BASE_DROP = .25, 1.2
# The top of the turret's block below the middle of the head, for head heights of 1.3 and scales of .5 and .45.
BASE_BOTTOM = dict(burst=-9.6, siege=-9.6, healing=-10.667, slowness=-10.667)
ACCENTS = 'edb654 ef783c 67da92 9cdeff edb654 ff7840 ffae48 ef783c f35e56 52cdf7 ff7544 67da92 5598ff b989ff'.split()

def emit(path, obj):
    path = ROOT / path
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes((json.dumps(obj, indent=2) + '\n').encode())

def palette(role, accent):
    # Eight material bands. Painted bevels on both edges leave a clean centre for small faces.
    base = ['161e29','303e4e','516172','91a1a9','d2dcd9',accent,'fff2c1','10151c']
    if role == 'healing':
        base[2:5] = ['c9d9d6','f9faf3','90aaa4']
    rng = random.Random(137)
    data = bytearray()
    for y in range(32):
        data.append(0)
        for x in range(32):
            shade = [14,2,0,-11][y%4] + rng.randrange(-4,5)
            if x in [0,31]: shade -= 10
            data.extend(max(0,min(255,v+shade)) for v in bytes.fromhex(base[y//4]))
    return png(data,2)

def png(data, kind):
    def chunk(k,v):
        return struct.pack('>I',len(v))+k+v+struct.pack('>I',zlib.crc32(k+v))
    return b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',32,32,8,kind,0,0,0))+chunk(b'IDAT',zlib.compress(data,9))+chunk(b'IEND',b'')

def rotor():
    """Four 16x16 frames of a turning two-blade rotor in a 32x32 sheet, read row by row."""
    data = bytearray()
    for y in range(32):
        data.append(0)
        for x in range(32):
            turn = math.radians(45*(x//16+y//16*2))
            dx,dy = x%16-7.5,y%16-7.5
            across = dy*math.cos(turn)-dx*math.sin(turn)
            reach = math.hypot(dx,dy)
            if reach<2: data.extend(bytes.fromhex('91a1a9ff'))
            elif reach<=8 and abs(across)<1.3: data.extend(bytes.fromhex('d2dcd9ff' if reach>6 else '516172ff'))
            else: data.extend(bytes(4))
    return png(data,6)

def check_overlaps(name, parts):
    """Fails when two boxes show different paint on the same plane: the game flickers between them."""
    for i,b in enumerate(parts):
        for a in parts[:i]:
            for axis,side,face in [(0,'from','west'),(0,'to','east'),(1,'from','down'),(1,'to','up'),(2,'from','north'),(2,'to','south')]:
                if abs(a[side][axis]-b[side][axis])>.004 or a['faces'].get(face)==b['faces'].get(face): continue
                if face not in a['faces'] or face not in b['faces']: continue
                u,v=[k for k in range(3) if k!=axis]
                lo=[max(a['from'][k],b['from'][k]) for k in (u,v)]
                hi=[min(a['to'][k],b['to'][k]) for k in (u,v)]
                if min(h-l for h,l in zip(hi,lo))<.01: continue
                plane=b[side][axis]+(.01 if side=='to' else -.01)
                covers=[c for c in parts if c['from'][axis]<plane<c['to'][axis]]
                # Sampled, because other boxes often hide the shared area, and then it doesn't matter.
                for n in range(1600):
                    p=[l+(h-l)*(s+.5)/40 for l,h,s in zip(lo,hi,divmod(n,40))]
                    if not any(c['from'][u]<p[0]<c['to'][u] and c['from'][v]<p[1]<c['to'][v] for c in covers):
                        raise SystemExit(f'{name}: boxes {parts.index(a)} and {i} share a visible {face} face')

def build(group, role, accent, base=False):
    parts=[]
    turret = group == 'turret'
    tex='item/'+group+'/'+role
    textures=dict(skin='ironroost:'+tex,particle='ironroost:'+tex)
    def box(x,y,z,w,h,d,c):
        # Local positive Z points to the muzzle. ItemDisplay applies a half-turn around Y.
        a=[8-x,8+y,8-z]
        lo=[round(n-l/2,3) for n,l in zip(a,(w,h,d))]
        hi=[round(n+l/2,3) for n,l in zip(a,(w,h,d))]
        assert min(lo)>=-16 and max(hi)<=32 and all(a<b for a,b in zip(lo,hi))
        def side(i):
            return dict(uv=[0,i*2,16,i*2+2],texture='#skin')
        faces={k:side(c) for k in 'up down east west north south'.split()}
        if c in (1,2): faces['up']=side(c+1)
        parts.append(dict(**{'from':lo},to=hi,faces=faces))
    def pair(x,*p):
        for s in (-1,1):box(s*x,*p)
    def barrel(x,y,z,length,w):
        box(x,y,z,w,w,length,0)
        end=z+length/2
        box(x,y,end-1.1,w+.75,w+.75,1.9,2) # its front stays behind the barrel's
        box(x,y,end+.1,w*.72,w*.72,.25,7)
        box(x,y,end-2.3,w+.35,w+.35,.48,5)
    def cross(x,y,z):
        box(x,y,z,3,1,.38,5)
        box(x,y,z,1,3,.4,5)
    if base:
        # The plate reaches a little into the block, so it never floats above it.
        bottom=BASE_BOTTOM[role]
        ring=bottom+2.6
        box(0,bottom+.6,0,15,2.4,13,0)
        box(0,bottom+2.2,0,12.4,.9,11,3)
        box(0,(ring-5)/2,0,7,-5-ring,7,1)
        pair(6.75,(ring+1.9)/2,0,1.5,1.9-ring,4.6,2)
        pair(6.7,bottom+3.4,0,2.2,1.8,7.4,1)
        pair(7.6,0,0,.5,2.4,2.4,5)
        check_overlaps(role+' base',parts)
        # Its display has no turns up or down, so this pose only has to undo the tiny scale and the drop.
        emit('ironroost/models/'+tex+'_base.json',dict(credit='Ironroost contributors, GPL-3.0',textures=textures,elements=parts,
             display=dict(fixed=dict(translation=[0,round(BASE_DROP/BASE_SCALE*16,3),0],scale=[1/BASE_SCALE]*3))))
        return
    if turret:
        box(0,-3.4,0,9.8,1.2,8.8,1)
        pair(5.4,.2,-1,1,5,8,1)
        box(0,.5,-1,10,7,11,2)
        box(0,4.25,-2,8,.6,7,1)
        for i in range(4):box(0,4.65,-4+i*1.5,5,.3,.75,0)
        box(0,2.9,4.65,4,1.4,.5,0)
        box(0,2.9,5,2.8,.7,.3,5)
    else:
        box(0,0,0,10,5,11,1)
        box(0,2,0,8,2,9,2)
        box(0,0,5.6,7,2,1,0)
        box(0,0,6.2,4,.8,.4,5)
        box(-1.3,0,6.42,.9,.6,.1,6)
        box(0,-2.6,0,7,1.2,7,0)
        pair(6.2,1,0,3,1.5,6,3)
        pair(8,.9,0,2,2.5,8,1)
        for z in (-4,4):
            pair(9,1,z,4.5,2,4.5,0)
            pair(9,2,z,3.5,.5,3.5,3)
            pair(9,2.45,z,1.6,.55,1.6,5)
            for x in (-9,9):
                # The blades are one flat plane with an animated texture, so they cost the server nothing.
                parts.append(dict(**{'from':[5-x,10.99,5-z]},to=[11-x,10.99,11-z],
                                  faces={k:dict(uv=[0,0,16,16],texture='#rotor') for k in ('up','down')}))
            pair(9,.1,z,3,.5,3,5)
        for i in (-2,0,2):box(i,3.1,-2,1,.35,3,0)
        pair(3,-1,-5.7,1.4,1,.5,5)
    if role=='burst':
        for x in (-2.55,2.55):
            box(x,0,5,4,4,4,1)
            barrel(x,0,10,9,2.2)
        box(0,5.4,1,4,1.8,3,2)
        box(0,5.4,2.6,3,.8,.4,5)
    if role=='siege':
        box(0,0,6,8,7,5,1)
        barrel(0,0,10,9,5)
        pair(3.6,0,8,1,4,4,5)
        for z in (11.6,13.5):box(0,0,z,7,6.7,1,2)
    if role=='slowness':
        for x in (-3,3):
            box(x,0,7,3,5,6,0)
            box(x,0,10,2,4,5,5)
            box(x,0,12.8,1,2,1,4)
        box(0,0,6,2,2,4,4)
    if role=='machine_gun':
        box(0,-3.6,2,5,2.5,6,2)
        for x in (-1.3,1.3):barrel(x,-3.8,7,7,1.1)
        box(0,4,-3,2,2,2,5)
        box(0,-3.6,-2.6,2.6,1.6,2.4,5)
    if role in ('rocket','faf_missile'):
        pair(5.5,-2,1,4,4.5,9.8,2)
        pair(5.5,-2,6,3.6,4,.4,0)
        for y in ([-2] if role=='rocket' else [-3,-1]):
            pair(5.5,y,6.6,1.6,1.6,1,5)
            pair(5.5,y,7.35,1,1,.6,4)
        pair(5.5,-2,-4.1,2.4,2.4,.5,5)
        if role=='faf_missile':
            box(0,-3.9,.5,3.4,1.8,3.4,2)
            box(0,-5,.5,2,.8,2,5)
            box(0,4,0,.8,3,.8,0)
            box(0,5.5,0,8,2,1,3)
            box(0,5.5,.6,6,.6,.3,5)
    if role=='mortar':
        box(0,4,-1,6,3,6,0)
        box(0,6,-1,5,5,5,2)
        box(0,8.1,-1,6,1,6,5)
        box(0,8.7,-1,4,.3,4,7)
        for z in (-2.2,0,2.2):box(0,-3.7,z,5,1.3,1.3,5)
    if role=='laser':
        for z,w,c in [(6,6,0),(7,5,3),(8,4,5),(8.7,2,6)]:
            box(0,0,z,w,w,1,c)
        pair(4,0,3,1,3,6,5)
        box(0,-3.8,1.2,2.6,1.6,9,2)
        box(0,-4.8,1,1.2,.5,7.6,5)
        box(0,0,-5.8,3,2,.7,5)
    if role=='lightning':
        pair(3.3,2,4,1.5,6,2,0)
        for h in (2,3.5,5):pair(3.3,h,4,3,.7,3.2,5)
        pair(3.3,6,4,1,1,1,6)
        for h,w in ((-3.6,4.4),(-4.7,3.4),(-5.8,2.4)):box(0,h,0,w,.6,w,5)
        box(0,-4.8,0,1.2,3.8,1.2,0)
        box(0,-6.9,0,1,.6,1,6)
    if role=='flamethrower':
        pair(4,-2,-1.1,3.2,4,9,5)
        for z in (-4,2):pair(4,-2,z,3.6,4.4,.8,0)
        barrel(0,-3.5,5,7,2.4)
        box(0,-4.8,8.75,1,1,.6,6)
    if role=='healing':
        z=7 if turret else 6.9
        box(0,0,z-1,7.2,6,2,2)
        cross(0,0,z+.23)
        pair(4,1,2,1.5,2,6,5)
        if not turret:box(0,-3.6,0,5,1,5,5)
    if role in ('shield_generator','teleport'):
        for x in (-4,4):
            box(x,-2,6,1.5,7,1.5,5)
            box(x,-5.5,6,2.5,1.5,2.5,3)
        box(0,-3.8,6,3,3,3,5)
        box(0,-3.8,7.6,1,1,.5,6)
        if role=='shield_generator':
            box(0,-6.5,6,7,1,2,3)
            box(0,3.65,0,7,1,7.2,5)
        else:pair(3,4,0,1,4,1,5)
    if not turret: textures['rotor']='ironroost:item/drone/rotor'
    path=ROOT/('ironroost/textures/'+tex+'.png')
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_bytes(palette(role,accent))
    display={'head':dict(translation=[0,5,0],scale=[1.1]*3),'gui':dict(rotation=[24,145,0],scale=[.57]*3)}
    if not turret: display['fixed']=dict(scale=[round(DRONE_SCALE/DRONE_DISPLAY_SCALE,4)]*3)
    check_overlaps(role,parts)
    emit('ironroost/models/'+tex+'.json',dict(credit='Ironroost contributors, GPL-3.0',textures=textures,elements=parts,display=display))

def model_of(path):
    return dict(type='minecraft:model',model=path)

def model(name):
    return model_of('minecraft:'+name)

def normal(item):
    if item=='player_head':
        return dict(type='minecraft:special',base='minecraft:item/template_skull',model=dict(type='minecraft:player_head'),
                    transformation=dict(left_rotation=[1,0,0,0],right_rotation=[0,0,0,1],scale=[1,1,1],translation=[.5,0,.5]))
    if item!='crossbow':
        return model(('item/' if item=='golden_apple' else 'block/')+item)
    pull=dict(type='minecraft:range_dispatch',property='minecraft:crossbow/pull',fallback=model('item/crossbow_pulling_0'),
              entries=[dict(threshold=t,model=model('item/crossbow_pulling_'+str(i))) for i,t in enumerate([.58,1],1)])
    idle=dict(type='minecraft:condition',property='minecraft:using_item',on_false=model('item/crossbow'),on_true=pull)
    return dict(type='minecraft:select',property='minecraft:charge_type',fallback=idle,
                cases=[dict(when=k,model=model('item/crossbow_'+v)) for k,v in [('arrow','arrow'),('rocket','firework')]])

def main():
    selections={}
    def select(item,key):
        selections.setdefault(item,[]).append(dict(when='ironroost:'+key,model=model_of('ironroost:item/'+key)))
    units=[('turret',k,v) for k,v in TURRETS.items()]+[('drone',k,'player_head') for k in DRONES]
    for (kind,name,item),accent in zip(units,ACCENTS,strict=True):
        build(kind,name,accent)
        key=kind+'/'+name
        select(item,key)
        if kind=='turret':
            build(kind,name,accent,base=True)
            select('blue_ice',key+'_base')
    sheet='ironroost/textures/item/drone/rotor.png'
    (ROOT/sheet).write_bytes(rotor())
    emit(sheet+'.mcmeta',dict(animation=dict(width=16,height=16,frametime=1)))
    for item,cases in selections.items():
        emit('minecraft/items/'+item+'.json',dict(model=dict(type='minecraft:select',property='minecraft:custom_model_data',
                                                             index=0,cases=cases,fallback=normal(item))))
if __name__=='__main__': main()

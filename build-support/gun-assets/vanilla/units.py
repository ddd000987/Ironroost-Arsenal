"""World units, compact inventory kits and visible projectiles."""
from math import cos, sin, pi
from mesh import (Mesh, WOOD, IRON, STEEL, DARK, VOID, STONE, COPPER, PATINA, GOLD, RED,
                  FIRE, LIGHT, ICE, SNOW, GREEN, SEA, TEAL, ENDER, ROPE, TNT, LEATHER, SIDES,
                  EMBER, HEART, FROST, ARCANE, SUN, GEM)

# Foundation, bearing, signal
TOWERS = {
    'rivet': (WOOD, STEEL, COPPER),
    'rapid': (WOOD, IRON, RED),
    'machine_gun': (STONE, COPPER, RED),
    'anti_air': (STONE, PATINA, GOLD),
    'siege': (DARK, STEEL, FIRE),
    'freeze': (TEAL, SNOW, ICE),
    'healing': (SEA, GOLD, GREEN),
}
GOLEMS = {
    'rivet': (STEEL, COPPER, FIRE),
    'machine_gun': (IRON, COPPER, RED),
    'mortar': (STONE, STEEL, FIRE),
    'faf_missile': (ENDER, PATINA, GREEN),
    'shield_generator': (SEA, TEAL, LIGHT),
    'laser': (DARK, GOLD, RED),
    'healing': (SNOW, GOLD, GREEN),
}


def turret(name):
    body, rim, jewel = TOWERS[name]
    shell, base, head = Mesh(), Mesh(), Mesh()
    parts = {'_shell': shell, '_base': base, '': head}
    if name == 'rivet':
        for suffix, mesh in parts.items():
            mesh.pneumatic(suffix.lstrip('_') or 'head')
        return turret_kit(parts, body, rim)
    b = shell.box
    b(body, 0,-6,0, 16.8,16.8,16.8)
    b(body, 0,-6.06 if name == 'anti_air' else -6.1,0, 16.6,16.6,16.6, 'y',45)
    core = dict(rapid=EMBER, anti_air=SUN, machine_gun=EMBER, siege=SUN, freeze=FROST, healing=HEART)[name]
    for y in (-13.12,.82):
        b(rim, 0,y,0, 18,2.42,18)
        b(rim, 0,y,0, 17.86,2.35,17.86,'y',45)
    for s in SIDES:
        b(rim, 0,-6,s*10.1, 4,6,3.8)
        b(core, 0,-6,s*12, 2.65,2.65,.61,'z',45)
        b(jewel,0,-6,s*11.56,1.13,10.84,1.11)
        b(rim, s*10.1,-6,0, 3.8,6,4)
        b(core, s*12,-6,0, .61,2.65,2.65,'x',45)
        b(jewel,s*11.56,-6,0,1.11,10.84,1.13)
        for k in SIDES:
            b(rim, s*7.4,-6,k*7.4, 2.4,12,2.4)
    if name == 'anti_air':
        import anti_air
        for part in ['base', 'head', *anti_air.MOVING]:
            mesh = base if part == 'base' else head if part == 'head' else Mesh()
            if part in anti_air.MOVING:
                parts['_'+part] = mesh
            palette = (DARK, STEEL, IRON, PATINA, COPPER, GOLD, SUN, VOID)
            if part.startswith('missile_'):
                palette = (ENDER, ARCANE, COPPER, PATINA, GOLD, GREEN, LIGHT, VOID)
            elif part == 'radar':
                palette = (DARK, COPPER, IRON, PATINA, GOLD, LIGHT, SUN, VOID)
            anti_air.build(part, mesh.box, palette, vanilla=True)
        return turret_kit(parts, body, rim)
    b = base.box
    b(DARK, 0,-9,0, 15,1.6,15)
    b(rim, 0,-7.8,0, 13,1.24,13)
    b(body, 0,-6.35,0, 10,1.82,10)
    for s in SIDES:
        b(rim, s*6.72,-3.42,0, 2.1,8.55,5.8)
        b(body, s*6.72,0,0, 2.4,4.5,4.5,'x',45)
        b(core, s*8,0,0, .88,2.8,2.8,'x',45)
        if name in ('rapid','machine_gun'):
            b(COPPER,s*6.8,-6,0,2.47,1.48,6.5)
            b(RED,s*7.85,-3.3,0,.67,4.34,.92)
    b = head.box
    b(rim, 0,0,0, 13.5,3,3)
    if name == 'rapid':
        b(WOOD, 0,0,2, 11,8,10)
        b(STEEL, 0,0,-3, 11.3,7,1.2)
        b(RED, 0,4.45,3, 3,1.4,4)
        b(COPPER,0,4.23,-.64,2.03,1.22,3.76)
        b(EMBER,0,4.75,-.64,1.08,.57,3.86)
        for s in SIDES:
            x = 3.2*s
            b(IRON, x,3.8,2, 3,2,6)
            tube = Mesh()
            parts['_left' if s<0 else '_right'] = tube
            tube.box(STEEL, x,0,-8, 4.4,4.4,14)
            tube.box(COPPER, x,0,-7.8, 5,5,2)
            tube.box(IRON, x,0,-13, 5,5,1.8)
            tube.box('cobblestone', x,0,-16.7, 5.8,5.8,4.6, front='dispenser_front')
    elif name == 'machine_gun':
        b(STONE, 0,0,2, 11,10,11)
        b(COPPER, 0,0,-3, 11.4,10.4,2)
        b(RED, 0,0,7.6, 6,6,1,'z',45)
        b(COPPER, 0,4.9,2, 4,2,6)
        for s in SIDES:
            b(STEEL,s*4.25,5,2,2.95,2.7,6.4)
            for j in range(3):
                b(COPPER,s*4.25,6.17,j*2,3.12,.83,1.2)
        b(EMBER,0,5.13,-1.16,2.73,.93,.64)
        rotor = parts['_rotor'] = Mesh()
        rotor.box(STEEL, 0,0,-9, 2.7,2.7,11)
        for z in (-6,-14):
            rotor.ring(COPPER, 0,0,z, 4.6,1.45,2)
        for i in range(6):
            x,y = (3.17*f(i*pi/3) for f in (sin,cos))
            rotor.box(IRON, x,y,-11.5, 2.3,2.3,15)
            rotor.box(STEEL, x,y,-17.8, 2.59,2.59,2.3)
            rotor.box(VOID, x,y,-19, 1.68,1.68,.3)
        rotor.box(RED, 0,0,-15, 2.46,2.46,2)
    elif name == 'siege':
        b(DARK, 0,0,-4, 10.9,10.9,24)
        for z in (6,-4,-14):
            head.ring(STEEL, 0,0,z, 6,1.7,2.1)
        b(STEEL, 0,0,-17.4, 12,12,3.2)
        b(VOID, 0,0,-19, 9,9,.5)
        b(TNT, 0,0,8.5, 7,7,3)
        for z in (-13.5,5.5):
            b(COPPER,0,0,z,11.61,11.61,1.57)
            head.ring(COPPER,0,0,z,6.36,1.52,1.67)
        head.ring(EMBER,0,0,-19.11,4.86,.68,.65)
        for i in range(5):
            b(EMBER,(-1)**i*.86,5.48,-10.93+i*2,3.57,.47,.95,'y',45 if i%2 else -45)
        for s in SIDES:
            b('magma', s*5.55,0,-9, .64,3.5,6,full=True)
            b(EMBER,s*5.88,0,-9,.43,1.07,5.87)
    else:
        b(body, 0,0,2, 9,8,8)
        head.ring(rim, 0,0,-3, 5,1.65,3)
        b(LIGHT, 0,0,-4, 5,5,5,'z',45)
        b(jewel, 0,0,-10, 4.4,4.4,9,'z',45)
        b(LIGHT, 0,0,-15, 3,3,3.6,'z',45)
        b(core, 0,0,-17.8, 1.7,1.7,2.5,'z',45)
        if name == 'freeze':
            for s in SIDES:
                b(ICE, s*4.8,0,-8, 2.8,4,10,'y',-22.5*s)
                b(SNOW, s*6.6,0,-13, 1.8,2.2,4)
                for i in range(3):
                    h=3.4+((i+int(s))%4)*1.36 + s*.66
                    x=s*(2+i*.65)
                    b(ICE,x,3+h*.35,i*2-1,1.67,h,1.93,'z',-22.5*s)
                    b(FROST,x+s*h*.19,3+h*.81,i*2-1,1.13,1.2,1.38,'z',-22.5*s)
                b(FROST,s*5.6,0,-10,.82,1.17,7.2,'y',-22.5*s)
        else:
            head.ring(GOLD, 0,0,-11, 4.8,1.25,1.5)
            head.ring(HEART,0,0,-10.85,3.76,.68,1.1)
            for s in SIDES:
                b(GOLD,s*3.46,4.34,1,1.32,5.9,2.2,'z',-22.5*s)
                b(HEART,s*4.59,7.03,1,2.18,2.18,2.44,'z',45)
                b(TEAL,s*2.9,2,4,2.04,5.34,1.2)
            for s in SIDES:
                b(GREEN, s*4.8,0,-11, 2.3,2.3,2.3,'z',45)
            b(GREEN, 0,5,2, 2,5,2)
            b(GREEN, 0,5,2, 5,2,2.1)
    return turret_kit(parts, body, rim)


def turret_kit(parts, body, rim):
    kit = Mesh()
    for suffix, piece in parts.items():
        if suffix != '_shell':
            kit.parts.extend(piece.parts)
    if '_radar' not in parts:
        kit.box(body, 0,-11,0, 16,3,16)
        kit.box(rim, 0,-13,0, 17,1.6,17)
    return parts, kit


GUN = -3.5    # height of the middle of the machine gun's rotor, the same in both styles (../editions.py)


def golem_gun(m, y):
    """Boxes of the machine gun with its middle at height y: drawn large, and shrunk towards the golem's front."""
    k = .68
    def b(mat, x,h,z, w,t,d, *turn):
        m.box(mat, x*k,y+h*k,-4.4+(z+4.4)*k, w*k,t*k,d*k, *turn)
    return b


def golem_rotor(m, y=0):
    """The machine gun's barrels, which the plugin turns about the middle of the model."""
    b = golem_gun(m, y)
    b(STEEL, 0,0,-7, 1.2,1.2,5.6)
    for i in range(6):
        x, h = 1.3*sin(i*pi/3), 1.3*cos(i*pi/3)
        b(IRON, x,h,-7.4, .95,.95,6.2)
        b(VOID, x,h,-10.55, .6,.6,.14)
    for z in (-5.4,-9.4):
        m.ring(COPPER, 0,y,-4.4+(z+4.4)*.68, 1.17,.38,.61)
    b(RED, 0,0,-9.9, 1,1,.9)


def golem(name, gun=True, broken=False):
    m = Mesh()
    b = m.box
    if name == 'rivet':
        m.pneumatic('drone', broken)
        return m
    body, trim, eye = GOLEMS[name]
    b(body, 0,0,0, 9,8,8)
    b(trim, 0,3.8,0, 10,1.45,9)
    b(trim, 0,-3.8,0, 9.6,1.25,8.5)
    b(DARK, 0,.25,-4, 7,4.5,1)
    rune = dict(machine_gun=EMBER,laser=SUN,healing=HEART,faf_missile=ARCANE,
                mortar=SUN,shield_generator=FROST)[name]
    b(rune, 0,.25,-4.65, 3,3,.85,'z',45)
    b(trim,0,0,4.19,4.15,4.15,1.15,'z',45)
    b(rune,0,0,4.84,2.61,2.61,.54,'z',45)
    b(trim,0,-4.56,0,4.3,1.41,4.3,'y',45)
    b(rune,0,-5.48,0,2.69,1.39,2.69,'y',45)
    if not broken:
        b(LIGHT, -.42,.76,-5.13, 1.2,1.2,.25)
    for s in SIDES:
        b(trim, s*5,0,0, 2,4,4,'x',45)
        b(eye, s*6,0,0, .84,2,2,'x',45)
        if broken and s==1:
            if name == 'machine_gun':
                b(COPPER,6.8,-.6,0,4,2,5,'z',-22.5)
                b(IRON,8.8,-2,0,1.4,2.7,5.4,'z',-45)
                b(RED,7,-2.9,-1.6,.56,3,.56,'z',22.5)
                b(VOID,6,-2.4,-.46,.6,3.7,.6)
                continue
            if name == 'healing':
                # Broken fan with a single gold pin and two drooping feathers.
                b(GOLD,7.7,-.8,0,5,.91,2.14,'z',-22.5)
                b(SNOW,7,-.77,0,1.95,4.4,1.75,'z',22.5)
                b(LIGHT,9.2,-2,0,1.76,3,1.75,'z',45)
                b(HEART,7.3,-.1,-1.1,1.38,1.38,.63,'z',45)
                b(GOLD,3,5,0,1.4,1.6,2,'z',-22.5)
                continue
            if name == 'shield_generator':
                b(TEAL,7.6,1.3,0,3,6,8,'z',-22.5)
                b(GOLD,6.56,-1.4,0,3.55,1.13,8.58,'z',-22.5)
                b(SEA,6.29,-2.6,0,2,2,6,'z',-22.5)
                b(TEAL,6,4.4,0,5,2,7,'z',22.5)
                b(FROST,7.6,1.3,-4.42,1.67,2.19,.91,'z',45)
                continue
            if name == 'laser':
                b(GOLD,7,-1.9,0,1.7,6.6,3,'z',-45)
                b(RED,7,-1.9,-1.6,.67,6.1,.48,'z',-45)
                b(IRON,9.5,.6,0,1.9,.62,3.12,'z',-45)
                continue
        if name == 'healing':
            b(GOLD,s*8,1,0,5.8,.82,2.14,'z',22.5*s)
            b(HEART,s*9,3.6,-1,1.38,1.38,.63,'z',45)
            for i in range(3):
                b(LIGHT if i != 1 else SNOW, s*(7+1.88*i),1.3+i,0, 2,5,1.75,'z',-22.5*s)
            b(GOLD, s*3,6,0, 1.4,3,2,'z',-22.5*s)
        elif name == 'shield_generator':
            b(GOLD,s*8,-3.63,0,3.46,1.13,8.58)
            b(FROST,s*8,1,-4.56,1.67,2.19,.52,'z',45)
            b(TEAL, s*8,0,0, 3,9,8)
            b(SEA, s*8,-5,0, 2,3,6)
            b(LIGHT, s*8,.4,-4, 2,5,1)
            b(TEAL, s*6,5,0, 5,2,7,'z',-22.5*s)
        elif name == 'faf_missile':
            b(GOLD,s*8,0,0,5.32,1,9.29)
            if broken and s==1:
                b(GEM,8,5.39,1,1.6,.63,2.8)
                b(PATINA,10.61,6.74,0,4.96,.68,8.98,'z',45)
            else:
                b(GEM,s*8,5.58,1,1.83,1.84,3.61,'z',45)
            for y in (-2.8,2.8):
                b(PATINA, s*8,y,0, 5,5,9)
                b(DARK, s*8,y,-4.6, 4,4,.65)
                if broken and s==1 and y>0:
                    b(VOID,8,y,-4.97,3.1,3.1,.19)
                    for side in SIDES:
                        b(IRON,8+side*1.74,y,-5.28,.48,3.92,.81)
                        b(IRON,8,y+side*1.74,-5.28,3,.48,.81)
                    continue
                b(ROPE, s*8,y,-5.65, 2.8,2.8,2)
                b(RED, s*8,y,-7, 2,2,1.2)
        elif name == 'mortar':
            b(COPPER,s*6.5,-1.42,0,3.47,1.63,6.65)
            b(SUN,s*6.5,-1.42,-3.46,1.15,1.15,.52,'z',45)
            b(STEEL, s*6.5,-1,0, 3,6,6)
            b(FIRE, s*6.5,-4,0, 2,2,4)
        elif name == 'laser':
            b(RED,s*6.9,0,-1.6,.67,9.93,.48,'z',-22.5*s)
            b(GOLD, s*7,0,0, 1.7,11,3,'z',-22.5*s)
            b(RED, s*9,5,0, 2.4,2.4,3,'z',45)
        else:
            b(COPPER, s*7,1,0, 6,2,5,'z',22.5*s)
            b(IRON, s*10,2,0, 2,2,6)
    if name == 'machine_gun':
        for s in SIDES:
            if broken and s==1:
                continue
            b(IRON,s*9.59,3.41,0,1.7,3.28,2.48,'z',-22.5*s)
        g = golem_gun(m, GUN)
        g(STEEL, 0,0,-2.4, 3.8,3.8,5)
        g(COPPER,0,0,-4.5, 4.15,4.15,.9)
        g(RED, 0,-1.95,-2.6, 1.6,.4,2.4)
        if gun:
            golem_rotor(m, GUN)
    elif name == 'healing':
        b(GREEN, 0,5.7,0, 1.8,5,1.8)
        b(GREEN, 0,6.4,0, 5,1.8,1.9)
        b(GOLD, 0,-5,0, 3,3,3,'z',45)
    elif name == 'mortar' and broken:
        # The chimney has buckled at its base.
        b(STONE,1.22,6.16,0,7,6,7,'z',-22.5)
        b(COPPER,1.56,6.97,0,7.61,1.24,7.61,'z',-22.5)
        b(IRON,2.37,8.93,0,8,1.8,8,'z',-22.5)
        b(VOID,2.72,9.77,0,6,.32,6,'z',-22.5)
    elif name == 'mortar':
        b(COPPER,0,6.81,0,7.61,1.24,7.61)
        b(STONE, 0,6,0, 7,6,7)
        b(IRON, 0,9,0, 8,1.8,8)
        b(VOID, 0,9.9,0, 6,.32,6)
    elif name == 'laser':
        m.ring(GOLD, 0,.25,-5, 4.2,1.3,2.2)
        if broken:
            del m.parts[-7:-5]
            b(GOLD,4.73,-.77,-5,1,2.42,1.31,'z',-22.5)
        b(RED, 0,.25,-5.7, 4.1,4.1,2,'z',45)
        b(SUN, 0,.25,-6.7, 2,2,.6,'z',45)
    elif name == 'faf_missile':
        b(ENDER, 0,5.2,0, 5,5,5,'z',45)
        b(ARCANE, 0,5.2,-2.5, 2,2,1,'z',45)
    else:
        m.ring(GOLD,0,.25,-5,4.56,.87,1.23)
        if broken:
            del m.parts[-7:-5]
            b(GOLD,4.73,-.77,-5,1,2.42,1.31,'z',-22.5)
        b(TEAL, 0,-5.65,0, 5,3,5)
        b(LIGHT, 0,-7.45,0, 3,1,3)
    return m


# What a wreck's blocks looked like before the fire, for the textures of its own it wears (generate.py draws them).
CHARRED = {
    IRON: 'd8d8d8', STEEL: '55555a', DARK: '35303a', VOID: '101014', STONE: '4c4c52', COPPER: 'c06c50', PATINA: '6f9b6c',
    GOLD: 'f6d03c', RED: 'b01808', FIRE: 'f09050', LIGHT: 'c4d6d0', SEA: '386c5c', TEAL: '63a89c', SNOW: 'eef6f6',
    GREEN: '2ac060', ENDER: '2c6c68', ROPE: 'e8e8e8', GEM: '8c64c4',
    EMBER: 'ff5423', HEART: '32ea85', FROST: '58c8ff', ARCANE: 'b477ff', SUN: 'ffb735',
}
LAMPS = (EMBER, HEART, FROST, ARCANE, SUN, LIGHT)
SCRATCH = 'scratch'     # bare metal


def wreck(name):
    """Use original blocks away from the damaged shoulder and static stones in place of lights."""
    m = golem(name, broken=True)
    for part in m.parts:
        x,y,z = [(a+b)/2-8 for a,b in zip(part['from'],part['to'])]
        for side, face in part['faces'].items():
            material = face['texture'][1:]
            if material not in CHARRED:
                continue
            if material in (*LAMPS, FIRE) or x>4.5 or (x==0 and y>=0 and side in ('up','east','north')):
                face['texture'] = '#wreck/' + material.split('/')[-1]
                if side=='north':
                    u,v,r,t = face['uv']
                    face['uv'] = [r,v,u,t]
    if name == 'rivet':
        return m
    # Pair the cut with a narrow polished edge. The mortar takes the hit on its barrel.
    if name == 'mortar':
        m.box(VOID,2.04,6.71,-3.86,5.8,.63,.26,'z',22.5)
        m.box('wreck/'+SCRATCH,2,6.96,-3.99,5.3,.21,.14,'z',22.5)
    else:
        cuts = {
            'machine_gun': ((2,-1.85,6.4),(3.3,-1.42,3.45)),
            'healing': ((3.26,-2.38,3.74),),
            'laser': ((1.5,-1.3,7.85),(3.3,-1.3,3.16)),
            'shield_generator': ((1.2,-2.11,5.77),),
            'faf_missile': ((3.44,-2.51,3.58),),
        }
        for x,z,length in cuts[name]:
            m.box(VOID,x,4.55,z,length,.15,.55,'y',45)
            m.box('wreck/'+SCRATCH,x+.17,4.63,z+.17,length-.42,.12,.2,'y',45)
    return m


def rocket(guided):
    m = Mesh()
    b = m.box
    b(ENDER if guided else ROPE, 0,-1,0, 4,9,4)
    b(GOLD, 0,-4,0, 4.4,1,4.4)
    b(PATINA if guided else RED, 0,4,0, 5,2,5)
    b(GOLD,0,2.87,0,4.43,.74,4.43)
    b(ARCANE if guided else EMBER,0,.1,0,4.28,1.24,4.28)
    b(GREEN if guided else RED, 0,6,0, 3,2,3)
    b(LIGHT if guided else GOLD, 0,7.5,0, 1,1,1)
    for s in SIDES:
        b(COPPER, 2.4*s,-4.9,0, 1.2,4,1,'z',s*22.5)
        b(COPPER, 0,-4.9,2.4*s, 1,4,1.2,'x',-s*22.5)
    b(SUN, 0,-6.34,0, 2.5,2,2.5)
    return m


def projectile(name):
    if name in ('rocket','missile'):
        return rocket(name == 'missile')
    m = Mesh()
    if name == 'guided':
        from guns import missile        # the same shape as in the other style
        missile(m.box, (SEA, COPPER, IRON, LIGHT, SUN, GOLD))
        return m
    if name == 'bomblet':
        # One stick of the bundle, with its strap.
        m.box(TNT, 0,-.6,0, 6,9.6,6)
        m.box(LEATHER, 0,-2.6,0, 6.5,1.3,6.5)
        m.box(LEATHER, 0,1.6,0, 6.5,1.3,6.5)
        m.box(STEEL, 0,4.6,0, 4.2,.9,4.2)
        m.box(SUN, 0,5.7,0, 1.6,1.4,1.6)
    elif name == 'airstrike':
        m.box(TNT, 0,0,0, 14,14,14)
        m.box(STEEL, 0,-6.7,0, 14.5,1.8,14.5)
        m.box(SUN, 0,7.6,0, 3,2,3)
        m.box(COPPER,0,5.4,0,14.42,1.2,14.42)
    else:
        core, rim = {'rapid': (FIRE,GOLD), 'siege': (TNT,DARK), 'mortar': (STONE,FIRE)}[name]
        m.box(core, 0,0,0, 10,10,10)
        m.ring(rim, 0,0,0, 6,2,8)
        for s in SIDES:
            m.box(SUN if name=='rapid' else EMBER, 0,0,s*5, 4,4,1,'z',45)
    return m

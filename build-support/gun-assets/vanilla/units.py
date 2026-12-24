"""World units, compact inventory kits and visible projectiles."""
from math import cos, sin, pi
from mesh import (Mesh, WOOD, IRON, STEEL, DARK, VOID, STONE, COPPER, PATINA, GOLD, RED,
                  FIRE, LIGHT, ICE, SNOW, GREEN, SEA, TEAL, ENDER, ROPE, TNT, SIDES)

# Foundation, bearing, signal
TOWERS = {
    'rapid': (WOOD, IRON, RED),
    'machine_gun': (STONE, COPPER, RED),
    'siege': (DARK, STEEL, FIRE),
    'slowness': (TEAL, SNOW, ICE),
    'healing': (SEA, GOLD, GREEN),
}
GOLEMS = {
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
    b = shell.box
    # Shell pivot is 12 units below the bearing. Ground is local -14.4.
    b(body, 0,-6,0, 16.8,16.8,16.8)
    b(body, 0,-6.1,0, 16.6,16.6,16.6, 'y',45)
    for y in (-13.12,.82):
        b(rim, 0,y,0, 18,2.42,18)
        b(rim, 0,y,0, 17.86,2.35,17.86,'y',45)
    for s in SIDES:
        b(rim, 0,-6,s*10.1, 4,6,3.8)
        b(jewel, 0,-6,s*12, 2.65,2.65,.61,'z',45)
        b(rim, s*10.1,-6,0, 3.8,6,4)
        b(jewel, s*12,-6,0, .61,2.65,2.65,'x',45)
        for k in SIDES:
            b(rim, s*7.4,-6,k*7.4, 2.4,12,2.4)
    b = base.box
    b(DARK, 0,-9,0, 15,1.6,15)
    b(rim, 0,-7.8,0, 13,1.24,13)
    b(body, 0,-6.35,0, 10,1.82,10)
    for s in SIDES:
        b(rim, s*6.72,-3.42,0, 2.1,8.55,5.8)
        b(body, s*6.72,0,0, 2.4,4.5,4.5,'x',45)
        b(jewel, s*8,0,0, .88,2.8,2.8,'x',45)
    b = head.box
    b(rim, 0,0,0, 13.5,3,3)
    if name == 'rapid':
        b(WOOD, 0,0,2, 11,8,10)
        b(STEEL, 0,0,-3, 11.3,7,1.2)
        b(RED, 0,4.45,3, 3,1.4,4)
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
        for s in SIDES:
            b(FIRE, s*5.55,0,-9, .64,2.5,5)
    else:
        b(body, 0,0,2, 9,8,8)
        head.ring(rim, 0,0,-3, 5,1.65,3)
        b(LIGHT, 0,0,-4, 5,5,5,'z',45)
        b(jewel, 0,0,-10, 4.4,4.4,9,'z',45)
        b(LIGHT, 0,0,-15, 3,3,3.6,'z',45)
        b(jewel, 0,0,-17.8, 1.7,1.7,2.5,'z',45)
        if name == 'slowness':
            for s in SIDES:
                b(ICE, s*4.8,0,-8, 2.8,4,10,'y',-22.5*s)
                b(SNOW, s*6.6,0,-13, 1.8,2.2,4)
                b(ICE, s*2,5,2, 2,5,3,'z',-22.5*s)
        else:
            head.ring(GOLD, 0,0,-11, 4.8,1.25,1.5)
            for s in SIDES:
                b(GREEN, s*4.8,0,-11, 2.3,2.3,2.3,'z',45)
            b(GREEN, 0,5,2, 2,5,2)
            b(GREEN, 0,5,2, 5,2,2.1)
    kit = Mesh()
    for suffix, piece in parts.items():
        if suffix != '_shell':
            kit.parts.extend(piece.parts)
    kit.box(body, 0,-11,0, 16,3,16)
    kit.box(rim, 0,-13,0, 17,1.6,17)
    return parts, kit


def golem(name):
    m = Mesh()
    b = m.box
    body, trim, eye = GOLEMS[name]
    b(body, 0,0,0, 9,8,8)
    b(trim, 0,3.8,0, 10,1.45,9)
    b(trim, 0,-3.8,0, 9.6,1.25,8.5)
    b(DARK, 0,.25,-4, 7,4.5,1)
    b(eye, 0,.25,-4.65, 3,3,.85,'z',45)
    b(LIGHT, -.42,.76,-5.13, 1.2,1.2,.25)
    for s in SIDES:
        b(trim, s*5,0,0, 2,4,4,'x',45)
        b(eye, s*6,0,0, .84,2,2,'x',45)
        if name == 'healing':
            for i in range(3):
                b(LIGHT if i != 1 else SNOW, s*(7+1.88*i),1.3+i,0, 2,5,1.75,'z',-22.5*s)
            b(GOLD, s*3,6,0, 1.4,3,2,'z',-22.5*s)
        elif name == 'shield_generator':
            b(TEAL, s*8,0,0, 3,9,8)
            b(SEA, s*8,-5,0, 2,3,6)
            b(LIGHT, s*8,.4,-4, 2,5,1)
            b(TEAL, s*6,5,0, 5,2,7,'z',-22.5*s)
        elif name == 'faf_missile':
            for y in (-2.8,2.8):
                b(PATINA, s*8,y,0, 5,5,9)
                b(DARK, s*8,y,-4.6, 4,4,.65)
                b(ROPE, s*8,y,-5.65, 2.8,2.8,2)
                b(RED, s*8,y,-7, 2,2,1.2)
        elif name == 'mortar':
            b(STEEL, s*6.5,-1,0, 3,6,6)
            b(FIRE, s*6.5,-4,0, 2,2,4)
        elif name == 'laser':
            b(GOLD, s*7,0,0, 1.7,11,3,'z',-22.5*s)
            b(RED, s*9,5,0, 2.4,2.4,3,'z',45)
        else:
            b(COPPER, s*7,1,0, 6,2,5,'z',22.5*s)
            b(IRON, s*10,2,0, 2,2,6)
            b(WOOD, s*4,-5.4,-5, 8,1.6,2)
            b(COPPER, s*8,-5.4,-4, 1.55,2.2,4.4)
    if name == 'machine_gun':
        b(STEEL, 0,-5.5,-2, 3.25,3,12)
        b(RED, 0,-5.5,-8.25, 2,2,.6)
    elif name == 'healing':
        b(GREEN, 0,5.7,0, 1.8,5,1.8)
        b(GREEN, 0,6.4,0, 5,1.8,1.9)
        b(GOLD, 0,-5,0, 3,3,3,'z',45)
    elif name == 'mortar':
        b(STONE, 0,6,0, 7,6,7)
        b(IRON, 0,9,0, 8,1.8,8)
        b(VOID, 0,9.9,0, 6,.32,6)
    elif name == 'laser':
        m.ring(GOLD, 0,.25,-5, 4.2,1.3,2.2)
        b(RED, 0,.25,-5.7, 4.1,4.1,2,'z',45)
        b(FIRE, 0,.25,-6.7, 2,2,.6,'z',45)
    elif name == 'faf_missile':
        b(ENDER, 0,5.2,0, 5,5,5,'z',45)
        b(GREEN, 0,5.2,-2.5, 2,2,1,'z',45)
    else:
        b(TEAL, 0,-5.65,0, 5,3,5)
        b(LIGHT, 0,-7.45,0, 3,1,3)
    return m


def rocket(guided):
    m = Mesh()
    b = m.box
    b(ENDER if guided else ROPE, 0,-1,0, 4,9,4)
    b(GOLD, 0,-4,0, 4.4,1,4.4)
    b(PATINA if guided else RED, 0,4,0, 5,2,5)
    b(GREEN if guided else RED, 0,6,0, 3,2,3)
    b(LIGHT if guided else GOLD, 0,7.5,0, 1,1,1)
    for s in SIDES:
        b(COPPER, 2.4*s,-4.9,0, 1.2,4,1,'z',s*22.5)
        b(COPPER, 0,-4.9,2.4*s, 1,4,1.2,'x',-s*22.5)
    b(FIRE, 0,-6.34,0, 2.5,2,2.5)
    return m


def projectile(name):
    if name in ('rocket','missile'):
        return rocket(name == 'missile')
    m = Mesh()
    if name == 'airstrike':
        m.box(TNT, 0,0,0, 14,14,14)
        m.box(STEEL, 0,-6.7,0, 14.5,1.8,14.5)
        m.box(FIRE, 0,7.6,0, 3,2,3)
    else:
        core, rim = {'rapid': (FIRE,GOLD), 'siege': (TNT,DARK), 'mortar': (STONE,FIRE)}[name]
        m.box(core, 0,0,0, 10,10,10)
        m.ring(rim, 0,0,0, 6,2,8)
        for s in SIDES:
            m.box(rim, 0,0,s*5, 4,4,1,'z',45)
    return m

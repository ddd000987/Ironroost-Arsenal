"""Inventory supplies and the golem control talisman."""
from mesh import (Mesh, OAK, WOOD, BARK, IRON, STEEL, DARK, STONE, COPPER, PATINA, GOLD,
                  RED, FIRE, LIGHT, GREEN, GEM, ENDER, ROPE, LEATHER, SIDES)
from units import rocket

AMMO = ('pistol-round rifle-round shotgun-shell light-shell heavy-shell rocket '
        'energy-cell infinite-box ammo-bag ammo-crate').split()


def supply(name):
    m = Mesh()
    b = m.box
    if name == 'rocket':
        return rocket(False)
    if name.endswith('-round'):
        long = name == 'rifle-round'
        for x in ([-2.3,2.3] if long else [0]):
            y = 0 if not long else x*.56
            b(WOOD if long else OAK, x,y,0, 1.75,9,1.75)
            b(IRON, x,y+4,0, 3.5,3,3.5)
            b(STEEL, x,y+6,0, 1.8,1.6,1.8)
            b(ROPE, x,y-4,0, 3.4,3,1.1)
            b(RED if long else COPPER, x,y-2.46,0, 2.5,1,2.5)
    elif name == 'shotgun-shell':
        b(LEATHER, 0,-1,0, 7,7,6)
        b(GOLD, 0,2.6,0, 6,1.3,5.5)
        for x in SIDES:
            for z in SIDES:
                b(IRON, x*1.4,3.7,z*1.34, 2.5,2.5,2.5)
        b(RED, 0,-1,0, 7.4,1.65,6.4)
    elif name in ('light-shell','heavy-shell'):
        heavy = name == 'heavy-shell'
        b(STONE if heavy else COPPER, 0,-1,0, 8,8,8)
        b(STEEL if heavy else GOLD, 0,-1,0, 8.4,2,8.4)
        b(RED if heavy else FIRE, 0,-1,-4.35, 3,3,.66,'z',45)
        b(DARK, 0,3.5,0, 4,1.4,4)
        b(ROPE, 0,5,0, 1,2.5,1,'z',-22.5)
    elif name == 'energy-cell':
        b(GEM, 0,0,0, 6,6,6,'z',45)
        for s in SIDES:
            b(GOLD, 0,s*4,0, 4,1.55,5)
            b(LIGHT, 0,s*5.54,0, 2.5,1.8,2.5)
            b(LIGHT, 0,0,s*3, 2,2,.6,'z',45)
    elif name == 'ammo-bag':
        b(LEATHER, 0,-1,0, 9,7,7)
        b(BARK, 0,-4.45,0, 8,1.2,6.8)
        b(ROPE, 0,2.62,0, 6,1.6,5)
        b(LEATHER, 0,4,0, 8,1.6,6)
        for s in SIDES:
            b(OAK, s*2,5.3,0, 1.35,4,1.35,'z',-22.5*s)
            b(ROPE, s*2.6,6.64,0, 2.2,1.8,1.7)
        b(GOLD, 0,.2,-3.72, 2.6,2.6,.7,'z',45)
    elif name in ('ammo-crate','infinite-box'):
        magic = name == 'infinite-box'
        wood, trim = (ENDER,GOLD) if magic else (WOOD,IRON)
        b(wood, 0,-.5,0, 12,9,9)
        for s in SIDES:
            b(trim, s*4,0,0, 1.25,10.6,9.6)
            b(DARK, 0,2,s*4.58, 12.2,1,.45)
        b(wood, 0,4.15,0, 12.4,1.8,9.32)
        b(GREEN if magic else COPPER, 0,1,-4.9, 3,3.25,1,'z',45 if magic else 0)
        if magic:
            for s in SIDES:
                m.ring(LIGHT, 1.76*s,-1.95,-5, 1.45,.62,.6)
    elif name == 'controller':
        b(PATINA, 0,0,0, 8,8,2,'z',45)
        m.ring(GOLD, 0,0,-1, 4.9,1.1,1.1)
        b(DARK, 0,0,-1.22, 4.7,4.7,1,'z',45)
        b(RED, 0,0,-2, 3,3,.85,'z',45)
        b(GOLD, 0,5.3,0, 2,2,1.6)
        m.ring(COPPER, 0,7,0, 1.4,.8,1.2)
    else:
        raise ValueError(name)
    return m

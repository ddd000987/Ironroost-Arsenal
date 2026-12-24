"""The five bows share a lock and sight line. The remaining arms use powder or fireworks."""
from mesh import (Mesh, OAK, WOOD, BARK, IRON, STEEL, DARK, VOID, COPPER, PATINA, GOLD,
                  RED, FIRE, LIGHT, GEM, ROPE, TNT, LEATHER, SIDES)

# Height relative to the item pivot. The larger spyglass needs a higher mount.
SIGHT = 5.18
NOTCH = 4.24
BOWS = {
    # reach, half span, stock length, limb, trim
    'pistol': (7, 5, 4, OAK, IRON),
    'smg': (9, 6, 6, PATINA, COPPER),
    'rifle': (13, 9, 11, WOOD, COPPER),
    'marksman-rifle': (15, 10, 12, BARK, GOLD),
    'sniper': (18, 12, 14, IRON, COPPER),
}


def sight(m, reach, scope, metal):
    b = m.box
    if scope:
        # Open spyglass. No lens plane through the crosshair.
        length = 7 if reach == 18 else 4
        b(STEEL, 0, 3.17, 0, 1.35, 2.3, length-1)
        m.ring(metal, 0, SIGHT, 0, 1.55, .52, length)
        for s in SIDES:
            m.ring(GOLD, 0, SIGHT, s*length/2, 1.6, .72, .78)
            b(GEM, s*1.96, SIGHT, .2, .48, .85, 1.6)
    else:
        b(metal, 0, 2.78, 1.25, 2.92, 1.32, 1)
        for s in SIDES:
            b(STEEL, s*1.04, 3.89, 1.25, .56, 1.33, 1.1)
            b(IRON, s*1.04, 4.48, 1.25, .62, .32, 1.15)
    height = SIGHT if scope else NOTCH
    b(STEEL, 0, (height+1.53)/2, -reach+1, .65, height-2.74, .72)
    b(GOLD if scope else RED, 0, height-.45, -reach+1, .48, .52, .56)


def bow(m, name):
    b = m.box
    reach, span, stock, limb, trim = BOWS[name]
    heavy = name in ('sniper', 'marksman-rifle')
    b(BARK if heavy else WOOD, 0, .8, (stock-reach)/2, 2.5, 2.5, stock+reach)
    b(trim, 0, 1, -reach+1, 3.2, 3, 2.15)
    b(STEEL, 0, 1.1, .25, 2.9, 2.5, 4)
    b(OAK, 0, 2.24, -reach/2, .48, .42, reach-1)
    b(IRON, 0, 2.3, -reach+.12, .88, .48, 1.5)
    for s in SIDES:
        # Swept tips and taut bowstring.
        b(limb, s*span*.32, 1, -reach+1, span*.64, 1.8, 1.6)
        b(limb, s*span*.8, 1, -reach+1+span*.17, span*.53, 1.55, 1.5, 'y', -45*s)
        b(trim, s*span*.98, 1, -reach+1+span*.36, 1.3, 2, 1.6)
        b(ROPE, s*span*.49, 1.72, -reach+1+span*.56, span*1.07, .27, .27, 'y', 22.5*s)
        b(trim, s*1.51, 1, .5, .45, 1.65, 1.65, 'x', 45)
        b(RED if not heavy else GEM, s*1.8, 1, .5, .28, .94, .94, 'x', 45)
    if name != 'pistol':
        b(limb if not heavy else WOOD, 0, -.36, stock-1.9, 2.75, 2.8, 4.1)
        b(trim, 0, .04, stock, 3.05, 4.12, .85)
        if name != 'sniper':
            size = 4.6 if name == 'rifle' else 3.3
            b(WOOD, 0, -1.65, -2.85, 2.6, size, 3.05, 'x', 22.5)
            b(trim, 0, -1.5-size*.45, -2.85-size*.18, 2.85, .94, 3.35, 'x', 22.5)
            b(RED, 0, -.54, -2.6, 2.92, .58, 3.3)
        else:
            for s in SIDES:
                b(IRON, s*2, -.42, -9, .8, 2.2, 7)
                b(COPPER, s*2, -.42, -11, 1.1, 2.5, 1)
    if name == 'smg':
        b(COPPER, 0, -.45, -7.6, 10.2, .95, 1.1)
    sight(m, reach, heavy, trim)


def firearm(name):
    m = Mesh()
    b = m.box
    b(WOOD, 0, -2, 2.25, 1.95, 5.05, 2.25, 'x', -22.5)
    b(BARK, 0, -4.21, 3.17, 2.24, .87, 2.6, 'x', -22.5)
    b(GOLD, 0, -1, .32, .56, 1.65, .58, 'x', 22.5)
    if name in BOWS:
        bow(m, name)
        return m
    reach = {'revolver': 9, 'shotgun': 14, 'lmg': 16, 'rocket-launcher': 14}[name]
    if name == 'rocket-launcher':
        b(PATINA, 0, .84, 0, 4.7, 4.7, 26)
        for z in (-12.5,-5,4,12.5):
            b(COPPER, 0, .84, z, 5.25, 5.25, 1.5)
        b(VOID, 0, .84, -13.35, 4, 4, .4)
        b(ROPE, 0, .84, -13.8, 2.85, 2.85, .8)
        b(RED, 0, .84, -14.5, 3.4, 3.4, 1.2)
        b(RED, 0, .84, -15.65, 1.95, 1.95, 1.25)
        for s in SIDES:
            b(GOLD, 2.38*s, .84, -.5, .52, 2.5, 2.5, 'x', 45)
            b(RED, 2.7*s, .84, -.5, .32, 1.4, 1.4, 'x', 45)
    else:
        sidearm = name == 'revolver'
        back = 4 if sidearm else 11
        b(BARK, 0, .6, (back-4)/2, 2.65, 2.65, back+4)
        b(STEEL, 0, 1.26, -(reach+1)/2, 2, 2, reach-1)
        if not sidearm:
            b(WOOD, 0, -.5, 8, 2.94, 3.1, 6.3)
            b(IRON, 0, -.16, 11, 3.22, 4.2, 1.12)
        if sidearm:
            b(COPPER, 0, .92, -1.32, 4.25, 4.25, 4)
            for s in SIDES:
                for y in (-.26,1.25):
                    b(STEEL, 2.1*s, y, -1.32, .6, .86, 3.4)
                b(GOLD, 1.39*s, .78, 2.4, .52, 1.44, 1.44, 'x', 45)
            b(GOLD, 0, 1.26, -8.1, 2.35, 2.35, .8)
        elif name == 'shotgun':
            for i, mat in enumerate((IRON, STEEL, COPPER)):
                size = 3 + .81*i
                b(mat, 0, 1.26, -10-i*1.65, size, size, 1.68)
            b(WOOD, 0, -.38, -6.34, 3.55, 2.25, 5.4)
            for z in (-8.3,-6.34,-4.4):
                b(BARK, 0, -.38, z, 3.8, 2.51, .72)
        else:
            b(DARK, 0, .8, -2.9, 5.6, 5.6, 6.4, front='dispenser_front')
            b(WOOD, 0, -3.62, -2.9, 5.3, 4.4, 5.8)
            for y in (-2.23,-5.41):
                b(COPPER, 0, y, -2.9, 5.8, .86, 6)
            for s in SIDES:
                b(RED, 2.9*s, .86, -2.9, .6, 2.45, 2.45, 'x', 45)
            for z in (-7,-10,-13,-15.45):
                b(IRON, 0, 1.26, z, 3, 3, 1)
        b(VOID, 0, 1.26, -reach, 3.55 if name == 'shotgun' else 1.47,
          3.55 if name == 'shotgun' else 1.47, .36)
    sight(m, reach, False, COPPER)
    return m


def utility(name):
    m = Mesh()
    b = m.box
    if name == 'stim':
        b(RED, 0,-1,0, 6,6,5)
        b(RED, 0,-1,0, 8,3,4)
        for s in SIDES:
            b(LIGHT, s*3.4,-1,0, 1,4,5.4)
            b(ROPE, 0,-1,s*2.58, 1,3,.32)
            b(ROPE, 0,-1,s*2.61, 3,1,.34)
        b(LIGHT, 0,-4,0, 5,1,4.8)
        b(GOLD, 0,2,0, 5,1,5.2)
        b(LIGHT, 0,3.14,0, 3,1.4,3)
        b(OAK, 0,4.33,0, 3.6,1.2,3.6)
    elif name == 'airstrike':
        b(DARK, 0,-3,0, 8,3,8)
        b(COPPER, 0,-1.25,0, 7.2,.86,7.2)
        b(RED, 0,1.52,0, 4,4,4,'y',45)
        b(FIRE, 0,4,0, 2,1.6,2)
        for s in SIDES:
            b(GOLD, s*3,1,0, 1,5,1)
            b(GOLD, 0,1,s*3, 1,5,1)
    elif name == 'flashbang':
        b('glowstone', 0,0,0, 6,6,6, 'y',45)
        for s in SIDES:
            b(GOLD, 0,s*3,0, 5,1.2,5)
            b(LIGHT, 0,s*4,0, 3,1,3)
            b(LIGHT, s*4,0,0, 1.25,2,2)
    else:
        if name == 'grenade':
            b(TNT, 0,-.75,0, 7,7,7)
            b(STEEL, 0,2.94,0, 3,1,3)
        else:
            for x in SIDES:
                for z in SIDES:
                    b(TNT, x*2.04,-.5,z*2.04, 3.94,7,3.94)
            b(LEATHER, 0,-.42,0, 8.3,1.12,8.3)
            b(GOLD, 0,-.42,-4.26, 2,1.62,.52)
        b(BARK, 0,3.92,0, .91,2.2,.91,'z',-22.5)
        b(FIRE, .54,5.02,0, 1.4,1.4,1.4)
    return m

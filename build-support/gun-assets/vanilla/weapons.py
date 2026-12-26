"""The five bows share a lock and sight line. The remaining arms use powder or fireworks."""
from mesh import (Mesh, OAK, WOOD, BARK, IRON, STEEL, DARK, VOID, COPPER, PATINA, GOLD,
                  RED, FIRE, LIGHT, SEA, GEM, ROPE, TNT, LEATHER, SIDES, EMBER, ARCANE, SUN, HEART, FROST)

# Height relative to the item pivot. The larger spyglass needs a higher mount.
SIGHT = 5.18
NOTCH = 4.24
# The guided launcher is looked through beside its tube: the middle of that window, sideways and up.
WINDOW = (-5.4, 2.5)
# Grips that are not where the other guns have theirs (hold.py).
GRIPS = {'guided-launcher': (-4.2, 2.7)}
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
        length = 9 if reach == 18 else 4
        b(STEEL, 0, 3.17, 0, 1.35, 2.3, length-1)
        m.ring(metal, 0, SIGHT, 0, 1.55, .52, length)
        if reach==18:
            m.ring(PATINA,0,SIGHT,-4.65,1.95,.72,2.6)
            m.ring(GOLD,0,SIGHT,-5.95,2.02,.68,.65)
            b(ARCANE,0,SIGHT+1.81,0,1,.88,1,'y',45)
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
        b(ROPE, s*span*.49, 1.72, -reach+1+span*.56, span*1.07, .39, .39, 'y', 22.5*s)
        b(BARK,s*span*.98,1,-reach+1+span*.36,1.42,.59,1.76)
        b(IRON,s*span*.29,1.12,-reach+1,1.16,2,1.86)
        b(trim,s*1.28,.93,-reach*.48,.24,.67,reach*.56)
        b(IRON,s*1.44,.94,-reach*.68,.23,.64,.64,'x',45)
        if name=='rifle':
            b(RED,s*1.46,.92,-reach*.46,.28,.39,6.8)
            b(COPPER,s*1.46,.22,-4.25,.67,2.37,2.37,'x',45)
            b(EMBER,s*1.86,.22,-4.25,.26,1.43,1.43,'x',45)
            b(COPPER,s*1.43,.91,6.51,.56,2.83,1.63)
        elif name=='sniper':
            b(PATINA,s*span*.34,-.21,-reach+1,span*.65,.94,1.97)
            b(COPPER,s*span*.79,-.08,-reach+1+span*.17,span*.55,1.12,1.78,'y',-45*s)
            b(COPPER,s*1.53,-.08,10,.68,3.89,1.22)
            b(IRON,s*1.65,.24,10,.66,1.19,1.19,'x',45)
        elif name=='marksman-rifle':
            b(GOLD,s*1.33,1.45,6,.23,.46,8)
            b(ARCANE,s*1.53,1.44,6,.38,1.12,1.12,'x',45)
        elif name=='smg':
            b(PATINA,s*1.38,.6,4.4,.49,2.7,2)
            b(COPPER,s*1.64,.73,4.4,.28,.93,.94,'x',45)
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
            b(BARK,0,-.85,10,3.35,3.27,7.8)
            b(WOOD,0,2.1,10.73,3.28,1.18,5.53)
            b(IRON,0,-.35,14,3.9,4.83,1.1)
            for s in SIDES:
                b(IRON, s*2, -.42, -9, .8, 2.2, 7)
                b(COPPER, s*2, -.42, -11, 1.1, 2.5, 1)
    if name == 'smg':
        b(COPPER, 0, -.45, -7.6, 10.2, .95, 1.1)
    sight(m, reach, heavy, trim)


def guided(m):
    """A prismarine tube between two fat caps, with a copper spyglass box on its left."""
    b = m.box
    y, (side, height) = .7, WINDOW
    b(WOOD, 0, -3.7, 2.6, 1.95, 5.05, 2.25, 'x', -22.5)
    b(BARK, 0, -5.9, 3.5, 2.24, .87, 2.6, 'x', -22.5)
    b(GOLD, 0, -2.7, .4, .56, 1.65, .58, 'x', 22.5)
    b(LEATHER, 0, -4.2, 2.8, 2.22, 1.36, 2.45, 'x', -22.5)
    b(BARK, 0, -2.1, .8, 2.4, 1.1, 6.4)
    b(SEA, 0, y, -1, 4.9, 4.9, 23.2)
    for z in (-7.4, 6.4):
        b(COPPER, 0, y, z, 5.4, 5.4, 1.2)
    for s in SIDES:
        b(DARK, 0, y, -1+s*13, 6.6, 6.6, 3.4)
        b(COPPER, 0, y, -1+s*13, 7, 7, 1.1)
        b(GOLD, 0, y, -1+s*14.8, 5.8, 5.8, .5)
        b(VOID, 0, y, -1+s*15.1, 4.4, 4.4, .3)
        b(GOLD, s*2.5, y, -10.4, .3, 1.6, 1)
        b(COPPER, s*2.5, y, -.3, .4, 2.2, 2.2, 'x', 45)
        b(ARCANE, s*2.72, y, -.3, .3, 1.2, 1.2, 'x', 45)

    def frame(k, z, l, r, t):
        for s in SIDES:
            b(k, side, height+s*(r+t/2), z, 2*r+2*t, t, l)
            b(k, side+s*(r+t/2), height, z, t, 2*r, l-.04)

    for z in (-3.2, .6):
        b(IRON, -3, 1.1, z, 1.6, 1.2, 1.2)
    frame(COPPER, -1, 6.4, 1.3, .7)
    frame(GOLD, -4.6, 1.1, 1.4, .75)
    frame(LEATHER, 2.9, 1.3, 1.1, .75)
    b(WOOD, side, -1.1, -1.1, 3.7, 3.1, 6)
    b(BARK, side, -1.3, -4.5, 3.5, 2.9, 1)
    b(GOLD, side, -1.3, -5, 2.9, 2.3, .2)
    b(GEM, side, -1.3, -5.15, 2.4, 1.8, .3)
    b(RED, side, -.7, 2, .7, .7, .4)
    b(IRON, side-2.2, .5, -.7, .8, 4.6, 3.2)
    b(BARK, 0, -2.1, -5.8, 2, 1, 3)
    b(WOOD, 0, -4.1, -5.8, 1.7, 3.2, 1.6)
    b(COPPER, 0, -5.6, -5.8, 1.95, .6, 1.85)
    b(LEATHER, 0, -2.3, 8, 2.9, 1.4, 4)


def firearm(name):
    m = Mesh()
    if name == 'rivet-gun':
        m.pneumatic('gun')
        return m
    if name == 'guided-launcher':
        guided(m)
        return m
    b = m.box
    b(WOOD, 0, -2, 2.25, 1.95, 5.05, 2.25, 'x', -22.5)
    b(BARK, 0, -4.21, 3.17, 2.24, .87, 2.6, 'x', -22.5)
    b(GOLD, 0, -1, .32, .56, 1.65, .58, 'x', 22.5)
    b(LEATHER,0,-2.55,2.48,2.22,1.36,2.45,'x',-22.5)
    b(COPPER,0,-3.37,2.84,2.29,.35,2.55,'x',-22.5)
    if name in BOWS:
        bow(m, name)
        return m
    reach = {'revolver': 9, 'shotgun': 14, 'lmg': 16, 'rocket-launcher': 14}[name]
    if name == 'rocket-launcher':
        for s in SIDES:
            b(GOLD,2.38*s,.8,7,.42,.63,7)
            b(EMBER,2.58*s,.8,9,.41,1.3,1.3,'x',45)
        b(BARK,0,-1.77,-6,3.11,1.61,8.5)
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
        for z in (-reach*.44,-reach*.69):
            b(COPPER,0,1.26,z,2.53,2.52,.76)
        for s in SIDES:
            b(IRON,s*1.37,.6,2.9,.48,.83,.83,'x',45)
            if not sidearm:
                b(LEATHER,s*1.53,-.24,7,.41,3.31,1.28)
                b(COPPER,s*1.75,.33,7,.28,.87,.87,'x',45)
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
        b(HEART,0,1.36,0,6.42,.72,5.35)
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
        b(EMBER, 0,1.52,0, 4,4,4,'y',45)
        m.ring(GOLD,0,1.36,0,4.44,.73,.81)
        b(FIRE, 0,4,0, 2,1.6,2)
        for s in SIDES:
            b(GOLD, s*3,1,0, 1,5,1)
            b(GOLD, 0,1,s*3, 1,5,1)
    elif name == 'emp-grenade':
        # Copper shoulders and corner ribs leave four windows onto the crystal.
        b(COPPER,0,-1,0,4.52,8.72,4.52)
        b('lapis_block',0,-1,0,6.24,5.45,6.24)
        b(FROST,0,-1,0,4.18,4.18,7.4,'z',45)
        b(FROST,0,-1,0,7.4,4.18,4.18,'x',45)
        for s in SIDES:
            b(COPPER,0,-1+s*3.24,0,6.12,1.18,6.12)
            b(COPPER,0,-1+s*2.46,0,7.26,.94,7.26)
            b(PATINA,0,-1+s*2.42,0,5.49,.69,5.49,'y',45)
            for k in SIDES:
                b(COPPER,s*3.04,-1,k*3.04,1.48,4.47,1.48,'y',45)
        b(PATINA,0,3.36,0,3.22,.74,3.22)
        b(COPPER,0,4.36,0,1.04,1.94,1.04)
        b(COPPER,0,5.48,0,1.89,1.06,1.89)
    elif name == 'flashbang':
        b(SUN,0,0,0,6.28,1.33,6.28,'y',45)
        b(COPPER,0,-3.66,0,4.2,.76,4.2)
        b('glowstone', 0,0,0, 6,6,6, 'y',45)
        for s in SIDES:
            b(GOLD, 0,s*3,0, 5,1.2,5)
            b(LIGHT, 0,s*4,0, 3,1,3)
            b(LIGHT, s*4,0,0, 1.25,2,2)
    else:
        if name == 'grenade':
            b(TNT, 0,-.75,0, 7,7,7)
            for y in (-3.94,2.44):
                b(COPPER,0,y,0,7.31,.68,7.31)
            b(ROPE,0,3.06,0,4.62,.48,4.62)
            b(STEEL, 0,2.94,0, 3,1,3)
        else:
            for x in SIDES:
                for z in SIDES:
                    b(TNT, x*2.4,-.5,z*2.4, 3.88,7,3.88)
                    b(STEEL,x*2.4,3.16,z*2.4,2.64,.6,2.64)
                    b(LEATHER,x*1.25,3.35,z*1.25,4.22,.67,.81,'y',-45*x*z)
            for h in (-2.32,1.46):
                b(LEATHER,0,h,0,8.96,1.06,8.96)
                b(GOLD,0,h,-4.58,1.94,1.33,.56)
            b(BARK,0,0,0,1.35,6.64,9.12)
            b(STEEL,0,3.25,0,2.6,.98,2.6)
        b(BARK, 0,3.92,0, .91,2.2,.91,'z',-22.5)
        b(SUN, .54,5.02,0, 1.4,1.4,1.4)
    return m

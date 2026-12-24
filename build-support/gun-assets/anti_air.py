"""Anti-air mount, in pivot-relative units. Both packs use the same moving clearances."""
from math import cos, sin, pi

OCTAGON = [(2,.828,0),(.828,2,0),(2,.828,45),(.828,2,45)]
TUBES = [(-9.2, 5.2), (9.2, 5.2), (-9.2, 1.2), (9.2, 1.2)]
MOVING = ['rotor', 'radar', 'missile_1', 'missile_2', 'missile_3', 'missile_4']


def build(part, b, palette, vanilla=False):
    dark, steel, edge, hull, trim, stripe, lamp, bore = palette
    if part == 'base':
        # Four crossing slabs form each octagonal step.
        for mat,y,r,h in [(dark,-9.71,8.56,.83),(trim,-9.06,8.04,.62),
                          (steel,-8.6,7.32,.62),(hull,-8.33,5.8,.5)]:
            for i,(w,d,a) in enumerate(OCTAGON):
                b(mat, 0,y,0, w*r,h+i*.012,d*r,'y',a)
        for i in range(8):
            a = i*pi/4
            b(edge, 7.54*cos(a),-8.71,7.54*sin(a), .48,.29,.48)
        for s in (-1,1):
            b(hull, s*5.87,-3.78,0, 1.72,9.16,4.72)
            b(trim, s*6.21,-7.5,0, 2.36,2.3,4.94)
            b(edge, s*6.21,-6.95,-2.48, 1.68,.46,.17)
            b(steel, s*6.68,-3.95,0, .15,4.4,3.34)
            b(stripe, s*5.86,-4.05,-2.41, 1.24,2.7,.34)
            b(trim, s*5.87,0,0, 1.75,3.32,3.32,'x',45)
            b(edge, s*6.72,0,0, .09,2.54,2.54)
            b(dark, s*6.76,0,0, .04,1.48,1.48,'x',45)
        return
    if part == 'rotor':
        b(dark, 0,0,-9, 1.26,1.26,8.6)
        for i in range(6):
            a = i*pi/3
            x,y = 1.9*cos(a),1.9*sin(a)
            b(edge if vanilla else steel, x,y,-9.96, 1.15,1.15,9.52)
            b(trim if vanilla else edge, x,y,-14.46, 1.22,1.22,1.04)
            b(bore, x,y,-15.12, .75,.75,.36)
        for z in (-6.55,-11.32):
            for i,(w,h,a) in enumerate(OCTAGON):
                b(dark, 0,0,z, 2.55*w,2.55*h,1.02+i*.02,'z',a)
                b(trim, 0,0,z, 2.68*w,2.68*h,.42+i*.02,'z',a)
        return
    if part == 'radar':
        b(steel, 0,9.85,0, 2.35,1.7,2.35)
        b(hull, 0,11.68,0, 13.6,2.97,1.56)
        b(dark, 0,11.66,-.79, 12.8,2.32,.31)
        for i in range(-3,4):
            b(lamp, i*1.75,11.66,-.99, 1.44,1.67,.22)
            if not vanilla:
                b(hull, i*1.75,11.66,-1.11, 1.52,.32,.11)
        for s in (-1,1):
            b(trim, s*6.91,11.69,0, .82,3.3,2.06)
            b(stripe, s*4.9,11.67,.8, 2.4,.68,.21)
            b(steel, s*2.13,10.46,.6, 4.2,.62,.84,'z',s*22.5)
        return
    if part.startswith('missile_'):
        x,y = TUBES[int(part[-1])-1]
        if vanilla:
            stages = [(lamp,.75,.58),(stripe,1.58,1.22),(hull,2.48,1.16),
                      (trim,2.22,.45),(dark,2,4.65),(trim,2.15,.5),(lamp,1.24,.87)]
        else:
            stages = [(stripe,1.22,.86),(edge,1.89,1.12),(hull,2.14,5.9),(dark,1.7,.85),(lamp,1.22,.47)]
        z = -6.1
        for mat,w,d in stages:
            b(mat, x,y,z+d/2, w,w,d+.026)
            z += d
        for pos in (-2.4,1.03) if vanilla else (-3.34,.22):
            b(steel if vanilla else lamp, x,y,pos, 2.28,2.28,.38)
        for s in (-1,1):
            b(edge if vanilla else trim, x+s*1.15,y,1.2, .54,.38,1.94)
            b(edge if vanilla else trim, x,y+s*1.15,1.2, .38,.54,1.94)
        return

    assert part == 'head'
    b(hull, 0,.64,0, 9.68,9.4,8.6)
    b(steel, 0,0,-4.26, 9.88,8.82,1.6)
    b(dark, 0,0,-5.1, 5.42,5.42,.71,'z',45)
    b(trim, 0,0,-5.36, 6.17,6.17,.68)
    b(steel, 0,0,-5.67, 4.18,4.18,.5,'z',45)
    b(trim, 0,5.17,-.2, 8.72,1.92,7.75)
    b(hull, 0,6.48,0, 6.25,1.53,5.74)
    b(dark, 0,7.69,0, 3.55,1.31,3.55)
    b(trim, 0,8.54,0, 4.44,.9,4.44)
    b(dark, 0,5.24,-4.18, 5.91,1.47,.45)
    b(lamp, 0,5.29,-4.49, 4.55,.81,.28)
    # Axial drum, retaining bands and recessed rear hub.
    for mat,z,r,d in [(trim,5.38,4.76,2.84),(steel,4.76,4.96,.88),
                      (steel,6.41,4.98,.96),(hull,6.88,4.41,.36),
                      (dark,7.07,2.86,.26)]:
        for i,(w,h,a) in enumerate(OCTAGON):
            b(mat, 0,1,z, w*r,h*r,d+i*.014,'z',a)
    b(trim, 0,1,7.22, 2.96,2.96,.3,'z',45)
    b(lamp if vanilla else edge, 0,1,7.36, 1.54,1.54,.08)
    for i in range(8):
        a = i*pi/4
        b(stripe if vanilla else edge, 3.65*cos(a),1+3.65*sin(a),7.09, .57,.57,.24)
    # Ribbed feed runs over the left shoulder into the receiver.
    b(dark, -3.54,5.84,3.58, 1.76,1.52,5.84)
    b(steel, -3.55,5.15,6.26, 1.7,2.62,1.52,'x',-45)
    for i in range(6):
        b(stripe if i%3==0 else edge, -3.56,6.12,1.12+i*.92, 1.94,1.17,.61)
    b(edge, 4.85,-3.4,3.6, .17,1.64,2.14)
    b(bore, 4.96,-3.4,3.6, .08,1.3,1.8)
    for s in (-1,1):
        x = s*9.2
        b(steel, s*4.9,0,0, .24,2.64,2.64)
        b(trim, s*5.85,4.27,.23, 2.91,2.21,3.6)
        # Continuous side walls and three rails leave both bores clear through the breech.
        for z,d,mat,w,opening in [(.1,9.65,hull,4.48,3.26),
                                  (-4.56,1.39,trim,4.75,3.04),
                                  (4.53,1.24,steel,4.66,3.12)]:
            for k in (-1,1):
                b(mat, x+k*(opening+w)/4,3.2,z, (w-opening)/2,11-opening,d)
            for y in (-.8,3.2,7.2):
                b(mat, x,y,z, w+.08,4-opening,d+.06)
        b(dark, x+s*2.28,3.21,.02, .34,6.58,6.96)
        for y in (1.2,5.2):
            b(trim, x+s*2.49,y,-.1, .27,2.3,5.81)
            b(stripe, x+s*2.65,y,-1.7, .16,2.48,1.06)
        b(stripe, x,3.2,-5.31, 3.78,.56,.21)
        b(stripe, x,7.58,-2.3, 4.59,.31,1.28)

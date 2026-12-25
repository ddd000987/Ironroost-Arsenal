"""Rivet pneumatic tools. All centres are relative to the display pivot."""
SIDES = (-1, 1)


def build(part, b, palette, broken=False, vanilla=False):
    bore, dark, steel, edge, wood, copper, glint, eye = palette

    plate, bolt = (edge, steel) if vanilla else (steel, edge)

    def tube(mat, x, y, z, radius, length):
        # Octagonal section. Stagger the ends so the caps never share a plane.
        for i, (w, h, angle) in enumerate(((2,.828,0), (.828,2,0), (2,.828,45), (.828,2,45))):
            b(mat, x,y,z, w*radius,h*radius,length+i*.008, 'z' if angle else None,angle)

    def tank(x,y,z,r,l):
        tube(copper,x,y,z,r,l)
        for s in SIDES:
            tube(copper,x,y,z+s*l*.5,r*.82,r*.53)
            tube(dark,x,y,z+s*(l*.5+r*.32),r*.58,r*.3)
            b(glint,x+s*r*.72,y+r*.72,z,r*.41,r*.09,l*.87,'z',-45*s)
        tube(steel,x,y,z+l*.27,r*1.055,r*.32)

    def hopper(x,y,z,w,h,d):
        t = w*.13
        b(dark,x,y+h*.19,z,w*.69,h*.42,d*.69)
        b(copper,x,y+h*.43,z,w*1.024,h*.21,d*1.024)
        b(bore,x,y+h*.55,z,w*.78,h*.08,d-1.65*t)
        for s in SIDES:
            b(copper,x+s*(w-t)/2,y+h*.75,z,t,h*.5,d-.04)
            b(copper,x,y+h*.75,z+s*(d-t)/2,w-2*t,h*.49,t)
            b(glint,x+s*(w-t)/2,y+h*.98,z,t*1.09,h*.09,d+.06)
            b(glint,x,y+h*.98,z+s*(d-t)/2,w-1.96*t,h*.085,t*1.07)

    if part == 'gun':
        b(dark,0,1,.45,2.56,2.9,6.3)
        b(plate,0,1.16,.4,2.84,2.28,6.08)
        b(edge,0,2.34,.4,2.63,.32,6.18)
        b(wood,0,-2.4,2.35,1.95,5.25,2.25,'x',-22.5)
        for y,z in ((-1.32,1.9),(-4.34,3.15)):
            b(dark,0,y,z,2.09,.46,2.43,'x',-22.5)
        b(steel,0,-1.92,.08,.56,.32,2.88)
        b(steel,0,-1.1,-1.25,.58,1.85,.31)
        b(glint,0,-.91,.02,.39,1.1,.35,'x',22.5)
        tube(steel,0,1.2,-4.78,1.04,4.6)
        tube(dark,0,1.2,-6.44,1.29,1.04)
        tube(edge,0,1.2,-7.06,1.13,.36)
        tube(bore,0,1.2,-7.29,.73,.156)
        b(dark,0,-.14,-4.25,1.42,.96,2.88)
        tank(0,-1.32,-4.27,1.12,3.74)
        # Feed from the left of the open notch.
        hopper(-1.47,2.47,-.87,2.12,1.94,2.49)
        b(steel,0,2.55,-5.91,.5,1.02,.55)
        b(glint,0,3.04,-5.91,.53,.22,.58)
        for s in SIDES:
            b(dark,s*.57,2.93,3,.47,1.08,.6)
            for z in (-1.96,2.74):
                b(bolt,s*1.44,1.1,z,.23,.5,.5,'x',45)
            b(wood if vanilla else dark,s*1.43,1.12,.39,.15,.67,2.72)
    elif part == 'drone':
        b(plate,0,0,0,6.5,4.2,7.4)
        b(dark,0,2,0,6.86,.54,7.7)
        b(wood,0,-1.96,0,6.65,.54,7.52)
        tank(0,3.42,.32,1.45,5.84)
        tube(dark,0,.05,-3.87,1.57,.74)
        tube(bore if broken else eye,0,.05,-4.31,1.01,.34)
        b(dark,0,-2.84,0,2.28,1.7,4.74)
        tube(steel,0,-3.5,-4.55,.62,7.1)
        tube(edge,0,-3.5,-8,.77,1.08)
        tube(bore,0,-3.5,-8.59,.45,.196)
        for s in SIDES:
            for k in SIDES:
                b(bolt,s*3.27,-.81,k*2.84,.23,.55,.55,'x',45)
                hit = broken and (s,k)==(1,-1)
                if hit:
                    b(dark,4.32,.84,-2.92,3.4,.87,1.12,'y',22.5)
                    b(copper,6.37,.18,-3.51,1.92,.37,.45,'z',-45)
                    b(wood,5.87,-.32,-3.83,.45,2.34,.38,'z',22.5)
                    continue
                b(steel,s*5.13,1.09,k*3.24,5.74,.82,1.09,'y',-s*k*22.5)
                b(dark,s*7.36,1.46,k*4.2,1.94,2.15,1.94)
                b(copper,s*7.36,2.56,k*4.2,1.7,.47,1.7)
                if broken:
                    b(wood,s*7.36,3,k*4.2,6.89,.47,1.24,'y',s*k*22.5)
                else:
                    b('rotor',s*7.36,3,k*4.2,8,.26,8) # one flat plane with an animated texture
                b(edge,s*7.36,3.26,k*4.2,1.06,.64,1.06)
            if broken and s==1:
                b(dark,3.11,-2.53,2,.68,1.92,.73,'z',45)
                b(steel,3.38,-3.14,1.34,.78,.69,2.25,'x',-22.5)
            else:
                for z in (-2,2):
                    b(dark,s*3.2,-3.36,z,.57,3.36,.69,'z',22.5*s)
                b(steel,s*3.82,-4.95,0,.85,.63,6.53)
    elif part == 'shell':
        b(wood,0,-6,0,17.2,16.8,17.2)
        b(wood,0,-5.98,0,16.6,16.74,16.6,'y',45)
        for y in (-13.5,1.6):
            b(steel,0,y,0,18.6,1.76,18.6)
            b(dark,0,y,0,18.24,1.68,18.24,'y',45)
        for s in SIDES:
            for k in SIDES:
                b(steel,s*8.22,-6,k*8.22,2,13.6,2)
                for y in (-11.36,-.62):
                    b(edge,s*8.2,y,k*9.25,.8,.8,.32,'z',45)
                    b(edge,s*9.25,y,k*8.2,.32,.8,.8,'x',45)
            b(dark,0,-6,s*11.31,1.64,13.41,1.32)
            b(dark,s*11.31,-6,0,1.32,13.41,1.64)
    elif part == 'base':
        b(dark,0,-9,0,12,1.48,12)
        b(steel,0,-8.12,0,8.5,1.03,8.5,'y',45)
        b(steel,0,-5.23,0,4.48,6.34,4.48)
        b(dark,0,-3.52,0,5.1,1.24,5.1)
    elif part == 'head':
        b(dark,0,0,1.78,8.2,6.66,12.6)
        b(plate,0,.14,1.7,8.62,5.62,12.3)
        b(wood,0,.1,8.28,8.04,6.16,1.43)
        b(wood,0,3.24,2,8.45,.83,11.58)
        hopper(0,3.58,2.48,7.54,5.17,8.06)
        tank(-5.64,.04,2.15,2.31,8.66)
        for s in SIDES:
            for z in (-3.48,6.96):
                for y in (-1.91,2.03):
                    b(bolt,s*4.33,y,z,.36,.89,.89,'x',45)
        b(wood,4.35,0,1.76,.52,2.92,8.67)
        b(dark,4.72,0,0,.54,2.46,2.46,'x',45)
        b(edge,5,0,0,.31,1.16,1.16)
        tube(dark,0,0,-5.15,2.65,2.11)
        tube(steel,0,0,-12,1.29,12.68)
        tube(edge,0,0,-7.25,1.65,1)
        tube(dark,0,0,-17.43,1.74,2.11)
        tube(edge,0,0,-18.69,1.58,.56)
        tube(bore,0,0,-19.03,1.04,.316)

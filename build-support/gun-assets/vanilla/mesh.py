"""Small block-model primitives. Origin is the pivot at (8,8,8), north is -Z."""
from itertools import product
from math import sin, cos, radians

OAK = 'oak_planks'
WOOD = 'spruce_planks'
BARK = 'dark_oak_planks'
IRON = 'iron_block'
STEEL = 'anvil'
DARK = 'polished_blackstone'
VOID = 'black_concrete'
STONE = 'deepslate_tiles'
COPPER = 'copper_block'
PATINA = 'weathered_copper'
GOLD = 'gold_block'
RED = 'redstone_block'
FIRE = 'shroomlight'
LIGHT = 'sea_lantern'
ICE = 'blue_ice'
SNOW = 'snow'
GREEN = 'emerald_block'
SEA = 'dark_prismarine'
TEAL = 'prismarine_bricks'
GEM = 'amethyst_block'
ENDER = 'warped_planks'
ROPE = 'white_wool'
TNT = 'tnt_side'
LEATHER = 'brown_terracotta'
SIDES = (-1, 1)
EMBER, HEART, FROST, ARCANE, SUN = ('pulse/'+t for t in ('ember','heart','frost','arcane','sun'))


def spin(p, axis, degrees):
    u, v = (axis + 1) % 3, (axis + 2) % 3
    a = radians(degrees)
    p[u], p[v] = p[u]*cos(a)-p[v]*sin(a), p[u]*sin(a)+p[v]*cos(a)


class Mesh:
    def __init__(self):
        self.parts = []

    def pneumatic(self, part, broken=False):
        import rivet
        rivet.build(part, self.box, (VOID,DARK,STEEL,IRON,OAK,COPPER,GOLD,FIRE), broken, vanilla=True)

    def box(self, mat, x, y, z, w, h, d, axis=None, angle=0, front=None, full=False):
        dims = (w, h, d)
        ctr = [round(8 + a, 4) for a in (x, y, z)]
        lo, hi = [[round(a + s*b/2, 4) for a, b in zip(ctr, dims)] for s in SIDES]
        assert min(lo) >= -16 and max(hi) <= 32 and min(dims) > 0, (mat, lo, hi)
        faces = {}
        for side, (u, v) in zip(('north','south','up','down','west','east'),
                                [(w,h)]*2 + [(w,d)]*2 + [(d,h)]*2):
            face = front if side == 'north' and front else mat
            # Crop long-grain wood and metal at a consistent texel density.
            if full or mat == TNT or face != mat or mat.startswith('pulse/'):
                uv = [0, 0, 16, 16]
            else:
                a, b = min(8, max(1, round(u))), min(8, max(1, round(v)))
                uv = [8-a, 8-b, 8+a, 8+b]
            faces[side] = dict(texture='#'+face, uv=uv)
        if mat == 'rotor':
            faces = {side: dict(texture='#rotor', uv=[0,0,16,16]) for side in ('up','down')}
        part = {'from': lo, 'to': hi, 'faces': faces}
        if angle:
            part['rotation'] = dict(origin=ctr, axis=axis, angle=angle)
        self.parts.append(part)

    def ring(self, mat, x, y, z, radius, width, depth):
        for i in range(8):
            a = radians(i * 45)
            self.box(mat, x + radius*sin(a), y + radius*cos(a), z,
                     *(((radius+.12)*.83, width) if i%4 != 2 else (width, radius*.83)),
                     depth, 'z', [0,-45,0,45][i%4])

    def gui(self, rotation):
        pts = []
        for part in self.parts:
            for xyz in product(*zip(part['from'], part['to'])):
                p = list(xyz)
                if rot := part.get('rotation'):
                    origin = rot['origin']
                    p = [x-y for x,y in zip(p,origin)]
                    spin(p, 'xyz'.index(rot['axis']), rot['angle'])
                    p = [x+y for x,y in zip(p,origin)]
                p = [x-8 for x in p]
                for k in (2,1,0):
                    spin(p, k, rotation[k])
                pts.append(p[:2])
        bounds = [(min(v),max(v)) for v in zip(*pts)]
        factor = round(14.7 / max(b-a for a,b in bounds), 4)
        center = [round(-factor*(a+b)/2, 4) for a,b in bounds]
        return dict(rotation=rotation, translation=center+[0], scale=[factor]*3)

    def model(self, display, rotation):
        keys = {face['texture'][1:] for p in self.parts for face in p['faces'].values()}
        textures = {key:('ironroost:' if key.startswith(('pulse/', 'wreck/', 'rotor')) else 'minecraft:')+'block/'+key for key in sorted(keys)}
        textures['particle'] = textures[self.parts[0]['faces']['south']['texture'][1:]]
        display['gui'] = self.gui(rotation)
        return dict(credit='Ironroost-Arsenal / Vanilla / see CREDITS.md',
                    textures=textures, display=display, elements=self.parts)

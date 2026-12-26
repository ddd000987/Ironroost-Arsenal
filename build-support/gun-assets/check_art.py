"""Offline checks for both visual styles. No game files or running client required."""
import json
from math import radians, sin, cos
from pathlib import Path

import numpy as np
from PIL import Image

from guns import ASIDE

RES = Path(__file__).resolve().parents[2] / 'src/main/resources'


def intersects(element, side, height):
    """Transform the centre line into local space and intersect the box slabs."""
    origin = np.array([8.+side, 8.+height, 8.])
    direction = np.array([0., 0., 1.])
    if r := element.get("rotation"):
        pivot = np.array(r["origin"])
        a = radians(-r["angle"])
        i = "xyz".index(r["axis"])
        u, v = (i+1)%3, (i+2)%3
        rot = np.eye(3)
        rot[u,u] = rot[v,v] = cos(a)
        rot[u,v], rot[v,u] = -sin(a), sin(a)
        origin = pivot + rot @ (origin-pivot)
        direction = rot @ direction
    near, far = -100., 100.
    for p,d,lo,hi in zip(origin, direction, element["from"], element["to"]):
        if abs(d)<1e-8:
            if not lo-.03 <= p <= hi+.03:
                return False
        else:
            a,b = sorted(((lo-p)/d, (hi-p)/d))
            near, far = max(a,near), min(b,far)
    return near<=far


def check_pilot(assets, modern):
    gear = assets/'items/gear'
    controller = json.loads((gear/'controller.json').read_bytes())['model']
    view = json.loads((gear/'controller_view.json').read_bytes())['model']
    assert view['type'] == 'minecraft:select' and view['property'] == 'minecraft:display_context'
    assert view['cases'] == [dict(when=['gui', 'ground', 'fixed'], model=controller)]
    assert view['fallback'] == {'type': 'minecraft:empty'}
    with Image.open(assets/'textures/item/menu/pilot.png') as icon:
        assert icon.size == (16, 16)
    masks = []
    for name in ('drone_view.png', 'drone_view_alert.png'):
        path = assets/'textures/misc'/name
        assert path.stat().st_size < 150_000, path
        with Image.open(path) as image:
            w, h = image.size
            alpha = np.array(image.getchannel('A'))
            assert alpha[h//4:3*h//4, w//4:3*w//4].max() <= (12 if modern else 0), path
            assert not alpha[7*h//8:, w//4:3*w//4].any(), path
            masks.append(alpha)
    assert np.array_equal(*masks), assets


def check(root):
    assets = root/'assets/ironroost'
    check_pilot(assets, root.name == 'resourcepack')
    poses = list((assets/'models/item/gun').glob('*_aim.json'))
    assert len(poses)==11, poses
    for file in poses:
        child = json.loads(file.read_bytes())
        mesh = json.loads(file.with_name(file.name.replace('_aim','')).read_bytes())
        side = ASIDE.get(file.stem.removesuffix('_aim'), 0)
        for hand,mirror in (('firstperson_righthand',1),('firstperson_lefthand',-1)):
            pose = child['display'][hand]
            assert pose['rotation']==[0,0,0] and abs(pose['translation'][0]+8.96+mirror*side*pose['scale'][0])<.001, file
            height = (8.32-pose['translation'][1])/pose['scale'][1]
            for element in mesh['elements']:
                assert not intersects(element,side,height), (file,hand,element)
    used = set()
    for file in (root/'assets').glob('*/models/item/**/*.json'):
        data = json.loads(file.read_bytes())
        for texture in data.get('textures',{}).values():
            if '/pulse/' in texture:
                used.add(texture.split(':')[1])
        for element in data.get('elements',[]):
            for face in element['faces'].values():
                assert all(0<=n<=16 for n in face['uv']), file
                assert face['texture'][1:] in data['textures'], file
    folder = assets/'textures'
    sheets = list(folder.glob('*/pulse/*.png'))
    assert used and used=={p.relative_to(folder).with_suffix('').as_posix() for p in sheets}, used
    for file in sheets:
        anim = json.loads(file.with_suffix('.png.mcmeta').read_bytes())['animation']
        assert (anim['width'],anim['height'])==(16,16) and anim['frametime']>0, file
        with Image.open(file) as image:
            assert image.size==(32,32), file
            frames = {image.crop((x,y,x+16,y+16)).tobytes() for x in (0,16) for y in (0,16)}
            assert len(frames)==4, file
    print(root.name, len(poses)*2, 'hand poses and', len(sheets), 'animated sheets OK')


if __name__=='__main__':
    for name in ('resourcepack','resourcepack-vanilla'):
        check(RES/name)

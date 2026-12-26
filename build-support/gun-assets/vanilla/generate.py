"""Build just Vanilla. From the project root run
python -B build-support/gun-assets/vanilla/generate.py
Requires Python 3.11+ and Pillow. Modern is read only. No game files are extracted.
"""
import json
from pathlib import Path
import random
import sys

from PIL import Image

from art import badge
from weapons import BOWS, GRIPS, NOTCH, SIGHT, WINDOW, firearm, utility
from gear import AMMO, supply
from mesh import Mesh
from units import TOWERS, GOLEMS, CHARRED, LAMPS, SCRATCH, turret, golem, golem_rotor, projectile, wreck
from events import SHOTS, sounds

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import menus
from pulse import pulse_sheet, rotor_sheet
import barrier
import heal
import hold
import mark
import wave
import pilot
import no_power
import voucher

SOURCE = menus.RES / 'resourcepack'
ROOT = menus.RES / 'resourcepack-vanilla'
ART = 'assets/ironroost/'
MODELS = ART+'models/item/'
GEAR = 'assets/ironroost_gear/models/item/'
AUTHORS = {}


def read(path):
    return json.loads((SOURCE/path).read_text(encoding='utf8'))


def emit(path, content, origin):
    assert path not in AUTHORS, path
    target = ROOT/path
    target.parent.mkdir(parents=True, exist_ok=True)
    if isinstance(content, bytes):
        target.write_bytes(content)
    elif path.endswith('.png'):
        content.save(target, optimize=True)
    else:
        data = json.dumps(content, ensure_ascii=False, separators=(',', ':')) + '\n'
        target.write_bytes(data.encode())
    AUTHORS[path] = origin


def in_hand(display, name, state=''):
    """The grips of these guns are not where the other style has them, so they don't share its third person poses."""
    pose = hold.gun(state, GRIPS.get(name, hold.GRIP), name in hold.LOW)
    return {**display, 'thirdperson_righthand': pose, 'thirdperson_lefthand': pose}


def model(path, mesh, rotation, source, gun=False):
    display = read(path)['display']
    if gun:
        display = in_hand(display, Path(path).stem)
    script = 'rivet' if '/rivet' in path else 'vanilla/'+source
    emit(path, mesh.model(display, rotation), script+'.py / original block model, shared poses')


def charred(material):
    """A stepped scorch spreading from one corner, or a dark, faceted inset gem."""
    rng = random.Random('wreck ' + material)
    base = bytes.fromhex(CHARRED.get(material, 'dfebee'))
    image = Image.new('RGB', (16, 16))
    for y in range(16):
        for x in range(16):
            if material in LAMPS:
                band = min(x,y,15-x,15-y)
                light = .28 if band<2 else .7 if band<4 and x+y<16 else .44 if band<4 else .52
                color = [14+c*light for c in base]
            elif material == SCRATCH:
                color = base
            else:
                d = ((14-x)**2+(y-3)**2)**.5 + rng.uniform(-.86,.86)
                fade = max(0,min(1,(d-3)/10))
                edge = .69 if max(x,y)==15 else 1.1 if min(x,y)==0 else .94
                color = [edge*(a*fade+b*(1-fade)) for a,b in zip(base,(38,29,28))]
            grain = rng.randint(-5,5)
            image.putpixel((x,y),tuple(max(0,min(255,int(c+grain))) for c in color))
    return image


def language():
    texts = {'zh_tw': {}, 'en_us': {}}
    for line in (HERE/'lore.txt').read_text(encoding='utf8').splitlines():
        if line.startswith('['):
            group = line[1:-1]
            continue
        name, *values = line.split('|')
        width, odd = divmod(len(values), 2)
        assert not odd, line
        for i, (code, table) in enumerate(texts.items()):
            for j, text in enumerate(values[width*i:width*(i+1)]):
                suffix = 'lore.'+str(j) if j else 'name'
                if group.endswith('-types') and j == width-1:
                    text = ('適合：§e','Good for: §e')[i]+text
                key = f'ironroost.{group}.{name}.{suffix}'
                assert key not in table
                table[key] = text
    for code, table in texts.items():
        path = ART+'lang/'+code+'.json'
        expected = {k for k in read(path) if not k.startswith('ironroost.menu.background.')}
        assert expected == table.keys(), expected ^ table.keys()
        emit(path, table, 'vanilla/lore.txt / original names and lore, menus.py / background glyphs')


def models():
    for name in [*SHOTS, 'rivet-gun']:
        path = MODELS+'gun/'+name
        angle = [48,146,0] if name in BOWS else [34,135,-23]
        model(path+'.json', firearm(name), angle, 'weapons', True)
        gui = json.loads((ROOT/(path+'.json')).read_bytes())['display']['gui']
        for state in ('aim','empty','raised','reload','sprint'):
            child = path+'_'+state+'.json'
            pose = in_hand(read(child)['display'], name, state)
            pose['gui'] = gui
            if state == 'aim' and name != 'rivet-gun' or state == 'raised' and name == 'guided-launcher':
                side, height = WINDOW if name == 'guided-launcher' else (0, SIGHT if name in ('sniper','marksman-rifle') else NOTCH)
                for hand, mirror in (('righthand',1),('lefthand',-1)):
                    first = pose['firstperson_'+hand]
                    # The game mirrors the x of the left hand, not the model.
                    first['translation'][0] = round(-8.96-mirror*side*first['scale'][0], 4)
                    # Cancel the resting hand's -0.52 block Y offset.
                    first['translation'][1] = round(.52*16-height*first['scale'][1], 4)
            emit(child, dict(parent='ironroost:item/gun/'+name, display=pose),
                 'vanilla/generate.py / Vanilla parent and sights, shared hand poses')
    for name in ('grenade','cluster-grenade','flashbang','stim','airstrike','emp-grenade'):
        model(MODELS+'gun/'+name+'.json', utility(name), [18,150,0], 'weapons')
    for name in AMMO+['controller']:
        key = name if name=='controller' else 'ammo/'+name
        tilt = -35 if name.endswith('-round') or name=='rocket' else 0
        model(GEAR+key+'.json', supply(name), [17,155,tilt], 'gear')
    emit(GEAR+'ammo/voucher.json', voucher.model(), 'voucher.py / original pixel art')
    emit(GEAR.replace('models', 'textures')+'ammo/voucher.png', voucher.vanilla(), 'voucher.py / original pixel art')
    for name in TOWERS:
        pieces, kit = turret(name)
        for suffix, part in pieces.items():
            model(MODELS+'turret/'+name+suffix+'.json', part, [24,145,0], 'units')
        model(GEAR+'turret/'+name+'.json', kit, [12,109,0] if name=='anti_air' else [24,139,0], 'units')
    for name in GOLEMS:
        model(MODELS+'drone/'+name+'.json', golem(name), [16,156,0], 'units')
    model(MODELS+'drone/machine_gun_body.json', golem('machine_gun', gun=False), [16,156,0], 'units')
    for name in no_power.drones(GOLEMS):
        whole = json.loads((ROOT/(MODELS+'drone/'+name+'.json')).read_bytes())
        emit(MODELS+'drone/'+name+no_power.SUFFIX+'.json', dict(credit=whole['credit'], **no_power.model(name, whole, 'block')), 'no_power.py / the drone without power')
    emit(ART+'textures/block/rotor_off.png', no_power.rotor('#c29d62', '#7e6237', '#c26b4c'), 'no_power.py / original pixel art')
    emit(ART+'textures/block/light_off.png', no_power.light(), 'no_power.py / original pixel art')
    worn = set()
    for name in GOLEMS:
        ruin = wreck(name)
        model(MODELS+'drone/'+name+'_broken.json', ruin, [16,156,0], 'units')
        worn.update(face['texture'][7:] for part in ruin.parts for face in part['faces'].values()
                    if face['texture'].startswith('#wreck/'))
    for material in [*CHARRED, SCRATCH]:
        short = material.split('/')[-1]
        if short in worn:
            emit(ART+'textures/block/wreck/'+short+'.png', charred(material), 'vanilla/generate.py / original pixel art')
    rotor = Mesh()
    golem_rotor(rotor)
    model(MODELS+'drone/machine_gun_rotor.json', rotor, [16,156,0], 'units')
    for name in ('rapid','siege','mortar','rocket','missile','guided','airstrike','bomblet'):
        model(MODELS+'projectile/'+name+'.json', projectile(name), [18,150,0], 'units')
    for source in (barrier, wave, heal):
        origin = source.__name__+'.py / original '
        for name, data in source.models().items():
            emit(MODELS+'projectile/'+name+'.json', data, origin+'block model')
        for name, image in source.sheets('vanilla').items():
            emit(ART+'textures/item/projectile/'+name+'.png', image, origin+'pixel art')
    for name, data in heal.animations().items():
        emit(ART+'textures/item/projectile/'+name+'.png.mcmeta', data, 'heal.py / original pixel art')
    for name, data in mark.models('vanilla').items():
        emit(MODELS+'projectile/'+name+'.json', data, 'mark.py / the game\'s target block')
    for name, image in pilot.sheets('vanilla').items():
        emit(ART+'textures/misc/'+name+'.png', image, 'pilot.py / original copper lens frame')


def main():
    for path in (SOURCE/'index.txt').read_text(encoding='utf8').splitlines():
        if path.startswith(('assets/minecraft/items/', ART+'items/')):
            data = (SOURCE/path).read_bytes()
            if path.endswith('/air.json'):
                # Bows, dispensers and magic leave no brass and no fire behind: this style keeps the marks and shows nothing.
                item = json.loads(data)
                for case in item['model']['cases']:
                    if case['when'].startswith(('ironroost:projectile/casing_', 'ironroost:projectile/flash_')):
                        case['model'] = {'type': 'minecraft:empty'}
                    # An order is marked with a block here, not with an arrow.
                    name = case['when'].removeprefix('ironroost:projectile/')
                    if name in mark.names('vanilla'):
                        case['model'] = {'type': 'minecraft:model', 'model': 'ironroost:item/projectile/'+name}
                    elif name.startswith('mark_'):
                        case['model'] = {'type': 'minecraft:empty'}
                data = item
            emit(path, data, 'Ironroost-Arsenal / shared selectors and original fallbacks')
    emit('pack.png', badge(), 'vanilla/art.py / original pixel art')
    emit(ART+'sounds.json', sounds(read(ART+'sounds.json')), 'vanilla/events.py / references to client events')
    models()
    # A separate block-atlas sheet keeps vanilla block references compatible.
    for key,tint in (("ember","ff5423"), ("heart","32ea85"), ("frost","58c8ff"),
                     ("arcane","b477ff"), ("sun","ffb735")):
        pulse_sheet(ROOT, "block", key, tint)
        for ext in (".png", ".png.mcmeta"):
            AUTHORS[ART+"textures/block/pulse/"+key+ext]="pulse.py / animated crystal facets"
    # Oak blades with copper tips for the rivet drone.
    rotor_sheet(ROOT/(ART+"textures/block/rotor.png"), "#c29d62", "#7e6237", "#c26b4c")
    for ext in (".png", ".png.mcmeta"):
        AUTHORS[ART+"textures/block/rotor"+ext]="pulse.py / animated rotor"
    language()
    credits = ['# Ironroost-Arsenal | Vanilla', '',
               "Original Ironroost-Arsenal artwork and text, GPL-3.0-or-later with the additional terms in the plugin's NOTICE.",
               'Source: https://github.com/SunlitTown/Ironroost-Arsenal',
               'Minecraft block textures and sounds are referenced by name only and supplied by the client.',
               'Generated with build-support/gun-assets/vanilla/generate.py and menus.py.', '',
               '| File | Source |', '| --- | --- |']
    credits += [f'| `{path}` | {value} |' for path,value in sorted(AUTHORS.items())]
    (ROOT/'CREDITS.md').write_bytes(('\n'.join(credits)+'\n').encode())
    (ROOT/'index.txt').write_bytes(('\n'.join(sorted([*AUTHORS,'CREDITS.md']))+'\n').encode())
    menus.main(only=ROOT.name)
    indexed = set((ROOT/'index.txt').read_text(encoding='utf8').splitlines())
    present = {p.relative_to(ROOT).as_posix() for p in ROOT.rglob('*') if p.is_file()}
    assert present == indexed | {'index.txt'}, present ^ (indexed | {'index.txt'})
    print(len(indexed), 'indexed files')


if __name__ == '__main__':
    main()

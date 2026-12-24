"""Build just Vanilla. From the project root run
python -B build-support/gun-assets/vanilla/generate.py
Requires Python 3.11+ and Pillow. Modern is read only. No game files are extracted.
"""
import json
from pathlib import Path
import sys

from art import badge
from weapons import BOWS, NOTCH, SIGHT, firearm, utility
from gear import AMMO, supply
from units import TOWERS, GOLEMS, turret, golem, projectile
from events import SHOTS, sounds

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import menus
from pulse import pulse_sheet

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


def model(path, mesh, rotation, source):
    display = read(path)['display']
    emit(path, mesh.model(display, rotation), 'vanilla/'+source+'.py / original block model, shared poses')


def language():
    texts = {'zh_tw': {}, 'en_us': {}}
    for line in (HERE/'lore.txt').read_text(encoding='utf8').splitlines():
        if line.startswith('['):
            group = line[1:-1]
            continue
        name, *values = line.split('|')
        width = 3 if group == 'ammo-items' else 4
        assert len(values) == 2*width, line
        for i, (code, table) in enumerate(texts.items()):
            for j, text in enumerate(values[width*i:width*(i+1)]):
                suffix = 'lore.'+str(j) if j else 'name'
                if j == 3:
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
    for name in SHOTS:
        path = MODELS+'gun/'+name
        angle = [48,146,0] if name in BOWS else [34,135,-23]
        model(path+'.json', firearm(name), angle, 'weapons')
        gui = json.loads((ROOT/(path+'.json')).read_bytes())['display']['gui']
        for state in ('aim','empty','raised','reload','sprint'):
            child = path+'_'+state+'.json'
            pose = read(child)['display']
            pose['gui'] = gui
            if state == 'aim':
                height = SIGHT if name in ('sniper','marksman-rifle') else NOTCH
                for hand in ('righthand','lefthand'):
                    first = pose['firstperson_'+hand]
                    # Cancel the resting hand's -0.52 block Y offset.
                    first['translation'][1] = round(.52*16-height*first['scale'][1], 4)
            emit(child, dict(parent='ironroost:item/gun/'+name, display=pose),
                 'vanilla/generate.py / Vanilla parent and sights, shared hand poses')
    for name in ('grenade','cluster-grenade','flashbang','stim','airstrike'):
        model(MODELS+'gun/'+name+'.json', utility(name), [18,150,0], 'weapons')
    for name in AMMO+['controller']:
        key = name if name=='controller' else 'ammo/'+name
        tilt = -35 if name.endswith('-round') or name=='rocket' else 0
        model(GEAR+key+'.json', supply(name), [17,155,tilt], 'gear')
    for name in TOWERS:
        pieces, kit = turret(name)
        for suffix, part in pieces.items():
            model(MODELS+'turret/'+name+suffix+'.json', part, [24,145,0], 'units')
        model(GEAR+'turret/'+name+'.json', kit, [24,139,0], 'units')
    for name in GOLEMS:
        model(MODELS+'drone/'+name+'.json', golem(name), [16,156,0], 'units')
    for name in ('rapid','siege','mortar','rocket','missile','airstrike'):
        model(MODELS+'projectile/'+name+'.json', projectile(name), [18,150,0], 'units')


def main():
    for path in (SOURCE/'index.txt').read_text(encoding='utf8').splitlines():
        if path.startswith(('assets/minecraft/items/', ART+'items/')):
            data = (SOURCE/path).read_bytes()
            if path.endswith('/air.json'):
                # Bows, dispensers and magic leave no brass behind: this style keeps the marks and shows nothing.
                item = json.loads(data)
                for case in item['model']['cases']:
                    if case['when'].startswith('ironroost:projectile/'):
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
    language()
    credits = ['# Ironroost-Arsenal | Vanilla', '',
               'Original Ironroost-Arsenal artwork and text, GPL-3.0. See LICENSE in the plugin.',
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

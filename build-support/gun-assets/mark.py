"""
What floats over the target or the place a drone was given, seen by its owner only. The modern style has a flat arrow that
always looks at them, the vanilla style a small target block that turns.
"""
from PIL import Image, ImageDraw, ImageFilter

# The arrow for each kind of order: its outline, its rim and its face
COLOURS = {'mark_harm': ('4f070b', 'ffc4b0', 'ff221e'), 'mark_heal': ('093f1b', 'deffe2', '34d65c'),
           'mark_shield': ('092854', 'daf2ff', '2c96f6')}
# The server shows an arrow and a block at once: each style has a model for one of them only
BLOCK = 'mark_block'
SIZE, FINE = 32, 8
SHAPE = ((3, 6), (16, 14), (29, 6), (29, 15), (16, 28), (3, 15))


def arrow(outline, rim, face):
    mask = Image.new('L', (SIZE*FINE, SIZE*FINE))
    ImageDraw.Draw(mask).polygon([(x*FINE, y*FINE) for x, y in SHAPE], fill=255)
    mask = mask.resize((SIZE, SIZE), Image.Resampling.BOX).point(lambda v: 255 if v >= 128 else 0)
    image = Image.new('RGBA', (SIZE, SIZE))
    for tone, area in ((outline, mask.filter(ImageFilter.MaxFilter(3))), (rim, mask), (face, mask.filter(ImageFilter.MinFilter(3)))):
        image.paste(tuple(bytes.fromhex(tone))+(255,), (0, 0), area)
    return image


def names(style):
    """The marks this style has a model for."""
    return [BLOCK] if style == 'vanilla' else list(COLOURS)


def sheets():
    """The pictures of the modern style by name; the vanilla style uses the game's own."""
    return {name: arrow(*tones) for name, tones in COLOURS.items()}


def models(style):
    """The models by name, each a block large around 8, 8, 8."""
    if style == 'vanilla':
        faces = {side: {'uv': [0, 0, 16, 16], 'texture': '#end' if side in ('up', 'down') else '#side'}
                 for side in ('north', 'south', 'east', 'west', 'up', 'down')}
        side = 'minecraft:block/target_side'
        return {BLOCK: {'textures': {'side': side, 'end': 'minecraft:block/target_top', 'particle': side},
                        'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': faces}]}}
    made = {}
    for name in COLOURS:
        art = 'ironroost:item/projectile/'+name
        made[name] = {'textures': {'art': art, 'particle': art}, 'elements': [
            {'from': [0, 0, 8], 'to': [16, 16, 8], 'shade': False, 'light_emission': 15,
             'faces': {side: {'uv': [0, 0, 16, 16], 'texture': '#art'} for side in ('north', 'south')}}]}
    return made

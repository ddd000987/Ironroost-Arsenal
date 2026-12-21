#!/usr/bin/env python3
"""Generates Ironroost's original gun models and textures for the resource pack.

Everything this script writes is original work made for Ironroost (GPL-3.0, see resourcepack/CREDITS.md):
simple cuboid models and 16x16 textures drawn from a small colour palette with a fixed pseudo-random shade,
so running it again gives byte-identical files. No outside images, models or textures are read.

Usage: python3 build-support/gun-assets/generate.py src/main/resources/resourcepack
"""
import json
import struct
import sys
import zlib
from pathlib import Path

# ---- textures --------------------------------------------------------------------------------------------
# A gun texture is 16x16, in five bands that the model's faces map to:
#   rows 0-3 barrel (dark metal), 4-7 receiver (metal), 8-11 furniture (stock, grip, handguard),
#   12-13 accent (magazine, drum, scope), 14-15 highlight (sights, bolt).
BANDS = {"barrel": (0, 4), "receiver": (4, 8), "furniture": (8, 12), "accent": (12, 14), "highlight": (14, 16)}

PALETTES = {
    "rifle":   {"barrel": (46, 46, 52), "receiver": (72, 72, 78), "furniture": (132, 82, 42), "accent": (62, 56, 50), "highlight": (160, 160, 160)},
    "pistol":  {"barrel": (40, 40, 46), "receiver": (96, 96, 102), "furniture": (32, 32, 34), "accent": (56, 56, 62), "highlight": (176, 176, 176)},
    "smg":     {"barrel": (50, 52, 56), "receiver": (78, 80, 84), "furniture": (36, 36, 38), "accent": (62, 62, 64), "highlight": (164, 164, 164)},
    "shotgun": {"barrel": (44, 44, 48), "receiver": (66, 66, 72), "furniture": (122, 72, 36), "accent": (84, 52, 30), "highlight": (152, 152, 152)},
    "sniper":  {"barrel": (52, 56, 44), "receiver": (82, 90, 64), "furniture": (70, 78, 56), "accent": (38, 38, 40), "highlight": (150, 150, 150)},
    "lmg":     {"barrel": (40, 40, 44), "receiver": (64, 64, 68), "furniture": (32, 32, 34), "accent": (88, 82, 60), "highlight": (150, 150, 150)},
    # G05: barrel = fuze and tube metal, receiver = body, furniture = grips, accent = warhead or lever, highlight = pin
    "grenade": {"barrel": (60, 62, 58), "receiver": (78, 92, 54), "furniture": (64, 76, 44), "accent": (120, 120, 112), "highlight": (196, 172, 84)},
    "rocket-launcher": {"barrel": (70, 84, 56), "receiver": (58, 70, 46), "furniture": (90, 60, 36), "accent": (104, 110, 98), "highlight": (170, 170, 170)},
    # G07: melee, injection, the other throwables and two more guns
    "knife":   {"barrel": (168, 172, 178), "receiver": (120, 124, 130), "furniture": (44, 40, 36), "accent": (86, 84, 80), "highlight": (220, 224, 228)},
    "stim":    {"barrel": (150, 150, 156), "receiver": (196, 210, 214), "furniture": (58, 120, 160), "accent": (190, 48, 48), "highlight": (230, 230, 236)},
    "flashbang": {"barrel": (74, 76, 80), "receiver": (150, 152, 140), "furniture": (96, 98, 92), "accent": (60, 62, 66), "highlight": (214, 196, 92)},
    "cluster-grenade": {"barrel": (64, 66, 60), "receiver": (110, 70, 40), "furniture": (88, 56, 32), "accent": (150, 104, 52), "highlight": (196, 172, 84)},
    "airstrike": {"barrel": (64, 64, 70), "receiver": (178, 46, 38), "furniture": (130, 34, 30), "accent": (84, 84, 90), "highlight": (226, 222, 210)},
    "semtex":  {"barrel": (60, 60, 64), "receiver": (196, 172, 120), "furniture": (64, 64, 68), "accent": (44, 44, 48), "highlight": (200, 56, 44)},
    "revolver": {"barrel": (58, 60, 66), "receiver": (92, 94, 100), "furniture": (104, 62, 34), "accent": (76, 78, 84), "highlight": (180, 180, 184)},
    "marksman-rifle": {"barrel": (48, 50, 52), "receiver": (96, 88, 70), "furniture": (120, 108, 82), "accent": (40, 42, 44), "highlight": (160, 160, 160)},
}


def shade(x, y, seed):
    """A small fixed pseudo-random offset (-10..10) so faces aren't flat."""
    h = (x * 73856093) ^ (y * 19349663) ^ (seed * 83492791)
    h = (h ^ (h >> 13)) * 1274126177 & 0xFFFFFFFF
    return (h % 21) - 10


def texture(name):
    pal = PALETTES[name]
    seed = sum(ord(c) for c in name)
    rows = []
    for y in range(16):
        band = next(b for b, (a, z) in BANDS.items() if a <= y < z)
        r, g, b = pal[band]
        top = y == BANDS[band][0]
        row = bytearray([0])  # filter: none
        for x in range(16):
            d = shade(x, y, seed) + (12 if top else 0) - (6 if x in (0, 15) else 0)
            row += bytes(max(0, min(255, c + d)) for c in (r, g, b)) + b"\xff"
        rows.append(bytes(row))
    return png(16, 16, b"".join(rows))


def png(w, h, raw):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


# ---- models ----------------------------------------------------------------------------------------------
# Cuboids in model units (a block is 16). The barrel points north (-z), which is forward in first person.

def box(f, t, band):
    a, z = BANDS[band]
    uv = [0, a, 16, z]
    return {"from": f, "to": t, "faces": {side: {"uv": uv, "texture": "#0"}
                                          for side in ("north", "east", "south", "west", "up", "down")}}


SHAPES = {
    "rifle": [
        box([7.5, 9, -6], [8.5, 10, 4], "barrel"),
        box([7.75, 10, -4], [8.25, 11.5, -3], "highlight"),
        box([7, 8.5, 0], [9, 10.5, 4], "furniture"),
        box([7.5, 10.5, 0], [8.5, 11, 5], "barrel"),
        box([7, 8, 4], [9, 11, 14], "receiver"),
        box([7.25, 4, 7], [8.75, 8, 10], "accent"),
        box([7.25, 2, 8], [8.75, 4, 11], "accent"),
        box([7.25, 5, 12], [8.75, 8, 14], "furniture"),
        box([7.25, 7, 14], [8.75, 10.5, 22], "furniture"),
        box([7.75, 11, 11], [8.25, 11.75, 12.5], "highlight"),
    ],
    "pistol": [
        box([7.75, 9.5, 1], [8.25, 10.5, 2], "barrel"),
        box([7.25, 9, 2], [8.75, 11, 10], "receiver"),
        box([7.25, 8, 2], [8.75, 9, 10], "furniture"),
        box([7.25, 3, 7.5], [8.75, 8, 10], "furniture"),
        box([7.75, 7, 5], [8.25, 8, 7.5], "barrel"),
        box([7.75, 11, 2.5], [8.25, 11.5, 3.5], "highlight"),
        box([7.6, 11, 8.75], [8.4, 11.5, 9.75], "highlight"),
    ],
    "smg": [
        box([7.5, 9, -1], [8.5, 10, 2], "barrel"),
        box([7, 8, 2], [9, 11, 12], "receiver"),
        box([7.25, 2, 6], [8.75, 8, 8.5], "accent"),
        box([7.5, 8.5, 12], [8.5, 9.5, 16], "furniture"),
        box([7.5, 6, 16], [8.5, 9.5, 17], "furniture"),
        box([7.75, 11, 3], [8.25, 11.75, 4], "highlight"),
        box([7.75, 11, 10], [8.25, 11.75, 11], "highlight"),
    ],
    "shotgun": [
        box([7.5, 9.5, -8], [8.5, 10.5, 6], "barrel"),
        box([7.5, 8.5, -5], [8.5, 9.5, 6], "barrel"),
        box([7.25, 8.25, -3], [8.75, 9.75, 1], "furniture"),
        box([7.25, 8, 6], [8.75, 10.5, 12], "receiver"),
        box([7.5, 5, 11], [8.5, 8, 13], "furniture"),
        box([7.25, 6.5, 12], [8.75, 10, 21], "furniture"),
        box([7.75, 10.5, -7.5], [8.25, 11, -6.5], "highlight"),
    ],
    "sniper": [
        box([7.6, 9.6, -12], [8.4, 10.4, 4], "barrel"),
        box([7.4, 9.4, -13], [8.6, 10.6, -11.5], "receiver"),
        box([7.25, 8.5, 4], [8.75, 10.8, 13], "receiver"),
        box([7.5, 11.3, 3], [8.5, 12.3, 12], "accent"),
        box([7.3, 11.1, 2.5], [8.7, 12.5, 4], "accent"),
        box([7.3, 11.1, 11], [8.7, 12.5, 12.5], "accent"),
        box([7.75, 10.8, 5], [8.25, 11.3, 6], "barrel"),
        box([7.75, 10.8, 9], [8.25, 11.3, 10], "barrel"),
        box([8.75, 9.8, 10], [10, 10.3, 11], "highlight"),
        box([7.4, 6.5, 7], [8.6, 8.5, 9.5], "accent"),
        box([7.4, 5, 12], [8.6, 8.5, 14], "furniture"),
        box([7.25, 7, 14], [8.75, 10.5, 24], "furniture"),
    ],
    "lmg": [
        box([7.7, 9.7, -10], [8.3, 10.3, -8], "barrel"),
        box([7.4, 9.4, -8], [8.6, 10.6, 4], "receiver"),
        box([7.2, 8.5, 4], [8.8, 11, 13], "receiver"),
        box([7.4, 11, 4], [8.6, 11.4, 10], "barrel"),
        box([5.5, 7, 6], [7.2, 9.5, 9], "accent"),
        box([7.4, 5, 11], [8.6, 8.5, 13], "furniture"),
        box([7.3, 7.5, 13], [8.7, 10.5, 21], "furniture"),
        box([6.8, 5.5, -6], [7.2, 9.4, -5.5], "highlight"),
        box([8.8, 5.5, -6], [9.2, 9.4, -5.5], "highlight"),
    ],
    # G05: a round fragmentation grenade (stacked boxes for the body), its fuze, lever and pin ring
    "grenade": [
        box([6, 3, 6], [10, 9, 10], "receiver"),
        box([5.5, 4, 6.5], [10.5, 8, 9.5], "receiver"),
        box([6.5, 4, 5.5], [9.5, 8, 10.5], "furniture"),
        box([6.5, 2.5, 6.5], [9.5, 3, 9.5], "furniture"),
        box([7, 9, 7], [9, 10.5, 9], "barrel"),
        box([9, 6.5, 7.5], [9.5, 10.25, 8.5], "accent"),
        box([7.25, 10.5, 7.5], [9.5, 11, 8.5], "accent"),
        box([5.75, 9.75, 7.75], [7, 11, 8.25], "highlight"),
    ],
    # G05: a shoulder-fired tube with its warhead at the front, two grips and a sight
    "rocket-launcher": [
        box([7, 9, -4], [9, 11, 22], "barrel"),
        box([6.75, 8.75, 19], [9.25, 11.25, 22], "receiver"),
        box([7.25, 9.25, -8], [8.75, 10.75, -4], "accent"),
        box([7.6, 9.6, -10], [8.4, 10.4, -8], "accent"),
        box([7.25, 5, 6], [8.75, 9, 8], "furniture"),
        box([7.25, 6, 0], [8.75, 9, 2], "furniture"),
        box([6.5, 11, 4], [7, 12.5, 6], "highlight"),
        box([6.25, 12, 3.5], [7, 13, 4.5], "highlight"),
    ],
    # G07: a combat knife with its blade forward, a guard, a grip and a pommel
    "knife": [
        box([7.75, 9, -6], [8.25, 10.5, 4], "barrel"),
        box([7.8, 8.75, -5], [8.2, 9, 3], "highlight"),
        box([7, 8.5, 4], [9, 11, 4.75], "accent"),
        box([7.4, 8.9, 4.75], [8.6, 10.4, 11], "furniture"),
        box([7.25, 8.75, 11], [8.75, 10.6, 12], "accent"),
    ],
    # G07: a syringe: needle, a glass barrel with the dose inside, finger flange and plunger
    "stim": [
        box([7.9, 9.15, -5], [8.1, 9.35, 0], "highlight"),
        box([7.25, 8.5, 0], [8.75, 10, 10], "receiver"),
        box([7.4, 8.65, 2], [8.6, 9.85, 8], "accent"),
        box([6, 8.75, 9.5], [10, 9.75, 10], "furniture"),
        box([7.75, 9, 10], [8.25, 9.5, 13], "barrel"),
        box([7, 8.25, 13], [9, 10.25, 13.75], "furniture"),
    ],
    # G07: a canister grenade with two rings of holes, its fuze, lever and pin
    "flashbang": [
        box([6.5, 3, 6.5], [9.5, 9, 9.5], "receiver"),
        box([6.25, 4, 6.25], [9.75, 4.75, 9.75], "accent"),
        box([6.25, 7, 6.25], [9.75, 7.75, 9.75], "accent"),
        box([7, 9, 7], [9, 10.5, 9], "barrel"),
        box([9.5, 6, 7.5], [10, 10, 8.5], "highlight"),
        box([6, 9.75, 7.75], [7, 10.75, 8.25], "highlight"),
    ],
    # G07: a fat grenade with four bomblets clipped round it
    "cluster-grenade": [
        box([5.5, 3, 5.5], [10.5, 8, 10.5], "receiver"),
        box([4.75, 4.5, 7], [5.5, 6.5, 9], "accent"),
        box([10.5, 4.5, 7], [11.25, 6.5, 9], "accent"),
        box([7, 4.5, 4.75], [9, 6.5, 5.5], "accent"),
        box([7, 4.5, 10.5], [9, 6.5, 11.25], "accent"),
        box([7, 8, 7], [9, 9.5, 9], "barrel"),
        box([8.75, 7, 7.5], [9.25, 10, 8.5], "highlight"),
    ],
    # G07: a red signal canister with a white band and a small antenna
    "airstrike": [
        box([6.75, 3, 6.75], [9.25, 10, 9.25], "receiver"),
        box([6.5, 6, 6.5], [9.5, 7, 9.5], "highlight"),
        box([7, 10, 7], [9, 11, 9], "barrel"),
        box([7.5, 11, 7.5], [8.5, 11.5, 8.5], "accent"),
        box([8.6, 11, 7.6], [8.9, 15, 7.9], "barrel"),
    ],
    # G07: a putty charge wrapped in tape, with its detonator, a red light and wires
    "semtex": [
        box([5.5, 4, 6], [10.5, 7.5, 10], "receiver"),
        box([5.25, 4.5, 7.5], [10.75, 7, 8.5], "furniture"),
        box([7, 7.5, 7], [9, 8.75, 9], "accent"),
        box([7.6, 8.75, 7.6], [8.4, 9.25, 8.4], "highlight"),
        box([6, 7.5, 8.75], [6.5, 8.5, 9.25], "highlight"),
    ],
    # G07: a revolver: barrel, cylinder, frame, a slanted grip, hammer and sight
    "revolver": [
        box([7.6, 9.7, -1], [8.4, 10.5, 4], "barrel"),
        box([7.1, 9, 4], [8.9, 11, 7], "accent"),
        box([7.4, 9, 7], [8.6, 10.8, 10], "receiver"),
        box([7.35, 4, 9], [8.65, 9, 11.5], "furniture"),
        box([7.35, 3, 10.5], [8.65, 5, 12], "furniture"),
        box([7.8, 10.8, 9.5], [8.2, 11.6, 10.5], "highlight"),
        box([7.85, 10.5, -0.5], [8.15, 11, 0.5], "highlight"),
        box([7.8, 7.5, 7.5], [8.2, 8.25, 9.5], "barrel"),
    ],
    # G07: a marksman rifle: long barrel with a muzzle brake, handguard, scope, magazine and a high stock
    "marksman-rifle": [
        box([7.6, 9.6, -9], [8.4, 10.4, 4], "barrel"),
        box([7.35, 9.35, -10], [8.65, 10.65, -8.5], "receiver"),
        box([7.2, 8.6, -3], [8.8, 10.8, 4], "furniture"),
        box([7.25, 8.5, 4], [8.75, 10.8, 13], "receiver"),
        box([7.5, 11.2, 4], [8.5, 12.2, 11], "accent"),
        box([7.75, 10.8, 5], [8.25, 11.2, 6], "barrel"),
        box([7.75, 10.8, 9], [8.25, 11.2, 10], "barrel"),
        box([7.35, 4.5, 8], [8.65, 8.5, 10.5], "accent"),
        box([7.4, 5, 11.5], [8.6, 8.5, 13], "furniture"),
        box([7.25, 7, 13], [8.75, 10.5, 22], "furniture"),
        box([7.4, 10.5, 15], [8.6, 11.2, 20], "furniture"),
    ],
}

DISPLAY = {
    "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
    "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
    "firstperson_righthand": {"rotation": [0, 0, 0], "translation": [-1, 2.5, -1], "scale": [0.7, 0.7, 0.7]},
    "firstperson_lefthand": {"rotation": [0, 0, 0], "translation": [1, 2.5, -1], "scale": [0.7, 0.7, 0.7]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.4, 0.4, 0.4]},
    "gui": {"rotation": [20, 90, 0], "translation": [0, 0, 0], "scale": [0.42, 0.42, 0.42]},
    "fixed": {"rotation": [0, 90, 0], "translation": [0, 0, 0], "scale": [0.5, 0.5, 0.5]},
}


def model(name):
    tex = "ironroost:item/gun/" + name
    return {
        "credit": "Original model made for Ironroost (GPL-3.0), see CREDITS.md",
        "textures": {"0": tex, "particle": tex},
        "elements": SHAPES[name],
        "display": DISPLAY,
    }


# ---- state models (G07b) ---------------------------------------------------------------------------------
# With guns.resource-pack.state-models the gun in hand shows <model>_<state> while it is reloaded, aimed, empty or
# carried sprinting. A state model is the gun's own model (same shape and texture, by "parent") held another way: only
# the hand poses change, so the inventory icon, a dropped gun and an item frame look the same in every state.
# The poses are first tries and are not yet checked on a real client (see docs/real-server-test-g07b.md).

def mirrored(pose):
    """The left hand's pose for a right hand's: x moves and y/z turns flip."""
    r, t = pose["rotation"], pose["translation"]
    return {"rotation": [r[0], -r[1], -r[2]], "translation": [-t[0], t[1], t[2]], "scale": pose["scale"]}


STATE_POSES = {
    # aiming down the sights: the gun comes to the middle of the screen, a little closer
    "aim": {"firstperson_righthand": {"rotation": [0, 0, 0], "translation": [-8.5, 5, 1.5], "scale": [0.75, 0.75, 0.75]},
            "thirdperson_righthand": {"rotation": [-8, 0, 0], "translation": [0, 4, 1], "scale": [0.55, 0.55, 0.55]}},
    # reloading: the gun tips up and rolls towards the player, as if the magazine well were turned to them
    "reload": {"firstperson_righthand": {"rotation": [28, -12, -32], "translation": [-2.5, 1.5, -1], "scale": [0.7, 0.7, 0.7]},
               "thirdperson_righthand": {"rotation": [30, 0, -20], "translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]}},
    # empty: held a little lower and canted, the way someone looks at a gun that just clicked
    "empty": {"firstperson_righthand": {"rotation": [-6, 0, -14], "translation": [-1, 1.5, -1], "scale": [0.7, 0.7, 0.7]},
              "thirdperson_righthand": {"rotation": [-10, 0, -10], "translation": [0, 2.5, 1], "scale": [0.55, 0.55, 0.55]}},
    # sprinting: the muzzle points down and across the body
    "sprint": {"firstperson_righthand": {"rotation": [-32, 38, 12], "translation": [1, 0, 0], "scale": [0.7, 0.7, 0.7]},
               "thirdperson_righthand": {"rotation": [-45, 0, 0], "translation": [0, 1.5, 2], "scale": [0.55, 0.55, 0.55]}},
}

# Which guns get which state models: every gun that stays in the hand (not the ones used up when thrown or used);
# the knife only runs (it has no magazine to reload or empty and no scope).
STATE_MODELS = {name: ["reload", "aim", "empty", "sprint"]
                for name in ("rifle", "pistol", "smg", "shotgun", "sniper", "lmg", "rocket-launcher", "revolver",
                             "marksman-rifle")}
STATE_MODELS["knife"] = ["sprint"]


def state_model(name, state):
    pose = STATE_POSES[state]
    display = dict(DISPLAY)
    display["firstperson_righthand"] = pose["firstperson_righthand"]
    display["firstperson_lefthand"] = mirrored(pose["firstperson_righthand"])
    display["thirdperson_righthand"] = pose["thirdperson_righthand"]
    display["thirdperson_lefthand"] = mirrored(pose["thirdperson_righthand"])
    return {
        "credit": "Original model made for Ironroost (GPL-3.0), see CREDITS.md",
        "parent": "ironroost:item/gun/" + name,
        "display": display,
    }


def main(out):
    out = Path(out)
    for name in SHAPES:
        m = out / "assets/ironroost/models/item/gun" / (name + ".json")
        m.parent.mkdir(parents=True, exist_ok=True)
        m.write_text(json.dumps(model(name), indent=2) + "\n", encoding="utf-8")
        t = out / "assets/ironroost/textures/item/gun" / (name + ".png")
        t.parent.mkdir(parents=True, exist_ok=True)
        t.write_bytes(texture(name))
    for name, states in STATE_MODELS.items():
        for state in states:
            m = out / "assets/ironroost/models/item/gun" / (name + "_" + state + ".json")
            m.write_text(json.dumps(state_model(name, state), indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(sys.argv[1])

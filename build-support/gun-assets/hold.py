"""How others see guns and thrown weapons held (third person, and the player in F5): the grip inside the fist.

A fist is a place in the hand's own space, in pixels, so it only depends on how the game holds the arm. Turning an item
about its grip keeps it in the fist, whatever the state. The game mirrors the numbers for the left hand."""
import math

SCALE = .54
# The middle of the grip in model space (y and z from the pivot). The vanilla style's guns all have the first one.
GRIP = (-2.4, 2.45)
GRIPS = {"revolver": (-2.6, 3.85), "shotgun": (-2, 3.5), "rocket-launcher": (-3.2, 2.5), "guided-launcher": (-4.4, 2.75)}

# The game holds the guns' base item, a spear, with the arm .8 radians short of level and .1 inwards
# (SpearAnimations.thirdPersonHandUse, 26.4.1); undoing both points the barrel ahead.
LEVEL, TURN = math.degrees(.8), -math.degrees(.1)
TILT = {"sprint": -20, "reload": 27, "empty": -11}
FIST = (.1, -.62, .99)
# This one is only fired aimed. Its base item is no spear, so until then the arm hangs down as with any item, 18 degrees
# ahead, and the muzzle points at the ground: this many degrees below level.
LOW = ("guided-launcher",)
HANGING, BELOW = 90-18, {"reload": 45, "aim": 0}
# Aiming, both arms are out as with a loaded crossbow in the other hand: 1.5 radians up and .6 inwards.
RAISED, RAISED_FIST = (90-math.degrees(1.5), -math.degrees(.6), 0), (.42, -.51, .485)

# Grenades and flares are ordinary items: the arm hangs down, 18 degrees ahead. They stand up in the fist, leaning ahead
# a little, with the front half and the fuze showing.
THROWN = ("grenade", "cluster-grenade", "flashbang", "emp-grenade", "airstrike")
THROWN_VIEW = dict(rotation=(60, 0, 0), translation=(0, .11, .14), scale=[.5]*3)


def turned(point, rotation):
    """A point turned the way the game turns a display pose (z first, then y, then x)."""
    x, y, z = point
    a, b, c = map(math.radians, rotation)
    x, y = x*math.cos(c)-y*math.sin(c), x*math.sin(c)+y*math.cos(c)
    x, z = x*math.cos(b)+z*math.sin(b), z*math.cos(b)-x*math.sin(b)
    y, z = y*math.cos(a)-z*math.sin(a), y*math.sin(a)+z*math.cos(a)
    return x, y, z


def gun(state="", grip=GRIP, low=False):
    """The third person view of a gun in a state."""
    raised = state == "raised"
    rotation = RAISED if raised else (HANGING-BELOW.get(state, 75), 0, 0) if low else (LEVEL+TILT.get(state, 0), TURN, 0)
    at = turned((0, grip[0]*SCALE, grip[1]*SCALE), rotation)
    return dict(rotation=tuple(round(n, 2) for n in rotation), scale=[SCALE]*3,
                translation=tuple(round(f-p, 3) for f, p in zip(RAISED_FIST if raised else FIST, at)))

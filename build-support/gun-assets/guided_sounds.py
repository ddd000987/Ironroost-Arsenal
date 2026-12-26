"""The sounds of the guided launcher: a sonar's beeps, the pop out of the tube and the motor. Python 3.11+, numpy and ffmpeg.

    python -B build-support/gun-assets/guided_sounds.py     adds these clips and events to the modern style

sounds.py runs it too (add), so that a new set of sounds keeps them. Empty, reloading and the blast are the rocket
launcher's clips. Run editions.py afterwards: it lists new files."""
from pathlib import Path
import json

import numpy as np

import tablet_sounds as tablet
from tablet_sounds import RATE, encode, finish, put, room, silence, tap, times

ROOT = Path(__file__).resolve().parents[2]/"src/main/resources/resourcepack/assets/ironroost"
EVENT = "gun.guided-launcher."
VOLUME = .77                    # one for all, which keeps their balance
SHARED = ("empty", "reload-start", "reload-finish", "explode")


def tone(freq, seconds):
    """A sonar's beep."""
    t = times(seconds)
    edge = np.minimum(1, np.minimum(t/.003, (seconds-t)/.006)).clip(0, 1)
    return (np.sin(2*np.pi*freq*t)+.18*np.sin(4*np.pi*freq*t))*edge


def beeps(seconds, notes, peak):
    """Notes of (Hz, when, length, gain), all but dry."""
    out = silence(seconds)
    for freq, at, length, gain in notes:
        put(out, tone(freq, length), at, gain)
    return finish(room(out, .03), peak)


def switched():
    out = silence(.25)
    put(out, tap(), 0, .6)
    put(out, tone(900, .04), .035, .35)
    return finish(room(out, .03), .32)


def band(n, low, high, seed):
    """Noise between two pitches."""
    x = np.fft.rfft(np.random.default_rng(seed).standard_normal(n))
    f = np.maximum(np.fft.rfftfreq(n, 1/RATE), 1)
    y = np.fft.irfft(x/(1+(low/f)**4)/(1+(f/high)**4), n)
    return y/np.abs(y).max()


def env(t, attack, tau):
    return np.minimum(1, t/attack)*np.exp(-np.maximum(0, t-attack)/tau)


def launch():
    """The missile is pushed out: a hollow pop of the tube and a breath of gas, no flame yet."""
    t = times(.7)
    n, low = len(t), 72
    thump = np.sin(2*np.pi*(low*t+low*.9*.045*(1-np.exp(-t/.045))))*env(t, .002, .085)
    tube = sum(g*np.sin(2*np.pi*low*k*t+i)*np.exp(-t/.05) for i, (k, g) in enumerate(((2.7, .5), (4.6, .28), (7.1, .12))))
    crack = band(n, 700, 5200, 3)*env(t, .0008, .018)
    gas = band(n, 350, 2600, 4)*env(t, .012, .17)
    clank = (np.sin(2*np.pi*1830*t)+.6*np.sin(2*np.pi*2710*t))*np.exp(-t/.02)*.05
    return finish(room(np.tanh(1.5*(thump+.45*tube+.7*crack+.55*gas+clank)), .08, .06), .8)


def ignite():
    """The motor lights: a bang, then a roar that flies away."""
    t = times(2.3)
    n, away = len(t), .8
    bang = np.sin(2*np.pi*(52*t+70*.05*(1-np.exp(-t/.05))))*env(t, .003, .15)
    crack = band(n, 900, 7500, 5)*env(t, .001, .035)
    low = band(n, 60, 420, 6)*env(t, .025, away*1.15)
    mid = band(n, 350, 1900, 7)*env(t, .015, away*.75)
    hiss = band(n, 1800, 8000, 8)*env(t, .01, away*.35)
    roar = (.9*low+.6*mid+.22*hiss)*(1+.3*band(n, 8, 38, 9))
    return finish(room(np.tanh(1.7*(roar+bang+.55*crack)), .1, .09), .88)


def clips():
    tablet.rng = np.random.default_rng(11)      # the same files whatever ran before
    return {"shoot": launch(), "ignite": ignite(),
            "lock-tick": beeps(.15, [(1150, 0, .055, .5)], .38),
            "locked": beeps(1, [(1720, 0, .75, .5)], .42),
            "lock-lost": beeps(.4, [(1150, 0, .07, .4), (767, .1, .11, .42)], .36),
            "switch-mode": switched(),
            # Heard by the one who is locked on to, again and again: two higher notes that swap quickly.
            "lock-warning": beeps(.28, [(f, i*.055, .05, .5) for i, f in enumerate((2300, 1720, 2300, 1720))], .45)}


def add(table, folder):
    """Writes the clips into folder and their events into the table of sounds.json."""
    for name, sound in clips().items():
        clip = "guided-launcher-"+name
        encode(sound, folder/(clip+".ogg"), "-c:a", "libvorbis", "-q:a", "7")
        table[EVENT+name] = {"sounds": [dict(type="file", name="ironroost:"+clip, volume=VOLUME, pitch=1)]}
    for name in SHARED:
        table[EVENT+name] = table["gun.rocket-launcher."+name]


if __name__ == "__main__":
    table = json.loads((ROOT/"sounds.json").read_text(encoding="utf8"))
    add(table, ROOT/"sounds")
    (ROOT/"sounds.json").write_bytes((json.dumps(table, indent=2)+"\n").encode())

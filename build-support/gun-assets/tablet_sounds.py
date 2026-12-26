"""The sounds of the menus and the drone controller: a small, dry, glassy tablet. Python 3.11+, numpy and ffmpeg.

    python tablet_sounds.py <folder>        writes every clip as .ogg, to listen to

sounds.py puts them into the modern style (write).

The recipe, for new sounds of the same family:
- Every sound starts with tap(): a fingertip on glass, 30 ms.
- Its notes are glass(): a sine with a short burst of FM and two quiet partials that die at once. Notes last 30 to 50 ms
  (tau), only the last one of a longer sound up to 100 ms.
- Only the notes of NOTES (E, B, E: a fifth and an octave). Up = open, on, bought; down = back, off. Refused is two low, dull notes.
- Notes follow each other every 60 ms. An answer to a click takes at most 0.25 s, something special at most 0.8 s.
- room() adds very little space (7 to 10 %), finish() cuts the rumble below 70 Hz and fades the end.
- The controller speaks like a radar. Where the player sends the drone or calls it, a ping or a call has an echo 130 ms
  later, much softer, in a wetter room (12 %). What the drone does itself (locking on, coming back) is dry: no echo, 2 %.
- Peaks: opening .5, buying .45, closing .38, the controller .36, clicks .3. The game plays them all at VOLUME, so that they keep their balance.
"""
from pathlib import Path
import subprocess
import sys
import numpy as np

RATE = 44100
NOTES = LOW, MID, HIGH = 659.26, 987.77, 1318.51      # E5 B5 E6
VOLUME = .5
TOP = 1975.53                                         # B6, a sparkle on top
rng = np.random.default_rng(7)


def silence(seconds):
    return np.zeros(int(seconds*RATE))


def times(seconds):
    return np.arange(int(seconds*RATE))/RATE


def put(out, sound, at, gain=1):
    i = int(at*RATE)
    n = min(len(sound), len(out)-i)
    out[i:i+n] += sound[:n]*gain


def tap():
    t = times(.03)
    return rng.standard_normal(len(t))*.5*np.exp(-t/.0015) + np.sin(2*np.pi*2100*t)*np.exp(-t/.005)


def glass(freq, seconds=.22, tau=.032, attack=.002, bright=.35):
    t = times(seconds)
    fm = np.sin(4*np.pi*freq*t)*bright*np.exp(-t/.05)
    s = np.sin(2*np.pi*freq*t+fm)
    s += .22*np.sin(2*np.pi*freq*2.003*t)*np.exp(-t/.07) + .1*np.sin(2*np.pi*freq*3.99*t)*np.exp(-t/.03)
    return s*np.minimum(1, t/attack)*np.exp(-np.maximum(0, t-attack)/tau)


def air(seconds, start, end, peak=.3, width=.5):
    """A breath of noise whose pitch glides from start to end Hz."""
    n, size = int(seconds*RATE), 1024
    noise, out = rng.standard_normal(n+2*size), np.zeros(n+2*size)
    window, freq = np.hanning(size+1)[:-1], np.maximum(np.fft.rfftfreq(size, 1/RATE), 1)
    for i in range(0, n+size, size//2):
        band = np.exp(-.5*(np.log(freq/(start*(end/start)**min(1, i/n)))/width)**2)
        out[i:i+size] += np.fft.irfft(np.fft.rfft(noise[i:i+size]*window)*band, size)
    t = np.linspace(0, 1, n)
    swell = np.where(t < peak, np.sin(np.pi/2*t/peak), np.cos(np.pi/2*(t-peak)/(1-peak)))**2
    return out[:n]/np.abs(out[:n]).max()*swell


def room(x, wet=.07, tau=.04):
    t = times(.35)
    tail = rng.standard_normal(len(t))*np.exp(-t/tau)*np.minimum(1, t/.008)
    n = len(x)+len(t)
    dark = 1/(1+(np.fft.rfftfreq(n, 1/RATE)/4500)**2)
    y = np.fft.irfft(np.fft.rfft(x, n)*np.fft.rfft(tail, n)*dark, n)[:len(x)]
    return x + y/np.abs(y).max()*np.abs(x).max()*wet


def finish(x, peak):
    k = int(.06*RATE)
    x = x.copy()
    x[-k:] *= np.cos(np.linspace(0, np.pi/2, k))**2
    f = np.fft.rfftfreq(len(x), 1/RATE)
    x = np.fft.irfft(np.fft.rfft(x)*(f/70)**2/(1+(f/70)**2), len(x))
    return x/np.abs(x).max()*peak


def opened():
    out = silence(.6)
    put(out, tap(), 0, .6)
    put(out, air(.12, 1500, 6000), 0, .12)
    for i, note in enumerate(NOTES):
        put(out, glass(note, .4, .05 if i < 2 else .1, .004), .03+i*.06, .4+.05*i)
    return finish(room(out, .1, .05), .5)


def closed():
    """The screen goes dark: two notes an octave apart and a falling breath."""
    out = silence(.4)
    put(out, tap(), 0, .4)
    put(out, air(.24, 3500, 350, .12), .01, .2)
    put(out, glass(HIGH, .2, .025), .003, .34)
    put(out, glass(LOW, .3, .06, .004, .2), .07, .45)
    return finish(room(out, .08), .38)


def click(pitch):
    out = silence(.15)
    put(out, tap(), 0, .45)
    put(out, glass(HIGH*pitch, tau=.0176), .003, .5)
    return finish(room(out), .3)


def pair(first, then, gap, seconds, short, long):
    out = silence(seconds)
    put(out, tap(), 0, .3)
    put(out, glass(first, tau=short), .002, .34)
    put(out, glass(then, tau=long), gap, .45)
    return finish(room(out), .28)


def refused():
    out = silence(.26)
    put(out, glass(LOW/2, .2, .045, .003, .5), 0, .5)
    put(out, glass(LOW/2*.944, .2, .06, .003, .5), .095, .5)
    return finish(room(out), .32)


def bought():
    """Paid: the three notes of the opening, then the top one rings."""
    out = silence(.75)
    put(out, tap(), 0, .5)
    for i, note in enumerate((LOW, MID, HIGH)):
        put(out, glass(note, .4, .04), .005+i*.06, .36)
    put(out, glass(TOP, .5, .12, .003), .2, .42)
    put(out, glass(HIGH, .5, .11, .003), .2, .26)
    return finish(room(out, .1, .05), .45)


def radar(seconds, notes):
    """The drone controller: notes of (Hz, when, tau, gain) in a wide room, the soft ones being echoes."""
    out = silence(seconds)
    put(out, tap(), 0, .45)
    for note, at, tau, gain in notes:
        put(out, glass(note, min(.45, seconds-at), tau, .003), at, gain)
    return finish(room(out, .12, .06), .36)


def marked():
    """The drone is sent to a place: one high ping that dies away."""
    return radar(.55, [(TOP, .003, .045, .5), (TOP, .13, .035, .17), (TOP, .26, .03, .06)])


def recalled():
    """The drone is called back: two calls, and the low note of home."""
    return radar(.6, [(MID, .003, .03, .42), (MID, .11, .03, .42), (LOW, .22, .07, .46), (LOW, .35, .05, .12)])


def dry(seconds, notes):
    """The drone answers: notes of (Hz, when, tau, attack, gain) and nothing after them."""
    out = silence(seconds)
    put(out, tap(), 0, .35)
    for note, at, tau, attack, gain in notes:
        put(out, glass(note, min(.35, seconds-at), tau, attack), at, gain)
    return finish(room(out, .02, .015), .36)


def locked():
    """Locked on: three crisp beeps."""
    return dry(.3, [(TOP, .003+i*.085, .013, .002, .46) for i in range(3)])


def returning():
    """The drone comes back on its own: three notes walking down."""
    return dry(.6, [(HIGH, .003, .035, .003, .42), (MID, .12, .035, .003, .42), (LOW, .24, .07, .003, .46)])


def clips():
    return {"menu-open-1": opened(), "menu-close-1": closed(),
            "menu-click-1": click(1), "menu-click-2": click(1.012), "menu-click-3": click(.988),
            "menu-back-1": pair(HIGH, MID, .045, .19, .0144, .0224),
            "menu-on-1": pair(MID, HIGH, .065, .24, .0192, .0288),
            "menu-off-1": pair(MID, LOW, .065, .24, .0192, .0288),
            "menu-refused-1": refused(),
            "menu-purchase-1": bought(),
            "controller-mark-1": marked(), "controller-recall-1": recalled(),
            "controller-lock-1": locked(), "controller-return-1": returning()}


def encode(sound, path, *codec):
    raw = (np.clip(sound, -1, 1)*32767).astype("<i2").tobytes()
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-", "-map_metadata", "-1",
                    *codec, "-fflags", "+bitexact", "-flags:a", "+bitexact", str(path)], input=raw, check=True)


def write(folder):
    """Writes the clips and returns their events for sounds.json."""
    folder.mkdir(parents=True, exist_ok=True)
    events = {}
    for name, sound in clips().items():
        encode(sound, folder/(name+".ogg"), "-c:a", "libvorbis", "-q:a", "7")
        event = events.setdefault(".".join(name.split("-")[:2]), {"sounds": []})
        event["sounds"].append(dict(type="file", name="ironroost:"+name, volume=VOLUME, pitch=1))
    events["controller.refused"] = events["menu.refused"]     # one sound for one meaning
    return events


if __name__ == "__main__":
    write(Path(sys.argv[1]))

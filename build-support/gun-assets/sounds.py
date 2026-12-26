"""Put a finished set of sounds into the modern style: python -B build-support/gun-assets/sounds.py <folder>

The folder holds sounds.json and sounds/*.ogg (mono Ogg Vorbis, all of them synthesized for Ironroost-Arsenal). They are
copied as they are, but for the levels below, the menus and the drone controller, whose sounds tablet_sounds.py makes, and the guided launcher's (guided_sounds.py). Only the clips sounds.json names are taken. Run editions.py afterwards: it
lists the files and leaves the sounds alone."""
from pathlib import Path
import json
import re
import shutil
import subprocess
import sys
import guided_sounds
import tablet_sounds

ROOT = Path(__file__).resolve().parents[2]/"src/main/resources/resourcepack/assets/ironroost"
SILENT = .001           # the client warns about an event without sounds, and refuses a volume of 0
ANTI_AIR_DB = 4         # the pieces of the anti-air growl; UnitSounds.GROWL_VOLUME does the rest


def levels(table):
    # The beam's hum may last for minutes. The server plays it at hit-volume (0.45) and the sounds of the beam coming on and
    # going out at shoot-volume (1.2): this makes it half as loud as they are.
    for n in range(1, 5):
        table["unit.healing.loop.%d" % n]["sounds"][0]["volume"] = .667
    # The chime every 3 seconds is for players without the pack: here the hum takes its place.
    table["unit.healing.hit"] = {"sounds": [dict(type="file", name="ironroost:unit-healing-stop", volume=SILENT, pitch=1)]}
    # The hum of the rotors is in pieces here (rotor.pilot), not one long sound.
    table["rotor.hum"] = {"sounds": [dict(type="file", name="ironroost:unit-healing-stop", volume=SILENT, pitch=1)]}
    for kind in ("light", "medium", "heavy"):   # drones are only heard by those who fly them
        table.pop("rotor."+kind, None)


def pilot_pieces(table, source, out):
    """Short pieces from the steady middle of the clips the pilot of a drone hears, for a sound that changes at once."""
    event, n = table["rotor.pilot"], 0
    pieces = []
    for s in event["sounds"]:
        clip = source/"sounds"/(s["name"].removeprefix("ironroost:")+".ogg")
        for start in (.4, .8, 1.2):
            n += 1
            encode(clip, out/("rotor-pilot-%d.ogg" % n), "atrim=%g:%g,asetpts=PTS-STARTPTS,afade=t=in:d=0.2:curve=qsin,"
                   "afade=t=out:st=0.4:d=0.2:curve=qsin" % (start, start+.6))
            pieces.append(dict(s, name="ironroost:rotor-pilot-%d" % n))
    event["sounds"] = pieces


def encode(a, b, effects):
    subprocess.run(["ffmpeg","-v","error","-y","-i",str(a),"-af",effects,"-ar","44100","-ac","1",
                    "-map_metadata","-1","-c:a","libvorbis","-q:a","7","-fflags","+bitexact","-flags:a","+bitexact",
                    str(b)], check=True)


def main(source):
    table = json.loads((source/"sounds.json").read_text(encoding="utf8"))
    levels(table)
    # made by tablet_sounds.py and guided_sounds.py
    for event in [e for e in table if e.startswith(("menu.", "controller.", guided_sounds.EVENT))]:
        del table[event]
    clips = sorted({s["name"].removeprefix("ironroost:") for e in table.values() for s in e["sounds"]})
    missing = [c for c in clips if not (source/"sounds"/(c+".ogg")).is_file()]
    if missing:
        sys.exit("no file for "+", ".join(missing))
    out = ROOT/"sounds"
    for old in out.glob("*.ogg"):
        old.unlink()
    for clip in clips:
        a, b = source/"sounds"/(clip+".ogg"), out/(clip+".ogg")
        if re.match(r"unit-anti_air-", clip):
            encode(a, b, "volume=%ddB" % ANTI_AIR_DB)
        else:
            shutil.copyfile(a, b)
    pilot_pieces(table, source, out)
    table.update(tablet_sounds.write(out))
    guided_sounds.add(table, out)
    (ROOT/"sounds.json").write_bytes((json.dumps(table, indent=2)+"\n").encode())
    print(len(list(out.glob("*.ogg"))), "clips,", len(table), "events")


if __name__ == "__main__":
    main(Path(sys.argv[1]))

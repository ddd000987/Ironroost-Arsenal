"""Four looping frames in a single 32 px sheet, used by either block or item models."""
from PIL import Image
import json


def pulse_sheet(root, atlas, name, tint):
    path = root / "assets/ironroost/textures" / atlas / "pulse" / (name+".png")
    path.parent.mkdir(parents=True, exist_ok=True)
    sheet = Image.new("RGB", (32,32))
    rgb = bytes.fromhex(tint)
    for f in range(4):
        for y in range(16):
            for x in range(16):
                if atlas == "block":
                    r = abs(x-7.5)+abs(y-7.5)
                    level = .92 if r < 4 else .63 if r < 9 else .38
                    shine = 75 if int(r+2*f)%8 < 2 else 0
                else:
                    level = .7 if min(x,y,15-x,15-y) < 2 else .94
                    shine = max(0,4-abs((x+y//4-4*f+8)%16-8))*20
                sheet.putpixel((x+16*(f%2), y+16*(f//2)),
                               tuple(min(255, round(c*level+shine)) for c in rgb))
    sheet.save(path, optimize=True)
    meta = {"animation": {"width":16, "height":16, "frametime":6, "interpolate":True}}
    path.with_suffix(".png.mcmeta").write_bytes((json.dumps(meta)+"\n").encode())

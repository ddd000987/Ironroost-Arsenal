"""Original pixel glyphs and a copper-bound redstone seal for the pack list."""
from PIL import Image, ImageDraw

# Alternate glyphs on the same 12 pixel grid as menu_icons.txt.
GLYPHS = {
    'guns': ('c88a42','eee6cd',[
        '.....++.....','....++++....','.....++.....','..########..',
        '.##..++..##.','##...++...##','#.+..##..+.#','...++##++...',
        '.....##.....','.....##.....','.....##.....','....####....']),
    'drones': ('ffe183','62f2ba',[
        '............','..#......#..','...######...','#..#....#..#',
        '##.#.++.#.##','##.#.++.#.##','.#.#....#.#.','...######...',
        '....#++#....','.....##.....','............','............']),
    'turrets': ('e5e0ce','ff6543',[
        '....####....','..########..','..#..++..#..','..#..++..#..',
        '..########..','....####....','...######...','..##.++.##..',
        '..##.++.##..','..########..','.##########.','............']),
    'ammo': ('f2e7cf','d18b43',[
        '........####','.........###','........####','.......++.##',
        '......++...#','.....++.....','....++......','.#.++.......',
        '.#++........','##+##.......','.+..........','............']),
    'shop': ('49eb91','e6ffbd',[
        '....####....','...#++++#...','..#+####+#..','.#+######+#.',
        '.#+######+#.','.#++#####.#.','.#++#####.#.','.##+#####.#.',
        '..#######...','...#####....','....###.....','............']),
    'controller': ('ff553e','ffd26b',[
        '.....++.....','....+..+....','.....++.....','....+..+....',
        '...+.##.+...','..+.####.+..','.+.######.+.','..+.####.+..',
        '...+.##.+...','....+..+....','.....++.....','............']),
    'settings': ('e9decc','fb634b',[
        '........++..','.......++...','......##....','.....##.....',
        '....##......','...##.......','..####......','.##########.',
        '.#..++....#.','.##########.','............','............']),
    'repair': ('d8d5d2','ffce68',[
        '..........+.','.........+..','#########..+','#########...',
        '.#######....','...####.....','...####.....','...####.....',
        '..######....','.########...','............','............']),
}


def icon(c, name, rows, on, meaning):
    im = Image.new('RGBA',(16,16),'#2e1c18')
    d = ImageDraw.Draw(im)
    d.rectangle((1,1,14,14),fill='#246458' if on else '#644937')
    for y in (4,9,13):
        d.line((2,y,13,y),fill='#1e524c' if on else '#54392e')
    d.line([(1,14),(1,1),(14,1)], fill='#acffd8' if on else '#ffc87e')
    d.line([(1,14),(14,14),(14,1)],fill='#103c35' if on else '#a56942')
    for x in (1,13):
        for y in (1,13):
            d.rectangle((x,y,x+1,y+1),fill='#b06937')
            d.point((x,y),fill='#ffe197')
    a, b, shape = GLYPHS.get(name,(c[meaning.get(name,'ink')][1:],c['second'][1:],rows))
    marks = {(x+2,y+2):ch for y,line in enumerate(shape) for x,ch in enumerate(line) if ch!='.'}
    for x,y in marks:
        for dx,dy in ((0,1),(1,0),(-1,0),(0,-1)):
            if 1 < x+dx < 14 and 1 < y+dy < 14:
                im.putpixel((x+dx,y+dy),(50,41,38,255))
    for (x,y),ch in marks.items():
        color = bytes.fromhex(a if ch=='#' else b)
        k = .78 if (x,y+1) not in marks else 1
        im.putpixel((x,y),tuple(round(n*k) for n in color)+(255,))
    if on:
        d.line([(3,14),(11,14)],fill='#a8ff94')
        d.rectangle((11,11,15,15),fill='#57231c')
        d.rectangle((12,12,14,14),fill='#ff482b')
        d.line((12,12,13,12),fill='#ffec97')
    return im


def badge():
    im = Image.new('RGB',(32,32),'#1c191f')
    d = ImageDraw.Draw(im)
    for i, color in enumerate(('#45313a','#ffd483','#b65a32','#71372b','#204641','#32655b')):
        d.rectangle((i,i,31-i,31-i), fill=color)
    for x in (2,27):
        for y in (2,27):
            d.rectangle((x,y,x+2,y+2),fill='#472d26')
            d.rectangle((x,y,x+1,y+1),fill='#ffe593')
    for r, color in ((12,'#14232b'),(10,'#ffc36e'),(8,'#63372c'),(7,'#8e192a'),(5,'#fa4733')):
        for y in range(-r,r+1):
            a = r-abs(y)
            d.line((15-a,15+y,16+a,15+y),fill=color,width=2)
    d.rectangle((13,14,14,15), fill='#ffebae')
    d.rectangle((15,12,16,13), fill='#ffebae')
    return im.resize((128,128),Image.Resampling.NEAREST)

"""draws our own skin for the classic player and packs it as a .wsz, the format winamp 2 read.
every pixel comes from here, nothing is taken from another skin.
run: python tools/classic_skin.py [out.wsz] [picture-to-look-at.png]"""
import io, sys, zipfile
from PIL import Image, ImageDraw

INK = (13, 13, 20); BODY = (44, 44, 60); TOP = (58, 58, 78); LOW = (30, 30, 43); LIGHT = (92, 92, 120); DARK = (18, 18, 27)
GLASS = (9, 9, 15); GLASS_EDGE = (27, 26, 40)
VIOLET = (168, 85, 247); SOFT = (216, 180, 254); PINK = (244, 114, 182); CYAN = (56, 189, 248); DIM = (82, 72, 112); WORDS = (205, 200, 226)


def mix(a, b, k):
    return tuple(round(x + (y - x) * k) for x, y in zip(a, b))


def sheet(w, h, c=BODY):
    im = Image.new('RGB', (w, h), c)
    return im, ImageDraw.Draw(im)


def raised(d, x, y, w, h, down=False, face=None, radius=1):
    """a key: light from above, a dark edge around it, corners off. held it goes in"""
    top, low = (LOW, mix(BODY, LOW, .35)) if down else (face or mix(TOP, LIGHT, .25), mix(BODY, LOW, .25))
    for i in range(h):
        d.line((x, y + i, x + w - 1, y + i), fill=mix(top, low, i / max(1, h - 1)))
    d.rectangle((x, y, x + w - 1, y + h - 1), outline=DARK)
    if not down:
        d.line((x + 1 + radius, y + 1, x + w - 2 - radius, y + 1), fill=LIGHT)
        d.line((x + 1, y + 1 + radius, x + 1, y + h - 3), fill=mix(LIGHT, BODY, .5))
    else:
        d.line((x + 1, y + 1, x + w - 2, y + 1), fill=INK)
    for cx, cy in ((x, y), (x + w - 1, y), (x, y + h - 1), (x + w - 1, y + h - 1)):
        d.point((cx, cy), fill=mix(BODY, DARK, .35))


def well(d, x, y, w, h):
    """glass let into the body"""
    d.rectangle((x - 1, y - 1, x + w, y + h), outline=DARK)
    d.line((x - 1, y + h + 1, x + w, y + h + 1), fill=mix(BODY, LIGHT, .35))
    d.rectangle((x, y, x + w - 1, y + h - 1), fill=GLASS)
    d.line((x, y, x + w - 1, y), fill=INK)
    d.line((x, y + h - 1, x + w - 1, y + h - 1), fill=GLASS_EDGE)


# ---- letters, five wide and six high with the gap
FONT = {
    'a': '.##.|#..#|####|#..#|#..#', 'b': '###.|#..#|###.|#..#|###.', 'c': '.###|#...|#...|#...|.###', 'd': '###.|#..#|#..#|#..#|###.',
    'e': '####|#...|###.|#...|####', 'f': '####|#...|###.|#...|#...', 'g': '.###|#...|#.##|#..#|.###', 'h': '#..#|#..#|####|#..#|#..#',
    'i': '###.|.#..|.#..|.#..|###.', 'j': '..##|...#|...#|#..#|.##.', 'k': '#..#|#.#.|##..|#.#.|#..#', 'l': '#...|#...|#...|#...|####',
    'm': '#..#|####|####|#..#|#..#', 'n': '#..#|##.#|#.##|#..#|#..#', 'o': '.##.|#..#|#..#|#..#|.##.', 'p': '###.|#..#|###.|#...|#...',
    'q': '.##.|#..#|#..#|#.#.|.#.#', 'r': '###.|#..#|###.|#.#.|#..#', 's': '.###|#...|.##.|...#|###.', 't': '###.|.#..|.#..|.#..|.#..',
    'u': '#..#|#..#|#..#|#..#|.##.', 'v': '#..#|#..#|#..#|.##.|.#..', 'w': '#..#|#..#|####|####|#..#', 'x': '#..#|.##.|.##.|.##.|#..#',
    'y': '#..#|#..#|.###|...#|.##.', 'z': '####|..#.|.#..|#...|####', '"': '#.#.|#.#.|....|....|....', '@': '.##.|#.##|#.##|#...|.##.', ' ': '....|....|....|....|....',
    '0': '.##.|#.##|##.#|#..#|.##.', '1': '.#..|##..|.#..|.#..|###.', '2': '###.|...#|.##.|#...|####', '3': '###.|...#|.##.|...#|###.', '4': '#..#|#..#|####|...#|...#',
    '5': '####|#...|###.|...#|###.', '6': '.##.|#...|###.|#..#|.##.', '7': '####|...#|..#.|.#..|.#..', '8': '.##.|#..#|.##.|#..#|.##.', '9': '.##.|#..#|.###|...#|.##.',
    '…': '....|....|....|....|#.#.', '.': '....|....|....|....|.#..', ':': '....|.#..|....|.#..|....', '(': '..#.|.#..|.#..|.#..|..#.', ')': '.#..|..#.|..#.|..#.|.#..',
    '-': '....|....|###.|....|....', "'": '.#..|.#..|....|....|....', '!': '.#..|.#..|.#..|....|.#..', '_': '....|....|....|....|####', '+': '....|.#..|###.|.#..|....',
    '\\': '#...|.#..|.#..|..#.|...#', '/': '...#|..#.|.#..|.#..|#...', '[': '.##.|.#..|.#..|.#..|.##.', ']': '.##.|..#.|..#.|..#.|.##.', '^': '.#..|#.#.|....|....|....',
    '&': '.#..|#.#.|.#..|#.#.|.#.#', '%': '#..#|..#.|.#..|#...|#..#', ',': '....|....|....|.#..|#...', '=': '....|###.|....|###.|....', '$': '.###|#.#.|.##.|.#.#|###.',
    '#': '.#.#|####|.#.#|####|.#.#', 'å': '.#..|.##.|#..#|####|#..#', 'ö': '#..#|....|.##.|#..#|.##.', 'ä': '#..#|.##.|#..#|####|#..#', '?': '###.|...#|.##.|....|.#..', '*': '....|#.#.|.#..|#.#.|....',
}
ROWS = ['abcdefghijklmnopqrstuvwxyz"@   ', "0123456789….:()-'!_+\\/[]^&%,=$#", 'åöä?*']


def letters(d, x, y, words, c):
    for ch in words.lower():
        for j, line in enumerate(FONT[ch].split('|')):
            for i, on in enumerate(line):
                if on == '#': d.point((x + i, y + j), fill=c)
        x += 5
    return x


def text():
    im, d = sheet(155, 18, GLASS)
    for r, row in enumerate(ROWS):
        letters(d, 0, r * 6, row, SOFT)
    return im


SEG = {0: 'abcdef', 1: 'bc', 2: 'abged', 3: 'abgcd', 4: 'fgbc', 5: 'afgcd', 6: 'afgedc', 7: 'abc', 8: 'abcdefg', 9: 'abcdfg'}


def digit(d, x, on):
    """seven bars, the ones that are off still to be seen, like behind real glass"""
    bars = {'a': (2, 0, 6, 1), 'g': (2, 6, 6, 6), 'd': (2, 11, 6, 12), 'f': (0, 1, 1, 5), 'b': (7, 1, 8, 5), 'e': (0, 7, 1, 11), 'c': (7, 7, 8, 11)}
    for k, (a, b, c, e) in bars.items():
        d.rectangle((x + a, b, x + c, e), fill=SOFT if k in on else (24, 21, 36))


def numbers():
    im, d = sheet(108, 13, GLASS)
    for n in range(10): digit(d, n * 9, SEG[n])
    d.rectangle((99 + 2, 6, 99 + 6, 6), fill=SOFT)
    return im


# ---- the keys
def glyph(d, name, x, y, c):
    if name == 'prev': d.rectangle((x, y, x + 1, y + 7), fill=c); [d.line((x + 9 - i, y + i // 1 if 0 else y + 3 - i // 2, x + 9 - i, y + 4 + i // 2), fill=c) for i in range(0)]; tri(d, x + 3, y, 7, c, left=True)
    if name == 'play': tri(d, x, y, 8, c)
    if name == 'pause': d.rectangle((x, y, x + 2, y + 7), fill=c); d.rectangle((x + 5, y, x + 7, y + 7), fill=c)
    if name == 'stop': d.rectangle((x, y, x + 7, y + 7), fill=c)
    if name == 'next': tri(d, x, y, 7, c); d.rectangle((x + 8, y, x + 9, y + 7), fill=c)
    if name == 'open':
        for i in range(5): d.line((x + 4 - i, y + i, x + 5 + i, y + i), fill=c)
        d.rectangle((x, y + 6, x + 9, y + 7), fill=c)


def tri(d, x, y, w, c, left=False):
    """eight high, its point in the middle"""
    for i in range(w):
        half = 3 - i * 4 // w
        cx = x + w - 1 - i if left else x + i
        if half >= 0: d.line((cx, y + 3 - half, cx, y + 4 + half), fill=c)


def buttons():
    im, d = sheet(136, 36)
    for i, (n, x, w, h) in enumerate((('prev', 0, 23, 18), ('play', 23, 23, 18), ('pause', 46, 23, 18), ('stop', 69, 23, 18), ('next', 92, 22, 18), ('open', 114, 22, 16))):
        for down in (0, 1):
            y = down * (h if n == 'open' else 18)
            raised(d, x, y, w, h, bool(down))
            wide = {'prev': 10, 'play': 8, 'pause': 8, 'stop': 8, 'next': 10, 'open': 10}[n]
            c = VIOLET if down else (SOFT if n == 'play' else WORDS)
            glyph(d, n, x + (w - wide) // 2 + (1 if n == 'play' and not down else 0), y + (h - 8) // 2 + down, c)
    return im


def switches():
    im, d = sheet(92, 85)
    for on in (0, 1):
        for down in (0, 1):
            y = on * 30 + down * 15
            for x, w, words in ((0, 28, 'rep'), (28, 47, 'shuffle')):
                raised(d, x, y, w, 15, bool(down))
                lamp(d, x + 4, y + 6 + down, bool(on))
                letters(d, x + 10, y + 5 + down, words, SOFT if on else WORDS)
            for x, words in ((0, 'eq'), (23, 'pl')):
                X, Y = x + down * 46, 61 + on * 12
                raised(d, X, Y, 23, 12, bool(down))
                lamp(d, X + 4, Y + 4 + down, bool(on))
                letters(d, X + 10, Y + 3 + down, words, SOFT if on else WORDS)
    return im


def lamp(d, x, y, on):
    d.rectangle((x, y, x + 2, y + 2), fill=VIOLET if on else INK)
    if on: d.point((x + 1, y + 1), fill=(255, 240, 255))


def titlebar():
    im, d = sheet(344, 87)
    for y, live in ((0, True), (15, False), (29, True), (42, False), (57, True), (72, False)):
        for i in range(14):
            d.line((27, y + i, 27 + 274, y + i), fill=mix(TOP if live else BODY, BODY if live else LOW, i / 13))
        d.line((27, y, 301, y), fill=LIGHT if live else TOP); d.line((27, y + 13, 301, y + 13), fill=DARK)
        words = 'soulsync classic'
        x = 27 + (275 - len(words) * 5) // 2
        letters(d, x, y + 4, words, WORDS if live else DIM)
        for a, b in ((27 + 20, x - 7), (x + len(words) * 5 + 5, 27 + 238)):
            for k, c in ((4, VIOLET), (6, PINK), (8, CYAN)):
                for px in range(a, b + 1):
                    away = (px - a) / (b - a) if a < 100 else 1 - (px - a) / (b - a)
                    d.point((px, y + k), fill=mix(BODY, c, (.15 + .85 * away) if live else .12))
    for x, y0, n in ((0, 0, 'menu'), (9, 0, 'small'), (18, 0, 'close')):
        for down in (0, 1): little(d, x, y0 + down * 9, n, bool(down))
    for x, down in ((0, 0), (9, 1)): little(d, x, 18, 'shade', bool(down)); little(d, x, 27, 'shade', bool(down))
    for off in (0, 1):
        x = 304 + off * 8
        d.rectangle((x, 0, x + 7, 42), fill=GLASS)
        for i, ch in enumerate('oaidv'): letters(d, x + 2, 4 + i * 8 - (1 if i > 2 else 0), ch, DIM)
    for i, ch in enumerate('oaidv'):
        d.rectangle((304 + i * 8, 44, 304 + i * 8 + 7, 86), fill=GLASS)
        letters(d, 306 + i * 8, 48 + i * 8 - (1 if i > 2 else 0), ch, SOFT)
    return im


def little(d, x, y, n, down):
    raised(d, x, y, 9, 9, down, radius=0)
    c = VIOLET if down else WORDS
    if n == 'menu': [d.line((x + 2, y + k, x + 6, y + k), fill=c) for k in (2, 4, 6)]
    if n == 'small': d.line((x + 2, y + 6, x + 6, y + 6), fill=c)
    if n == 'shade': d.rectangle((x + 2, y + 2, x + 6, y + 6), outline=c)
    if n == 'close': d.line((x + 2, y + 2, x + 6, y + 6), fill=c); d.line((x + 6, y + 2, x + 2, y + 6), fill=c)


def state():
    im, d = sheet(42, 9, GLASS)
    for i in range(7):
        half = 3 - abs(3 - i) if 0 else None
    for i in range(5): d.line((2 + i, 4 - (4 - i) + (0 if i < 4 else 0), 2 + i, 4 + (4 - i)), fill=VIOLET)
    d.rectangle((9 + 1, 1, 9 + 2, 7), fill=SOFT); d.rectangle((9 + 5, 1, 9 + 6, 7), fill=SOFT)
    d.rectangle((18 + 1, 1, 18 + 7, 7), fill=DIM)
    d.rectangle((39, 1, 40, 7), fill=VIOLET)
    return im


def channels():
    im, d = sheet(56, 24, GLASS)
    for y, c in ((0, SOFT), (12, (52, 46, 72))):
        letters(d, 0, y + 4, 'stereo', c); letters(d, 29 + 3, y + 4, 'mono', c)
    return im


def rail(d, x, y, w, h, k, middle=False):
    """a groove that fills up with colour"""
    d.rectangle((x, y, x + w - 1, y + h - 1), fill=BODY)
    top = y + h // 2 - 2
    d.rectangle((x + 1, top, x + w - 2, top + 4), fill=INK, outline=DARK)
    d.line((x + 2, top + 5, x + w - 3, top + 5), fill=mix(BODY, LIGHT, .4))
    inside = w - 6
    for i in range(inside):
        at = i / (inside - 1)
        lit = abs(at - .5) * 2 <= k + .02 and k > 0 if middle else at <= k and k > 0
        if lit:
            c = mix(VIOLET, PINK if at > .5 else CYAN, abs(at - .5) * 1.5 if middle else at * .8)
            d.line((x + 3 + i, top + 1, x + 3 + i, top + 3), fill=c); d.point((x + 3 + i, top + 1), fill=mix(c, (255, 255, 255), .3))


def grip(d, x, y, w, h, down):
    raised(d, x, y, w, h, False, face=SOFT if down else mix(LIGHT, WORDS, .25))
    mid = x + w // 2
    for k in (-2, 0, 2): d.line((mid + k, y + 3, mid + k, y + h - 4), fill=VIOLET if down else DARK)


def volume():
    im, d = sheet(68, 433)
    for i in range(28): rail(d, 0, i * 15, 68, 13, i / 27)
    grip(d, 0, 422, 14, 11, True); grip(d, 15, 422, 14, 11, False)
    return im


def balance():
    im, d = sheet(68, 433)
    for i in range(28): rail(d, 9, i * 15, 38, 13, i / 27, middle=True)
    grip(d, 0, 422, 14, 11, True); grip(d, 15, 422, 14, 11, False)
    return im


def place():
    im, d = sheet(307, 10)
    d.rectangle((0, 0, 247, 9), fill=GLASS); d.rectangle((0, 0, 247, 9), outline=DARK)
    for x in range(8, 244, 8): d.point((x, 5), fill=DIM)
    grip(d, 248, 0, 29, 10, False); grip(d, 278, 0, 29, 10, True)
    return im


def main():
    im, d = sheet(275, 116)
    for y in range(116): d.line((0, y, 274, y), fill=mix(TOP, LOW, min(1, y / 115) ** .8 * .85))
    # brushed: every other line a breath darker
    for y in range(15, 114, 2): d.line((2, y, 272, y), fill=mix(im.getpixel((2, y)), LOW, .14))
    d.rectangle((0, 0, 274, 115), outline=DARK)
    d.line((1, 114, 273, 114), fill=DARK); d.line((1, 14, 1, 113), fill=mix(BODY, LIGHT, .4))
    well(d, 10, 22, 91, 43)
    well(d, 109, 24, 158, 12)
    for x, w in ((109, 18), (154, 13)): well(d, x, 41, w, 10)
    letters(d, 130, 43, 'kbps', WORDS); letters(d, 170, 43, 'khz', WORDS)
    well(d, 211, 41, 58, 12)
    d.rectangle((15, 71, 264, 82), fill=DARK)
    for y in (39 - 6, 39): d.rectangle((73, y - 3 + 0, 74, y - 2), fill=SOFT)
    # where the keys sit, a little lower than the body
    d.rectangle((14, 86, 131, 107), fill=mix(BODY, DARK, .55)); d.line((14, 108, 131, 108), fill=mix(BODY, LIGHT, .3))
    # our mark: three waves
    for i, c in enumerate((CYAN, VIOLET, PINK)):
        for x in range(13):
            y = 94 + i * 4 + round(1.6 * __import__('math').sin(x / 12 * 6.28 + i * .9))
            d.point((253 + x, y), fill=c); d.point((253 + x, y + 1), fill=mix(c, BODY, .45))
    return im


def look(sheets, words="Cinnamon Chasers - Speeder"):
    """the whole player as the app puts it together, to see it without a phone"""
    im = sheets['main'].copy()
    def put(s, x, y, w, h, tx, ty): im.paste(sheets[s].crop((x, y, x + w, y + h)), (tx, ty))
    put('titlebar', 27, 0, 275, 14, 0, 0)
    for x, tx in ((0, 6), (9, 244), (18, 264)): put('titlebar', x, 0, 9, 9, tx, 3)
    put('titlebar', 0, 18, 9, 9, 254, 3); put('titlebar', 304, 0, 8, 43, 10, 22); put('playpaus', 0, 0, 9, 9, 26, 28)
    for n, x in zip((1, 2, 3, 7), (48, 60, 78, 90)): put('nums_ex', n * 9, 0, 9, 13, x, 26)
    d = ImageDraw.Draw(im); letters(d, 111, 27, words, SOFT); letters(d, 111, 43, '992', SOFT); letters(d, 156, 43, '44', SOFT)
    put('monoster', 29, 12, 27, 12, 212, 41); put('monoster', 0, 0, 29, 12, 239, 41)
    put('volume', 0, 20 * 15, 68, 13, 107, 57); put('volume', 15, 422, 14, 11, 107 + 40, 58)
    put('balance', 9, 0, 38, 13, 177, 57); put('balance', 15, 422, 14, 11, 189, 58)
    put('shufrep', 0, 61, 23, 12, 219, 58); put('shufrep', 23, 73, 23, 12, 242, 58)
    put('posbar', 0, 0, 248, 10, 16, 72); put('posbar', 248, 0, 29, 10, 90, 72)
    for x, tx, w in ((0, 16, 23), (23, 39, 23), (46, 62, 23), (69, 85, 23), (92, 108, 22)): put('cbuttons', x, 0, w, 18, tx, 88)
    put('cbuttons', 114, 0, 22, 16, 136, 89); put('shufrep', 28, 30, 47, 15, 164, 89); put('shufrep', 0, 0, 28, 15, 210, 89)
    import random; random.seed(4)
    for i in range(19):
        h = int(15 * max(.1, (1 - i / 26) * random.uniform(.5, 1)))
        for k in range(h): d.line((24 + i * 4, 58 - k, 26 + i * 4, 58 - k), fill=COLORS[2 + 15 - k])
        d.line((24 + i * 4, 58 - h - 1, 26 + i * 4, 58 - h - 1), fill=COLORS[23])
    return im


BARS = [mix(PINK, VIOLET, i / 6) if i < 6 else mix(VIOLET, CYAN, (i - 6) / 9) for i in range(16)]
COLORS = [GLASS, (22, 20, 33)] + BARS + [SOFT, mix(SOFT, VIOLET, .3), mix(SOFT, VIOLET, .6), VIOLET, mix(VIOLET, DIM, .4)] + [(240, 226, 255)]


def pack():
    sheets = dict(main=main(), titlebar=titlebar(), cbuttons=buttons(), nums_ex=numbers(), playpaus=state(), monoster=channels(), posbar=place(), shufrep=switches(), volume=volume(), balance=balance(), text=text())
    assert len(COLORS) == 24
    out = io.BytesIO()
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        def add(name, data):
            i = zipfile.ZipInfo(name, (2026, 12, 27, 0, 0, 0)); i.compress_type = zipfile.ZIP_DEFLATED; z.writestr(i, data)
        for n, im in sheets.items():
            b = io.BytesIO(); im.save(b, 'BMP'); add(n + '.bmp', b.getvalue())
        add('viscolor.txt', '\r\n'.join('%d,%d,%d,' % c for c in COLORS))
    return sheets, out.getvalue()


if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else 'android/app/src/main/assets/classic/soulsync.wsz'
    sheets, data = pack()
    open(out, 'wb').write(data)
    print(out, len(data), 'bytes')
    if len(sys.argv) > 2: look(sheets).resize((1100, 464), Image.NEAREST).save(sys.argv[2])

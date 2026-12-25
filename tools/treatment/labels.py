"""Pixel labels for models.py, one image pixel per atlas texel. usage: labels.py <out dir>"""
import math
import sys
from pathlib import Path

from PIL import Image

GLYPHS = {
    'cross': ('.###.', '.###.', '#####', '#####', '#####', '.###.', '.###.'),
    'big_cross': tuple(['.....####.....'] * 5 + ['#' * 14] * 4 + ['.....####.....'] * 5),
    'drop': ('...#...', '...#...', '..###..', '.#####.', '#######', '#######', '.#####.', '..###..'),
    'flame': ('...#...', '..##...', '..###.#', '.######', '#######', '##.####', '##..###', '.#..##.'),
    'bolt': ('...###', '..###.', '.###..', '######', '..###.', '.###..', '###...', '#.....'),
    'pill': ('......###.', '.....#..##', '....#....#', '...##...#.', '..####.#..', '.######...', '######....', '#####.....', '.###......'),
    'stitch': ('#.#.#.#.#.#', '.#.#.#.#.#.', '...........', '###########'),
    'o_neg': ('.####......', '##..##.....', '##..##.....', '##..##.####', '##..##.####', '##..##.....', '.####......'),
    'bars': ('#######', '.......', '#####..', '.......', '#######'),
}


def trefoil(n=13):
    def on(x, y):
        r, a = math.hypot(x, y), math.degrees(math.atan2(y, x)) % 120
        return r < 1.5 or 2.4 < r < n / 2 + 0.2 and a < 60
    c = n // 2
    return tuple(''.join('#' if on(x - c, c - y) else '.' for x in range(n)) for y in range(n))


GLYPHS['rad'] = trefoil()
# name: (w, h, background, stripe, glyph, glyph colour)
LABELS = {
    'bandage': (10, 12, '#d9d2b4', '#5f7a3c', 'cross', '#5f7a3c'),
    'splint': (10, 5, '#e9e4d6', None, 'bars', '#39465c'),
    'suture': (15, 8, '#eef3f4', '#2f7fa6', 'stitch', '#1f4f6b'),
    'blood': (20, 16, '#f3ecdf', '#b3202a', 'o_neg', '#8f1420'),
    'ointment': (12, 14, '#f4f6f0', '#2f9a8c', 'flame', '#e0762a'),
    'hemostatic': (17, 14, '#cbb96b', '#8a7a3a', 'drop', '#a3202a'),
    'anesthetic': (11, 14, '#f1f4f2', '#3a72c8', 'bars', '#27488a'),
    'morphine': (11, 14, '#f4efdf', '#cc3328', 'cross', '#cc3328'),
    'naloxone': (11, 14, '#f2eef6', '#8a4cc4', 'drop', '#6a34a0'),
    'stim': (18, 17, '#26292f', '#f0ac22', 'bolt', '#ffd34d'),
    'antirad': (18, 17, '#f0d62e', '#2a2a2a', 'rad', '#2a2a2a'),
    'painkillers': (25, 18, '#f6f2e6', '#d8602a', 'pill', '#d8602a'),
    'medkit': (20, 20, '#a8282a', None, 'big_cross', '#f4f0e4'),
}


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def label(w, h, bg, stripe, glyph, colour):
    im = Image.new('RGB', (w, h), rgb(bg))
    if stripe:
        t = 2 if h > 13 else 1
        im.paste(rgb(stripe), (0, 0, w, t))
        im.paste(rgb(stripe), (0, h - t, w, h))
    g = GLYPHS[glyph]
    x0, y0 = (w - len(g[0])) // 2, (h - len(g)) // 2
    for y, row in enumerate(g):
        for x, c in enumerate(row):
            if c == '#':
                im.putpixel((x0 + x, y0 + y), rgb(colour))
    return im


if __name__ == '__main__':
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    for name, spec in LABELS.items():
        label(*spec).save(out / f'{name}.png')

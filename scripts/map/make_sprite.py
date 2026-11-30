"""Draws the point icons of the topo map style into MapLibre sprite sheets (1x and 2x).

Output: <out>/topo.png, topo.json, topo@2x.png, topo@2x.json. Run with the repo's .venv (Pillow).
"""
import json
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

SS = 4  # supersampling factor
BROWN = (107, 79, 54, 255)
RED_BROWN = (160, 72, 45, 255)
BLUE = (31, 115, 183, 255)
BLACK = (40, 36, 32, 255)
WHITE = (255, 255, 255, 255)
HALO = (255, 255, 255, 230)
GREEN = (62, 110, 52, 255)


def font(size):
    for path in ("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", "/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf"):
        if Path(path).exists():
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def peak(d, s):
    d.polygon([(s * 0.5, s * 0.12), (s * 0.92, s * 0.86), (s * 0.08, s * 0.86)], fill=BROWN, outline=HALO, width=int(s * 0.07))


def saddle(d, s):
    w = int(s * 0.13)
    d.arc([s * -0.15, s * 0.12, s * 0.42, s * 0.88], -60, 60, fill=BROWN, width=w)
    d.arc([s * 0.58, s * 0.12, s * 1.15, s * 0.88], 120, 240, fill=BROWN, width=w)


def spring(d, s):
    d.ellipse([s * 0.18, s * 0.18, s * 0.82, s * 0.82], fill=WHITE, outline=BLUE, width=int(s * 0.16))
    d.ellipse([s * 0.4, s * 0.4, s * 0.6, s * 0.6], fill=BLUE)


def house(d, s, fill):
    o = int(s * 0.07)
    d.polygon([(s * 0.5, s * 0.1), (s * 0.92, s * 0.48), (s * 0.8, s * 0.48), (s * 0.8, s * 0.9), (s * 0.2, s * 0.9), (s * 0.2, s * 0.48), (s * 0.08, s * 0.48)], fill=fill, outline=HALO, width=o)


def hut(d, s):
    house(d, s, RED_BROWN)


def shelter(d, s):
    house(d, s, WHITE)
    d.polygon([(s * 0.5, s * 0.2), (s * 0.78, s * 0.47), (s * 0.72, s * 0.84), (s * 0.28, s * 0.84), (s * 0.22, s * 0.47)], outline=RED_BROWN, width=int(s * 0.1))


def cave(d, s):
    d.pieslice([s * 0.1, s * 0.22, s * 0.9, s * 1.12], 180, 360, fill=BLACK, outline=HALO, width=int(s * 0.06))
    d.pieslice([s * 0.34, s * 0.55, s * 0.66, s * 0.95], 180, 360, fill=WHITE)


def viewpoint(d, s):
    import math
    c = s * 0.5
    for i in range(8):
        a = math.pi * 2 * i / 8
        d.line([(c + math.cos(a) * s * 0.2, c + math.sin(a) * s * 0.2), (c + math.cos(a) * s * 0.44, c + math.sin(a) * s * 0.44)], fill=BROWN, width=int(s * 0.09))
    d.ellipse([s * 0.32, s * 0.32, s * 0.68, s * 0.68], fill=BROWN)


def parking(d, s):
    d.rounded_rectangle([s * 0.08, s * 0.08, s * 0.92, s * 0.92], radius=s * 0.14, fill=BLUE, outline=HALO, width=int(s * 0.06))
    f = font(int(s * 0.7))
    d.text((s * 0.5, s * 0.53), "P", font=f, fill=WHITE, anchor="mm")


def worship(d, s):
    w = int(s * 0.17)
    d.line([(s * 0.5, s * 0.08), (s * 0.5, s * 0.92)], fill=BLACK, width=w)
    d.line([(s * 0.24, s * 0.34), (s * 0.76, s * 0.34)], fill=BLACK, width=w)


def camp(d, s):
    d.polygon([(s * 0.5, s * 0.14), (s * 0.94, s * 0.86), (s * 0.06, s * 0.86)], fill=GREEN, outline=HALO, width=int(s * 0.06))
    d.polygon([(s * 0.5, s * 0.5), (s * 0.64, s * 0.86), (s * 0.36, s * 0.86)], fill=WHITE)


def water(d, s):
    d.polygon([(s * 0.5, s * 0.08), (s * 0.78, s * 0.56), (s * 0.22, s * 0.56)], fill=BLUE)
    d.ellipse([s * 0.22, s * 0.36, s * 0.78, s * 0.92], fill=BLUE)


def ruins(d, s):
    w = int(s * 0.12)
    d.line([(s * 0.15, s * 0.85), (s * 0.15, s * 0.3), (s * 0.45, s * 0.3)], fill=BLACK, width=w)
    d.line([(s * 0.6, s * 0.85), (s * 0.85, s * 0.85), (s * 0.85, s * 0.5)], fill=BLACK, width=w)


ICONS = {
    "peak": (peak, 14), "saddle": (saddle, 14), "spring": (spring, 13), "alpine_hut": (hut, 16), "shelter": (shelter, 15),
    "cave_entrance": (cave, 14), "viewpoint": (viewpoint, 14), "parking": (parking, 14), "place_of_worship": (worship, 13),
    "camp_site": (camp, 15), "drinking_water": (water, 12), "ruins": (ruins, 13),
}


def build(out: Path, ratio: int):
    images = {}
    for name, (draw, size) in ICONS.items():
        px = size * ratio
        big = Image.new("RGBA", (px * SS, px * SS), (0, 0, 0, 0))
        draw(ImageDraw.Draw(big), px * SS)
        images[name] = big.resize((px, px), Image.LANCZOS)
    width = sum(im.width for im in images.values()) + 2 * len(images)
    height = max(im.height for im in images.values())
    sheet = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    index = {}
    x = 0
    for name, im in images.items():
        sheet.paste(im, (x, 0))
        index[name] = {"x": x, "y": 0, "width": im.width, "height": im.height, "pixelRatio": ratio}
        x += im.width + 2
    suffix = "" if ratio == 1 else f"@{ratio}x"
    sheet.save(out / f"topo{suffix}.png", optimize=True)
    (out / f"topo{suffix}.json").write_text(json.dumps(index, indent=1, sort_keys=True) + "\n")


if __name__ == "__main__":
    target = Path(sys.argv[1])
    target.mkdir(parents=True, exist_ok=True)
    build(target, 1)
    build(target, 2)

#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
"""Generate HTMLShell app icons + launch image from the master artwork.

Design (v3.2.2): cream-yellow origami lucky star with a mint scarf,
liquid-glass rim light on a deep navy background (AI-generated master,
icon-master.png; transparent star cutout in icon-foreground.png).
Clone palettes re-tint the background and scarf; badges are unchanged.
Only Pillow is required (no numpy), so CI builds keep working.
"""
import colorsys
import os
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))

# Clone palettes: (background, glow, scarf, scarf_tail)
PALETTES = [
    ((10, 15, 36), (22, 32, 74), (127, 231, 196), (79, 216, 174)),  # v3.3 #0A0F24/#16204A, mint #7FE7C4
    ((20, 10, 26), (110, 58, 140), (255, 183, 213), (240, 140, 190)),
    ((8, 22, 20), (40, 130, 110), (255, 233, 176), (245, 201, 92)),
    ((26, 14, 8), (150, 90, 40), (160, 220, 255), (110, 190, 240)),
    ((10, 18, 34), (50, 100, 180), (255, 205, 160), (250, 170, 110)),
    ((22, 8, 14), (150, 50, 80), (170, 240, 210), (130, 220, 185)),
]
BADGE = None
PALETTE = 0


def _master():
    return Image.open(os.path.join(HERE, "icon-master.png")).convert("RGB")


def _foreground():
    return Image.open(os.path.join(HERE, "icon-foreground.png")).convert("RGBA")


def recolor(img, palette):
    """Tint dark background toward palette bg; hue-shift mint scarf."""
    if palette % len(PALETTES) == 0:
        return img
    bg, _glow, scarf, _tail = PALETTES[palette % len(PALETTES)]
    r, g, b = img.split()
    v = ImageChops.lighter(ImageChops.lighter(r, g), b)
    # Background: dark pixels blended toward the palette background.
    dark = v.point(lambda x: 200 if x < 60 else 0 if x > 130
                   else int(200 * (130 - x) / 70))
    img = Image.composite(Image.new("RGB", img.size, bg), img,
                          dark.filter(ImageFilter.GaussianBlur(2)))
    # Scarf: mint pixels (G clearly above R) hue-shifted to palette scarf.
    diff = ImageChops.subtract(g, r)
    mint = diff.point(lambda x: 255 if x > 42 else 0 if x < 14
                      else int(255 * (x - 14) / 28))
    mint = ImageChops.multiply(mint, v.point(lambda x: 255 if x > 90 else 0))
    target_h = colorsys.rgb_to_hsv(*(c / 255 for c in scarf))[0]
    delta = int(round((target_h - 0.42) * 255)) % 256
    h, s, vv = img.convert("HSV").split()
    shifted = Image.merge("HSV", (h.point(lambda x, d=delta: (x + d) % 256),
                                  s, vv)).convert("RGB")
    return Image.composite(shifted, img,
                           mint.filter(ImageFilter.GaussianBlur(1.5)))


def draw_icon(size):
    return recolor(_master(), PALETTE).resize((size, size), Image.LANCZOS)


def draw_star_asset(size):
    """Transparent origami star + mint scarf for the dock handle / UI."""
    star = _foreground()
    if PALETTE % len(PALETTES) != 0:
        rgb = recolor(Image.alpha_composite(
            Image.new("RGBA", star.size, (8, 10, 24, 255)), star).convert("RGB"),
            PALETTE)
        star = rgb.convert("RGBA")
        star.putalpha(_foreground().split()[3])
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    k = size * 0.96 / max(star.size)
    sw, sh = int(star.width * k), int(star.height * k)
    canvas.paste(star.resize((sw, sh), Image.LANCZOS),
                 ((size - sw) // 2, (size - sh) // 2),
                 star.resize((sw, sh), Image.LANCZOS))
    return canvas


def draw_launch(w, h):
    # v3.3: vertical design gradient (palette bg -> glow colour) with a
    # soft cream aurora at the top, matching the in-app background.
    top, bottom = PALETTES[PALETTE % len(PALETTES)][0], PALETTES[PALETTE % len(PALETTES)][1]
    img = Image.new("RGB", (w, h), top)
    px = img.load()
    for yy in range(h):
        t = yy / max(1, h - 1)
        row = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
        for xx in range(0, w, 8):
            for dx in range(8):
                if xx + dx < w:
                    px[xx + dx, yy] = row
    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    r = int(w * 0.85)
    gd.ellipse([w // 2 - r, -r, w // 2 + r, r], fill=(255, 233, 168, 42))
    img = Image.alpha_composite(img.convert("RGBA"),
                                glow.filter(ImageFilter.GaussianBlur(w // 6))).convert("RGB")
    star = draw_star_asset(int(min(w, h) * 0.66))
    img.paste(star, ((w - star.width) // 2, (h - star.height) // 2), star)
    return img


ICON_SIZES = {
    "AppIcon20x20@2x.png": 40,
    "AppIcon20x20@3x.png": 60,
    "AppIcon29x29@2x.png": 58,
    "AppIcon29x29@3x.png": 87,
    "AppIcon40x40@2x.png": 80,
    "AppIcon40x40@3x.png": 120,
    "AppIcon60x60@2x.png": 120,
    "AppIcon60x60@3x.png": 180,
    "AppIcon76x76@2x.png": 152,
    "AppIcon83.5x83.5@2x.png": 167,
    "AppIcon1024.png": 1024,
}


def add_badge(img, text):
    s = img.width
    d = ImageDraw.Draw(img, "RGBA")
    r = s * 0.165
    cx, cy = s - r - s * 0.045, s - r - s * 0.045
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(245, 201, 92, 255),
              outline=(255, 255, 255, 255), width=max(3, int(s * 0.012)))
    font = None
    for path in ("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
                 "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf"):
        if os.path.exists(path):
            font = ImageFont.truetype(path, int(r * 1.25))
            break
    if font is None:
        font = ImageFont.load_default()
    d.text((cx, cy), text, font=font, fill=(60, 40, 0, 255), anchor="mm")
    return img


def save_quantized(img, path):
    """v3.4: 256-colour palette PNG. Icons/launch images are smooth
    gradients + flat star art; quantizing roughly halves-to-quarters
    their size in the IPA with no visible change at display size.
    RGBA assets keep alpha via FASTOCTREE quantization."""
    if img.mode == "RGBA":
        q = img.quantize(colors=256, method=Image.FASTOCTREE)
    else:
        q = img.convert("RGB").quantize(colors=256,
                                        method=Image.MEDIANCUT)
    q.save(path, optimize=True)


def main(outdir):
    os.makedirs(outdir, exist_ok=True)
    master = recolor(_master(), PALETTE)
    if BADGE:
        master = add_badge(master, BADGE)
    # v3.4: AppIcon1024 is a marketing asset, not declared in
    # CFBundleIconFiles and unused on-device; it was ~36% of the IPA.
    # Skip it in the sideload IPA unless INCLUDE_1024=1 (App Store /
    # signing tools that ask for it).
    include_1024 = os.environ.get("INCLUDE_1024") == "1"
    for name, size in ICON_SIZES.items():
        if name == "AppIcon1024.png" and not include_1024:
            continue
        save_quantized(master.resize((size, size), Image.LANCZOS),
                       os.path.join(outdir, name))
    save_quantized(draw_launch(750, 1334),
                   os.path.join(outdir, "LaunchImage@2x.png"))
    save_quantized(draw_launch(1320, 2868),
                   os.path.join(outdir, "LaunchImage@3x.png"))
    star = draw_star_asset(144)
    save_quantized(star, os.path.join(outdir, "star@3x.png"))
    save_quantized(star.resize((96, 96), Image.LANCZOS),
                   os.path.join(outdir, "star@2x.png"))
    save_quantized(star.resize((48, 48), Image.LANCZOS),
                   os.path.join(outdir, "star.png"))
    print("icons written to", outdir)


if __name__ == "__main__":
    # usage: make_icons.py <outdir> [badge] [palette-index]
    if len(sys.argv) > 2 and sys.argv[2] not in ("", "0", "-"):
        BADGE = sys.argv[2]
    if len(sys.argv) > 3:
        PALETTE = int(sys.argv[3])
    main(sys.argv[1] if len(sys.argv) > 1 else ".")

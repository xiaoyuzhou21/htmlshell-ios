#!/usr/bin/env python3
"""Generate HTMLShell app icons + launch image with PIL.

Design: cream-yellow origami-style star with a mint scarf on a deep
navy background, echoing my star.
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

# Clone palettes: (background, glow, scarf, scarf_tail)
PALETTES=[
 ((11,13,20),(58,74,140),(140,224,196),(112,205,176)),
 ((20,10,26),(110,58,140),(255,183,213),(240,140,190)),
 ((8,22,20),(40,130,110),(255,233,176),(245,201,92)),
 ((26,14,8),(150,90,40),(160,220,255),(110,190,240)),
 ((10,18,34),(50,100,180),(255,205,160),(250,170,110)),
 ((22,8,14),(150,50,80),(170,240,210),(130,220,185)),
]
BADGE=None
PALETTE=0

SS = 4  # supersampling factor


def star_points(cx, cy, r_outer, r_inner, rotation=-math.pi / 2):
    pts = []
    for i in range(10):
        r = r_outer if i % 2 == 0 else r_inner
        a = rotation + i * math.pi / 5
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts


def draw_icon(size):
    s = size * SS
    bg,glow,scarf,scarf_tail=PALETTES[PALETTE % len(PALETTES)]
    img = Image.new("RGB", (s, s), bg)
    d = ImageDraw.Draw(img, "RGBA")

    # Radial-ish glow: concentric translucent circles.
    cx, cy = s / 2, s * 0.46
    for i in range(24, 0, -1):
        r = s * 0.62 * i / 24
        alpha = int(46 * (1 - i / 24) ** 2)
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=glow+(alpha,))

    # Tiny background stars.
    import random
    rng = random.Random(42)
    for _ in range(46):
        x, y = rng.uniform(0, s), rng.uniform(0, s)
        r = rng.uniform(1.2, 3.2) * SS * size / 1024
        a = rng.randint(60, 170)
        d.ellipse([x - r, y - r, x + r, y + r], fill=(255, 240, 205, a))

    # Main star with soft shadow.
    shadow = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    sd.polygon(star_points(cx, cy + s * 0.018, s * 0.335, s * 0.145), fill=(0, 0, 0, 130))
    shadow = shadow.filter(ImageFilter.GaussianBlur(s * 0.012))
    img.paste(Image.alpha_composite(img.convert("RGBA"), shadow).convert("RGB"), (0, 0))
    d = ImageDraw.Draw(img, "RGBA")

    pts = star_points(cx, cy, s * 0.335, s * 0.145)
    d.polygon(pts, fill=(255, 233, 176, 255), outline=(245, 201, 92, 255), width=max(2, int(s * 0.008)))

    # Facet lines from centre to inner vertices (origami feel).
    for i in range(1, 10, 2):
        d.line([cx, cy, pts[i][0], pts[i][1]], fill=(240, 198, 110, 160), width=max(1, int(s * 0.004)))

    # Face.
    eye_r = s * 0.016
    for ex in (cx - s * 0.055, cx + s * 0.055):
        d.ellipse([ex - eye_r, cy - eye_r, ex + eye_r, cy + eye_r], fill=(122, 90, 26, 255))
    d.arc([cx - s * 0.045, cy + s * 0.005, cx + s * 0.045, cy + s * 0.075],
          start=15, end=165, fill=(122, 90, 26, 255), width=max(2, int(s * 0.007)))
    # Cheeks.
    for ex in (cx - s * 0.105, cx + s * 0.105):
        r = s * 0.026
        d.ellipse([ex - r, cy + s * 0.02 - r * 0.6, ex + r, cy + s * 0.02 + r * 0.6],
                  fill=(255, 170, 150, 110))

    # Mint scarf: band + tail.
    band_y = cy + s * 0.115
    d.rounded_rectangle([cx - s * 0.13, band_y, cx + s * 0.13, band_y + s * 0.055],
                        radius=s * 0.028, fill=scarf+(255,))
    tail = [(cx + s * 0.055, band_y + s * 0.04), (cx + s * 0.145, band_y + s * 0.04),
            (cx + s * 0.17, band_y + s * 0.19), (cx + s * 0.085, band_y + s * 0.20)]
    d.polygon(tail, fill=scarf_tail+(255,))

    return img.resize((size, size), Image.LANCZOS)


def draw_star_asset(size):
    """Transparent origami star + mint scarf for the dock handle / UI."""
    s = size * SS
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img, "RGBA")
    cx, cy = s / 2, s * 0.48
    pts = star_points(cx, cy, s * 0.44, s * 0.19)
    d.polygon(pts, fill=(255, 233, 176, 255), outline=(245, 201, 92, 255),
              width=max(2, int(s * 0.012)))
    for i in range(1, 10, 2):
        d.line([cx, cy, pts[i][0], pts[i][1]], fill=(240, 198, 110, 170),
               width=max(1, int(s * 0.006)))
    eye_r = s * 0.021
    for ex in (cx - s * 0.072, cx + s * 0.072):
        d.ellipse([ex - eye_r, cy - eye_r, ex + eye_r, cy + eye_r],
                  fill=(122, 90, 26, 255))
    d.arc([cx - s * 0.058, cy + s * 0.008, cx + s * 0.058, cy + s * 0.096],
          start=15, end=165, fill=(122, 90, 26, 255), width=max(2, int(s * 0.009)))
    band_y = cy + s * 0.15
    d.rounded_rectangle([cx - s * 0.17, band_y, cx + s * 0.17, band_y + s * 0.072],
                        radius=s * 0.036, fill=(140, 224, 196, 255))
    tail = [(cx + s * 0.07, band_y + s * 0.055), (cx + s * 0.19, band_y + s * 0.055),
            (cx + s * 0.225, band_y + s * 0.25), (cx + s * 0.11, band_y + s * 0.26)]
    d.polygon(tail, fill=(112, 205, 176, 255))
    return img.resize((size, size), Image.LANCZOS)


def draw_launch(w, h):
    img = Image.new("RGB", (w, h), (11, 13, 20))
    icon = draw_icon(320)
    if BADGE:
        icon = add_badge(icon, BADGE)
    img.paste(icon, ((w - 320) // 2, (h - 320) // 2))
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
    cx, cy = s - r - s*0.045, s - r - s*0.045
    d.ellipse([cx-r, cy-r, cx+r, cy+r], fill=(245,201,92,255),
              outline=(255,255,255,255), width=max(3,int(s*0.012)))
    font = None
    for path in ("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
                 "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf"):
        if os.path.exists(path):
            font = ImageFont.truetype(path, int(r*1.25)); break
    if font is None:
        font = ImageFont.load_default()
    d.text((cx, cy), text, font=font, fill=(60,40,0,255), anchor="mm")
    return img


def main(outdir):
    os.makedirs(outdir, exist_ok=True)
    master = draw_icon(1024)
    if BADGE:
        master = add_badge(master, BADGE)
    for name, size in ICON_SIZES.items():
        master.resize((size, size), Image.LANCZOS).save(os.path.join(outdir, name))
    draw_launch(750, 1334).save(os.path.join(outdir, "LaunchImage@2x.png"))
    draw_launch(1320, 2868).save(os.path.join(outdir, "LaunchImage@3x.png"))
    # Dock handle star asset (48pt @1x/2x/3x -> 48/96/144px, transparent).
    star = draw_star_asset(144)
    star.save(os.path.join(outdir, "star@3x.png"))
    star.resize((96, 96), Image.LANCZOS).save(os.path.join(outdir, "star@2x.png"))
    star.resize((48, 48), Image.LANCZOS).save(os.path.join(outdir, "star.png"))
    print("icons written to", outdir)


if __name__ == "__main__":
    # usage: make_icons.py <outdir> [badge] [palette-index]
    if len(sys.argv) > 2 and sys.argv[2] not in ("", "0", "-"):
        BADGE = sys.argv[2]
    if len(sys.argv) > 3:
        PALETTE = int(sys.argv[3])
    main(sys.argv[1] if len(sys.argv) > 1 else ".")

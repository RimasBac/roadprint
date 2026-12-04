#!/usr/bin/env python3
"""Google Play listing graphics (docs/android/PLAY_RELEASE.md) from the repo's own art.

    python3 Tools/design/play-graphics.py [--shots DIR]

Writes fastlane/metadata/android/en-US/images/:
- icon.png (512 × 512, 32-bit, from the iOS app icon);
- featureGraphic.png (1024 × 500: the route heat map of the App Store header, Design/appstore/creative, with the
  App Store caption on clean night on the left);
- with --shots, phoneScreenshots/1.png … 6.png (1080 × 1920): the App Store frame (night sky, a two-line Barlow
  caption, the real screen with rounded corners and a soft shadow) around the android-app run's
  play-store-screenshots (01-trip … 06-drive). Colours from Design/tokens.json (Night), fonts from App/Resources.
"""
import argparse
import importlib.util
import json
import math
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
OUT = os.path.join(ROOT, "fastlane", "metadata", "android", "en-US", "images")


def hex_rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def night_colors():
    tokens = json.load(open(os.path.join(ROOT, "Design", "tokens.json"), encoding="utf-8"))
    found = {}

    def walk(node, path):
        if isinstance(node, dict):
            if "night" in node and isinstance(node["night"], str) and node["night"].startswith("#"):
                found[path[-1]] = node["night"]
            for k, v in node.items():
                walk(v, path + [k])

    walk(tokens, [])
    return {k: hex_rgb(v) for k, v in found.items()}


def icon():
    src = Image.open(os.path.join(ROOT, "App", "Assets.xcassets", "AppIcon.appiconset", "AppIcon.png")).convert("RGBA")
    src.resize((512, 512), Image.LANCZOS).save(os.path.join(OUT, "icon.png"))


def creative():
    """Tools/design/apple-creative-assets.py, for its heat map."""
    spec = importlib.util.spec_from_file_location(
        "apple_creative", os.path.join(os.path.dirname(os.path.abspath(__file__)), "apple-creative-assets.py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


FONTS = os.path.join(ROOT, "App", "Resources", "Fonts")
BARLOW = os.path.join(FONTS, "BarlowCondensed", "BarlowCondensed-700.ttf")


def caption(d, lines, cx, top, size, width, c):
    """Two centred lines, the first in text colour and the second in amber, shrunk to fit width."""
    font = ImageFont.truetype(BARLOW, size)
    while max(font.getbbox(l)[2] for l in lines) > width and size > 20:
        size -= 4
        font = ImageFont.truetype(BARLOW, size)
    y = top
    for i, line in enumerate(lines):
        b = font.getbbox(line)
        d.text((cx - (b[2] - b[0]) // 2 - b[0], y - b[1]), line, font=font,
               fill=c.get("text", (240, 239, 236)) if i == 0 else c.get("route", (255, 181, 71)))
        y += int(size * 1.0)


def feature_graphic(c):
    w, h = 1024, 500
    bg = c.get("background", (20, 22, 28))
    art = creative().heat_map(w, h, (575, 50, w - 24, h - 50), scale=0.5)
    # Clean night on the left for the words.
    fade = Image.new("L", (w, h), 0)
    fd = ImageDraw.Draw(fade)
    for x in range(0, 575):
        fd.line([(x, 0), (x, h)], fill=int(255 * max(0.0, min(1.0, (575 - x) / 15))))
    art.paste(Image.new("RGB", (w, h), bg), (0, 0), fade)
    d = ImageDraw.Draw(art)
    font = ImageFont.truetype(BARLOW, 62)
    d.text((60, 168), "EVERY MILE YOU HAUL,", font=font, fill=c.get("text", (240, 239, 236)))
    d.text((60, 240), "LOGGED AND MAPPED", font=font, fill=c.get("route", (255, 181, 71)))
    art.save(os.path.join(OUT, "featureGraphic.png"))


SHOTS = [  # (play-store-screenshots file, caption line 1, caption line 2)
    ("01-trip.png", "EVERY MILE YOU HAUL,", "LOGGED AND MAPPED"),
    ("02-night-highway.png", "SHOW OFF", "YOUR LANES"),
    ("05-my-map.png", "EVERY ROAD YOU'VE RUN,", "LIT UP ON ONE MAP"),
    ("04-print.png", "YOUR ROUTE,", "ON YOUR OWN PHOTO"),
    ("03-road-atlas.png", "OLD-SCHOOL ATLAS,", "NEW-SCHOOL MILES"),
    ("06-drive.png", "ONE TAP TO START.", "NO ACCOUNT. NO ADS."),
]


def framed_screenshots(shots_dir, c):
    w, h = 1080, 1920
    bg = c.get("background", (20, 22, 28))
    out = os.path.join(OUT, "phoneScreenshots")
    os.makedirs(out, exist_ok=True)
    for old in os.listdir(out):
        os.remove(os.path.join(out, old))
    sx, sy, sw = 150, 470, 780                       # the screen: 780 × 1387, 9:16 like the capture
    sh = int(sw * 1920 / 1080)
    radius = 56
    for n, (name, line1, line2) in enumerate(SHOTS, 1):
        img = Image.new("RGB", (w, h), bg)
        sky = Image.new("L", (w, h), 0)
        ImageDraw.Draw(sky).ellipse((-w * 0.3, -h * 0.15, w * 1.3, h * 0.75), fill=40)
        img.paste(Image.new("RGB", (w, h), (36, 40, 56)), (0, 0), sky.filter(ImageFilter.GaussianBlur(220)))
        d = ImageDraw.Draw(img)
        caption(d, [line1, line2], w // 2, 140, 118, w - 120, c)
        shadow = Image.new("L", (w, h), 0)
        ImageDraw.Draw(shadow).rounded_rectangle((sx, sy + 24, sx + sw, sy + sh + 24), radius=radius, fill=170)
        img.paste(Image.new("RGB", (w, h), (0, 0, 0)), (0, 0), shadow.filter(ImageFilter.GaussianBlur(34)))
        shot = Image.open(os.path.join(shots_dir, name)).convert("RGB").resize((sw, sh), Image.LANCZOS)
        mask = Image.new("L", (sw, sh), 0)
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, sw - 1, sh - 1), radius=radius, fill=255)
        img.paste(shot, (sx, sy), mask)
        ImageDraw.Draw(img).rounded_rectangle((sx, sy, sx + sw - 1, sy + sh - 1), radius=radius,
                                              outline=c.get("border", (48, 53, 63)), width=3)
        img.save(os.path.join(out, f"{n}.png"))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--shots", help="folder with the android-app run's play-store-screenshots")
    args = parser.parse_args()
    os.makedirs(OUT, exist_ok=True)
    colors = night_colors()
    icon()
    feature_graphic(colors)
    if args.shots:
        framed_screenshots(args.shots, colors)
    print("wrote", OUT)

#!/usr/bin/env python3
"""Google Play listing graphics (docs/android/PLAY_RELEASE.md) from the repo's own art.

    python3 Tools/design/play-graphics.py

Writes fastlane/metadata/android/en-US/images/icon.png (512 × 512, 32-bit, from the iOS app icon) and
featureGraphic.png (1024 × 500: the night palette, a glowing route as on the Night Highway card, the brand mark
and the App Store caption). Colours from Design/tokens.json (Night), fonts from App/Resources/Fonts.
"""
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


def feature_graphic(c):
    w, h = 1024, 500
    bg = c.get("background", (20, 22, 28))
    route = c.get("route", (255, 181, 71))
    text = c.get("text", (240, 239, 236))
    heat5 = c.get("heat5", (255, 225, 160))
    img = Image.new("RGB", (w, h), bg)

    # A route across the right half, drawn like the Night Highway card: halos, an amber core, a pale centre.
    pts = []
    for i in range(0, 121):
        t = i / 120
        x = 640 + t * 330
        y = 380 - 250 * t + 30 * math.sin(t * 8.0) + 14 * math.sin(t * 21.0)
        pts.append((x, y))
    for width, blur, alpha in ((60, 30, 0.16), (26, 14, 0.38), (14, 5, 0.7)):
        layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        ImageDraw.Draw(layer).line(pts, fill=route + (int(255 * alpha),), width=width, joint="curve")
        img.paste(layer.filter(ImageFilter.GaussianBlur(blur)), (0, 0), layer.filter(ImageFilter.GaussianBlur(blur)))
    d = ImageDraw.Draw(img)
    d.line(pts, fill=route, width=7, joint="curve")
    d.line(pts, fill=heat5, width=2, joint="curve")
    for (x, y) in (pts[0], pts[-1]):
        d.ellipse((x - 9, y - 9, x + 9, y + 9), outline=route, width=2)
        d.ellipse((x - 4, y - 4, x + 4, y + 4), fill=route)
    # A fade on the left, so the words sit on clean night.
    fade = Image.new("L", (w, h), 0)
    fd = ImageDraw.Draw(fade)
    for x in range(0, 600):
        fd.line([(x, 0), (x, h)], fill=int(255 * max(0.0, min(1.0, (600 - x) / 80))))
    img.paste(Image.new("RGB", (w, h), bg), (0, 0), fade)

    mark = Image.open(os.path.join(ROOT, "App", "Assets.xcassets", "BrandMark.imageset", "BrandMark.png")).convert("RGBA")
    size = 96
    mark = mark.resize((size, size), Image.LANCZOS)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, size - 1, size - 1), radius=int(size * 14 / 50), fill=255)
    img.paste(mark, (64, 72), mask)

    fonts = os.path.join(ROOT, "App", "Resources", "Fonts")
    barlow = os.path.join(fonts, "BarlowCondensed", "BarlowCondensed-700.ttf")
    inter = os.path.join(fonts, "Inter", "Inter-600.ttf")
    d.text((180, 86), "ROADPRINT", font=ImageFont.truetype(inter, 30), fill=text)
    d.text((180, 128), "Trucker Heatmap", font=ImageFont.truetype(inter, 22), fill=route)
    big = ImageFont.truetype(barlow, 64)
    d.text((64, 230), "EVERY MILE YOU HAUL,", font=big, fill=text)
    d.text((64, 300), "LOGGED AND MAPPED", font=big, fill=route)
    img.save(os.path.join(OUT, "featureGraphic.png"))


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    icon()
    feature_graphic(night_colors())
    print("wrote", OUT)

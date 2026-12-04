#!/usr/bin/env python3
"""App Store product page creative assets (iOS 27 "Header and Search Results") from the repo's own art.

    python3 Tools/design/apple-creative-assets.py

Writes Design/appstore/creative/:
- header.png          3840 × 1646 (21:9). Art safe area 1646 × 661 at (1097, 493).
- search-results.png  3840 × 2560 (3:2). Art safe area 2168 × 1030 at (836, 765).
- *-safe-area.png     the same with the safe areas outlined, for review only (don't upload).

The art is a heat map of the real interstate routes in docs/plan/mockups/source/routes.json (OSRM on
OpenStreetMap, ODbL), weighted by how often each is driven, drawn like My map at night. The header carries the
caption of App Store screenshot 03; the search results show three real app screens cut from Design/appstore/out
(the screen area of frame.svg: x 160, y 600, 1000 × 2173). Apple's rules: no alpha, no prices, URLs, logos or
other platforms; key art inside the safe area. Colours from Design/tokens.json (Night), fonts from App/Resources.
"""
import json
import math
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
OUT = os.path.join(ROOT, "Design", "appstore", "creative")
ROUTES = os.path.join(ROOT, "docs", "plan", "mockups", "source", "routes.json")
SHOTS = os.path.join(ROOT, "Design", "appstore", "out")
FONTS = os.path.join(ROOT, "App", "Resources", "Fonts")
SCREEN = (160, 600, 1160, 2773)   # frame.svg screenshot-placeholder
SCREEN_RADIUS = 92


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


C = night_colors()
BG = C.get("background", (20, 22, 28))
TEXT = C.get("text", (240, 239, 236))
AMBER = C.get("route", (255, 181, 71))
HEAT = [C[k] for k in sorted(k for k in C if k.startswith("heat") and k[4:].isdigit())] or [(120, 70, 30), AMBER, (255, 225, 160)]


def heat_color(t):
    t = max(0.0, min(1.0, t))
    pos = t * (len(HEAT) - 1)
    i = min(int(pos), len(HEAT) - 2)
    f = pos - i
    return tuple(int(HEAT[i][j] + (HEAT[i + 1][j] - HEAT[i][j]) * f) for j in range(3))


def mercator(lon, lat):
    return math.radians(lon), math.log(math.tan(math.pi / 4 + math.radians(lat) / 2))


def heat_map(w, h, box, strength=1.0, scale=1.0):
    """The routes, fitted into box (x0, y0, x1, y1), on a night background of size w × h."""
    routes = json.load(open(ROUTES, encoding="utf-8"))
    proj = {k: [mercator(lon, lat) for lon, lat in v["coords"]] for k, v in routes.items()}
    xs = [p[0] for pts in proj.values() for p in pts]
    ys = [p[1] for pts in proj.values() for p in pts]
    sx = (box[2] - box[0]) / (max(xs) - min(xs))
    sy = (box[3] - box[1]) / (max(ys) - min(ys))
    s = min(sx, sy)
    ox = box[0] + ((box[2] - box[0]) - (max(xs) - min(xs)) * s) / 2
    oy = box[1] + ((box[3] - box[1]) - (max(ys) - min(ys)) * s) / 2
    min_x, max_y = min(xs), max(ys)
    to_px = lambda p: (ox + (p[0] - min_x) * s, oy + (max_y - p[1]) * s)

    def thin(pts, step=8.0):
        # One point every ~step pixels: rounded joins at thousands of points make wide lines very slow.
        out = [to_px(pts[0])]
        for q in pts[1:]:
            q = to_px(q)
            if math.hypot(q[0] - out[-1][0], q[1] - out[-1][1]) >= step:
                out.append(q)
        out.append(to_px(pts[-1]))
        return out
    lines = {k: thin(proj[k]) for k in routes}
    most = max(v["all"] for v in routes.values())
    order = sorted(routes, key=lambda k: routes[k]["all"])   # cold roads first, hot ones on top

    img = Image.new("RGB", (w, h), BG)
    # A faint night sky: lighter towards the middle.
    sky = Image.new("L", (w, h), 0)
    ImageDraw.Draw(sky).ellipse((-w * 0.1, -h * 0.4, w * 1.1, h * 1.3), fill=26)
    img.paste(Image.new("RGB", (w, h), (34, 38, 52)), (0, 0), sky.filter(ImageFilter.GaussianBlur(w // 8)))

    for width, blur, alpha in ((44, 34, 0.30), (20, 12, 0.55)):
        layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        d = ImageDraw.Draw(layer)
        for k in order:
            t = routes[k]["all"] / most
            pts = lines[k]
            d.line(pts, fill=heat_color(t * 0.8) + (int(255 * alpha * strength * (0.45 + 0.55 * t)),),
                   width=max(2, int(width * scale * (0.6 + 0.6 * t))), joint="curve")
        layer = layer.filter(ImageFilter.GaussianBlur(blur * scale))
        img.paste(layer, (0, 0), layer)
    d = ImageDraw.Draw(img)
    for k in order:
        t = routes[k]["all"] / most
        pts = lines[k]
        core = heat_color(0.35 + 0.65 * t)
        if strength < 1:
            core = tuple(int(BG[j] + (core[j] - BG[j]) * strength) for j in range(3))
        d.line(pts, fill=core, width=max(2, int(scale * (3 + 6 * t))), joint="curve")
        if t > 0.55:
            d.line(pts, fill=heat_color(1.0) if strength >= 1 else core, width=max(1, int(scale * 2)), joint="curve")
    return img


def vignette(img, box, darkness=0.82, blur=160):
    """Darkens a soft ellipse so text over the map stays legible."""
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).ellipse(box, fill=int(255 * darkness))
    img.paste(Image.new("RGB", img.size, BG), (0, 0), mask.filter(ImageFilter.GaussianBlur(blur)))


def fit_font(path, text, max_width, start):
    size = start
    while size > 20:
        f = ImageFont.truetype(path, size)
        if f.getbbox(text)[2] <= max_width:
            return f
        size -= 4
    return ImageFont.truetype(path, size)


def header():
    w, h = 3840, 1646
    safe = (1097, 493, 1097 + 1646, 493 + 661)
    img = heat_map(w, h, (260, 110, w - 260, h - 110), scale=1.6)
    vignette(img, (safe[0] - 260, safe[1] - 120, safe[2] + 260, safe[3] + 120))
    d = ImageDraw.Draw(img)
    barlow = os.path.join(FONTS, "BarlowCondensed", "BarlowCondensed-700.ttf")
    line1, line2 = "EVERY ROAD YOU'VE RUN,", "LIT UP ON ONE MAP"
    f = fit_font(barlow, line1, safe[2] - safe[0] - 120, 230)
    gap = int(f.size * 0.08)
    b1, b2 = f.getbbox(line1), f.getbbox(line2)
    total = (b1[3] - b1[1]) + gap + (b2[3] - b2[1])
    top = safe[1] + ((safe[3] - safe[1]) - total) // 2
    cx = (safe[0] + safe[2]) // 2
    d.text((cx - (b1[2] - b1[0]) // 2 - b1[0], top - b1[1]), line1, font=f, fill=TEXT)
    d.text((cx - (b2[2] - b2[0]) // 2 - b2[0], top + (b1[3] - b1[1]) + gap - b2[1]), line2, font=f, fill=AMBER)
    return img, safe


def screen(n, height):
    shot = Image.open(os.path.join(SHOTS, f"{n:02d}.png")).convert("RGB").crop(SCREEN)
    k = height / shot.height
    shot = shot.resize((int(shot.width * k), height), Image.LANCZOS)
    mask = Image.new("L", shot.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, shot.width - 1, shot.height - 1), radius=int(SCREEN_RADIUS * k), fill=255)
    return shot, mask, int(SCREEN_RADIUS * k)


def search_results():
    w, h = 3840, 2560
    safe = (836, 765, 836 + 2168, 765 + 1030)
    img = heat_map(w, h, (180, 300, w - 180, h - 300), strength=0.55, scale=2.0)
    vignette(img, (safe[0] - 200, safe[1] - 160, safe[2] + 200, safe[3] + 160), darkness=0.6, blur=200)
    height = safe[3] - safe[1] - 20
    shots = [screen(n, height) for n in (1, 3, 2)]   # trip summary, My map, Night Highway card
    gap = 90
    total = sum(s[0].width for s in shots) + gap * (len(shots) - 1)
    x = (safe[0] + safe[2]) // 2 - total // 2
    y = safe[1] + 10
    for shot, mask, radius in shots:
        shadow = Image.new("L", (w, h), 0)
        ImageDraw.Draw(shadow).rounded_rectangle((x + 10, y + 30, x + shot.width + 10, y + shot.height + 30), radius=radius, fill=150)
        img.paste(Image.new("RGB", (w, h), (0, 0, 0)), (0, 0), shadow.filter(ImageFilter.GaussianBlur(40)))
        img.paste(shot, (x, y), mask)
        ImageDraw.Draw(img).rounded_rectangle((x, y, x + shot.width - 1, y + shot.height - 1), radius=radius,
                                              outline=(58, 62, 71), width=3)
        x += shot.width + gap
    return img, safe


def save(img, safe, name):
    img.convert("RGB").save(os.path.join(OUT, f"{name}.png"), optimize=True)
    check = img.copy()
    ImageDraw.Draw(check).rectangle(safe, outline=(0, 200, 255), width=6)
    check.thumbnail((1600, 1600))
    check.save(os.path.join(OUT, f"{name}-safe-area.png"))


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    save(*header(), "header")
    save(*search_results(), "search-results")
    print("wrote", OUT)

#!/usr/bin/env python3
"""A GPX file of made-up trips for trying the app: import it with You → Your data → Import trips.

    python3 Tools/fixtures/make-sample-trips.py [out.gpx] [--today YYYY-MM-DD]

Each trip follows a real route from docs/plan/mockups/source/routes.json (OSRM on OpenStreetMap, ODbL), so the
app finds real highways and road signs. Times assume about 97 km/h with a coffee stop halfway; altitudes are a
smooth made-up profile so the elevation chart has something to show. Several roads are driven more than once,
and eight trips fall in the last 30 days (the free My map), the rest over the past year.
"""
import json
import math
import os
import sys
from datetime import datetime, timedelta, timezone

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
R = 6371008.8
SPACING = 250.0          # metres between points
SPEED = 27.0             # m/s, about 97 km/h
STOP = 25 * 60           # a 25-minute stop halfway

# (route, reversed, days ago, local start hour)
TRIPS = [
    ("SLC-SAC", False, 1, 6), ("RNO-SLC", False, 3, 7), ("SLC-DEN", False, 5, 5), ("DEN-KC", False, 8, 6),
    ("KC-STL", False, 11, 8), ("SLC-SAC", True, 15, 6), ("SAC-POR", False, 20, 7), ("POR-SEA", False, 26, 9),
    ("SLC-SAC", False, 41, 6), ("SLC-DEN", True, 55, 5), ("CHI-DAL", False, 70, 4), ("DAL-OKC", False, 84, 7),
    ("OKC-ABQ", False, 98, 6), ("ABQ-FLG", False, 112, 8), ("FLG-BAK", False, 126, 6), ("BAK-SAC", False, 140, 7),
    ("HOU-ATL", False, 175, 5), ("ATL-JAX", False, 190, 9), ("CHI-OMA", False, 230, 6), ("OMA-DEN", False, 260, 6),
    ("SLC-BOI", False, 300, 7), ("RNO-SLC", True, 330, 6),
]


def hav(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (a[1], a[0], b[1], b[0]))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * R * math.asin(min(1.0, math.sqrt(h)))


def resample(coords):
    out = [coords[0]]
    carry = 0.0
    for a, b in zip(coords, coords[1:]):
        d = hav(a, b)
        if d == 0:
            continue
        pos = SPACING - carry
        while pos <= d:
            t = pos / d
            out.append((a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t))
            pos += SPACING
        carry = d - (pos - SPACING)
    if out[-1] != coords[-1]:
        out.append(coords[-1])
    return out


def altitude(lon, lat):
    """A smooth made-up terrain: higher inland and in the west, with ridges."""
    base = 250 + 1300 * max(0.0, min(1.0, (-lon - 95) / 20)) * (0.6 + 0.4 * math.sin(math.radians(lat * 7)))
    ridges = 280 * math.sin(lon * 1.7) * math.cos(lat * 2.3) + 120 * math.sin(lon * 5.1 + lat * 3.7)
    return max(5.0, base + ridges)


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    out = args[0] if args else os.path.join(ROOT, "RoadPrint-sample-trips.gpx")
    today = datetime.now(timezone.utc).date()
    if "--today" in sys.argv:
        today = datetime.strptime(sys.argv[sys.argv.index("--today") + 1], "%Y-%m-%d").date()
    routes = json.load(open(os.path.join(ROOT, "docs", "plan", "mockups", "source", "routes.json"), encoding="utf-8"))

    lines = ['<?xml version="1.0" encoding="UTF-8"?>',
             '<gpx version="1.1" creator="RoadPrint sample trips" xmlns="http://www.topografix.com/GPX/1/1">']
    for name, backwards, days_ago, hour in TRIPS:
        coords = [tuple(c) for c in routes[name]["coords"]]
        if backwards:
            coords.reverse()
        pts = resample(coords)
        # Local morning start; the routes are in US time zones, about UTC-7.
        start = datetime(today.year, today.month, today.day, tzinfo=timezone.utc) - timedelta(days=days_ago) + timedelta(hours=hour + 7)
        a, b = name.split("-")
        label = f"{b} to {a}" if backwards else f"{a} to {b}"
        lines.append(f"  <trk><name>{label}</name><trkseg>")
        t = 0.0
        half = len(pts) // 2
        for i, (lon, lat) in enumerate(pts):
            if i > 0:
                t += hav(pts[i - 1], (lon, lat)) / SPEED
            if i == half:
                t += STOP
            when = (start + timedelta(seconds=t)).strftime("%Y-%m-%dT%H:%M:%SZ")
            lines.append(f'    <trkpt lat="{lat:.6f}" lon="{lon:.6f}"><ele>{altitude(lon, lat):.1f}</ele><time>{when}</time></trkpt>')
        lines.append("  </trkseg></trk>")
    lines.append("</gpx>")
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    print(f"wrote {out}: {len(TRIPS)} trips")


if __name__ == "__main__":
    main()

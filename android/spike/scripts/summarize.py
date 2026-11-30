#!/usr/bin/env python3
"""Turn the spike's raw outputs into the criteria table of docs/designs/android-phase0-spike.md.

usage: summarize.py <metrics.json> <size.csv> <libs-arm64-v8a.txt> <libs-measure-arm64.txt> <assets-dir>

Exits 1 only when the app reported ok: false. Criterion results are reported, not enforced:
emulator timings are provisional and the board decides from the report.
"""
import csv
import gzip
import json
import os
import sys

LIMIT_BYTES = 25_000_000
ASSETS = ("places.rpgeo", "roads.rpgeo", "areas.rppl")


def read_libs(path):
    rows = []
    if os.path.isfile(path):
        for line in open(path):
            parts = line.rstrip("\n").split("\t")
            if len(parts) >= 3:
                rows.append((parts[0], int(parts[1]), int(parts[2]), len(parts) > 3 and parts[3] == "ICU"))
    return rows


def bundletool_max(path, abi="arm64-v8a"):
    if not os.path.isfile(path):
        return None
    for row in csv.DictReader(open(path)):
        if row.get("ABI") == abi:
            return int(row["MAX"])
    return None


def size_result(native, icu):
    if native <= LIMIT_BYTES:
        return "PASS"
    if icu is not None and native - icu <= LIMIT_BYTES:
        return "FAIL, known mitigation (drop ICU)"
    return "FAIL"


def mb(n):
    return "n/a" if n is None else f"{n / 1_000_000:.2f} MB"


def summarize(metrics, size_csv, libs_txt, measure_txt, assets_dir):
    libs = read_libs(libs_txt)
    native = sum(r[2] for r in libs)
    icu_rows = [r for r in read_libs(measure_txt) if r[3]]
    icu = sum(r[2] for r in icu_rows) if icu_rows else None
    assets = sum(len(gzip.compress(open(os.path.join(assets_dir, a), "rb").read(), 9))
                 for a in ASSETS if os.path.isfile(os.path.join(assets_dir, a)))
    total = bundletool_max(size_csv)
    ok = bool(metrics.get("ok"))

    def v(key, unit=" ms"):
        x = metrics.get(key)
        return "n/a" if x is None else (f"{x:.0f}{unit}" if isinstance(x, (int, float)) and not isinstance(x, bool) else str(x))

    rows = [
        ("4 Native size, arm64-v8a (gzip -9, stripped)", mb(native), "≤ 25.00 MB", size_result(native, icu)),
        ("4 ICU share (dynamic measuring build)", "not found" if icu is None else mb(icu), "—", "info"),
        ("4 bundletool get-size total, arm64-v8a MAX (whole app)", mb(total), "—", "info"),
        ("4 Data files (gzip -9, excluded from the limit)", mb(assets), "—", "info"),
        ("5 Index load (cold, after library load)", v("indexLoadMs"), "≤ 500 ms on the phone", "PROVISIONAL (emulator)"),
        ("5b Library loads and all bridge calls return", "ok" if ok else metrics.get("error", "failed"), "no crash or exception", "PASS" if ok else "FAIL"),
        ("3 Brenner terrain render, slowest of 5", v("terrainMaxMs"), "≤ 2000 ms on the phone", "PROVISIONAL (emulator)"),
        ("2 App: processed trip equals committed golden", v("tripMatchesGolden", ""), "true", "PASS" if metrics.get("tripMatchesGolden") is True else "FAIL"),
        ("info Library load / process median / terrain median", f"{v('loadLibraryMs')} / {v('processMedianMs')} / {v('terrainMedianMs')}", "—", "info"),
    ]
    lines = ["## Android spike: criteria (emulator run)", "",
             f"ABI `{metrics.get('abi', '?')}`, API {metrics.get('sdkInt', '?')}, device `{metrics.get('device', '?')}`. "
             "Criteria 1 and 2 (core tests) are the `core-on-android` job's result.", "",
             "| Criterion | Value | Limit | Result |", "|---|---|---|---|"]
    lines += [f"| {a} | {b} | {c} | {d} |" for a, b, c, d in rows]
    lines += ["", "Libraries, arm64-v8a: " + ", ".join(f"`{n}` {mb(g)}" for n, _, g, _ in libs)]
    return "\n".join(lines) + "\n", ok


def main(argv):
    if len(argv) != 6:
        print(__doc__, file=sys.stderr)
        return 2
    metrics = json.load(open(argv[1])) if os.path.isfile(argv[1]) else {"ok": False, "error": "no metrics.json"}
    text, ok = summarize(metrics, *argv[2:6])
    open("spike-summary.md", "w").write(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        open(summary, "a").write(text)
    print(text)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))

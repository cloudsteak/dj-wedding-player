#!/usr/bin/env python3
"""Compare a WeddingCue grids.csv with a Rekordbox XML export.

Usage:
    python tools/compare_rekordbox.py grids.csv rekordbox.xml

Matching is by file name. The report is median and maximum beat error in
milliseconds, plus the fraction of tracks whose BPM is within 0.1.
"""

import csv
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def beats(bpm, first_ms, length_ms):
    if bpm <= 0:
        return []
    period = 60_000.0 / bpm
    out = []
    at = first_ms
    while at < length_ms and len(out) < 20_000:
        if at >= 0:
            out.append(at)
        at += period
    return out


def nearest(value, grid):
    if not grid:
        return None
    return min(abs(value - item) for item in grid)


def main():
    if len(sys.argv) != 3:
        print("usage: compare_rekordbox.py grids.csv rekordbox.xml")
        return 2
    ours = {}
    with Path(sys.argv[1]).open(newline="", encoding="utf-8") as handle:
        for row in csv.DictReader(handle):
            name = Path(row["path"]).name.lower()
            if not row["bpm"] or not row["firstBeatMs"]:
                continue
            ours[name] = (float(row["bpm"]), float(row["firstBeatMs"]))
    tree = ET.parse(sys.argv[2])
    errors = []
    bpm_ok = 0
    compared = 0
    for track in tree.iter("TRACK"):
        location = track.attrib.get("Location", "")
        name = Path(location.replace("file://localhost/", "")).name.lower()
        if name not in ours:
            continue
        tempo = track.find("TEMPO")
        if tempo is None:
            continue
        their_bpm = float(tempo.attrib["Bpm"])
        their_start = float(tempo.attrib.get("Inizio", tempo.attrib.get("inizio", "0"))) * 1000.0
        our_bpm, our_start = ours[name]
        compared += 1
        if abs(our_bpm - their_bpm) <= 0.1 or abs(our_bpm * 2 - their_bpm) <= 0.1 or abs(our_bpm / 2 - their_bpm) <= 0.1:
            bpm_ok += 1
        our_grid = beats(our_bpm, our_start, 180_000)
        for beat in beats(their_bpm, their_start, 180_000):
            error = nearest(beat, our_grid)
            if error is not None:
                errors.append(error)
    errors.sort()
    if not errors:
        print(f"compared {compared} tracks, no beat pairs")
        return 1
    mid = errors[len(errors) // 2]
    print(f"tracks {compared}")
    print(f"bpm within 0.1 (half/double allowed): {bpm_ok}/{compared}")
    print(f"beat error median {mid:.2f} ms, max {errors[-1]:.2f} ms")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

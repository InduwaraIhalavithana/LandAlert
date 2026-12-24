"""Writes the server's division shapes, api/src/main/resources/divisions.bin.gz, from the medium map of lk_admin_regions (MIT).

The 15 MB source is not in git. Download data/geo/geojson/e4_medium/dsds.geojson at commit ea5c426 from
https://github.com/nuuuwan/lk_admin_regions, then run from the project folder:
python scripts/make_shapes.py path/to/dsds.geojson

Per division: code (7 letters), polygons, rings, points, then each point as a step from the one before, in millionths of a
degree, longitude first. All numbers are 4 bytes, highest byte first. AreaFinder.java reads it.
"""
import gzip
import json
import struct
import sys
from pathlib import Path

target = Path(__file__).resolve().parent.parent / "api/src/main/resources/divisions.bin.gz"
features = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))["features"]
assert len(features) == 340


def number(*values):
    return struct.pack(f">{len(values)}i", *values)


out = bytearray(number(len(features)))
for feature in sorted(features, key=lambda f: f["properties"]["id"]):
    shape = feature["geometry"]
    polygons = [shape["coordinates"]] if shape["type"] == "Polygon" else shape["coordinates"]
    out += feature["properties"]["id"].encode("ascii") + number(len(polygons))
    for polygon in polygons:
        out += number(len(polygon))
        for ring in polygon:
            assert ring[0] == ring[-1] and len(ring) >= 4
            out += number(len(ring))
            before = (0, 0)
            for point in ring:
                now = (round(point[0] * 1e6), round(point[1] * 1e6))
                out += number(now[0] - before[0], now[1] - before[1])
                before = now
target.write_bytes(gzip.compress(bytes(out), 9, mtime=0))
print(f"{len(features)} divisions, {target.stat().st_size} bytes")

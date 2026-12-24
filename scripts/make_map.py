"""Draws web/public/map.svg, the plain outline of all divisions, from fixtures/divisions/dsds.geojson (MIT).

Decoration only: it shows no warnings and no levels. Run from the project folder: python scripts/make_map.py
"""
import json
import math
from pathlib import Path

root = Path(__file__).resolve().parent.parent
WIDTH = 400
features = json.loads((root / "fixtures/divisions/dsds.geojson").read_text(encoding="utf-8"))["features"]


def rings(geometry):
    polygons = [geometry["coordinates"]] if geometry["type"] == "Polygon" else geometry["coordinates"]
    return [ring for polygon in polygons for ring in polygon]


every = [point for f in features for ring in rings(f["geometry"]) for point in ring]
west, east = min(p[0] for p in every), max(p[0] for p in every)
south, north = min(p[1] for p in every), max(p[1] for p in every)
scale = WIDTH / (east - west)
stretch = scale / math.cos(math.radians((south + north) / 2))
height = round((north - south) * stretch)

path = []
for feature in features:
    for ring in rings(feature["geometry"]):
        points = []
        for lng, lat in (p[:2] for p in ring):
            point = (round((lng - west) * scale), round((north - lat) * stretch))
            if not points or point != points[-1]:
                points.append(point)
        # Leave out points on a straight line, then write steps, not positions: the file gets much smaller.
        kept = [b for a, b, c in zip([points[-2]] + points, points, points[1:]) if (b[0] - a[0]) * (c[1] - b[1]) != (b[1] - a[1]) * (c[0] - b[0])] if len(points) > 3 else []
        if len(kept) > 2:
            steps = "".join(f"{x - px} {y - py} " for (px, py), (x, y) in zip(kept, kept[1:])).replace(" -", "-").strip()
            path.append(f"M{kept[0][0]} {kept[0][1]}l{steps}z")
svg = (
    f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {WIDTH} {height}">'
    f'<symbol id="lk" viewBox="-2 -2 {WIDTH + 4} {height + 4}"><path d="{"".join(path)}"/></symbol></svg>\n'
)
(root / "web/public/map.svg").write_text(svg, encoding="utf-8", newline="\n")
print(f"{WIDTH} x {height}, {len(svg) // 1024} KB")

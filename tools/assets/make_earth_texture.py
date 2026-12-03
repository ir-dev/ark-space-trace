#!/usr/bin/env python3
"""Draws the stylized Earth map used by the 3D explorer (app/src/main/assets/earth/earth_day.png).

Input: ne_50m_land.geojson from Natural Earth v5.1.2 (public domain), e.g.
  curl -L -o ne_50m_land.geojson \
    https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_50m_land.geojson
  (SHA-256 e874b27a51d146452be360cafb3cc50c86001074a67d534113e6534682f9826b, retrieved 2026-12-02)

Run (needs Pillow):  python3 -I tools/assets/make_earth_texture.py <geojson> <out.png> [width]

Equirectangular: x = (lon + 180) / 360 * W, y = (90 - lat) / 180 * H. Flat friendly colours,
not a photograph: the app never presents this map as a satellite image.
"""
import json
import sys

from PIL import Image, ImageDraw

src, out = sys.argv[1], sys.argv[2]
W = int(sys.argv[3]) if len(sys.argv) > 3 else 2048
H = W // 2
SS = 2  # supersample, then downscale for smooth coasts

OCEAN = (28, 78, 140)
LAND = (96, 160, 92)
DRY = (196, 170, 110)
ICE = (236, 242, 248)

img = Image.new("RGB", (W * SS, H * SS), OCEAN)
draw = ImageDraw.Draw(img)

def xy(lon, lat):
    return ((lon + 180.0) / 360.0 * W * SS, (90.0 - lat) / 180.0 * H * SS)

def colour_for(ring):
    lats = [p[1] for p in ring]
    lons = [p[0] for p in ring]
    mid_lat = sum(lats) / len(lats)
    if min(lats) < -60 or mid_lat > 62 and min(lons) < -20 and max(lons) > -75 and mid_lat > 60:
        return ICE  # Antarctica, Greenland
    return LAND

with open(src, encoding="utf-8") as f:
    features = json.load(f)["features"]

for feat in features:
    geom = feat["geometry"]
    polys = geom["coordinates"] if geom["type"] == "MultiPolygon" else [geom["coordinates"]]
    for poly in polys:
        outer = poly[0]
        c = colour_for(outer)
        draw.polygon([xy(lon, lat) for lon, lat in outer], fill=c)
        for hole in poly[1:]:
            draw.polygon([xy(lon, lat) for lon, lat in hole], fill=OCEAN)

# Gentle desert tint band (purely decorative, labelled stylized in the app).
img = img.resize((W, H), Image.LANCZOS)
img.save(out, optimize=True)
print(f"wrote {out} {W}x{H}")

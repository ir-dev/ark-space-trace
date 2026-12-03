#!/usr/bin/env python3
"""Builds the Earth pictures of the 3D explorer (app/src/main/assets/earth/) and the two spacecraft
photographs (app/src/main/res/drawable-nodpi/photo_*.webp) from NASA imagery.

Run from the repository root (needs Pillow and cwebp):

    python3 tools/assets/make_earth_textures.py <folder with the downloads>

Downloads (all NASA, no copyright; credit lines are in docs/licences/NASA-imagery.md). Fetched
2026-12-03; the SHA-256 of each file as fetched is checked below.

  Blue Marble Next Generation, topography and bathymetry, 5400 x 2700, one per season
    https://assets.science.nasa.gov/content/dam/science/esd/eo/images/bmng/bmng-topography-bathymetry/
      january/world.topo.bathy.200401.3x5400x2700.jpg   -> bmng_01.jpg
      april/world.topo.bathy.200404.3x5400x2700.jpg     -> bmng_04.jpg
      july/world.topo.bathy.200407.3x5400x2700.jpg      -> bmng_07.jpg
      october/world.topo.bathy.200410.3x5400x2700.jpg   -> bmng_10.jpg
  Black Marble 2016 (Earth at night), 13500 x 6750
    https://assets.science.nasa.gov/content/dam/science/esd/eo/images/imagerecords/144000/144898/BlackMarble_2016_3km.jpg
                                                         -> blackmarble_2016_3km.jpg
  One real day from NASA GIBS (NOAA-20 VIIRS corrected reflectance, true colour), 2048 x 1024
    https://gibs.earthdata.nasa.gov/wms/epsg4326/best/wms.cgi?SERVICE=WMS&REQUEST=GetMap&VERSION=1.3.0
      &LAYERS=VIIRS_NOAA20_CorrectedReflectance_TrueColor&STYLES=&FORMAT=image/jpeg&WIDTH=2048&HEIGHT=1024
      &CRS=EPSG:4326&BBOX=-90,-180,90,180&TIME=2026-12-02   -> gibs_2026-12-02.jpg

  Two photographs taken by Space Shuttle crews (NASA Image and Video Library, "large" size, 1920 px)
    https://images-assets.nasa.gov/image/s132e012208/s132e012208~large.jpg   -> nasa_s132e012208.jpg
      the International Space Station seen from Atlantis, STS-132, 23 May 2010
    https://images-assets.nasa.gov/image/s125e012033/s125e012033~large.jpg   -> nasa_s125e012033.jpg
      the Hubble Space Telescope seen from Atlantis, STS-125, 19 May 2009

The Earth pictures are equirectangular: x = (lon + 180) / 360 * W, y = (90 - lat) / 180 * H, the layout the
renderer expects. Output: 2048 x 1024 WebP.
  earth_day_01/04/07/10.webp  the map for each season
  earth_night.webp            city lights, grey (brightness only)
  earth_real_sample.webp      the real day above, shown with its date when no newer picture is stored
"""
import hashlib
import os
import subprocess
import sys

from PIL import Image

Image.MAX_IMAGE_PIXELS = None
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "earth")
W, H = 2048, 1024

SHA256 = {
    "bmng_01.jpg": "1684c4f8f51970dcb4a7451302bf3be17bed657aed9fece6f80d7b191e8afa3d",
    "bmng_04.jpg": "859a6aa3055f97bd28b4190a0cf3f0e9377111cc971985fb087d6a4211d94ce3",
    "bmng_07.jpg": "4f4240673a3a1b173d61b92ca4b07bac5fd17059ea5f725ba6da5a9c5386b7ba",
    "bmng_10.jpg": "f9ad745c780281dbfdda9769f10b161aacb0a03c83888ab24d4be16575aa4a7c",
    "blackmarble_2016_3km.jpg": "230aac448ae68c358be433dd518888cccb3a85ccf66f7b44326441c324ad6725",
    "gibs_2026-12-02.jpg": "76f0726b05d9ce7365894757adb66f61d91b277f8276bb2cfbc7afb4d725b00d",
    "nasa_s132e012208.jpg": "932b5f95f1936f1b0ecbb314d840e13bc278c7f36b45f6c5881e6dda513a7709",
    "nasa_s125e012033.jpg": "a8dd777b1ede403a37cfe7d48912c433a1c17e12b74d2b8e71bef5e62bdec2c3",
}
PHOTOS = os.path.join(ROOT, "app", "src", "main", "res", "drawable-nodpi")


def load(folder, name):
    path = os.path.join(folder, name)
    with open(path, "rb") as f:
        digest = hashlib.sha256(f.read()).hexdigest()
    if digest != SHA256[name]:
        sys.exit(f"{name}: SHA-256 {digest} is not the file this script was written for")
    return Image.open(path).convert("RGB")


def webp(img, name, quality, out=OUT):
    os.makedirs(out, exist_ok=True)
    tmp = os.path.join(out, name + ".png")
    img.save(tmp)
    subprocess.run(["cwebp", "-quiet", "-q", str(quality), "-m", "6", tmp, "-o", os.path.join(out, name)], check=True)
    os.remove(tmp)


def main():
    folder = sys.argv[1]
    for month in ("01", "04", "07", "10"):
        webp(load(folder, f"bmng_{month}.jpg").resize((W, H), Image.LANCZOS), f"earth_day_{month}.webp", 84)
    night = load(folder, "blackmarble_2016_3km.jpg").resize((W, H), Image.LANCZOS).convert("L")
    # lift the faint lights a little so that small towns survive the size reduction
    night = night.point(lambda v: min(255, int(255 * (v / 255.0) ** 0.8)))
    webp(night.convert("RGB"), "earth_night.webp", 80)
    webp(load(folder, "gibs_2026-12-02.jpg"), "earth_real_sample.webp", 84)
    for source, name in (("nasa_s132e012208.jpg", "photo_iss.webp"), ("nasa_s125e012033.jpg", "photo_hubble.webp")):
        photo = load(folder, source)
        webp(photo.resize((1200, round(photo.height * 1200 / photo.width)), Image.LANCZOS), name, 80, PHOTOS)
    print("wrote", sorted(os.listdir(OUT)))


if __name__ == "__main__":
    main()

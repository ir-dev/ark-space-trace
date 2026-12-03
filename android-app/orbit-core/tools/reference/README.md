# orbit-core reference generators

These scripts produced the independent reference data that `:orbit-core`'s tests compare against
(`orbit-core/src/test/resources/reference/*.csv`, `sgp4-ver/cpp_full_precision*.csv`) and the
generated bright-star table (`BrightStarData.kt`). The app build and the tests do **not** need
them; they are kept so every fixture can be regenerated and checked. Method, versions and
measured results: `docs/science.md`, sections 4.3 and 11.

| File | What it does |
|---|---|
| `make_reference.py` | Skyfield 1.55 + python-sgp4 2.27 + JPL DE421 → satellite, Sun, Moon, star and pass fixtures |
| `make_stars.py` | Yale Bright Star Catalogue (BSC5) → `BrightStarData.kt` and `stars_catalog.csv` (standard library only) |
| `requirements.txt` | Pinned Python packages for `make_reference.py` |
| `cpp_driver/sgp4_ver_driver.cpp` | Prints the official SGP4 C++ results at 17 digits for the verification set |

The inputs are third-party files and are **not** in the repository (`.gitignore` refuses them).
Put them in this folder before running a script:

| Folder | Content | Source |
|---|---|---|
| `bsc5/bsc5.dat` | Yale BSC5, 5th rev. ed. (CDS V/50) | <http://tdc-www.harvard.edu/catalogs/bsc5.dat.gz> (gunzip); sha256 of the `.gz` in `docs/science.md` §4.3 |
| `skyfield-data/de421.bsp` | JPL DE421 (17 MB) | downloaded by Skyfield's loader on first run |
| `iers/finals2000A.all` | IERS Earth orientation (optional, 4 MB) | <https://datacenter.iers.org/> |
| `sgp4-cpp/` | Official SGP4 C++ source and verification set | <https://celestrak.org/publications/AIAA/2006-6753/> |

Run from the repository root:

```
uv venv .venv && uv pip install --python .venv -r orbit-core/tools/reference/requirements.txt
.venv/bin/python -I orbit-core/tools/reference/make_reference.py
python3 orbit-core/tools/reference/make_stars.py
clang++ -std=c++17 -O0 -ffp-contract=off -Iorbit-core/tools/reference/sgp4-cpp/SGP4/SGP4 \
    orbit-core/tools/reference/cpp_driver/sgp4_ver_driver.cpp \
    orbit-core/tools/reference/sgp4-cpp/SGP4/SGP4/SGP4.cpp -o build/sgp4_ver_driver
```

**Licence note**: the BSC5 read-me carries no licence text. The owner should confirm the 58 rows
may ship before release (`docs/science.md` §4.3).

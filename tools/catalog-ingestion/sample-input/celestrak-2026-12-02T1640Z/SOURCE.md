# Sample input: CelesTrak GP and SATCAT, retrieved 2026-12-02 16:40 UTC

Each file was downloaded exactly once (HTTP 200, gzip) with `curl --compressed`:

| File | URL |
|---|---|
| gp-<group>.csv | https://celestrak.org/NORAD/elements/gp.php?GROUP=<group>&FORMAT=csv |
| satcat-<group>.csv | https://celestrak.org/satcat/records.php?GROUP=<group>&FORMAT=csv |

Groups: stations, visual, gps-ops, weather, science, iridium-33-debris.

Origin of the data: CelesTrak (celestrak.org, T.S. Kelso), which republishes US Space Force
(18th/19th Space Defense Squadron) general-perturbations data and the satellite catalogue
obtained via Space-Track.org. Space-Track's documentation (read 2026-12-02) gives "express
blanket approval for transfer/redistribution of basic SSA data" (TLEs/OMMs, SATCAT),
"conditioned on appropriate citation". CelesTrak's pages state no separate licence. The owner
still confirms redistribution in the app and snapshot with CelesTrak (docs/release.md, owner
actions). These files build the bundled demo snapshot and the test fixtures; they are a fixed
sample, not a current catalogue.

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
"conditioned on appropriate citation". CelesTrak's pages state no separate licence.

The server's own copy. The Development environment builds its catalogue from these files
(`appsettings.Development.json`, so a local run never touches the network), and the tests read
them. They are a fixed sample, not a current catalogue. The Android project keeps an identical
copy for its ingestion job and bundled demo; `tools/compare-with-kotlin.sh` reports if the two
copies ever differ. Do not edit these files: the Kotlin equivalence tests expect these exact bytes.

# The Kotlin job's demo snapshot (test fixture)

`manifest.json` and `catalog-4348b7eb2ba5d03a.json.gz` were written by the Kotlin ingestion job (the
original this server is ported from) from `../../../../sample-input/celestrak-2026-12-02T1640Z` with:

```
build --kind demo --id demo-20261202T1640Z --generated-at 2026-12-02T16:45:00Z --retrieved-at 2026-12-02T16:40:00Z
```

They are the snapshot the Android app bundles as its demo catalogue, frozen here so that
`KotlinEquivalenceTests` can prove, without the Android project, that the C# port writes the same bytes.

Do not regenerate them with the C# CLI: that would make the test compare the port with itself. If the
Kotlin job changes, take its new output (`tools/compare-with-kotlin.sh` builds it and says whether these
files still match).

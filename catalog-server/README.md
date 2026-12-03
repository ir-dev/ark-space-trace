# Ark Space Trace catalogue server

The server behind the app's catalogue updates. On a schedule it downloads satellite orbital data from
[CelesTrak](https://celestrak.org) and builds a catalogue snapshot from it. It checks the snapshot, then serves
it at `https://<host>/catalog/`, where the app looks for updates. A small public status page at `/` shows what
is being served.

It is a C# port of the Kotlin ingestion job in `android-app/tools/catalog-ingestion` (fetcher, CSV parser,
merger, snapshot builder, validator, publisher). It writes **the same bytes** as that job: the app accepts its
snapshots unchanged, and `tools/compare-with-kotlin.sh` proves it.

```
CelesTrak ──(polite fetch, state on disk)──▶ work/raw/*.csv ──▶ build + validate ──▶ public/  ──▶ GET /catalog/…
                                                                (in memory)           payload first, then manifest
                                                                                      (atomic rename), last 3 kept
```

## Layout

```
catalog-server/
  ArkSpaceTrace.CatalogServer.sln
  src/ArkSpaceTrace.Catalog/          the port: CelestrakCsv, CatalogMerger, SnapshotJob, SnapshotValidator,
                                      SnapshotPublisher, Fetcher, kotlinx-identical JSON and JVM-identical gzip
  src/ArkSpaceTrace.Catalog.Cli/      ark-catalog: the twin of the Kotlin job's `build` command
  src/ArkSpaceTrace.CatalogServer/    ASP.NET Core MVC: background refresh, /catalog endpoints, status page
  tests/ArkSpaceTrace.Catalog.Tests/  xUnit; files only, never the network
  tools/compare-with-kotlin.sh        runs the Kotlin job and the C# CLI on the same CSVs and compares
```

## Run it locally

Needs the .NET 10 SDK.

```sh
cd catalog-server
dotnet run --project src/ArkSpaceTrace.CatalogServer --launch-profile http
# open http://localhost:5080/   and   http://localhost:5080/catalog/manifest.json
```

In Development (`appsettings.Development.json`) the source is the folder of sample CSVs in
`android-app/tools/catalog-ingestion/sample-input/`, so **nothing goes to the network**. The first snapshot is
built 2 s after start-up. The data folder is logged at start-up. Unless `Catalog:DataPath` says otherwise, it
lives in your user's local application data folder, outside the repository.

To try the live source from your machine, add `--Catalog:Source=celestrak`. Read
[CelesTrak etiquette](#celestrak-etiquette) first: downloads count against your IP address, and the fetch
state is kept in the data folder, so restarting does not download again.

```sh
dotnet build -warnaserror        # warnings are errors (Directory.Build.props)
dotnet test                      # 92 tests, no network
tools/compare-with-kotlin.sh     # Kotlin job vs C# port, byte for byte (KEEP=1 keeps the outputs)

# The CLI, with the Kotlin job's options:
dotnet run --project src/ArkSpaceTrace.Catalog.Cli -- build \
  --input ../android-app/tools/catalog-ingestion/sample-input/celestrak-2026-12-02T1640Z \
  --out /tmp/demo --kind demo --id demo-20261202T1640Z \
  --generated-at 2026-12-02T16:45:00Z --retrieved-at 2026-12-02T16:40:00Z
```

## Pointing the app at it

Put this line in `android-app/gradle.properties` (or pass it with `-P`), then build the release:

```
ark.snapshotBaseUrl=https://<host>/catalog
```

The app checks for an update once a day. It fetches `<base>/manifest.json`, then `<base>/<payload.path>`, over
HTTPS only. It installs `production` snapshots only, after checking the SHA-256 of the compressed payload.
Leave the value empty and the app runs on its bundled demo catalogue.

## Endpoints

| Method | Path | Answer |
|---|---|---|
| GET, HEAD | `/catalog/manifest.json` | `200` `application/json`, `Cache-Control: public, max-age=300`, `ETag`, `Last-Modified`, `Content-Length`. Before the first snapshot: `503`, `no-store`, `Retry-After: 600`. |
| GET, HEAD | `/catalog/catalog-<16 hex>.json.gz` | `200` `application/gzip`, `Cache-Control: public, max-age=31536000, immutable`, `ETag`, `Content-Length`, **no** `Content-Encoding`. The current payload and the previous ones kept. Any other name: `404`. |
| GET | `/healthz` | `200` `{"status":"ok","snapshot":"<id>"\|null}`, `no-store`. Healthy while the process runs, even before the first snapshot. |
| GET | `/` | Status page: the snapshot served (id, build time, counts, sources), the last refresh, the last fetch of every CelesTrak file, credits. |

Payload names carry the first 16 hex digits of their SHA-256, so a name never changes meaning and can be cached
for a year. Conditional requests (`If-None-Match`) get `304`. Nothing else is served: the data folder's
`work/` is never reachable over HTTP. Every response sends `X-Content-Type-Options: nosniff`,
`Referrer-Policy: no-referrer`, `X-Frame-Options: DENY` and
`Content-Security-Policy: default-src 'none'; style-src 'self'; img-src 'self'; …`.

## Configuration

Section `Catalog` in `appsettings.json`. On App Service, set the same keys as app settings with `__` for `:`,
for example `Catalog__RefreshIntervalMinutes=360`. None has to be set.

| Key | Default | Meaning |
|---|---|---|
| `Enabled` | `true` | Runs the background refresh. |
| `DataPath` | *(empty)* | The data folder. Empty: `/home/data/ark-space-trace-catalog` on App Service (detected by `WEBSITE_SITE_NAME`), otherwise `<local app data>/ark-space-trace-catalog`. A relative path is taken from the content root. |
| `Source` | `celestrak` | `celestrak`, or `folder`: local `gp-<group>.csv` / `satcat-<group>.csv`, never the network. |
| `SourceFolder` | *(empty)* | The folder for `Source=folder`. A new snapshot is built when a file there is newer than the one served. |
| `RefreshIntervalMinutes` | `360` | Time between runs (at least 5). Each run downloads only the files that are due (see the intervals below). |
| `StartDelaySeconds` | `20` | Wait after start-up before the first run. |
| `KeepPayloads` | `3` | Payload files kept, so a device that read the previous manifest can still download its payload. |
| `MinRecordFractionOfPrevious` | `0.5` | A snapshot with fewer records than this fraction of the previous one is refused. |
| `MaxBadRowFraction` | `0.01` | A CSV with more unreadable rows than this is refused. |
| `MinAppVersionCode` | `1` | Written into each manifest: the oldest app `versionCode` allowed to install it. |
| `CelesTrak:Groups` | *(empty: the defaults)* | CelesTrak `GROUP` names. Defaults: `active`, `visual`, `last-30-days`, `cosmos-2251-debris`, `iridium-33-debris`, `fengyun-1c-debris`. To replace the list: `Catalog__CelesTrak__Groups__0=active`, `__1=…`. Each name is used once; anything outside `[a-z0-9-]` stops the run before any request. |
| `CelesTrak:GpMinIntervalMinutes` | `120` | Minimum time between two downloads of the same GP file. |
| `CelesTrak:SatcatMinIntervalMinutes` | `720` | The same for SATCAT files. |
| `CelesTrak:UserAgent` | `ArkSpaceTrace-catalog-server/1.0` | Generic. Do not put personal details here. |
| `CelesTrak:MaxBytesPerFile` | `62914560` | Size cap per download (60 MiB). |
| `CelesTrak:StartJitterSeconds` | `60` | Random wait before a run's first request. |
| `CelesTrak:GpUrlTemplate`, `SatcatUrlTemplate` | CelesTrak `gp.php` / `satcat/records.php` with `FORMAT=csv` | `{group}` is replaced. |

## The data folder

```
<DataPath>/
  public/                         what /catalog/ serves
    manifest.json                 the current snapshot; replaced by an atomic rename
    catalog-<sha16>.json.gz       the current payload and the previous ones (KeepPayloads)
  work/                           never served
    state.json                    per file: url, lastFetchedAt, lastStatus, file; blockedUntil; needsHuman
    raw/gp-<group>.csv            the last download of each file
    raw/satcat-<group>.csv
    .lock                         held during a fetch, so two runs never overlap
```

A snapshot is built and checked in memory first (manifest rules, gzip, SHA-256, every object and source). The
publisher then writes the payload under a temporary name, flushes it, renames it and reads it back. Only then
does `manifest.json` move to the new snapshot, also by temporary file and rename. The server loads it again
from disk and checks size and SHA-256 before serving it. If any step fails, the snapshot already being
served stays, the status page says why, and the next run tries again. At start-up the server serves what
`public/` holds, after the same checks.

## What it logs and stores

For the privacy policy, exactly:

- **No request logging.** The app adds no request-logging middleware, and ASP.NET Core's own logs run at
  `Warning`, so a normal request writes nothing. No client IP address, user agent, header, cookie or query
  string is logged or stored. A request that crashes logs the exception with a connection id and a request id,
  not an address. `X-Forwarded-For` is not read.
- **Log lines** (stdout, `Information` and above): the data folder and gzip implementation at start-up;
  `Serving snapshot <id> (<records> records, <bytes> bytes)`; per CelesTrak file `fetch gp:<group> <bytes> bytes`
  or `reuse …`; the snapshot built and its counts; unreadable rows skipped, with up to three examples from the
  CSV; `published <id>` and `removed old <file>`; `Refresh <outcome>: <message>`; and as warnings or errors, a
  fetch stopped (HTTP status, URL, back-off time), a build refused, a snapshot on disk not taken. Errors come
  with the exception.
- **Stored:** only the data folder above: public orbital data and the fetch state. Nothing about anyone who
  visits.
- **The status page** sets no cookies and uses no session, antiforgery tokens, TempData or analytics. It
  loads nothing from other sites (one same-origin stylesheet; the CSP forbids the rest). The app's download
  requests get no cookie either.
- **Outbound:** only HTTPS GETs to CelesTrak, with the generic user agent above.
- **Not covered by this code:** App Service's own HTTP logs, Application Insights, Front Door or a CDN record
  client IPs if you enable them. They are off unless you turn them on. Leave them off, or name them in the
  privacy policy.

## CelesTrak etiquette

CelesTrak is a free service run by one person, and it blocks clients that misbehave. This server follows its
published usage rules, and the tests check each one:

- **One download per update.** GP data changes every 2 hours, and CelesTrak answers a repeat download within
  that window with `403`. Each GP file is fetched at most once per 120 min. SATCAT, updated by hand once or
  twice a day, is fetched at most once per 720 min. The times are kept in `work/state.json`, so a restart or a
  redeploy does not download again.
- **No overlapping groups.** `stations` is left out because `active` contains it.
- **Stop on the first non-200.** The run stops at once, with no further requests:
  - `403`: no request for 2 hours.
  - `5xx` or a network error: no request for 15 minutes.
  - Anything else (`301`, `404`, …): sets `needsHuman`, and nothing is sent until a person clears it in
    `state.json`.
- Redirects are not followed and cookies are not kept. Bodies arrive with gzip transfer encoding, under a size
  cap, and are checked to be complete.
- **A generic user agent, a random start delay, one run at a time** (lock file, plus a gate in the process).

Snapshots carry the attribution:
*“Orbital data: CelesTrak (celestrak.org), from US Space Force data published via Space-Track.org. Positions
are predictions from these data, not live tracking.”*

## Azure App Service

- **Linux, .NET 10.** Deploy the output of `dotnet publish src/ArkSpaceTrace.CatalogServer -c Release`, or
  a container image of it. No Dockerfile is kept here.
- **Always On: on.** Without it the site idles after about 20 minutes without traffic, and the background
  refresh stops with it.
- **`/home` is persistent** across restarts, deploys and scale operations. The server detects App Service and
  keeps its data in `/home/data/ark-space-trace-catalog`, so the snapshot and the CelesTrak state survive a
  restart. For a custom container, set `WEBSITES_ENABLE_APP_SERVICE_STORAGE=true`, or `/home` is not mounted.
- **One instance is enough.** Extra instances share `/home`: the lock keeps their fetches apart, and each
  instance takes the snapshot another one published at its next run.
- **HTTPS Only: on** (an App Service setting, not in the app). The app refuses `http://`.
- **Health check path:** `/healthz`.
- **Nothing in front may re-encode `/catalog/*.json.gz`.** The app checks the SHA-256 of the bytes as sent. A
  proxy or CDN must not add `Content-Encoding` to them or recompress them. App Service does not; check before
  you add Front Door or a CDN.
- App settings are optional (see [Configuration](#configuration)). The app line is then
  `ark.snapshotBaseUrl=https://<host>/catalog`.

## Differences from the Kotlin job

- **Gzip.** Byte-identical output needs classic zlib, which macOS and Linux provide as the system `libz`; the
  server binds it directly, because .NET's own compressor (zlib-ng) writes different bytes. Without it (on
  Windows, say) the server falls back to .NET's `GZipStream`. The unpacked JSON is still identical, and the
  payload is still a valid snapshot; only the compressed bytes differ, and with them the payload name and
  SHA-256. The status page and the start-up log say which one is in use.
- **Number grammar.** Hexadecimal floating-point literals (`0x1p3`), which the JVM accepts, are not. CelesTrak
  never writes them.
- **Republishing an identical payload** refreshes the file's modification time, so retention keeps it as the
  newest.
- The server writes `generatedAt` in whole seconds (the Kotlin job keeps the clock's fraction when no
  `--generated-at` is given); snapshot ids are the same `yyyyMMddTHHmmZ-production` in both.
  `StartJitterSeconds` defaults to 60 (the Kotlin job: 0).

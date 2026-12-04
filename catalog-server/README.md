# Ark Space Trace server: website and catalogue

One ASP.NET Core app, so one host, for everything the Android app links to or downloads:

- **The website** at `/`: the landing page, the privacy policy (`/privacy.html`) and the help page
  (`/support.html`), with their pictures, fonts and the introduction video. They are static files in
  `wwwroot/` (see [The website](#the-website)).
- **The catalogue** at `/catalog/`. On a schedule the server downloads satellite orbital data from
  [CelesTrak](https://celestrak.org) and builds a catalogue snapshot from it. It checks the snapshot, then
  serves it where the app looks for updates. A public status page at `/catalog` shows what is being served.

It is a C# port of the Kotlin ingestion job in the Android project (fetcher, CSV parser, merger, snapshot
builder, validator, publisher). It writes **the same bytes** as that job, so the app accepts its snapshots
unchanged. The tests prove it against a frozen copy of the Kotlin job's output.

**It stands on its own.** Everything needed to build, test, run, publish and deploy it is in this folder,
`catalog-server/`: copy it anywhere and `dotnet test` passes and `dotnet run` serves a catalogue. Nothing here
reads from the Android project. The only tool that uses the Android project is
`tools/compare-with-kotlin.sh`, an optional cross-check, and it has to be told where that project is.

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
    wwwroot/                          the website: index.html, privacy.html, support.html, assets/, video/
  sample-input/                       a fixed sample of CelesTrak CSVs (SOURCE.md): the Development source and
                                      the tests' input
  tests/ArkSpaceTrace.Catalog.Tests/  xUnit; files only, never the network
    Fixtures/kotlin-demo/             the Kotlin job's demo snapshot, frozen: what the port must match
  tools/compare-with-kotlin.sh        optional: runs the Kotlin job and the C# CLI on the same CSVs and compares
  tools/site/                         makes the website's pictures and video, and on request the Play
                                      screenshots (README there); its captures, brand/ (copies of the app's
                                      fonts and art) and youtube/ (the YouTube text and thumbnail).
                                      Not published and not served.
```

## Run it locally

Needs the .NET 10 SDK.

```sh
cd catalog-server
dotnet run --project src/ArkSpaceTrace.CatalogServer --launch-profile http
# the website: http://localhost:5080/   status: http://localhost:5080/catalog
# what the app reads: http://localhost:5080/catalog/manifest.json
```

In Development (`appsettings.Development.json`) the source is the folder of sample CSVs in
[`sample-input/`](sample-input/celestrak-2026-12-02T1640Z/SOURCE.md), so **nothing goes to the network**. The first snapshot is
built 2 s after start-up. The data folder is logged at start-up. Unless `Catalog:DataPath` says otherwise, it
lives in your user's local application data folder, outside the repository.

To try the live source from your machine, add `--Catalog:Source=celestrak`. Read
[CelesTrak etiquette](#celestrak-etiquette) first: downloads count against your IP address, and the fetch
state is kept in the data folder, so restarting does not download again.

```sh
dotnet build -warnaserror        # warnings are errors (Directory.Build.props)
dotnet test                      # 141 tests, no network, nothing outside catalog-server/

# The CLI, with the Kotlin job's options:
dotnet run --project src/ArkSpaceTrace.Catalog.Cli -- build \
  --input sample-input/celestrak-2026-12-02T1640Z \
  --out /tmp/demo --kind demo --id demo-20261202T1640Z \
  --generated-at 2026-12-02T16:45:00Z --retrieved-at 2026-12-02T16:40:00Z
```

### Checking against the Kotlin job

`dotnet test` compares the port with the Kotlin job's demo output, frozen in
`tests/ArkSpaceTrace.Catalog.Tests/Fixtures/kotlin-demo/`. When the Kotlin job itself changes, run the
cross-check, which builds and runs that job too (it needs the Android project and a JDK):

```sh
ANDROID_APP=../android-app tools/compare-with-kotlin.sh   # KEEP=1 keeps the outputs
```

It compares both tools' demo and production snapshots byte for byte. It also checks that the frozen fixture
and `sample-input/` still match the Kotlin job's output and the Android project's copy of the CSVs, and says
what to copy if they do not. Without `ANDROID_APP` it looks for `../android-app` beside this folder, and stops
with exit code 2 if there is none.

## Pointing the app at it

Put these lines in the Android project's `gradle.properties` (or pass them with `-P`), then build the release. All three
are the same host:

```
ark.snapshotBaseUrl=https://<host>/catalog
ark.privacyUrl=https://<host>/privacy.html
ark.supportUrl=https://<host>/support.html
```

The app checks for an update once a day. It fetches `<base>/manifest.json`, then `<base>/<payload.path>`, over
HTTPS only. It installs `production` snapshots only, after checking the SHA-256 of the compressed payload.
Leave the value empty and the app runs on its bundled demo catalogue.

## Endpoints

| Method | Path | Answer |
|---|---|---|
| GET, HEAD | `/catalog/manifest.json` | `200` `application/json`, `Cache-Control: public, max-age=300` (`Server:Cache:ManifestMaxAgeSeconds`), `ETag`, `Last-Modified`, `Content-Length`. Before the first snapshot: `503`, `no-store`, `Retry-After: 600` (`Server:Cache:NotReadyRetryAfterSeconds`). |
| GET, HEAD | `/catalog/catalog-<16 hex>.json.gz` | `200` `application/gzip`, `Cache-Control: public, max-age=31536000, immutable`, `ETag`, `Content-Length`, **no** `Content-Encoding`. The current payload and the previous ones kept. Any other name: `404`. |
| GET | `/healthz` (`Server:HealthCheckPath`) | `200` `{"status":"ok","snapshot":"<id>"\|null}`, `no-store`. Healthy while the process runs, even before the first snapshot. |
| GET | `/catalog` | Status page: the snapshot served (id, build time, counts, sources), the last refresh, the last fetch of every CelesTrak file, the configuration in use and any problems with it, credits. `no-store`, `noindex`. `404` with `Server:StatusPage:Enabled=false`. |
| GET, HEAD | `/`, `/index.html`, `/privacy.html`, `/support.html` | The website's pages, `text/html`, `Cache-Control: no-cache` (revalidated with `ETag` / `Last-Modified` on every visit). |
| GET, HEAD | `/assets/…`, `/video/…`, `/css/…` | The website's stylesheet, fonts, pictures and video, `Cache-Control: public, max-age=86400` (`Server:Cache:WebsiteAssetsMaxAgeSeconds`). The video answers byte ranges (`206`), which browsers need to play it. |

Payload names carry the first 16 hex digits of their SHA-256, so a name never changes meaning and can be cached
for a year. Conditional requests (`If-None-Match`) get `304`. Nothing else is served: the data folder's
`work/` is never reachable over HTTP, and neither is anything outside `wwwroot/`. Every response sends
`X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `X-Frame-Options: DENY` and
`Content-Security-Policy: default-src 'none'; style-src 'self'; img-src 'self'; font-src 'self'; media-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`
(all adjustable under `Server:Headers`).

The `/catalog` endpoints are open to anyone, on purpose: the data are public, a key built into the app could
be read out of it, and per-device checks would break the promise that every device sends the same request.
With `Server:RateLimit:Enabled`, too many requests from one address in a window get `429` with `Retry-After`.

## The website

Plain HTML and one stylesheet in `src/ArkSpaceTrace.CatalogServer/wwwroot/`, served as they are by the static
file middleware, with no build step and no Razor:

| Path | What it is |
|---|---|
| `index.html` | Landing page: what the app does, the video, families and privacy, FAQ |
| `privacy.html` | Privacy policy. Google Play needs its URL, and the app links to it from the grown-ups' area |
| `support.html` | Help and contact. The app links to it from the grown-ups' area |
| `assets/css/site.css` | The website's stylesheet, in the app's colours (`css/status.css` is the status page's) |
| `assets/fonts/` | Fredoka and Nunito, the app's fonts, as a Latin subset (SIL OFL 1.1, licences beside them) |
| `assets/img/` | Phone screenshots, the hero picture, brand art, social preview image, icons |
| `video/` | The one-minute introduction (1920 x 1080, 7 MB) and its poster; the same file goes to YouTube |

To change the words, edit the HTML. The pictures and the video are made by the scripts in
[`tools/site/`](tools/site/README.md), which write straight into `wwwroot/`. Keep the security policy in
mind: no scripts, no inline `style` attributes or `<style>` blocks, and nothing loaded from another site.
The tests fail if a page needs any of these, or if a page links to a file that is not there.

`privacy.html` and `support.html` must keep their names: the app and the Play listing link to them, and an
installed app cannot be told about a new address.

Once the host name is known:

- **Social preview.** Link previews need absolute addresses. In `index.html`, change
  `<meta property="og:image" content="assets/img/og-image.png">` to `https://<host>/assets/img/og-image.png`
  and add `<meta property="og:url" content="https://<host>/">`.
- **Google Play badge.** Once the app is live, replace the "Coming soon to Google Play" badge in `index.html`
  (and the last card of the video) with the Play link. Use Google's official badge, following its badge
  guidelines.
- **Play Console.** App content › Privacy policy → `https://<host>/privacy.html`. Store listing › Website →
  `https://<host>/`.

## Configuration

Two sections: `Catalog` (what is fetched, built and kept) and `Server` (how the site answers HTTP). No key has to
be set. Where to set them, later sources winning:

1. `appsettings.json`: the shipped defaults, every key listed. **A deploy replaces it**, so do not edit it on
   the server.
2. `appsettings.Local.json` beside the server's files: **the admin's file**. The publish output never contains
   it (the project excludes it), so a deploy leaves it alone. Only the keys you change, for example:
   ```json
   { "Catalog": { "DataPath": "C:\\Inetpub\\vhosts\\example.org\\private\\catalog" },
     "Server":  { "KeepAlive": { "Url": "https://example.org/healthz" } } }
   ```
3. Environment variables, with `__` for `:`: `Catalog__RefreshIntervalMinutes=360`. App Service app settings are
   environment variables. On IIS they can go in `web.config` (`<environmentVariables>`), but a deploy
   replaces that file too.
4. The command line: `--Catalog:Source=celestrak`.

Settings are read at start-up: restart the site (recycle the application pool) after a change. A value out of
range is not fatal. The server uses the nearest allowed value, logs a warning, and lists the problem in the
Configuration section of the status page, with the values in use and the data folder. Turn that section off
with `Server:StatusPage:ShowDiagnostics=false` once the site runs, if you would rather not show it.

### `Catalog`

| Key | Default | Meaning |
|---|---|---|
| `Enabled` | `true` | Runs the background refresh. |
| `DataPath` | *(empty)* | The data folder. A relative path is taken from the content root; `%VARIABLES%` are expanded. Used exactly as given: if it cannot be written, the status page says so (no other folder is used instead). Empty: the first place the server can write to, of App Service storage, local application data, `App_Data`, the temporary folder (see [The data folder](#the-data-folder)). |
| `Source` | `celestrak` | `celestrak`, or `folder`: local `gp-<group>.csv` / `satcat-<group>.csv`, never the network. |
| `SourceFolder` | *(empty)* | The folder for `Source=folder`. A new snapshot is built when a file there is newer than the one served. |
| `RefreshIntervalMinutes` | `360` | Time between runs (at least 5). Each run downloads only the files that are due (see the intervals below). |
| `StartDelaySeconds` | `20` | Wait after start-up before the first run. |
| `KeepPayloads` | `3` | Payload files kept, the current one included, so a device that read the previous manifest can still download its payload. Keep at least 2. |
| `MinRecordFractionOfPrevious` | `0.5` | A snapshot with fewer records than this fraction of the previous one is refused. |
| `MaxBadRowFraction` | `0.01` | A CSV with more unreadable rows than this is refused. |
| `MinAppVersionCode` | `1` | Written into each manifest: the oldest app `versionCode` allowed to install it. |
| `CelesTrak:Groups` | *(empty: the defaults)* | CelesTrak `GROUP` names. Defaults: `active`, `visual`, `last-30-days`, `cosmos-2251-debris`, `iridium-33-debris`, `fengyun-1c-debris`. To replace the list: `Catalog__CelesTrak__Groups__0=active`, `__1=…`. Each name is used once; anything outside `[a-z0-9-]` stops the run before any request. |
| `CelesTrak:GpMinIntervalMinutes` | `120` | Minimum time between two downloads of the same GP file. |
| `CelesTrak:SatcatMinIntervalMinutes` | `720` | The same for SATCAT files. |
| `CelesTrak:UserAgent` | `ArkSpaceTrace-catalog-server/1.0` | Generic. Do not put personal details here. |
| `CelesTrak:MaxBytesPerFile` | `62914560` | Size cap per download (60 MiB). |
| `CelesTrak:StartJitterSeconds` | `60` | Random wait before a run's first request. |
| `CelesTrak:TimeoutSeconds` | `180` | Time allowed for one download (10 to 1800). |
| `CelesTrak:GpUrlTemplate`, `SatcatUrlTemplate` | CelesTrak `gp.php` / `satcat/records.php` with `FORMAT=csv` | `{group}` is replaced. |

### `Server`

| Key | Default | Meaning |
|---|---|---|
| `HealthCheckPath` | `/healthz` | The health endpoint, for App Service health checks, uptime monitors and the keep-alive. Empty: none. Must start with `/` and not be under `/catalog`. |
| `Headers:ContentSecurityPolicy` | the policy above | Sent on every response; empty sends none. The website needs nothing more than the default. |
| `Headers:HstsMaxAgeSeconds` | `0` | `Strict-Transport-Security: max-age=<n>` on HTTPS answers; `0` sends none. Turn it on once HTTPS works for good (for example `31536000`); browsers then refuse plain HTTP to this host for that long. |
| `Headers:RemoveServerHeader` | `true` | Drops Kestrel's `Server: Kestrel`. IIS adds its own; see [IIS and Plesk](#iis-and-plesk). |
| `Headers:Custom:<name>` | *(none)* | Extra headers, such as `Headers:Custom:Permissions-Policy=camera=()`. An empty value removes `X-Frame-Options`, `Referrer-Policy` or `X-Content-Type-Options`. Headers the server sets per response (`Cache-Control`, `Content-*`, `ETag`, `Retry-After`, …) cannot be set here. |
| `Cache:ManifestMaxAgeSeconds` | `300` | How long devices and proxies may reuse `manifest.json` (0 to 86400). Devices ask once a day, so short is free. |
| `Cache:NotReadyRetryAfterSeconds` | `600` | `Retry-After` on the `503` before the first snapshot. |
| `Cache:WebsiteAssetsMaxAgeSeconds` | `86400` | The website's pictures, fonts, stylesheets and video. Pages are always revalidated, and payloads are always cached for a year (their names change with their content). |
| `StatusPage:Enabled` | `true` | Serves the status page at `/catalog`; off answers `404` there. The app's files are not affected. |
| `StatusPage:ShowDiagnostics` | `true` | Shows the configuration in use, the data folder and the text of errors, which can name folders on the server. Off: errors read "Details are in the server log". |
| `KeepAlive:Url` | *(empty: off)* | An address of this site the server requests on a timer, normally `https://<host>/healthz`. Keeps hosts that stop idle sites (IIS, Plesk) from stopping the background refresh. |
| `KeepAlive:IntervalMinutes` | `10` | Minutes between those requests; stay below the host's idle time-out (IIS: 20). |
| `RateLimit:Enabled` | `false` | Limits requests to `/catalog` (the app's files and the status page) per client address; over the limit, `429` with `Retry-After`. The website and the health endpoint are never limited. Leave it off behind a CDN or proxy: every request would carry the proxy's address. |
| `RateLimit:PermitLimit` | `30` | Requests per address in one window. A device makes two a day. |
| `RateLimit:WindowSeconds` | `60` | The window. |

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

With `Catalog:DataPath` empty, the server takes the first of these it can create and write a file in, and the
status page says which one it took and why it passed over the others:

1. On App Service: `/home/data/ark-space-trace-catalog` (persistent, shared by instances).
2. `<local application data>/ark-space-trace-catalog` of the account the server runs as. Under IIS without a
   loaded user profile this is the system profile, which the application pool cannot write, so it is passed over.
3. `App_Data/ark-space-trace-catalog` beside the server's files. IIS never serves `App_Data`, and the server only
   serves `wwwroot/` and `/catalog`. A deploy that deletes extra files on the server deletes this too: the next
   run then fetches again (CelesTrak's intervals restart, so the first fetch may wait for the `403` back-off).
4. The temporary folder: works, but the system may empty it, so the status page lists it as a problem.

For a lasting setup, set `Catalog:DataPath` to a folder outside the site's files that the server's account can
write to.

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
- **The website and the status page** set no cookies and use no session, antiforgery tokens, TempData or
  analytics. They load nothing from other sites (the CSP forbids it). The website has no scripts, and the
  video plays from this server, so no YouTube or other embed sees visitors. The app's download requests get
  no cookie either. This is what the privacy policy's "This website" section says; keep the two in step.
- **Rate limiting** (`Server:RateLimit`, off by default) counts requests per client address in memory. The
  address is a counter key for one window and is never written or logged.
- **Outbound:** only HTTPS GETs to CelesTrak, with the generic user agent above, and, if
  `Server:KeepAlive:Url` is set, a GET to that address of this site on a timer.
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
  a container image of it. No Dockerfile is kept here. The publish output includes `wwwroot/`, so the website
  goes with every deploy. `tools/` is not part of it.
- **One App Service for everything.** The website, the privacy policy, the help page and the catalogue all
  come from this app. Add a custom domain and App Service's free managed certificate if you want a nicer
  address than `<app>.azurewebsites.net`. Decide the address before the release build, because the app
  keeps it.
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
- App settings are optional (see [Configuration](#configuration)). The app lines are then those in
  [Pointing the app at it](#pointing-the-app-at-it).

## IIS and Plesk

The same publish output runs under IIS (Windows, including Plesk). The project's `web.config` goes with it;
`dotnet publish` fills in how IIS starts the app.

- **Data folder.** IIS application pools usually run without a loaded user profile, so the local application
  data folder is the system profile, which they cannot write. The server then falls back to `App_Data` beside
  its files (see [The data folder](#the-data-folder)). Better: create a folder outside the site's files (in
  Plesk, the domain's `private` folder), give the site's account write access, and set `Catalog:DataPath` to it
  in `appsettings.Local.json`.
- **Idle shutdown.** IIS stops a site after 20 minutes without requests, and the background refresh stops with
  it. In the application pool, set *Idle Time-out* to `0` and *Start Mode* to `AlwaysRunning` (in Plesk:
  Dedicated IIS Application Pool, if the plan offers it). Where you cannot, set `Server:KeepAlive:Url` to
  `https://<host>/healthz`; the server then requests itself every 10 minutes. An outside uptime monitor on the
  same address does the same. Each restart runs a refresh after `StartDelaySeconds`, and CelesTrak's intervals
  still hold, so restarts never cause extra downloads.
- **Settings.** Put them in `appsettings.Local.json` beside the server's files (Plesk: File Manager). A deploy
  replaces `appsettings.json` and `web.config`, not this file. Recycle the pool after a change.
- **Headers.** `web.config` removes `X-Powered-By` and Plesk's `X-Powered-By-Plesk`. IIS still sends
  `Server: Microsoft-IIS/10.0`. On IIS 10 version 1709 or later (Windows Server 2019 and later), add
  `<security><requestFiltering removeServerHeader="true" /></security>` inside `<system.webServer>`. Older IIS
  refuses the attribute with error 500.19, so it is not there by default.
- **HTTPS.** Bind a certificate (Plesk: Let's Encrypt) and redirect HTTP to HTTPS in the hosting settings. The
  app refuses `http://`.
- **Logs.** IIS keeps no console output. The status page shows the last refresh, any configuration problem and,
  with diagnostics on, the error text. For start-up failures, set `stdoutLogEnabled="true"` in `web.config`
  for a moment and read `logs\stdout_*.log`.
- **Gzip.** Windows has no system `libz`, so payloads are compressed by .NET's `GZipStream` (see below).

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

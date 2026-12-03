package ark.spacetrace.ingest

import ark.spacetrace.catalog.SnapshotKind
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.time.Instant
import kotlin.system.exitProcess

private const val USAGE = """
catalog-ingestion: builds and publishes Ark Space Trace catalogue snapshots (docs/data.md).

  run    --work DIR --out DIR [--config FILE]     fetch (policy-limited), build, validate, publish
  build  --input DIR --out DIR --kind production|demo|fixture [--id ID] [--generated-at ISO]
                                                  build from local CSVs (gp-<group>.csv, satcat-<group>.csv)
  serve  --dir DIR [--port 8080] [--host 127.0.0.1]   local static hosting for testing the app

Environment for `run`: ARK_INGEST_JITTER_SECONDS (default 0), ARK_INGEST_USER_AGENT.
Exit codes: 0 ok, 2 usage, 3 stopped querying (policy / HTTP error), 4 build refused.
"""

fun main(args: Array<String>) {
    val cmd = args.firstOrNull()
    val opts = args.drop(1).chunked(2).filter { it.size == 2 && it[0].startsWith("--") }.associate { it[0].removePrefix("--") to it[1] }
    try {
        when (cmd) {
            "run" -> run(opts)
            "build" -> build(opts)
            "serve" -> serve(opts)
            else -> { System.err.println(USAGE); exitProcess(2) }
        }
    } catch (e: StopQuerying) {
        System.err.println("STOPPED: ${e.message}")
        exitProcess(3)
    } catch (e: BuildRefused) {
        System.err.println("REFUSED: ${e.message}")
        exitProcess(4)
    } catch (e: IllegalArgumentException) {
        System.err.println("USAGE: ${e.message}\n$USAGE")
        exitProcess(2)
    }
}

private fun need(opts: Map<String, String>, key: String) = opts[key] ?: throw IllegalArgumentException("--$key is required")

private fun run(opts: Map<String, String>) {
    val work = File(need(opts, "work"))
    val out = File(need(opts, "out"))
    var config = opts["config"]?.let { IngestJson.json.decodeFromString(IngestConfig.serializer(), File(it).readText()) } ?: IngestConfig()
    System.getenv("ARK_INGEST_JITTER_SECONDS")?.toLongOrNull()?.let { config = config.copy(startJitterSeconds = it) }
    System.getenv("ARK_INGEST_USER_AGENT")?.takeIf { it.isNotBlank() }?.let { config = config.copy(userAgent = it) }
    val fetched = Fetcher(config, work, UrlHttp).fetchAll()
    if (fetched.none { it.fresh }) {
        println("nothing new since the last run; snapshot left as it is")
        return
    }
    val inputs = fetched.map { RawInput(it.kind, it.group, it.file.readText(), it.url, it.retrievedAt) }
    val (manifest, payload) = SnapshotJob(EligibilityCheck::check).build(inputs, SnapshotKind.PRODUCTION, Instant.now())
    Publisher(out).publish(manifest, payload)
}

private fun build(opts: Map<String, String>) {
    val input = File(need(opts, "input"))
    val out = File(need(opts, "out"))
    val kind = when (need(opts, "kind")) {
        "production" -> SnapshotKind.PRODUCTION
        "demo" -> SnapshotKind.DEMO
        "fixture" -> SnapshotKind.FIXTURE
        else -> throw IllegalArgumentException("--kind must be production, demo or fixture")
    }
    val files = input.listFiles { f -> f.name.matches(Regex("(gp|satcat)-[a-z0-9-]+\\.csv")) }.orEmpty().sortedBy { it.name }
    require(files.isNotEmpty()) { "no gp-<group>.csv / satcat-<group>.csv files in $input" }
    // Retrieval time of a sample: --retrieved-at, else the file's modification time.
    val retrieved = opts["retrieved-at"]?.let(Instant::parse)
    val inputs = files.map { f ->
        val (kindName, group) = f.nameWithoutExtension.split("-", limit = 2)
        val url = if (kindName == "gp") IngestConfig().gpUrlTemplate.replace("{group}", group) else IngestConfig().satcatUrlTemplate.replace("{group}", group)
        RawInput(kindName, group, f.readText(), url, retrieved ?: Instant.ofEpochMilli(f.lastModified()))
    }
    val generatedAt = opts["generated-at"]?.let(Instant::parse) ?: Instant.now()
    val (manifest, payload) = SnapshotJob(EligibilityCheck::check).build(inputs, kind, generatedAt, opts["id"])
    // Demo/fixture output replaces the folder's contents; production goes through the publisher.
    if (kind == SnapshotKind.PRODUCTION) {
        Publisher(out).publish(manifest, payload)
    } else {
        out.mkdirs()
        out.listFiles { f -> f.name == "manifest.json" || f.name.endsWith(".json.gz") }?.forEach { it.delete() }
        File(out, manifest.payload.path).writeBytes(payload)
        File(out, "manifest.json").writeBytes(ark.spacetrace.catalog.SnapshotCodec.encodeManifest(manifest))
        println("wrote ${manifest.snapshotId} (${manifest.kind}) to $out")
    }
}

/** Minimal static file server for local testing (binds to localhost by default). */
private fun serve(opts: Map<String, String>) {
    val dir = File(need(opts, "dir")).canonicalFile
    val port = opts["port"]?.toInt() ?: 8080
    val host = opts["host"] ?: "127.0.0.1"
    val server = HttpServer.create(InetSocketAddress(host, port), 0)
    server.createContext("/") { ex ->
        val name = ex.requestURI.path.trimStart('/')
        val f = File(dir, name).canonicalFile
        if (ex.requestMethod != "GET" || !f.path.startsWith(dir.path) || !f.isFile) {
            ex.sendResponseHeaders(404, -1)
        } else {
            val type = when {
                f.name.endsWith(".json") -> "application/json"
                f.name.endsWith(".gz") -> "application/gzip"
                f.name.endsWith(".html") -> "text/html; charset=utf-8"
                else -> "application/octet-stream"
            }
            ex.responseHeaders.add("Content-Type", type)
            ex.responseHeaders.add("Cache-Control", if (f.name == "manifest.json") "no-cache" else "public, max-age=31536000, immutable")
            val bytes = f.readBytes()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        ex.close()
    }
    server.start()
    println("serving $dir on http://$host:$port/ (Ctrl-C to stop). Android emulator: http://10.0.2.2:$port/ needs a debug network config; see docs/data.md.")
}

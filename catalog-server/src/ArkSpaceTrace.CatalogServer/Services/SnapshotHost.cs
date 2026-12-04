using ArkSpaceTrace.Catalog;

namespace ArkSpaceTrace.CatalogServer.Services;

/// <summary>The snapshot being served: the exact manifest bytes and the payload file they name.</summary>
public sealed record CurrentSnapshot(SnapshotManifest Manifest, byte[] ManifestBytes, string ETag, string PayloadPath, DateTimeOffset LoadedAt);

/// <summary>
/// Holds the snapshot the server hands out. A manifest is only taken after it has passed the app's own
/// manifest checks and its payload file has the size and SHA-256 the manifest names; until then the previous
/// one stays. The swap is a single reference write, so a request sees either the old pair or the new one.
/// </summary>
public sealed class SnapshotHost(CatalogPaths paths, ILogger<SnapshotHost> logger)
{
    /// <summary>The load problem before anything was ever published: says nothing about the server, so always shown.</summary>
    public const string NothingPublished = "No snapshot has been published yet.";

    private CurrentSnapshot? _current;

    public CurrentSnapshot? Current => Volatile.Read(ref _current);

    /// <summary>Why the files on disk were not taken at the last load, if they were not.</summary>
    public string? LastLoadProblem { get; private set; }

    public string PublicFolder => paths.Public;

    private string? _lastTried;

    /// <summary>
    /// Loads public/manifest.json again only if it changed since the last attempt: picks up a snapshot another
    /// instance published into the shared data folder, without logging the same bad manifest every run.
    /// </summary>
    public bool ReloadIfChanged()
    {
        byte[] bytes;
        try { bytes = File.ReadAllBytes(Path.Combine(paths.Public, SnapshotPublisher.ManifestName)); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { return false; }
        return SnapshotCodec.Sha256Hex(bytes) != _lastTried && LoadFromDisk();
    }

    /// <summary>Reads public/manifest.json, checks it and its payload, and serves it if both are good.</summary>
    public bool LoadFromDisk()
    {
        var manifestPath = Path.Combine(paths.Public, SnapshotPublisher.ManifestName);
        if (!File.Exists(manifestPath))
        {
            LastLoadProblem = NothingPublished;
            return false;
        }
        try
        {
            var bytes = File.ReadAllBytes(manifestPath);
            _lastTried = SnapshotCodec.Sha256Hex(bytes);
            var manifest = SnapshotJson.DecodeManifest(bytes);
            SnapshotValidator.CheckManifest(manifest, appVersionCode: int.MaxValue);
            if (manifest.Kind != SnapshotKind.Production)
            {
                throw new SnapshotException(SnapshotProblem.Inconsistent(
                    $"the snapshot is {SerialNames.Of(manifest.Kind)}; the app installs production snapshots only"));
            }
            var payloadPath = Path.Combine(paths.Public, manifest.Payload.Path);
            var info = new FileInfo(payloadPath);
            if (!info.Exists) throw new SnapshotException(SnapshotProblem.Inconsistent($"payload {manifest.Payload.Path} is missing"));
            if (info.Length != manifest.Payload.CompressedBytes)
            {
                throw new SnapshotException(SnapshotProblem.Inconsistent(
                    $"payload has {info.Length} bytes, manifest says {manifest.Payload.CompressedBytes}"));
            }
            string sha;
            using (var stream = File.OpenRead(payloadPath)) sha = SnapshotCodec.Sha256Hex(stream);
            if (sha != manifest.Payload.Sha256) throw new SnapshotException(SnapshotProblem.ChecksumMismatch(manifest.Payload.Sha256, sha));

            var etag = "\"" + SnapshotCodec.Sha256Hex(bytes)[..16] + "\"";
            Volatile.Write(ref _current, new CurrentSnapshot(manifest, bytes, etag, payloadPath, DateTimeOffset.UtcNow));
            LastLoadProblem = null;
            logger.LogInformation("Serving snapshot {SnapshotId} ({Records} records, {Bytes} bytes)",
                manifest.SnapshotId, manifest.Payload.RecordCount, manifest.Payload.CompressedBytes);
            return true;
        }
        catch (Exception e) when (e is SnapshotException or IOException or UnauthorizedAccessException)
        {
            LastLoadProblem = e.Message;
            logger.LogError("The snapshot on disk was not taken: {Problem}. {Keeping}", e.Message,
                Current is null ? "Nothing is served until a good one is built." : $"Still serving {Current.Manifest.SnapshotId}.");
            return false;
        }
    }
}

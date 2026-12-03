using System.Text.RegularExpressions;

namespace ArkSpaceTrace.Catalog;

/// <summary>
/// Publishes into the served folder (Publisher in Builder.kt): the payload first (immutable, content-named),
/// then the manifest through a temporary file and an atomic rename, so a reader never sees a manifest whose
/// payload is missing. The previous <c>keepPayloads</c> payloads stay, so a device that read the old
/// manifest a moment ago can still finish its download. A sudden drop in records is refused.
/// </summary>
public sealed partial class SnapshotPublisher(string webRoot, int keepPayloads = 3, Action<string>? log = null)
{
    public const string ManifestName = "manifest.json";

    [GeneratedRegex(@"^catalog-[0-9a-f]{16}\.json\.gz\z")]
    public static partial Regex PayloadName();

    private readonly Action<string> _log = log ?? (_ => { });

    public string WebRoot { get; } = webRoot;

    public void Publish(SnapshotManifest manifest, byte[] payload, double minRecordFractionOfPrevious = 0.5)
    {
        Directory.CreateDirectory(WebRoot);
        var manifestFile = Path.Combine(WebRoot, ManifestName);
        SnapshotManifest? previous = null;
        if (File.Exists(manifestFile))
        {
            try { previous = SnapshotJson.DecodeManifest(File.ReadAllBytes(manifestFile)); }
            catch (SnapshotException) { previous = null; }
        }
        if (previous is not null && previous.Kind == manifest.Kind &&
            manifest.Payload.RecordCount < previous.Payload.RecordCount * minRecordFractionOfPrevious)
        {
            throw new BuildRefusedException(
                $"new snapshot has {manifest.Payload.RecordCount} records, previous {previous.Payload.RecordCount}: " +
                "refusing to publish a sudden drop (keep last good). Check the inputs.");
        }
        var payloadFile = Path.Combine(WebRoot, manifest.Payload.Path);
        // A file of that name is reused only if it really holds these bytes (one damaged on disk is rewritten),
        // and the manifest switches only once the payload reads back exactly as the manifest describes it.
        if (!HoldsPayload(payloadFile, manifest)) WriteAtomically(payloadFile, payload);
        else File.SetLastWriteTimeUtc(payloadFile, DateTime.UtcNow);
        if (!HoldsPayload(payloadFile, manifest))
        {
            throw new IOException($"{manifest.Payload.Path} did not read back as written; the manifest was not switched.");
        }
        WriteAtomically(manifestFile, SnapshotJson.EncodeManifest(manifest));

        var old = new DirectoryInfo(WebRoot).GetFiles()
            .Where(f => PayloadName().IsMatch(f.Name))
            .OrderByDescending(f => f.LastWriteTimeUtc)
            .Skip(keepPayloads)
            .Where(f => f.Name != manifest.Payload.Path);
        foreach (var f in old)
        {
            f.Delete();
            _log($"removed old {f.Name}");
        }
        _log($"published {manifest.SnapshotId} -> {WebRoot}");
    }

    private static bool HoldsPayload(string path, SnapshotManifest manifest)
    {
        var info = new FileInfo(path);
        if (!info.Exists || info.Length != manifest.Payload.CompressedBytes) return false;
        using var stream = info.OpenRead();
        return SnapshotCodec.Sha256Hex(stream) == manifest.Payload.Sha256;
    }

    /// <summary>Write to a temporary file in the same folder, flush to disk, then rename over the target.</summary>
    public static void WriteAtomically(string path, byte[] bytes)
    {
        var dir = Path.GetDirectoryName(Path.GetFullPath(path))!;
        var tmp = Path.Combine(dir, $".{Path.GetFileName(path)}.{Guid.NewGuid():N}.tmp");
        try
        {
            using (var fs = new FileStream(tmp, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            {
                fs.Write(bytes);
                fs.Flush(flushToDisk: true);
            }
            File.Move(tmp, path, overwrite: true);
        }
        finally
        {
            if (File.Exists(tmp)) File.Delete(tmp);
        }
    }
}

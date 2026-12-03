using System.Buffers.Binary;
using System.IO.Compression;
using System.Runtime.InteropServices;

namespace ArkSpaceTrace.Catalog;

/// <summary>
/// gzip exactly as java.util.zip.GZIPOutputStream writes it, so that a payload built here has the same
/// bytes, SHA-256 and content-named file as the Kotlin job's:
/// header 1f 8b 08 00 00000000 00 ff (no name, no time, OS "unknown"), raw deflate from classic zlib at
/// level 6 with a 32 KB window and memLevel 8, then CRC-32 and the length, little-endian.
/// <para>
/// .NET's own compressor is zlib-ng, which compresses differently, so the deflate step calls the system's
/// classic zlib (libz.1.dylib on macOS, libz.so.1 on Linux). Where there is none (Windows), it falls back
/// to .NET's GZipStream: still valid gzip the app accepts, but no longer byte-identical to the Kotlin
/// job. <see cref="Implementation"/> says which one runs.
/// </para>
/// </summary>
public static unsafe class Gzip
{
    private static readonly byte[] JavaHeader = [0x1f, 0x8b, 8, 0, 0, 0, 0, 0, 0, 0xff];
    private static readonly ClassicZlib? Zlib = ClassicZlib.TryLoad();

    /// <summary>True when the system's classic zlib is used (output identical to the JVM's).</summary>
    public static bool IsJavaCompatible => Zlib is not null;

    public static string Implementation => Zlib is { } z
        ? $"classic zlib {z.Version} ({z.LibraryName}): byte-identical to the Kotlin job"
        : ".NET GZipStream (zlib-ng): valid gzip, not byte-identical to the Kotlin job";

    public static byte[] Compress(ReadOnlySpan<byte> raw)
    {
        if (Zlib is null)
        {
            using var ms = new MemoryStream(raw.Length / 4 + 64);
            using (var gz = new GZipStream(ms, CompressionLevel.Optimal, leaveOpen: true)) gz.Write(raw);
            return ms.ToArray();
        }
        var deflated = Zlib.Deflate(raw);
        var result = new byte[JavaHeader.Length + deflated.Length + 8];
        JavaHeader.CopyTo(result, 0);
        deflated.CopyTo(result.AsSpan(JavaHeader.Length));
        var trailer = result.AsSpan(JavaHeader.Length + deflated.Length);
        BinaryPrimitives.WriteUInt32LittleEndian(trailer, Zlib.Crc32(raw));
        BinaryPrimitives.WriteUInt32LittleEndian(trailer[4..], (uint)raw.Length);
        return result;
    }

    /// <summary>Unpacks gzip with a size limit, so a small "zip bomb" cannot fill the memory.</summary>
    public static byte[] Decompress(byte[] compressed, long maxUncompressed = SnapshotFormat.MaxPayloadUncompressedBytes)
    {
        try
        {
            using var gz = new GZipStream(new MemoryStream(compressed), CompressionMode.Decompress);
            using var output = new MemoryStream(compressed.Length * 6);
            var buffer = new byte[81920];
            long total = 0;
            int n;
            while ((n = gz.Read(buffer, 0, buffer.Length)) > 0)
            {
                total += n;
                if (total > maxUncompressed)
                {
                    throw new SnapshotException(SnapshotProblem.TooLarge("The uncompressed catalogue", total, maxUncompressed));
                }
                output.Write(buffer, 0, n);
            }
            return output.ToArray();
        }
        catch (InvalidDataException e)
        {
            throw new SnapshotException(SnapshotProblem.Malformed("payload is not valid gzip: " + e.Message));
        }
    }

    /// <summary>The handful of zlib functions needed, bound at run time.</summary>
    private sealed class ClassicZlib
    {
        private const int ZOk = 0;
        private readonly delegate* unmanaged<byte*, CULong*, byte*, CULong, int, int> _compress2;
        private readonly delegate* unmanaged<CULong, CULong> _compressBound;
        private readonly delegate* unmanaged<CULong, byte*, uint, CULong> _crc32;

        public string Version { get; }
        public string LibraryName { get; }

        private ClassicZlib(nint lib, string name)
        {
            LibraryName = name;
            _compress2 = (delegate* unmanaged<byte*, CULong*, byte*, CULong, int, int>)NativeLibrary.GetExport(lib, "compress2");
            _compressBound = (delegate* unmanaged<CULong, CULong>)NativeLibrary.GetExport(lib, "compressBound");
            _crc32 = (delegate* unmanaged<CULong, byte*, uint, CULong>)NativeLibrary.GetExport(lib, "crc32");
            var version = (delegate* unmanaged<byte*>)NativeLibrary.GetExport(lib, "zlibVersion");
            Version = Marshal.PtrToStringUTF8((nint)version()) ?? "?";
        }

        public static ClassicZlib? TryLoad()
        {
            if (OperatingSystem.IsWindows()) return null;
            string[] names = OperatingSystem.IsMacOS()
                ? ["/usr/lib/libz.1.dylib", "libz.1.dylib", "libz.dylib"]
                : ["libz.so.1", "libz.so"];
            foreach (var name in names)
            {
                if (!NativeLibrary.TryLoad(name, out var lib)) continue;
                try
                {
                    var z = new ClassicZlib(lib, name);
                    // zlib-ng in its compatibility mode also calls itself zlib; only the real one matches the JDK.
                    if (z.Version.Contains("zlib-ng", StringComparison.OrdinalIgnoreCase)) return null;
                    return z;
                }
                catch (EntryPointNotFoundException)
                {
                    // not a zlib we can use
                }
            }
            return null;
        }

        /// <summary>
        /// Raw deflate at level 6. compress2 writes a zlib stream (2-byte header, deflate data, Adler-32);
        /// its deflate data is the same as a raw stream with the same window, so header and trailer are cut.
        /// </summary>
        public byte[] Deflate(ReadOnlySpan<byte> raw)
        {
            var bound = (long)(ulong)_compressBound(new CULong((nuint)raw.Length)).Value;
            var dest = new byte[bound];
            var destLen = new CULong((nuint)bound);
            int rc;
            fixed (byte* src = raw)
            fixed (byte* dst = dest)
            {
                rc = _compress2(dst, &destLen, src, new CULong((nuint)raw.Length), 6);
            }
            if (rc != ZOk) throw new InvalidOperationException($"zlib compress2 failed ({rc})");
            var length = (int)(ulong)destLen.Value;
            return dest.AsSpan(2, length - 6).ToArray();
        }

        public uint Crc32(ReadOnlySpan<byte> data)
        {
            CULong crc = new(0);
            fixed (byte* p = data)
            {
                var offset = 0;
                while (offset < data.Length)
                {
                    var chunk = (uint)Math.Min(data.Length - offset, 1 << 30);
                    crc = _crc32(crc, p + offset, chunk);
                    offset += (int)chunk;
                }
            }
            return (uint)(ulong)crc.Value;
        }
    }
}

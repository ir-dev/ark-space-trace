using System.Text;
using System.Text.RegularExpressions;

namespace ArkSpaceTrace.Catalog;

public sealed record ParseResult<T>(IReadOnlyList<T> Records, IReadOnlyList<RowProblem> Problems);

public sealed record RowProblem(string Source, int Line, string Message)
{
    // Same text as the Kotlin data class's toString, so refusal messages read alike.
    public override string ToString() => $"RowProblem(source={Source}, line={Line}, message={Message})";
}

internal sealed class RowException(string message) : Exception(message);

/// <summary>
/// CelesTrak's CSV outputs (CelestrakCsv.kt). Columns are found by header name, never by position; a row
/// that cannot be read becomes a RowProblem and is never half-filled.
/// </summary>
public static partial class CelestrakCsv
{
    /// <summary>Largest catalogue number accepted: nine digits.</summary>
    public const long MaxCatalogId = 999_999_999L;

    public static readonly IReadOnlyList<string> GpRequired =
    [
        "OBJECT_NAME", "OBJECT_ID", "EPOCH", "MEAN_MOTION", "ECCENTRICITY", "INCLINATION",
        "RA_OF_ASC_NODE", "ARG_OF_PERICENTER", "MEAN_ANOMALY", "NORAD_CAT_ID", "BSTAR",
        "MEAN_MOTION_DOT", "MEAN_MOTION_DDOT",
    ];

    public static readonly IReadOnlyList<string> SatcatRequired = ["OBJECT_NAME", "OBJECT_ID", "NORAD_CAT_ID", "OBJECT_TYPE", "OPS_STATUS_CODE"];

    [GeneratedRegex(@"^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\.[0-9]{1,9})?\z", RegexOptions.CultureInvariant)]
    private static partial Regex EpochPattern();

    public static ParseResult<GpRecord> ParseGp(string text, string source)
    {
        var table = Csv.Parse(text);
        if (table.Count == 0) return new([], [new RowProblem(source, 0, "empty file")]);
        var header = table[0];
        var missing = GpRequired.Where(r => !header.Contains(r)).ToList();
        if (missing.Count > 0) return new([], [new RowProblem(source, 1, "missing columns: " + string.Join(", ", missing))]);
        var col = ColumnIndex(header);
        var records = new List<GpRecord>(table.Count);
        var problems = new List<RowProblem>();
        for (var rowIndex = 1; rowIndex < table.Count; rowIndex++)
        {
            var row = table[rowIndex];
            if (row.Count == 1 && KotlinText.IsBlank(row[0])) continue;
            string? F(string name) => Field(col, row, name);
            try
            {
                var id = ParseCatalogId(F("NORAD_CAT_ID"));
                var epoch = F("EPOCH") ?? throw new RowException("EPOCH is empty");
                if (!EpochPattern().IsMatch(epoch)) throw new RowException($"EPOCH is not ISO-8601 UTC: {epoch}");
                records.Add(new GpRecord
                {
                    CatalogId = id,
                    ObjectName = F("OBJECT_NAME"),
                    ObjectId = F("OBJECT_ID"),
                    Epoch = epoch,
                    MeanMotion = Number(F("MEAN_MOTION"), "MEAN_MOTION"),
                    Eccentricity = Number(F("ECCENTRICITY"), "ECCENTRICITY"),
                    Inclination = Number(F("INCLINATION"), "INCLINATION"),
                    RaOfAscNode = Number(F("RA_OF_ASC_NODE"), "RA_OF_ASC_NODE"),
                    ArgOfPericenter = Number(F("ARG_OF_PERICENTER"), "ARG_OF_PERICENTER"),
                    MeanAnomaly = Number(F("MEAN_ANOMALY"), "MEAN_ANOMALY"),
                    Bstar = Number(F("BSTAR"), "BSTAR"),
                    MeanMotionDot = Number(F("MEAN_MOTION_DOT"), "MEAN_MOTION_DOT"),
                    MeanMotionDdot = Number(F("MEAN_MOTION_DDOT"), "MEAN_MOTION_DDOT"),
                    // Kotlin: Long.toInt(), which keeps the low 32 bits.
                    EphemerisType = F("EPHEMERIS_TYPE") is { } et ? unchecked((int)Integer(et, "EPHEMERIS_TYPE")) : null,
                    ClassificationType = F("CLASSIFICATION_TYPE"),
                    ElementSetNo = F("ELEMENT_SET_NO") is { } esn ? Integer(esn, "ELEMENT_SET_NO") : null,
                    RevAtEpoch = F("REV_AT_EPOCH") is { } rev ? Integer(rev, "REV_AT_EPOCH") : null,
                    CenterName = F("CENTER_NAME") ?? "EARTH",
                    RefFrame = F("REF_FRAME") ?? "TEME",
                    TimeSystem = F("TIME_SYSTEM") ?? "UTC",
                    MeanElementTheory = F("MEAN_ELEMENT_THEORY") ?? "SGP4",
                });
            }
            catch (RowException e)
            {
                problems.Add(new RowProblem(source, rowIndex + 1, e.Message));
            }
        }
        return new(records, problems);
    }

    public static ParseResult<SatcatRecord> ParseSatcat(string text, string source)
    {
        var table = Csv.Parse(text);
        if (table.Count == 0) return new([], [new RowProblem(source, 0, "empty file")]);
        var header = table[0];
        var missing = SatcatRequired.Where(r => !header.Contains(r)).ToList();
        if (missing.Count > 0) return new([], [new RowProblem(source, 1, "missing columns: " + string.Join(", ", missing))]);
        var col = ColumnIndex(header);
        var records = new List<SatcatRecord>(table.Count);
        var problems = new List<RowProblem>();
        for (var rowIndex = 1; rowIndex < table.Count; rowIndex++)
        {
            var row = table[rowIndex];
            if (row.Count == 1 && KotlinText.IsBlank(row[0])) continue;
            string? F(string name) => Field(col, row, name);
            try
            {
                records.Add(new SatcatRecord
                {
                    CatalogId = ParseCatalogId(F("NORAD_CAT_ID")),
                    ObjectName = F("OBJECT_NAME"),
                    ObjectId = F("OBJECT_ID"),
                    ObjectType = F("OBJECT_TYPE"),
                    OpsStatusCode = F("OPS_STATUS_CODE"),
                    Owner = F("OWNER"),
                    LaunchDate = F("LAUNCH_DATE"),
                    LaunchSite = F("LAUNCH_SITE"),
                    DecayDate = F("DECAY_DATE"),
                    PeriodMinutes = F("PERIOD") is { } p ? Number(p, "PERIOD") : null,
                    InclinationDeg = F("INCLINATION") is { } i ? Number(i, "INCLINATION") : null,
                    ApogeeKm = F("APOGEE") is { } a ? Number(a, "APOGEE") : null,
                    PerigeeKm = F("PERIGEE") is { } pe ? Number(pe, "PERIGEE") : null,
                    RcsM2 = F("RCS") is { } r ? Number(r, "RCS") : null,
                    DataStatusCode = F("DATA_STATUS_CODE"),
                    OrbitCenter = F("ORBIT_CENTER"),
                    OrbitType = F("ORBIT_TYPE"),
                });
            }
            catch (RowException e)
            {
                problems.Add(new RowProblem(source, rowIndex + 1, e.Message));
            }
        }
        return new(records, problems);
    }

    /// <summary>Catalogue numbers as long, 1-9 ASCII digits. Never a 5-character field.</summary>
    public static long ParseCatalogId(string? text)
    {
        var t = text is null ? throw new RowException("NORAD_CAT_ID is empty") : KotlinText.Trim(text);
        if (t.Length == 0 || t.Length > 9 || !t.All(char.IsAsciiDigit)) throw new RowException($"NORAD_CAT_ID is not a 1-9 digit number: {t}");
        var id = long.Parse(t, System.Globalization.CultureInfo.InvariantCulture);
        if (id <= 0 || id > MaxCatalogId) throw new RowException($"NORAD_CAT_ID out of range: {t}");
        return id;
    }

    private static Dictionary<string, int> ColumnIndex(List<string> header)
    {
        // Kotlin's associate: a repeated header name maps to its last column.
        var col = new Dictionary<string, int>(StringComparer.Ordinal);
        for (var i = 0; i < header.Count; i++) col[header[i]] = i;
        return col;
    }

    private static string? Field(Dictionary<string, int> col, List<string> row, string name)
    {
        if (!col.TryGetValue(name, out var i) || i >= row.Count) return null;
        var t = KotlinText.Trim(row[i]);
        return t.Length == 0 ? null : t;
    }

    private static double Number(string? text, string name)
    {
        var t = text ?? throw new RowException($"{name} is empty");
        var v = KotlinText.ToDoubleOrNull(t) ?? throw new RowException($"{name} is not a number: {t}");
        if (!double.IsFinite(v)) throw new RowException($"{name} is not finite: {t}");
        return v;
    }

    private static long Integer(string text, string name) =>
        KotlinText.ToLongOrNull(text) ?? throw new RowException($"{name} is not an integer: {text}");
}

/// <summary>Minimal RFC 4180 CSV reader: quoted fields, doubled quotes, CRLF or LF (Csv in CelestrakCsv.kt).</summary>
internal static class Csv
{
    public static List<List<string>> Parse(string text)
    {
        var rows = new List<List<string>>();
        var row = new List<string>();
        var field = new StringBuilder();
        var inQuotes = false;
        var s = text.StartsWith('﻿') ? text[1..] : text;
        for (var i = 0; i < s.Length; i++)
        {
            var c = s[i];
            if (inQuotes)
            {
                if (c == '"')
                {
                    if (i + 1 < s.Length && s[i + 1] == '"') { field.Append('"'); i++; }
                    else inQuotes = false;
                }
                else field.Append(c);
            }
            else
            {
                switch (c)
                {
                    case '"': inQuotes = true; break;
                    case ',': row.Add(field.ToString()); field.Clear(); break;
                    case '\r': break;
                    case '\n': row.Add(field.ToString()); field.Clear(); rows.Add(row); row = []; break;
                    default: field.Append(c); break;
                }
            }
        }
        if (field.Length > 0 || row.Count > 0) { row.Add(field.ToString()); rows.Add(row); }
        return rows;
    }
}

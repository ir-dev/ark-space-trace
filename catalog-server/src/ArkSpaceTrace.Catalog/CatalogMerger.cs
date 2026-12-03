using System.Globalization;

namespace ArkSpaceTrace.Catalog;

/// <summary>
/// Joins GP element sets with SATCAT records into CatalogObjects (CatalogMerger.kt, same rules):
/// the catalogue number is the join key; type and status come only from SATCAT; disagreements are kept as
/// FieldConflicts; eligibility: no elements, decayed, not Earth-centred, unsupported theory, invalid
/// elements, else eligible.
/// </summary>
public sealed class CatalogMerger(
    string gpSource = CatalogMerger.SourceGp,
    string satcatSource = CatalogMerger.SourceSatcat,
    Func<GpRecord, string?>? elementCheck = null)
{
    public const string SourceGp = "celestrak-gp";
    public const string SourceSatcat = "celestrak-satcat";

    private readonly Func<GpRecord, string?> _elementCheck = elementCheck ?? (_ => null);

    public List<CatalogObject> Merge(
        IReadOnlyDictionary<long, (GpRecord Record, IReadOnlySet<string> Groups)> gp,
        IReadOnlyDictionary<long, (SatcatRecord Record, IReadOnlySet<string> Groups)> satcat,
        DateOnly snapshotDate)
    {
        var ids = new SortedSet<long>(gp.Keys.Concat(satcat.Keys));
        var result = new List<CatalogObject>(ids.Count);
        foreach (var id in ids)
        {
            var hasGp = gp.TryGetValue(id, out var g);
            var hasSat = satcat.TryGetValue(id, out var s);
            var groups = new HashSet<string>(StringComparer.Ordinal);
            if (hasGp) groups.UnionWith(g.Groups);
            if (hasSat) groups.UnionWith(s.Groups);
            result.Add(MergeOne(id, hasGp ? g.Record : null, hasSat ? s.Record : null, groups, snapshotDate));
        }
        return result;
    }

    public CatalogObject MergeOne(long id, GpRecord? gp, SatcatRecord? sat, IReadOnlySet<string> groups, DateOnly snapshotDate)
    {
        var recordSource = sat is null ? null : satcatSource;
        var overrides = new OrderedDictionary<string, string>(StringComparer.Ordinal);
        var conflicts = new List<FieldConflict>();
        var altNames = new List<string>();
        if (sat is null && gp is not null) overrides["id"] = gpSource;

        var satName = sat?.ObjectName;
        var gpName = gp?.ObjectName;
        string name;
        if (satName is not null) name = satName;
        else if (gpName is not null) { overrides["name"] = gpSource; name = gpName; }
        else { overrides["name"] = Provenance.Derived; name = $"Catalogue object {id}"; }
        if (satName is not null && gpName is not null && !string.Equals(satName, gpName, StringComparison.Ordinal))
        {
            altNames.Add(gpName);
            conflicts.Add(new FieldConflict
            {
                Field = "name",
                Values = [new SourcedValue { Source = satcatSource, Value = satName }, new SourcedValue { Source = gpSource, Value = gpName }],
            });
        }

        var intlDes = sat?.ObjectId ?? gp?.ObjectId;
        if (intlDes is not null && sat?.ObjectId is null) overrides["intlDes"] = gpSource;
        if (sat?.ObjectId is { } satId && gp?.ObjectId is { } gpId && !string.Equals(satId, gpId, StringComparison.Ordinal))
        {
            conflicts.Add(new FieldConflict
            {
                Field = "intlDes",
                Values = [new SourcedValue { Source = satcatSource, Value = satId }, new SourcedValue { Source = gpSource, Value = gpId }],
            });
        }

        var type = SerialNames.ObjectTypeFromSatcat(sat?.ObjectType);
        var status = SerialNames.OpsStatusFromSatcat(sat?.OpsStatusCode);
        var provenance = new Provenance { Record = recordSource, Elements = gp is null ? null : gpSource, Overrides = overrides };

        long? dockedTo = null;
        if (sat?.OrbitCenter is { Length: > 0 } centre && centre.All(char.IsAsciiDigit)
            && long.TryParse(centre, NumberStyles.None, CultureInfo.InvariantCulture, out var docked))
        {
            dockedTo = docked;
        }
        var decayed = status == OpsStatus.Decayed ||
            (sat?.DecayDate is { } decay
             && DateOnly.TryParseExact(decay, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var decayDate)
             && decayDate <= snapshotDate);
        var earthCentred = sat?.OrbitCenter is null || sat.OrbitCenter == "EA" || dockedTo is not null;

        Eligibility eligibility;
        if (gp is null) eligibility = decayed ? Eligibility.Decayed : Eligibility.NoElements;
        else if (decayed) eligibility = Eligibility.Decayed;
        else if (!earthCentred) eligibility = Eligibility.NotEarthOrbit;
        else if (gp.MeanElementTheory != "SGP4" || gp.RefFrame != "TEME" || gp.TimeSystem != "UTC" || gp.CenterName != "EARTH"
                 || (gp.EphemerisType is { } et && et != 0)) eligibility = Eligibility.UnsupportedTheory;
        else if (_elementCheck(gp) is not null) eligibility = Eligibility.InvalidElements;
        else eligibility = Eligibility.Eligible;

        return new CatalogObject
        {
            Id = id,
            Name = name,
            AltNames = altNames,
            IntlDes = intlDes,
            Type = type,
            ProviderType = sat?.ObjectType,
            OpsStatus = status,
            ProviderOpsStatus = sat?.OpsStatusCode,
            Owner = sat?.Owner,
            LaunchDate = sat?.LaunchDate,
            LaunchSite = sat?.LaunchSite,
            DecayDate = sat?.DecayDate,
            RcsM2 = sat?.RcsM2,
            OrbitCenter = sat?.OrbitCenter,
            OrbitType = sat?.OrbitType,
            DataStatus = sat?.DataStatusCode,
            DockedTo = dockedTo,
            Groups = groups.Order(StringComparer.Ordinal).ToList(),
            Elements = gp,
            Eligibility = eligibility,
            Provenance = provenance,
            Conflicts = conflicts,
        };
    }
}

/// <summary>
/// Decides whether an element set may be published as propagation-eligible (EligibilityCheck.kt in the
/// Kotlin job: interim field checks). Returns null when it may, or the reason it may not.
/// </summary>
public static class EligibilityCheck
{
    public static string? Check(GpRecord r)
    {
        if (!(r.Eccentricity >= 0.0 && r.Eccentricity < 1.0)) return $"eccentricity {JavaFormat.Double(r.Eccentricity)} outside [0,1)";
        if (!(r.MeanMotion > 0.0)) return $"mean motion {JavaFormat.Double(r.MeanMotion)} not positive";
        return null;
    }
}

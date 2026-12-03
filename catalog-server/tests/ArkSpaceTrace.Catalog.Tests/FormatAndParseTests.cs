using System.Text;
using ArkSpaceTrace.Catalog;

namespace ArkSpaceTrace.Catalog.Tests;

public sealed class JavaFormatTests
{
    [Theory]
    // Expected strings are what java.lang.Double.toString (JDK 21) prints.
    [InlineData(14.12972074, "14.12972074")]
    [InlineData(999.0, "999.0")]
    [InlineData(0.0, "0.0")]
    [InlineData(-0.0, "-0.0")]
    [InlineData(7.0235387E-5, "7.0235387E-5")]
    [InlineData(7.02E-6, "7.02E-6")]
    [InlineData(0.001, "0.001")]
    [InlineData(9.9E-4, "9.9E-4")]
    [InlineData(1e7, "1.0E7")]
    [InlineData(9999999.0, "9999999.0")]
    [InlineData(123456789.0, "1.23456789E8")]
    [InlineData(-1.5, "-1.5")]
    [InlineData(0.1, "0.1")]
    [InlineData(100.0, "100.0")]
    [InlineData(1.0E-10, "1.0E-10")]
    [InlineData(6.388, "6.388")]
    [InlineData(2e23, "2.0E23")]
    public void Doubles_are_written_as_the_JVM_writes_them(double value, string expected) =>
        Assert.Equal(expected, JavaFormat.Double(value));

    [Theory]
    [InlineData("2026-12-02T16:45:00Z", "2026-12-02T16:45:00Z")]
    [InlineData("2026-12-02T16:45:00.120Z", "2026-12-02T16:45:00.120Z")]
    [InlineData("2026-12-02T16:45:00.000120Z", "2026-12-02T16:45:00.000120Z")]
    [InlineData("2026-12-02T17:45:00+01:00", "2026-12-02T16:45:00Z")]
    public void Instants_are_written_as_Instant_toString(string input, string expected) =>
        Assert.Equal(expected, JavaFormat.Instant(Repo.Instant(input)));

    [Theory]
    [InlineData("2026-12-02 16:45:00Z")]
    [InlineData("2026-12-02T16:45:00")]
    [InlineData("yesterday")]
    public void Not_an_instant(string input) => Assert.False(JavaFormat.TryParseInstant(input, out _));

    [Fact]
    public void Pretty_and_compact_layout_match_kotlinx()
    {
        var pretty = new KotlinJson(pretty: true).BeginObject().Prop("a", 1L).StringArray("empty", []).StringArray("list", ["x", "y"])
            .Name("o").BeginObject().EndObject().EndObject().ToString();
        Assert.Equal("{\n    \"a\": 1,\n    \"empty\": [],\n    \"list\": [\n        \"x\",\n        \"y\"\n    ],\n    \"o\": {}\n}", pretty);
        var compact = new KotlinJson(pretty: false).BeginObject().Prop("a", 1.5).StringArray("l", ["x"]).EndObject().ToString();
        Assert.Equal("{\"a\":1.5,\"l\":[\"x\"]}", compact);
    }

    [Fact]
    public void Strings_escape_only_what_kotlinx_escapes()
    {
        var s = new KotlinJson(false).String("q\"b\\t\tn\nc\u0001é/\u2028").ToString();
        Assert.Equal("\"q\\\"b\\\\t\\tn\\nc\\u0001é/\u2028\"", s);
    }
}

public sealed class CelestrakCsvTests
{
    private const string GpHeader = "OBJECT_NAME,OBJECT_ID,EPOCH,MEAN_MOTION,ECCENTRICITY,INCLINATION,RA_OF_ASC_NODE,ARG_OF_PERICENTER,MEAN_ANOMALY,EPHEMERIS_TYPE,CLASSIFICATION_TYPE,NORAD_CAT_ID,ELEMENT_SET_NO,REV_AT_EPOCH,BSTAR,MEAN_MOTION_DOT,MEAN_MOTION_DDOT";

    [Fact]
    public void Gp_rows_parse_with_quotes_bom_and_crlf()
    {
        var text = "\uFEFF" + GpHeader + "\r\n\"ISS (ZARYA)\",1998-067A,2026-12-02T12:00:00.000000,15.5,.0004,51.64,10,20,30,0,U,25544,999,12345,.00012,1.2e-5,0\r\n\r\n";
        var r = CelestrakCsv.ParseGp(text, "gp-test");
        Assert.Empty(r.Problems);
        var g = Assert.Single(r.Records);
        Assert.Equal(25544, g.CatalogId);
        Assert.Equal("ISS (ZARYA)", g.ObjectName);
        Assert.Equal(0.0004, g.Eccentricity);
        Assert.Equal(1.2e-5, g.MeanMotionDot);
        Assert.Equal(0, g.EphemerisType);
        Assert.Equal("SGP4", g.MeanElementTheory);
    }

    [Fact]
    public void Columns_are_found_by_name_and_missing_ones_are_reported()
    {
        var reordered = "NORAD_CAT_ID,OBJECT_NAME,OBJECT_ID,EPOCH,MEAN_MOTION,ECCENTRICITY,INCLINATION,RA_OF_ASC_NODE,ARG_OF_PERICENTER,MEAN_ANOMALY,BSTAR,MEAN_MOTION_DOT,MEAN_MOTION_DDOT\n" +
                        "5,X,1958-002B,2026-12-02T12:00:00,10,0.1,34,1,2,3,0,0,0\n";
        Assert.Equal(5, Assert.Single(CelestrakCsv.ParseGp(reordered, "gp").Records).CatalogId);
        var missing = CelestrakCsv.ParseGp("OBJECT_NAME,NORAD_CAT_ID\nX,5\n", "gp");
        Assert.Empty(missing.Records);
        Assert.StartsWith("missing columns: OBJECT_ID, EPOCH", Assert.Single(missing.Problems).Message);
    }

    [Theory]
    [InlineData("0", "NORAD_CAT_ID out of range: 0")]
    [InlineData("1234567890", "NORAD_CAT_ID is not a 1-9 digit number: 1234567890")]
    [InlineData("12a", "NORAD_CAT_ID is not a 1-9 digit number: 12a")]
    public void Bad_catalogue_numbers_become_row_problems(string id, string message)
    {
        var text = GpHeader + $"\nX,1958-002B,2026-12-02T12:00:00,10,0.1,34,1,2,3,0,U,{id},1,1,0,0,0\n";
        var r = CelestrakCsv.ParseGp(text, "gp-x");
        Assert.Empty(r.Records);
        Assert.Equal(new RowProblem("gp-x", 2, message), Assert.Single(r.Problems));
    }

    [Fact]
    public void Epoch_must_be_iso_utc_and_numbers_finite()
    {
        var text = GpHeader + "\nX,A,2026-12-02 12:00:00,10,0.1,34,1,2,3,0,U,5,1,1,0,0,0\nY,B,2026-12-02T12:00:00,NaN,0.1,34,1,2,3,0,U,6,1,1,0,0,0\n";
        var r = CelestrakCsv.ParseGp(text, "gp");
        Assert.Equal(["EPOCH is not ISO-8601 UTC: 2026-12-02 12:00:00", "MEAN_MOTION is not finite: NaN"], r.Problems.Select(p => p.Message));
    }

    [Fact]
    public void Satcat_empty_means_no_data()
    {
        var text = "OBJECT_NAME,OBJECT_ID,NORAD_CAT_ID,OBJECT_TYPE,OPS_STATUS_CODE,OWNER,RCS,DECAY_DATE,ORBIT_CENTER\nVANGUARD 1,1958-002B,5,PAY,,US,,,EA\n";
        var s = Assert.Single(CelestrakCsv.ParseSatcat(text, "satcat").Records);
        Assert.Null(s.OpsStatusCode);
        Assert.Null(s.RcsM2);
        Assert.Equal("EA", s.OrbitCenter);
    }

    [Theory]
    [InlineData("1.5", 1.5)]
    [InlineData(".5", 0.5)]
    [InlineData("5.", 5.0)]
    [InlineData("+2e3", 2000.0)]
    [InlineData("1.5d", 1.5)]
    [InlineData(" 7 ", 7.0)]
    public void Numbers_follow_the_JVM_grammar(string text, double expected) => Assert.Equal(expected, KotlinText.ToDoubleOrNull(text));

    [Theory]
    [InlineData("")]
    [InlineData(".")]
    [InlineData("1,5")]
    [InlineData("abc")]
    [InlineData("1e")]
    public void Not_numbers(string text) => Assert.Null(KotlinText.ToDoubleOrNull(text));

    [Fact]
    public void Kotlin_trim_includes_no_break_space_and_unit_separators() =>
        Assert.Equal("X", KotlinText.Trim(" \u001F X  "));
}

public sealed class CatalogMergerTests
{
    private static readonly DateOnly Day = new(2026, 12, 2);

    private static GpRecord Gp(long id, string? name = "GP NAME", string? intl = "2000-001A", double ecc = 0.001, int? eph = 0, string theory = "SGP4") => new()
    {
        CatalogId = id, ObjectName = name, ObjectId = intl, Epoch = "2026-12-01T00:00:00.000000", MeanMotion = 15, Eccentricity = ecc,
        Inclination = 51, RaOfAscNode = 1, ArgOfPericenter = 2, MeanAnomaly = 3, Bstar = 0, MeanMotionDot = 0, MeanMotionDdot = 0,
        EphemerisType = eph, MeanElementTheory = theory,
    };

    private static SatcatRecord Sat(long id, string? name = "SAT NAME", string? intl = "2000-001A", string? type = "PAY", string? status = "+",
        string? decay = null, string? centre = "EA") => new()
    {
        CatalogId = id, ObjectName = name, ObjectId = intl, ObjectType = type, OpsStatusCode = status, DecayDate = decay, OrbitCenter = centre,
    };

    private static readonly IReadOnlySet<string> G = new HashSet<string> { "visual", "active" };

    private static CatalogObject One(GpRecord? gp, SatcatRecord? sat) =>
        new CatalogMerger(elementCheck: EligibilityCheck.Check).MergeOne(gp?.CatalogId ?? sat!.CatalogId, gp, sat, G, Day);

    [Fact]
    public void Satcat_name_wins_and_the_gp_name_is_kept_as_a_conflict()
    {
        var o = One(Gp(1), Sat(1));
        Assert.Equal("SAT NAME", o.Name);
        Assert.Equal(["GP NAME"], o.AltNames);
        var c = Assert.Single(o.Conflicts);
        Assert.Equal("name", c.Field);
        Assert.Equal(["celestrak-satcat", "celestrak-gp"], c.Values.Select(v => v.Source));
        Assert.Equal(["active", "visual"], o.Groups);
        Assert.Equal(Eligibility.Eligible, o.Eligibility);
        Assert.True(o.Provenance.Overrides.Count == 0);
    }

    [Fact]
    public void Without_satcat_type_and_status_are_not_provided_and_overrides_keep_their_order()
    {
        var o = One(Gp(2), null);
        Assert.Equal(ObjectType.NotProvided, o.Type);
        Assert.Equal(OpsStatus.NotProvided, o.OpsStatus);
        Assert.Equal(["id", "name", "intlDes"], o.Provenance.Overrides.Keys);
        Assert.All(o.Provenance.Overrides.Values, v => Assert.Equal("celestrak-gp", v));
    }

    [Fact]
    public void A_nameless_object_gets_a_derived_name() =>
        Assert.Equal(("Catalogue object 3", "derived"), (One(Gp(3, name: null), null).Name, One(Gp(3, name: null), null).Provenance.SourceOf("name")));

    [Theory]
    [InlineData("D", null, "EA", Eligibility.Decayed)]
    [InlineData("+", "2026-12-02", "EA", Eligibility.Decayed)]
    [InlineData("+", "2026-12-03", "EA", Eligibility.Eligible)]
    [InlineData("+", null, "MO", Eligibility.NotEarthOrbit)]
    [InlineData("+", null, "25544", Eligibility.Eligible)]
    public void Eligibility_follows_status_decay_and_orbit_centre(string status, string? decay, string centre, Eligibility expected) =>
        Assert.Equal(expected, One(Gp(4), Sat(4, status: status, decay: decay, centre: centre)).Eligibility);

    [Fact]
    public void Docked_objects_record_what_they_are_docked_to() => Assert.Equal(25544, One(Gp(5), Sat(5, centre: "25544")).DockedTo);

    [Fact]
    public void Unsupported_theory_and_invalid_elements_are_not_eligible()
    {
        Assert.Equal(Eligibility.UnsupportedTheory, One(Gp(6, eph: 2), Sat(6)).Eligibility);
        Assert.Equal(Eligibility.UnsupportedTheory, One(Gp(6, theory: "SGP8"), Sat(6)).Eligibility);
        Assert.Equal(Eligibility.InvalidElements, One(Gp(6, ecc: 1.2), Sat(6)).Eligibility);
        Assert.Equal(Eligibility.NoElements, One(null, Sat(6)).Eligibility);
    }
}

public sealed class BuilderAndValidatorTests
{
    private static (SnapshotManifest Manifest, byte[] Payload) Build(string? id = null) =>
        new SnapshotJob(EligibilityCheck.Check).Build(Repo.SampleInputs(Repo.Instant("2026-12-02T16:40:00Z")),
            SnapshotKind.Production, Repo.Instant("2026-12-03T10:00:00Z"), id);

    [Fact]
    public void The_same_input_gives_the_same_bytes()
    {
        var a = Build();
        var b = Build();
        Assert.Equal(a.Payload, b.Payload);
        Assert.Equal(SnapshotJson.EncodeManifest(a.Manifest), SnapshotJson.EncodeManifest(b.Manifest));
        Assert.Equal("20261203T1000Z-production", a.Manifest.SnapshotId);
        Assert.Equal($"catalog-{a.Manifest.Payload.Sha256[..16]}.json.gz", a.Manifest.Payload.Path);
        Assert.Equal(a.Payload.LongLength, a.Manifest.Payload.CompressedBytes);
    }

    [Fact]
    public void Counts_and_sources_describe_the_payload()
    {
        var (m, payload) = Build();
        var p = SnapshotValidator.CheckPayload(m, payload);
        Assert.Equal(p.Objects.Count, m.Counts.Total);
        Assert.Equal(["celestrak-gp", "celestrak-satcat"], m.Sources.Select(s => s.Id));
        Assert.Equal("2026-12-02T16:40:00Z", m.Sources[0].RetrievedAt);
        Assert.Equal(m.Counts.Payloads + m.Counts.RocketBodies + m.Counts.Debris + m.Counts.UnknownType, m.Counts.Total);
    }

    [Fact]
    public void A_damaged_or_shortened_payload_is_refused()
    {
        var (m, payload) = Build();
        var damaged = (byte[])payload.Clone();
        damaged[^20] ^= 0xff;
        Assert.Contains("Checksum mismatch", Assert.Throws<SnapshotException>(() => SnapshotValidator.CheckPayload(m, damaged)).Message);
        Assert.Contains("incomplete download", Assert.Throws<SnapshotException>(() => SnapshotValidator.CheckPayload(m, payload[..^1])).Message);
    }

    [Fact]
    public void Manifest_checks_match_the_app()
    {
        var (m, _) = Build();
        Assert.Contains("needs a newer app", Assert.Throws<SnapshotException>(() =>
            SnapshotValidator.CheckManifest(Copy(m, minApp: 99), appVersionCode: 1)).Message);
        Assert.Contains("not a plain file name", Assert.Throws<SnapshotException>(() =>
            SnapshotValidator.CheckManifest(Copy(m, path: "../x.json.gz"), int.MaxValue)).Message);
        Assert.Contains("Not an Ark Space Trace snapshot", Assert.Throws<SnapshotException>(() =>
            SnapshotValidator.CheckManifest(Copy(m, format: "other"), int.MaxValue)).Message);
    }

    [Fact]
    public void Content_checks_catch_duplicates_and_unknown_sources()
    {
        var (m, payload) = Build();
        var p = SnapshotCodec.DecodePayload(payload);
        var dup = new CatalogPayload { SnapshotId = p.SnapshotId, Objects = [.. p.Objects.Take(1), .. p.Objects.Take(1), .. p.Objects.Skip(2)] };
        Assert.Contains("appears twice", Assert.Throws<SnapshotException>(() => SnapshotValidator.CheckPayloadContent(m, dup)).Message);
        var first = p.Objects[0];
        var stranger = new CatalogObject
        {
            Id = first.Id, Name = first.Name, Type = first.Type, OpsStatus = first.OpsStatus, Eligibility = first.Eligibility,
            Elements = first.Elements, Provenance = new Provenance { Record = "somewhere", Elements = first.Provenance.Elements },
        };
        var unknown = new CatalogPayload { SnapshotId = p.SnapshotId, Objects = [stranger, .. p.Objects.Skip(1)] };
        Assert.Contains("unknown source 'somewhere'", Assert.Throws<SnapshotException>(() => SnapshotValidator.CheckPayloadContent(m, unknown)).Message);
    }

    [Fact]
    public void A_file_with_too_many_bad_rows_is_refused()
    {
        var inputs = Repo.SampleInputs(Repo.Instant("2026-12-02T16:40:00Z"));
        var gp = inputs.First(i => i.Kind == "gp");
        var broken = gp with { Text = gp.Text.Replace("T", "_") };
        inputs[inputs.IndexOf(gp)] = broken;
        var e = Assert.Throws<BuildRefusedException>(() =>
            new SnapshotJob(EligibilityCheck.Check).Build(inputs, SnapshotKind.Production, DateTimeOffset.UtcNow));
        Assert.Contains("no readable rows", e.Message);
    }

    [Fact]
    public void Gzip_round_trips_and_has_the_JVM_header()
    {
        var data = Encoding.UTF8.GetBytes(string.Concat(Enumerable.Repeat("satellite ", 5000)));
        var gz = Gzip.Compress(data);
        Assert.Equal(data, Gzip.Decompress(gz));
        if (Gzip.IsJavaCompatible) Assert.Equal(new byte[] { 0x1f, 0x8b, 8, 0, 0, 0, 0, 0, 0, 0xff }, gz[..10]);
        Assert.Throws<SnapshotException>(() => Gzip.Decompress(gz, maxUncompressed: 100));
    }

    private static SnapshotManifest Copy(SnapshotManifest m, int? minApp = null, string? path = null, string? format = null) => new()
    {
        Format = format ?? m.Format, SchemaVersion = m.SchemaVersion, SnapshotId = m.SnapshotId, Kind = m.Kind, GeneratedAt = m.GeneratedAt,
        MinAppVersionCode = minApp ?? m.MinAppVersionCode, Sources = m.Sources, Attribution = m.Attribution, Counts = m.Counts,
        Payload = new PayloadFile
        {
            Path = path ?? m.Payload.Path, Sha256 = m.Payload.Sha256, CompressedBytes = m.Payload.CompressedBytes,
            UncompressedBytes = m.Payload.UncompressedBytes, RecordCount = m.Payload.RecordCount, ContentSha256 = m.Payload.ContentSha256,
        },
    };
}

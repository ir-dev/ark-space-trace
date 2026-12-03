using System.Globalization;
using System.Text;

namespace ArkSpaceTrace.Catalog;

/// <summary>
/// A JSON writer that produces exactly what kotlinx.serialization's Json writes, so that a snapshot built
/// here has the same bytes (and checksums) as one built by the Kotlin job:
/// <list type="bullet">
/// <item>compact: no whitespace at all; pretty: a newline and four spaces per level, "key": value, and
/// empty arrays/objects as [] / {};</item>
/// <item>strings: only '"', '\\' and characters below U+0020 are escaped (\b \t \n \f \r, else \u00xx in
/// lower-case hex); everything else, non-ASCII included, is written as it is;</item>
/// <item>numbers: integers in decimal, doubles as java.lang.Double.toString writes them (JavaFormat).</item>
/// </list>
/// The caller decides which properties to write, following kotlinx's explicitNulls / encodeDefaults rules.
/// </summary>
public sealed class KotlinJson
{
    private readonly StringBuilder _sb = new(1024);
    private readonly bool _pretty;
    private readonly Stack<int> _counts = new();
    private bool _afterName;

    public KotlinJson(bool pretty) => _pretty = pretty;

    public byte[] ToUtf8() => Encoding.UTF8.GetBytes(_sb.ToString());

    public override string ToString() => _sb.ToString();

    public KotlinJson BeginObject() { BeforeValue(); _sb.Append('{'); _counts.Push(0); return this; }

    public KotlinJson EndObject() { EndStructure(); _sb.Append('}'); return this; }

    public KotlinJson BeginArray() { BeforeValue(); _sb.Append('['); _counts.Push(0); return this; }

    public KotlinJson EndArray() { EndStructure(); _sb.Append(']'); return this; }

    public KotlinJson Name(string name)
    {
        NextElement();
        WriteQuoted(name);
        _sb.Append(':');
        if (_pretty) _sb.Append(' ');
        _afterName = true;
        return this;
    }

    public KotlinJson String(string value) { BeforeValue(); WriteQuoted(value); return this; }

    public KotlinJson Number(long value) { BeforeValue(); _sb.Append(value.ToString(CultureInfo.InvariantCulture)); return this; }

    public KotlinJson Number(double value) { BeforeValue(); _sb.Append(JavaFormat.Double(value)); return this; }

    // Convenience: a named property.
    public KotlinJson Prop(string name, string value) => Name(name).String(value);
    public KotlinJson Prop(string name, long value) => Name(name).Number(value);
    public KotlinJson Prop(string name, double value) => Name(name).Number(value);

    /// <summary>Writes the property only when the value is not null (explicitNulls = false).</summary>
    public KotlinJson PropIfNotNull(string name, string? value) => value is null ? this : Prop(name, value);
    public KotlinJson PropIfNotNull(string name, long? value) => value is null ? this : Prop(name, value.Value);
    public KotlinJson PropIfNotNull(string name, double? value) => value is null ? this : Prop(name, value.Value);

    public KotlinJson StringArray(string name, IEnumerable<string> values)
    {
        Name(name).BeginArray();
        foreach (var v in values) String(v);
        return EndArray();
    }

    private void BeforeValue()
    {
        if (_afterName) { _afterName = false; return; }
        if (_counts.Count > 0) NextElement();
    }

    private void NextElement()
    {
        var count = _counts.Pop();
        if (count > 0) _sb.Append(',');
        _counts.Push(count + 1);
        if (_pretty) NewLine(_counts.Count);
    }

    private void EndStructure()
    {
        var count = _counts.Pop();
        if (_pretty && count > 0) NewLine(_counts.Count);
    }

    private void NewLine(int level) => _sb.Append('\n').Append(' ', 4 * level);

    private void WriteQuoted(string value)
    {
        _sb.Append('"');
        var start = 0;
        for (var i = 0; i < value.Length; i++)
        {
            var c = value[i];
            if (c >= 0x20 && c != '"' && c != '\\') continue;
            _sb.Append(value, start, i - start);
            _sb.Append(c switch
            {
                '"' => "\\\"",
                '\\' => "\\\\",
                '\t' => "\\t",
                '\b' => "\\b",
                '\n' => "\\n",
                '\r' => "\\r",
                '\f' => "\\f",
                _ => "\\u" + ((int)c).ToString("x4", CultureInfo.InvariantCulture),
            });
            start = i + 1;
        }
        _sb.Append(value, start, value.Length - start).Append('"');
    }
}

/// <summary>Number and time formats exactly as the JVM writes them.</summary>
public static partial class JavaFormat
{
    /// <summary>
    /// java.lang.Double.toString (JDK 19+): the shortest decimal that rounds to the value; plain notation
    /// with at least one fractional digit for 10^-3 &lt;= |x| &lt; 10^7 ("14.12972074", "999.0"), otherwise
    /// computerized scientific notation ("7.0235387E-5", "1.0E7"). .NET's "R" gives the same shortest
    /// digits; only the layout differs.
    /// </summary>
    public static string Double(double value)
    {
        if (double.IsNaN(value)) return "NaN";
        if (double.IsPositiveInfinity(value)) return "Infinity";
        if (double.IsNegativeInfinity(value)) return "-Infinity";
        if (value == 0) return double.IsNegative(value) ? "-0.0" : "0.0";

        var r = value.ToString("R", CultureInfo.InvariantCulture);
        var negative = r.StartsWith('-');
        if (negative) r = r[1..];
        var exponent = 0;
        var e = r.IndexOfAny(['E', 'e']);
        if (e >= 0)
        {
            exponent = int.Parse(r[(e + 1)..], NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture);
            r = r[..e];
        }
        var dot = r.IndexOf('.');
        var intPart = dot >= 0 ? r[..dot] : r;
        var fracPart = dot >= 0 ? r[(dot + 1)..] : "";
        var digits = intPart + fracPart;
        // value = 0.<digits> x 10^point
        var point = intPart.Length + exponent;
        var lead = 0;
        while (lead < digits.Length - 1 && digits[lead] == '0') lead++;
        digits = digits[lead..];
        point -= lead;
        digits = digits.TrimEnd('0');
        if (digits.Length == 0) digits = "0";

        var sb = new StringBuilder(32);
        if (negative) sb.Append('-');
        var magnitude = Math.Abs(value);
        if (magnitude >= 1e-3 && magnitude < 1e7)
        {
            if (point <= 0) sb.Append("0.").Append('0', -point).Append(digits);
            else if (point >= digits.Length) sb.Append(digits).Append('0', point - digits.Length).Append(".0");
            else sb.Append(digits, 0, point).Append('.').Append(digits, point, digits.Length - point);
        }
        else
        {
            sb.Append(digits[0]).Append('.').Append(digits.Length > 1 ? digits[1..] : "0");
            sb.Append('E').Append((point - 1).ToString(CultureInfo.InvariantCulture));
        }
        return sb.ToString();
    }

    /// <summary>
    /// java.time.Instant.toString (ISO_INSTANT): seconds always written, the fraction only when not zero and
    /// then in groups of three digits ("2026-12-02T16:45:00Z", "2026-12-02T16:45:00.120Z").
    /// </summary>
    public static string Instant(DateTimeOffset value)
    {
        var utc = value.UtcDateTime;
        var sb = new StringBuilder(utc.ToString("yyyy-MM-dd'T'HH:mm:ss", CultureInfo.InvariantCulture), 32);
        var nanos = utc.Ticks % TimeSpan.TicksPerSecond * 100;
        if (nanos != 0)
        {
            sb.Append('.');
            if (nanos % 1_000_000 == 0) sb.Append((nanos / 1_000_000).ToString("D3", CultureInfo.InvariantCulture));
            else if (nanos % 1_000 == 0) sb.Append((nanos / 1_000).ToString("D6", CultureInfo.InvariantCulture));
            else sb.Append(nanos.ToString("D9", CultureInfo.InvariantCulture));
        }
        return sb.Append('Z').ToString();
    }

    /// <summary>
    /// Parses an ISO-8601 instant the way java.time.Instant.parse accepts it: "Z" or an offset, optional
    /// seconds, up to nine fractional digits (beyond the seventh they are below .NET's tick and dropped).
    /// </summary>
    public static bool TryParseInstant(string text, out DateTimeOffset value)
    {
        value = default;
        var m = InstantPattern().Match(text);
        if (!m.Success) return false;
        var seconds = m.Groups[2].Success ? m.Groups[2].Value : "00";
        var fraction = (m.Groups[3].Success ? m.Groups[3].Value : "").PadRight(7, '0')[..7];
        var offset = m.Groups[4].Value == "Z" ? "+00:00" : m.Groups[4].Value;
        return DateTimeOffset.TryParseExact($"{m.Groups[1].Value}:{seconds}.{fraction}{offset}",
            "yyyy-MM-dd'T'HH:mm:ss.fffffffzzz", CultureInfo.InvariantCulture, DateTimeStyles.AdjustToUniversal, out value);
    }

    [System.Text.RegularExpressions.GeneratedRegex(@"^([0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2})(?::([0-9]{2})(?:\.([0-9]{1,9}))?)?(Z|[+-][0-9]{2}:[0-9]{2})\z", System.Text.RegularExpressions.RegexOptions.CultureInvariant)]
    private static partial System.Text.RegularExpressions.Regex InstantPattern();
}

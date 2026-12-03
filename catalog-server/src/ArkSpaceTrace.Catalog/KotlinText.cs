using System.Globalization;
using System.Text.RegularExpressions;

namespace ArkSpaceTrace.Catalog;

/// <summary>
/// The few Kotlin/JVM text rules the Kotlin code relies on, reproduced so that the same CSV gives the
/// same records: String.trim / isBlank (Char.isWhitespace), String.toDoubleOrNull (java.lang.Double
/// grammar, decimal form) and String.toLongOrNull.
/// </summary>
internal static partial class KotlinText
{
    /// <summary>Kotlin Char.isWhitespace on the JVM: Character.isWhitespace || Character.isSpaceChar.</summary>
    public static bool IsWhitespace(char c) =>
        c is '\t' or '\n' or '\u000B' or '\f' or '\r' or '\u001C' or '\u001D' or '\u001E' or '\u001F' ||
        CharUnicodeInfo.GetUnicodeCategory(c) is UnicodeCategory.SpaceSeparator
            or UnicodeCategory.LineSeparator or UnicodeCategory.ParagraphSeparator;

    public static string Trim(string s)
    {
        int start = 0, end = s.Length;
        while (start < end && IsWhitespace(s[start])) start++;
        while (end > start && IsWhitespace(s[end - 1])) end--;
        return start == 0 && end == s.Length ? s : s[start..end];
    }

    public static bool IsBlank(string s)
    {
        foreach (var c in s) if (!IsWhitespace(c)) return false;
        return true;
    }

    // java.lang.Double.valueOf's decimal grammar as Kotlin screens it before parseDouble: surrounding
    // characters <= U+0020, a sign, NaN / Infinity, or digits with an optional exponent and an optional
    // f/F/d/D suffix. Hexadecimal floating literals (0x1p3) are not accepted here; CelesTrak never sends them.
    [GeneratedRegex(@"^[\x00-\x20]*[+-]?(?:NaN|Infinity|(?:(?:[0-9]+\.?[0-9]*|\.[0-9]+)(?:[eE][+-]?[0-9]+)?)[fFdD]?)[\x00-\x20]*\z", RegexOptions.CultureInvariant)]
    private static partial Regex JavaDecimal();

    public static double? ToDoubleOrNull(string s)
    {
        if (!JavaDecimal().IsMatch(s)) return null;
        var t = s.Trim(Enumerable.Range(0, 0x21).Select(i => (char)i).ToArray());
        var negative = t.StartsWith('-');
        var unsigned = t.TrimStart('+', '-');
        if (unsigned == "NaN") return double.NaN;
        if (unsigned == "Infinity") return negative ? double.NegativeInfinity : double.PositiveInfinity;
        t = t.TrimEnd('f', 'F', 'd', 'D');
        return double.Parse(t, NumberStyles.AllowLeadingSign | NumberStyles.AllowDecimalPoint | NumberStyles.AllowExponent,
            CultureInfo.InvariantCulture);
    }

    public static long? ToLongOrNull(string s) =>
        long.TryParse(s, NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture, out var v) ? v : null;
}

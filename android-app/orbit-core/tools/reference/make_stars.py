#!/usr/bin/env python3
"""Generate orbit-core's bright-star table from the Yale Bright Star Catalogue, 5th rev. ed.

Input : orbit-core/tools/reference/bsc5/bsc5.dat  (Hoffleit & Warren 1991, CDS catalogue V/50; this copy was
        downloaded on 2026-12-02 from http://tdc-www.harvard.edu/catalogs/bsc5.dat.gz,
        sha256 of the .gz 0471ced07fc241e625613baa689b2fa5f4b59fd733f731003e57d2d436036cdb)
Output: orbit-core/src/main/kotlin/ark/spacetrace/orbit/BrightStarData.kt  (generated; kept in the source tree)
        orbit-core/src/test/resources/reference/stars_catalog.csv           (same rows, for tests)

Selection: every catalogue entry with V <= 2.10, except
  * HR 5460 (Alp2 Cen) and HR 4731 (Alp2 Cru): fainter components 0.1 arcmin from HR 5459 / 4730;
  * HR 5958 (T CrB): a recurrent nova listed with its 1866 outburst magnitude.
Positions are the catalogue's J2000.0 (FK5, epoch 2000.0) RA/Dec, proper motions its pmRA
(= mu_alpha * cos(dec)) and pmDE in arcsec/yr. Names are IAU-approved proper names where one
exists; each HR number is cross-checked against the catalogue's Bayer designation below.

Run:  .venv/bin/python -I orbit-core/tools/reference/make_stars.py      (standard library only)
"""
import os

# This script lives in orbit-core/tools/reference/; ROOT is the repository root, REF this folder.
REF = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(REF)))
SRC = os.path.join(REF, "bsc5", "bsc5.dat")
OUT_KT = os.path.join(ROOT, "orbit-core", "src", "main", "kotlin", "ark", "spacetrace", "orbit", "BrightStarData.kt")
OUT_CSV = os.path.join(ROOT, "orbit-core", "src", "test", "resources", "reference", "stars_catalog.csv")

V_LIMIT = 2.10
EXCLUDE = {5460, 4731, 5958}

# HR -> (proper name, Bayer designation as printed in the catalogue, for cross-checking)
NAMES = {
    2491: ("Sirius", "Alp CMa"), 2326: ("Canopus", "Alp Car"), 5340: ("Arcturus", "Alp Boo"),
    5459: ("Rigil Kentaurus", "Alp1Cen"), 7001: ("Vega", "Alp Lyr"), 1708: ("Capella", "Alp Aur"),
    1713: ("Rigel", "Bet Ori"), 2943: ("Procyon", "Alp CMi"), 472: ("Achernar", "Alp Eri"),
    2061: ("Betelgeuse", "Alp Ori"), 5267: ("Hadar", "Bet Cen"), 7557: ("Altair", "Alp Aql"),
    1457: ("Aldebaran", "Alp Tau"), 6134: ("Antares", "Alp Sco"), 5056: ("Spica", "Alp Vir"),
    2990: ("Pollux", "Bet Gem"), 8728: ("Fomalhaut", "Alp PsA"), 4853: ("Mimosa", "Bet Cru"),
    7924: ("Deneb", "Alp Cyg"), 4730: ("Acrux", "Alp1Cru"), 3982: ("Regulus", "Alp Leo"),
    2618: ("Adhara", "Eps CMa"), 4763: ("Gacrux", "Gam Cru"), 6527: ("Shaula", "Lam Sco"),
    1790: ("Bellatrix", "Gam Ori"), 1791: ("Elnath", "Bet Tau"), 3685: ("Miaplacidus", "Bet Car"),
    1903: ("Alnilam", "Eps Ori"), 8425: ("Alnair", "Alp Gru"), 4905: ("Alioth", "Eps UMa"),
    3207: ("Gamma Velorum", "Gam2Vel"), 1017: ("Mirfak", "Alp Per"), 4301: ("Dubhe", "Alp UMa"),
    2693: ("Wezen", "Del CMa"), 6879: ("Kaus Australis", "Eps Sgr"), 3307: ("Avior", "Eps Car"),
    5191: ("Alkaid", "Eta UMa"), 6553: ("Sargas", "The Sco"), 2088: ("Menkalinan", "Bet Aur"),
    6217: ("Atria", "Alp TrA"), 2421: ("Alhena", "Gam Gem"), 7790: ("Peacock", "Alp Pav"),
    3485: ("Alsephina", "Del Vel"), 2294: ("Mirzam", "Bet CMa"), 2891: ("Castor", "Alp Gem"),
    3748: ("Alphard", "Alp Hya"), 617: ("Hamal", "Alp Ari"), 424: ("Polaris", "Alp UMi"),
    7121: ("Nunki", "Sig Sgr"), 188: ("Diphda", "Bet Cet"), 1948: ("Alnitak", "Zet Ori"),
    15: ("Alpheratz", "Alp And"), 337: ("Mirach", "Bet And"), 2004: ("Saiph", "Kap Ori"),
    5288: ("Menkent", "The Cen"), 5563: ("Kochab", "Bet UMi"), 6556: ("Rasalhague", "Alp Oph"),
    8636: ("Tiaki", "Bet Gru"),
}


def parse(line):
    line = line.rstrip("\n").ljust(197)
    if not line[75:77].strip() or not line[102:107].strip():
        return None
    hr = int(line[0:4])
    ra_h = int(line[75:77]) + int(line[77:79]) / 60.0 + float(line[79:83]) / 3600.0
    sign = -1.0 if line[83] == "-" else 1.0
    dec = sign * (int(line[84:86]) + int(line[86:88]) / 60.0 + int(line[88:90]) / 3600.0)
    vmag = float(line[102:107])
    pm_ra = float(line[148:154]) if line[148:154].strip() else 0.0   # arcsec/yr, mu_alpha*cos(dec)
    pm_de = float(line[154:160]) if line[154:160].strip() else 0.0   # arcsec/yr
    bayer = line[7:14]   # e.g. "Alp CMa"
    return hr, bayer, ra_h * 15.0, dec, vmag, pm_ra, pm_de


def main():
    stars = []
    with open(SRC, encoding="latin-1") as f:
        for line in f:
            p = parse(line)
            if p is None:
                continue
            hr, bayer, ra, dec, vmag, pm_ra, pm_de = p
            if vmag > V_LIMIT or hr in EXCLUDE:
                continue
            if hr not in NAMES:
                raise SystemExit("no name for HR %d (%s, V=%.2f)" % (hr, bayer, vmag))
            name, expect = NAMES[hr]
            if bayer != expect:
                raise SystemExit("HR %d is '%s' in the catalogue, expected '%s'" % (hr, bayer, expect))
            stars.append((vmag, hr, name, bayer, ra, dec, pm_ra, pm_de))
    stars.sort()
    if len(stars) != len(NAMES):
        raise SystemExit("selected %d stars but have %d names" % (len(stars), len(NAMES)))

    os.makedirs(os.path.dirname(OUT_CSV), exist_ok=True)
    with open(OUT_CSV, "w") as f:
        f.write("# Generated by orbit-core/tools/reference/make_stars.py from the Yale Bright Star Catalogue, 5th rev. ed. (CDS V/50)\n")
        f.write("name,hr,bayer,ra_j2000_deg,dec_j2000_deg,vmag,pm_ra_cosdec_mas_yr,pm_dec_mas_yr\n")
        for vmag, hr, name, bayer, ra, dec, pm_ra, pm_de in stars:
            f.write("%s,%d,%s,%.6f,%.6f,%.2f,%.1f,%.1f\n" % (name, hr, bayer.strip(), ra, dec, vmag, pm_ra * 1000, pm_de * 1000))

    with open(OUT_KT, "w") as f:
        f.write("// GENERATED by orbit-core/tools/reference/make_stars.py - do not edit by hand.\n")
        f.write("// Source: Hoffleit D., Warren Jr W.H., The Bright Star Catalogue, 5th Revised Ed. (Preliminary\n")
        f.write("// Version), Astronomical Data Center, NSSDC/ADC (1991); CDS catalogue V/50. See docs/science.md.\n")
        f.write("package ark.spacetrace.orbit\n\n")
        f.write("/** The %d brightest catalogue stars (V <= %.2f), brightest first. */\n" % (len(stars), V_LIMIT))
        f.write("internal val BRIGHT_STAR_DATA: List<Star> = listOf(\n")
        for vmag, hr, name, bayer, ra, dec, pm_ra, pm_de in stars:
            f.write('    Star("%s", %.6f, %.6f, %.2f, %.1f, %.1f, %d, "%s"),\n'
                    % (name, ra, dec, vmag, pm_ra * 1000, pm_de * 1000, hr, " ".join(bayer.split()) if " " in bayer.strip() else bayer.strip()))
        f.write(")\n")
    print("wrote %d stars" % len(stars))


if __name__ == "__main__":
    main()

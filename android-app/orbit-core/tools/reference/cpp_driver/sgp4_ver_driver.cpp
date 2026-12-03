// Ark Space Trace - orbit-core validation helper (NOT shipped, NOT part of the Kotlin build).
//
// Runs the official Vallado SGP4 C++ (reference/sgp4-cpp/SGP4/SGP4/SGP4.cpp, 2021-09-21) over
// SGP4-VER.TLE with the same loop as testsgp4/TestSGP4/TestSGP4.cpp (typerun 'v', opsmode 'a',
// WGS-72) and prints every state at full double precision together with the sgp4 error code,
// which the STK ".e" files do not contain. The loop below is a transcription of the loop in
// TestSGP4.cpp; nothing in SGP4.cpp is modified.
//
// Build + run (from the workspace root):
//   clang++ -std=c++17 -O0 -ffp-contract=off -Ireference/sgp4-cpp/SGP4/SGP4 \
//       reference/cpp_driver/sgp4_ver_driver.cpp reference/sgp4-cpp/SGP4/SGP4/SGP4.cpp \
//       -o build/sgp4_ver_driver
//   build/sgp4_ver_driver reference/sgp4-cpp/testsgp4/SGP4-VER.TLE a \
//       > orbit-core/src/test/resources/sgp4-ver/cpp_full_precision.csv
#include <cmath>
#include <cstdio>
#include <cstring>
#include "SGP4.h"

int main(int argc, char** argv)
{
    if (argc < 3) { fprintf(stderr, "usage: driver SGP4-VER.TLE a|i\n"); return 2; }
    FILE* infile = fopen(argv[1], "r");
    if (!infile) { fprintf(stderr, "cannot open %s\n", argv[1]); return 1; }
    char opsmode = argv[2][0];
    gravconsttype whichconst = wgs72;
    char typerun = 'v', typeinput = 'e';
    char longstr1[130], longstr2[130];
    double ro[3] = {0, 0, 0}, vo[3] = {0, 0, 0};
    double startmfe, stopmfe, deltamin, tsince;
    elsetrec satrec;
    int caseIndex = 0;

    printf("# %s, SGP4.cpp 2021-09-21, wgs72, opsmode %c, clang -O0 -ffp-contract=off\n", SGP4Version, opsmode);
    printf("# kind,case,satnum,tsince_min,error,rx_km,ry_km,rz_km,vx_kms,vy_kms,vz_kms\n");
    printf("# INIT rows: kind,case,satnum,method,irez,isimp,epoch1950_days,no_unkozai,gsto,jdsatepoch,jdsatepochF,startmfe,stopmfe,deltamin\n");

    while (true)
    {
        bool got = false;
        while (fgets(longstr1, 130, infile) != NULL)
        {
            if (longstr1[0] != '#') { got = true; break; }
        }
        if (!got) break;
        if (fgets(longstr2, 130, infile) == NULL) break;

        satrec.classification = 'U';
        strncpy(satrec.intldesg, "          ", 11 * sizeof(char));
        satrec.ephtype = 0;
        satrec.elnum = 0;
        satrec.revnum = 0;

        SGP4Funcs::twoline2rv(longstr1, longstr2, typerun, typeinput, opsmode, whichconst,
            startmfe, stopmfe, deltamin, satrec);
        caseIndex++;
        printf("INIT,%d,%s,%c,%d,%d,%.17g,%.17g,%.17g,%.17g,%.17g,%.17g,%.17g,%.17g\n", caseIndex, satrec.satnum,
            satrec.method, satrec.irez, satrec.isimp,
            (satrec.jdsatepoch + satrec.jdsatepochF) - 2433281.5, satrec.no_unkozai, satrec.gsto,
            satrec.jdsatepoch, satrec.jdsatepochF, startmfe, stopmfe, deltamin);

        // call the propagator to get the initial state vector value
        SGP4Funcs::sgp4(satrec, 0.0, ro, vo);
        // TestSGP4.cpp prints ro/vo here even when sgp4 failed (stale values of the previous
        // object); EPOCH rows carry the error code so a reader can tell.
        printf("EPOCH,%d,%s,%.17g,%d,%.17g,%.17g,%.17g,%.17g,%.17g,%.17g\n", caseIndex, satrec.satnum,
            satrec.t, satrec.error, ro[0], ro[1], ro[2], vo[0], vo[1], vo[2]);

        tsince = startmfe;
        // check so the first value isn't written twice
        if (fabs(tsince) > 1.0e-8)
            tsince = tsince - deltamin;

        while ((tsince < stopmfe) && (satrec.error == 0))
        {
            tsince = tsince + deltamin;
            if (tsince > stopmfe)
                tsince = stopmfe;
            SGP4Funcs::sgp4(satrec, tsince, ro, vo);
            if (satrec.error == 0)
                printf("STEP,%d,%s,%.17g,%d,%.17g,%.17g,%.17g,%.17g,%.17g,%.17g\n", caseIndex, satrec.satnum,
                    tsince, satrec.error, ro[0], ro[1], ro[2], vo[0], vo[1], vo[2]);
            else
                printf("STEP,%d,%s,%.17g,%d,,,,,,\n", caseIndex, satrec.satnum, tsince, satrec.error);
        }
    }
    fclose(infile);
    return 0;
}

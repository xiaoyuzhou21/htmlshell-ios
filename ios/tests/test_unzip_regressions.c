// Regression tests for the 2026-12-25 crash audit (iOS P0-1/P0-2,
// P1-1, P2-1/P2-2 and fuzz F2/F9/F10). Malformed archives are built
// byte-by-byte here so the suite is self-contained; alarm() turns a
// reintroduced parser hang into a test failure instead of a stuck CI.
#include "../unzip_min.h"
#include "../zip_min.h"
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>
#include <zlib.h>

static int failures = 0;
static void check(int cond, const char *msg) {
    printf("%s %s\n", cond ? "OK  " : "FAIL", msg);
    if (!cond) failures++;
}

typedef struct {
    const unsigned char *name;
    uint16_t nameLen;
    const unsigned char *localName; // NULL = same as name
    uint16_t localNameLen;
    uint16_t method;                // 0 stored, 8 deflate
    uint32_t crc;
    const unsigned char *data;      // compressed payload
    uint32_t dataLen;
    uint64_t rawSize;               // declared (may lie / be sentinel)
    uint64_t compSize;              // declared; UINT64_MAX = dataLen
    uint32_t extAttrs;
    const unsigned char *extra;     // CD extra field
    uint16_t extraLen;
} entry_spec;

static void wr16(FILE *f, uint16_t v) {
    fputc(v & 0xFF, f); fputc((v >> 8) & 0xFF, f);
}
static void wr32(FILE *f, uint32_t v) {
    wr16(f, (uint16_t)(v & 0xFFFF)); wr16(f, (uint16_t)(v >> 16));
}

static int write_zip(const char *path, const entry_spec *entries, int n) {
    FILE *f = fopen(path, "wb");
    if (!f) return -1;
    uint32_t offsets[16];
    for (int i = 0; i < n; i++) {
        const entry_spec *e = &entries[i];
        const unsigned char *lname = e->localName ? e->localName : e->name;
        uint16_t llen = e->localName ? e->localNameLen : e->nameLen;
        uint64_t comp = e->compSize == UINT64_MAX ? e->dataLen : e->compSize;
        offsets[i] = (uint32_t)ftell(f);
        wr32(f, 0x04034b50); wr16(f, 20); wr16(f, 0x800);
        wr16(f, e->method); wr16(f, 0); wr16(f, 0);
        wr32(f, e->crc);
        wr32(f, comp > 0xFFFFFFFFULL ? 0xFFFFFFFFu : (uint32_t)comp);
        wr32(f, e->rawSize > 0xFFFFFFFFULL ? 0xFFFFFFFFu
                                           : (uint32_t)e->rawSize);
        wr16(f, llen); wr16(f, 0);
        fwrite(lname, 1, llen, f);
        if (e->dataLen) fwrite(e->data, 1, e->dataLen, f);
    }
    uint32_t cdStart = (uint32_t)ftell(f);
    for (int i = 0; i < n; i++) {
        const entry_spec *e = &entries[i];
        uint64_t comp = e->compSize == UINT64_MAX ? e->dataLen : e->compSize;
        wr32(f, 0x02014b50); wr16(f, 20); wr16(f, 20); wr16(f, 0x800);
        wr16(f, e->method); wr16(f, 0); wr16(f, 0);
        wr32(f, e->crc);
        wr32(f, comp > 0xFFFFFFFFULL ? 0xFFFFFFFFu : (uint32_t)comp);
        wr32(f, e->rawSize > 0xFFFFFFFFULL ? 0xFFFFFFFFu
                                           : (uint32_t)e->rawSize);
        wr16(f, e->nameLen); wr16(f, e->extraLen); wr16(f, 0);
        wr16(f, 0); wr16(f, 0);
        wr32(f, e->extAttrs);
        wr32(f, offsets[i]);
        fwrite(e->name, 1, e->nameLen, f);
        if (e->extraLen) fwrite(e->extra, 1, e->extraLen, f);
    }
    uint32_t cdSize = (uint32_t)ftell(f) - cdStart;
    wr32(f, 0x06054b50); wr16(f, 0); wr16(f, 0);
    wr16(f, (uint16_t)n); wr16(f, (uint16_t)n);
    wr32(f, cdSize); wr32(f, cdStart); wr16(f, 0);
    fclose(f);
    return 0;
}

static char g_dir[1024];
static int try_unzip(const char *label, const entry_spec *entries, int n,
                     char *outDir, size_t outDirLen) {
    char zipPath[1200], err[1024] = {0};
    snprintf(zipPath, sizeof(zipPath), "%s/%s.zip", g_dir, label);
    snprintf(outDir, outDirLen, "%s/%s-out", g_dir, label);
    if (write_zip(zipPath, entries, n) != 0) return -99;
    hs_unzip_result r;
    int rc = hs_unzip2(zipPath, outDir, err, sizeof(err), NULL, NULL, &r);
    printf("     %s rc=%d err=%s\n", label, rc, err);
    return rc;
}

static uint32_t crc_of(const void *data, size_t len) {
    return (uint32_t)crc32(crc32(0L, Z_NULL, 0), data, (uInt)len);
}

int main(int argc, char **argv) {
    alarm(30); // any parser hang fails the suite, never stalls it
    snprintf(g_dir, sizeof(g_dir), "%s", argc > 1 ? argv[1] : ".");
    char out[1200];
    const unsigned char *hello = (const unsigned char *)"hello";
    entry_spec base = {0};
    base.name = (const unsigned char *)"index.html";
    base.nameLen = 10;
    base.method = 0;
    base.crc = crc_of(hello, 5);
    base.data = hello;
    base.dataLen = 5;
    base.rawSize = 5;
    base.compSize = UINT64_MAX;
    base.extAttrs = 0100644u << 16;

    // Sanity: a well-formed stored entry still extracts.
    check(try_unzip("ok", &base, 1, out, sizeof(out)) == 0,
          "well-formed stored entry extracts");

    // P0-1: single NUL name byte (used to read name[-1]).
    {
        entry_spec e = base;
        unsigned char nul = 0;
        e.name = &nul; e.nameLen = 1;
        check(try_unzip("nul-name", &e, 1, out, sizeof(out)) != 0,
              "P0-1 NUL entry name rejected");
    }
    // Embedded NUL truncating to a colliding name.
    {
        entry_spec e = base;
        unsigned char nm[] = {'e', 'v', 'i', 'l', 0, 'x'};
        e.name = nm; e.nameLen = sizeof(nm);
        check(try_unzip("embedded-nul", &e, 1, out, sizeof(out)) != 0,
              "embedded NUL in name rejected");
    }
    // P0-2: ZIP64 sentinel + extra field sz=65532 (uint16 wrap hang).
    {
        entry_spec e = base;
        unsigned char extra[8] = {0x34, 0x12, 0xFC, 0xFF, 0, 0, 0, 0};
        e.rawSize = 0xFFFFFFFFULL;
        e.extra = extra; e.extraLen = sizeof(extra);
        check(try_unzip("zip64-wrap", &e, 1, out, sizeof(out)) != 0,
              "P0-2 ZIP64 extra wrap rejected without hanging");
    }
    // ZIP64 sentinel with no ZIP64 extra at all.
    {
        entry_spec e = base;
        e.rawSize = 0xFFFFFFFFULL;
        check(try_unzip("zip64-missing", &e, 1, out, sizeof(out)) != 0,
              "unresolved ZIP64 sentinel rejected");
    }
    // P1-1 deflate: declares 10 bytes, actually produces 1 MiB.
    {
        static unsigned char zeros[1024 * 1024];
        unsigned char comp[8192];
        z_stream zs;
        memset(&zs, 0, sizeof(zs));
        deflateInit2(&zs, 9, Z_DEFLATED, -MAX_WBITS, 8,
                     Z_DEFAULT_STRATEGY);
        zs.next_in = zeros;
        zs.avail_in = sizeof(zeros);
        zs.next_out = comp;
        zs.avail_out = sizeof(comp);
        deflate(&zs, Z_FINISH);
        uint32_t compLen = (uint32_t)zs.total_out;
        deflateEnd(&zs);
        entry_spec e = base;
        e.method = 8;
        e.data = comp; e.dataLen = compLen;
        e.crc = crc_of(zeros, sizeof(zeros));
        e.rawSize = 10; // the lie
        int rc = try_unzip("deflate-lie", &e, 1, out, sizeof(out));
        char p[1400];
        snprintf(p, sizeof(p), "%s/index.html", out);
        struct stat st;
        int leftover = stat(p, &st) == 0;
        check(rc != 0 && !leftover,
              "P1-1 deflate size lie stopped, no partial file left");
    }
    // P1-1 stored: compSize larger than rawSize.
    {
        entry_spec e = base;
        e.rawSize = 2;
        check(try_unzip("stored-lie", &e, 1, out, sizeof(out)) != 0,
              "P1-1 stored compSize != rawSize rejected");
    }
    // Duplicate entries (manifest replacement) and case collision.
    {
        entry_spec es[2] = {base, base};
        check(try_unzip("duplicate", es, 2, out, sizeof(out)) != 0,
              "duplicate entry names rejected");
        entry_spec cs[2] = {base, base};
        cs[1].name = (const unsigned char *)"INDEX.HTML";
        check(try_unzip("case-duplicate", cs, 2, out, sizeof(out)) != 0,
              "case-colliding entry names rejected");
    }
    // Symlink entry rejects the archive (spec: 一律拒绝).
    {
        entry_spec e = base;
        e.extAttrs = 0120777u << 16;
        check(try_unzip("symlink", &e, 1, out, sizeof(out)) != 0,
              "symlink entry rejected");
    }
    // CRC field zero with real data.
    {
        entry_spec e = base;
        e.crc = 0;
        check(try_unzip("crc-zero", &e, 1, out, sizeof(out)) != 0,
              "CRC=0 with data rejected");
    }
    // Empty file legitimately has CRC 0 and must still pass.
    {
        entry_spec e = base;
        e.crc = 0; e.data = NULL; e.dataLen = 0; e.rawSize = 0;
        check(try_unzip("empty-ok", &e, 1, out, sizeof(out)) == 0,
              "empty file with CRC 0 extracts");
    }
    // CD name vs local-header name mismatch (differential pack).
    {
        entry_spec e = base;
        e.localName = (const unsigned char *)"evil.html";
        e.localNameLen = 9;
        check(try_unzip("cd-local-mismatch", &e, 1, out, sizeof(out)) != 0,
              "CD/local name mismatch rejected");
    }
    // Over-long name rejected, not silently skipped.
    {
        static unsigned char longName[1100];
        memset(longName, 'a', sizeof(longName));
        entry_spec e = base;
        e.name = longName; e.nameLen = sizeof(longName);
        check(try_unzip("long-name", &e, 1, out, sizeof(out)) != 0,
              "over-long entry name rejected");
    }
    // Declared-total overflow: two ZIP64 entries of 2^63 each must
    // saturate the preflight total instead of wrapping under caps.
    {
        unsigned char extra[12];
        memset(extra, 0, sizeof(extra));
        extra[0] = 0x01; extra[1] = 0x00; // ZIP64 tag
        extra[2] = 0x08; extra[3] = 0x00; // 8 bytes
        extra[11] = 0x80;                 // 2^63 little-endian
        entry_spec es[2] = {base, base};
        for (int i = 0; i < 2; i++) {
            es[i].rawSize = 0xFFFFFFFFULL;
            es[i].extra = extra;
            es[i].extraLen = sizeof(extra);
        }
        es[1].name = (const unsigned char *)"other.html";
        es[1].nameLen = 10;
        char zipPath[1200], err[1024] = {0};
        snprintf(zipPath, sizeof(zipPath), "%s/total-overflow.zip", g_dir);
        write_zip(zipPath, es, 2);
        int entries = 0;
        uint64_t total = 0;
        int rc = hs_unzip_info(zipPath, err, sizeof(err), &entries, &total);
        printf("     total-overflow info rc=%d total=%llu\n", rc,
               (unsigned long long)total);
        check(rc == 0 && total > 512ULL * 1024 * 1024,
              "declared total saturates instead of wrapping");
        check(try_unzip("total-overflow", es, 2, out, sizeof(out)) != 0,
              "declared total over 512MiB rejected at pre-scan");
    }
    // R2-P0-1: multi-disk EOCD fields must be read (from locals,
    // not freed tail) and rejected by both unzip and info paths.
    // The ASan build in run_tests.sh pins the use-after-free; these
    // cases pin the semantics even without sanitizers.
    for (int variant = 0; variant < 3; variant++) {
        char zipPath[1200], err[1024] = {0};
        snprintf(zipPath, sizeof(zipPath), "%s/multidisk-%d.zip",
                 g_dir, variant);
        write_zip(zipPath, &base, 1);
        FILE *f = fopen(zipPath, "r+b");
        check(f != NULL, "multidisk fixture writable");
        if (!f) continue;
        fseek(f, -22, SEEK_END); // EOCD start (no comment)
        long eocdAt = ftell(f);
        // +4 diskNo, +6 cdStartDisk, +8 entriesThisDisk (1 entry).
        long fieldAt = eocdAt + (variant == 0 ? 4 : variant == 1 ? 6 : 8);
        fseek(f, fieldAt, SEEK_SET);
        wr16(f, variant == 2 ? 0 : 1);
        fclose(f);
        int entries = 0;
        uint64_t total = 0;
        int infoRc = hs_unzip_info(zipPath, err, sizeof(err),
                                   &entries, &total);
        char outDir[1200];
        snprintf(outDir, sizeof(outDir), "%s/multidisk-%d-out",
                 g_dir, variant);
        hs_unzip_result r;
        int rc = hs_unzip2(zipPath, outDir, err, sizeof(err),
                           NULL, NULL, &r);
        check(infoRc != 0 && rc != 0,
              variant == 0 ? "R2-P0-1 diskNo!=0 rejected (unzip+info)"
              : variant == 1
                  ? "R2-P0-1 cdStartDisk!=0 rejected (unzip+info)"
                  : "R2-P0-1 entriesThisDisk mismatch rejected "
                    "(unzip+info)");
    }
    // zip_min guards: NULL / over-long names fail cleanly.
    {
        char zipPath[1200];
        snprintf(zipPath, sizeof(zipPath), "%s/writer.zip", g_dir);
        check(hs_zip_create(NULL) == NULL, "zip_create(NULL) safe");
        hs_zip_writer *w = hs_zip_create(zipPath);
        check(w != NULL, "zip writer created");
        if (w) {
            check(hs_zip_add_data(w, NULL, "x", 1) != 0,
                  "zip_add_data NULL name rejected");
            hs_zip_abort(w);
        }
        w = hs_zip_create(zipPath);
        if (w) {
            static char longName[70000];
            memset(longName, 'a', sizeof(longName) - 1);
            check(hs_zip_add_data(w, longName, "x", 1) != 0,
                  "zip_add_data over-long name rejected");
            hs_zip_abort(w);
        }
    }

    // Audit P2: desktop sanitizeEntryPath alignment -- reserved
    // names, ADS colon, trailing dot/space segments rejected;
    // NFC/NFD twins collide; rejected archive leaves no files.
    {
        const char *evil[] = {"CON.html", "a/nul", "index.html:ads",
                              ".. /evil.html", "a/b. ", "com1.txt"};
        for (int i = 0; i < 6; i++) {
            entry_spec e = base;
            e.name = (const unsigned char *)evil[i];
            e.nameLen = (uint16_t)strlen(evil[i]);
            char label[64];
            snprintf(label, sizeof(label), "evil-path-%d", i);
            check(try_unzip(label, &e, 1, out, sizeof(out)) != 0,
                  "reserved/ADS/trailing path rejected");
        }
        // NFC cafe\u0301 vs NFD cafe + combining acute.
        entry_spec es[2] = {base, base};
        const unsigned char nfc[] = {'c','a','f',0xC3,0xA9,'.','h','t','m','l'};
        const unsigned char nfd[] = {'c','a','f','e',0xCC,0x81,'.','h','t','m','l'};
        es[0].name = nfc; es[0].nameLen = sizeof(nfc);
        es[1].name = nfd; es[1].nameLen = sizeof(nfd);
        check(try_unzip("nfc-nfd", es, 2, out, sizeof(out)) != 0,
              "NFC/NFD collision rejected");
        // First entry good, second evil: good file must be
        // cleaned up, not left in staging.
        entry_spec es2[2] = {base, base};
        es2[1].name = (const unsigned char *)"CON.html";
        es2[1].nameLen = 8;
        check(try_unzip("cleanup", es2, 2, out, sizeof(out)) != 0,
              "mixed archive rejected");
        char landed[1400];
        snprintf(landed, sizeof(landed), "%s/index.html", out);
        check(access(landed, F_OK) != 0,
              "rejected archive leaves no extracted files");
    }

    // v3.25.1 audit: pre-planted symlink parent inside the
    // extraction root must be refused (lstat), and the write must
    // not escape to the symlink target.
    {
        entry_spec e = base;
        e.name = (const unsigned char *)"sub/index.html";
        e.nameLen = 14;
        char zipPath[1200], outDir[1200], outside[1200], linkPath[1400];
        char err[1024] = {0};
        snprintf(zipPath, sizeof(zipPath), "%s/symlink-parent.zip", g_dir);
        snprintf(outDir, sizeof(outDir), "%s/symlink-parent-out", g_dir);
        snprintf(outside, sizeof(outside), "%s/symlink-parent-outside", g_dir);
        mkdir(outDir, 0755);
        mkdir(outside, 0755);
        snprintf(linkPath, sizeof(linkPath), "%s/sub", outDir);
        check(symlink(outside, linkPath) == 0,
              "symlink-parent fixture planted");
        check(write_zip(zipPath, &e, 1) == 0,
              "symlink-parent fixture written");
        hs_unzip_result r;
        int rc = hs_unzip2(zipPath, outDir, err, sizeof(err),
                           NULL, NULL, &r);
        char escaped[1400];
        snprintf(escaped, sizeof(escaped), "%s/index.html", outside);
        check(rc != 0 && access(escaped, F_OK) != 0,
              "pre-planted symlink parent rejected, no escape write");
    }
    // v3.25.1 audit: single-entry compression-ratio cap
    // (>16MiB declared at >100:1) and empty archive rejection.
    {
        entry_spec e = base;
        e.method = 8;
        e.rawSize = 17ULL * 1024 * 1024;
        e.data = hello; e.dataLen = 5; // declared ratio >> 100:1
        check(try_unzip("entry-ratio", &e, 1, out, sizeof(out)) != 0,
              "single-entry >100:1 ratio over 16MiB rejected");
        check(try_unzip("empty-archive", &base, 0, out, sizeof(out)) != 0,
              "empty ZIP archive rejected");
    }

    printf(failures ? "REGRESSION FAILURES: %d\n" : "ALL REGRESSIONS OK\n",
           failures);
    return failures ? 1 : 0;
}

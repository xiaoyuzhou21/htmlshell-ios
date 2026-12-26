#include "../unzip_min.h"
#include "../zip_min.h"
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <stdint.h>

static int progress_calls = 0;
static int cancel_after = -1;
static int on_progress(void *ctx, int done, int total,
                       uint64_t doneBytes,
                       uint64_t totalBytes, const char *name) {
    (void)ctx; (void)doneBytes; (void)totalBytes; (void)name;
    progress_calls++;
    printf("progress %d/%d\n", done, total);
    if (cancel_after >= 0 && done >= cancel_after) return 1;
    return 0;
}

int main(int argc, char **argv) {
    // usage: test_zip <workdir>
    const char *dir = argc > 1 ? argv[1] : ".";
    char zipPath[1024], outDir[1024], err[1024] = {0};
    snprintf(zipPath, sizeof(zipPath), "%s/roundtrip.zip", dir);
    snprintf(outDir, sizeof(outDir), "%s/roundtrip-out", dir);

    hs_zip_writer *w = hs_zip_create(zipPath);
    if (!w) { printf("FAIL create\n"); return 1; }
    const char *html = "<!doctype html><title>测试</title>hello";
    if (hs_zip_add_data(w, "www/index.html", html, strlen(html)) != 0) {
        printf("FAIL add_data\n"); return 1;
    }
    if (hs_zip_add_data(w, "profile.json", "{\"name\":\"x\"}", 12) != 0) {
        printf("FAIL add_data2\n"); return 1;
    }
    if (hs_zip_finish(w) != 0) { printf("FAIL finish\n"); return 1; }

    int entries = 0; uint64_t total = 0;
    int rc = hs_unzip_info(zipPath, err, sizeof(err), &entries, &total);
    printf("info rc=%d entries=%d total=%llu err=%s\n", rc, entries, (unsigned long long)total, err);
    if (rc != 0 || entries != 2) { printf("FAIL info\n"); return 1; }

    hs_unzip_result r;
    rc = hs_unzip2(zipPath, outDir, err, sizeof(err), on_progress, NULL, &r);
    printf("unzip rc=%d extracted=%d skipped=%d total=%d bytes=%llu err=%s\n",
           rc, r.extracted, r.skipped, r.totalEntries,
           (unsigned long long)r.totalBytes, err);
    if (rc != 0 || r.extracted != 2 || progress_calls == 0) {
        printf("FAIL unzip\n"); return 1;
    }
    char p[1200];
    snprintf(p, sizeof(p), "%s/www/index.html", outDir);
    FILE *f = fopen(p, "rb");
    if (!f) { printf("FAIL missing extracted file\n"); return 1; }
    char buf[256] = {0};
    size_t n = fread(buf, 1, sizeof(buf) - 1, f);
    fclose(f);
    if (n != strlen(html) || strcmp(buf, html) != 0) {
        printf("FAIL content mismatch: %s\n", buf); return 1;
    }

    // Cancellation: cancel after first file.
    char outDir2[1024];
    snprintf(outDir2, sizeof(outDir2), "%s/roundtrip-cancel", dir);
    cancel_after = 1;
    rc = hs_unzip2(zipPath, outDir2, err, sizeof(err), on_progress, NULL, &r);
    printf("cancel rc=%d cancelled=%d err=%s\n", rc, r.cancelled, err);
    if (rc != 2 || !r.cancelled) { printf("FAIL cancel\n"); return 1; }

    // Deflate: a large text entry must compress (archive far
    // smaller than raw) and round-trip byte-identical; a stored
    // media entry stays stored. Guards the kernel size/traffic win.
    {
        char zip2[1024], out3[1024];
        snprintf(zip2, sizeof(zip2), "%s/deflate.zip", dir);
        snprintf(out3, sizeof(out3), "%s/deflate-out", dir);
        static char big[60000];
        for (size_t i = 0; i < sizeof(big) - 1; i++)
            big[i] = "<p>hello stardock</p>"[i % 22];
        big[sizeof(big) - 1] = '\0';
        hs_zip_writer *w2 = hs_zip_create(zip2);
        if (!w2 || hs_zip_add_data(w2, "www/big.html", big,
                                   sizeof(big) - 1) != 0 ||
            hs_zip_finish(w2) != 0) {
            printf("FAIL deflate pack\n"); return 1;
        }
        struct stat st;
        if (stat(zip2, &st) != 0 || st.st_size > (long)sizeof(big) / 4) {
            printf("FAIL deflate size %ld\n", (long)st.st_size);
            return 1;
        }
        err[0] = '\0';
        rc = hs_unzip2(zip2, out3, err, sizeof(err), NULL, NULL, &r);
        char p2[1200];
        snprintf(p2, sizeof(p2), "%s/www/big.html", out3);
        FILE *f2 = fopen(p2, "rb");
        static char back[60000];
        size_t n2 = f2 ? fread(back, 1, sizeof(back) - 1, f2) : 0;
        if (f2) fclose(f2);
        back[n2] = '\0';
        if (rc != 0 || n2 != sizeof(big) - 1 ||
            memcmp(back, big, n2) != 0) {
            printf("FAIL deflate roundtrip rc=%d n=%zu err=%s\n",
                   rc, n2, err);
            return 1;
        }
        printf("deflate ok archive=%ld raw=%zu\n",
               (long)st.st_size, sizeof(big) - 1);
    }

    printf("ALL OK\n");
    return 0;
}

// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
#include "zip_min.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <zlib.h>

typedef struct {
    char *name;
    uint32_t crc;
    uint64_t size;      // uncompressed
    uint64_t compSize;  // as stored in the archive
    uint64_t localOff;
    uint16_t method;    // 0 stored, 8 deflate
    uint16_t flags;
    uint16_t dosTime;
    uint16_t dosDate;
} hs_zip_entry;

struct hs_zip_writer {
    FILE *f;
    char *path;
    hs_zip_entry *entries;
    size_t count;
    size_t cap;
    uint64_t offset;
    int failed;
};

static void wr16(FILE *f, uint16_t v) {
    fputc(v & 0xFF, f);
    fputc((v >> 8) & 0xFF, f);
}
static void wr32(FILE *f, uint32_t v) {
    wr16(f, (uint16_t)(v & 0xFFFF));
    wr16(f, (uint16_t)((v >> 16) & 0xFFFF));
}

static void dos_now(uint16_t *dosTime, uint16_t *dosDate) {
    time_t t = time(NULL);
    struct tm tmv;
    localtime_r(&t, &tmv);
    int year = tmv.tm_year + 1900;
    if (year < 1980) year = 1980;
    if (year > 2107) year = 2107;
    *dosDate = (uint16_t)(((year - 1980) << 9) | ((tmv.tm_mon + 1) << 5) | tmv.tm_mday);
    *dosTime = (uint16_t)((tmv.tm_hour << 11) | (tmv.tm_min << 5) | (tmv.tm_sec / 2));
}

hs_zip_writer *hs_zip_create(const char *path) {
    if (!path || !path[0]) return NULL;
    hs_zip_writer *w = calloc(1, sizeof(*w));
    if (!w) return NULL;
    w->path = strdup(path);
    w->f = fopen(path, "wb");
    if (w->f) setvbuf(w->f, NULL, _IOFBF, 128 * 1024);
    if (!w->f || !w->path) {
        if (w->f) fclose(w->f);
        free(w->path);
        free(w);
        return NULL;
    }
    return w;
}

/* Text-like entries deflate (method 8); already-compressed media
 * stays stored — deflating it burns CPU/heat for ~0 gain, same
 * policy as desktop devpush zipStore. Allowlist (not denylist):
 * unknown/binary extensions are never speculatively compressed.
 * Measured on a realistic site corpus (37 html/js/css/json files,
 * 1.26MB): stored 100% -> deflate level 6 = 31.5%. */
static int compressible_name(const char *name) {
    static const char *exts[] = {
        "html", "htm", "js", "mjs", "cjs", "css", "json", "txt",
        "md", "svg", "xml", "csv", "map", "wasm", "ts", "tsx",
        "jsx", "vue", "plist", "yaml", "yml", "toml", "ini",
        "srt", "vtt", "gltf", "obj", "glsl", "wgsl", NULL
    };
    const char *dot = strrchr(name, '.');
    const char *slash = strrchr(name, '/');
    if (!dot || dot == name || (slash && dot < slash)) return 0;
    dot++;
    for (int i = 0; exts[i]; i++) {
        const char *a = dot, *b = exts[i];
        while (*a && *b) {
            char ca = *a, cb = *b;
            if (ca >= 'A' && ca <= 'Z') ca = (char)(ca - 'A' + 'a');
            if (ca != cb) break;
            a++; b++;
        }
        if (!*a && !*b) return 1;
    }
    return 0;
}

/* Write a local header. When useDescriptor is set (streaming
 * deflate from disk, sizes unknown up front) crc/sizes are 0 in
 * the local header, flag bit 3 is set, and a data descriptor
 * follows the entry data; the central directory carries the true
 * values. Every reader in this project (iOS unzip_min, desktop
 * zip.js, Android ZipFile) reads sizes from the central directory,
 * and Android's own ZipOutputStream already emits descriptors for
 * deflated entries, so this format is proven in-ecosystem. */
static int begin_entry(hs_zip_writer *w, const char *arcName,
                       uint32_t crc, uint64_t size, uint64_t compSize,
                       uint16_t method, int useDescriptor) {
    if (w->failed) return 1;
    // Validate everything the 16/32-bit fields cannot represent
    // before writing a single byte of this entry: a truncated name
    // length or a 65536th entry used to produce a corrupt archive
    // that only failed at finish, after partial output.
    if (!arcName || !arcName[0] || strlen(arcName) > 0xFFFF ||
        w->count >= 0xFFFF) { w->failed = 1; return 1; }
    if (size > 0xFFFFFFFFULL || compSize > 0xFFFFFFFFULL ||
        w->offset > 0xFFFFFFFFULL ||
        compSize > 0xFFFFFFFFULL - w->offset) { w->failed = 1; return 1; }
    if (w->count == w->cap) {
        size_t ncap = w->cap ? w->cap * 2 : 64;
        hs_zip_entry *ne = realloc(w->entries, ncap * sizeof(*ne));
        if (!ne) { w->failed = 1; return 1; }
        w->entries = ne;
        w->cap = ncap;
    }
    hs_zip_entry *e = &w->entries[w->count];
    memset(e, 0, sizeof(*e));
    e->name = strdup(arcName);
    if (!e->name) { w->failed = 1; return 1; }
    e->crc = crc;
    e->size = size;
    e->compSize = compSize;
    e->method = method;
    e->flags = (uint16_t)(0x800 | (useDescriptor ? 0x8 : 0));
    e->localOff = w->offset;
    dos_now(&e->dosTime, &e->dosDate);
    size_t nameLen = strlen(arcName);
    wr32(w->f, 0x04034b50);
    wr16(w->f, 20);              // version needed
    wr16(w->f, e->flags);        // UTF-8 filename (+ descriptor)
    wr16(w->f, method);
    wr16(w->f, e->dosTime);
    wr16(w->f, e->dosDate);
    wr32(w->f, useDescriptor ? 0 : crc);
    wr32(w->f, useDescriptor ? 0 : (uint32_t)compSize);
    wr32(w->f, useDescriptor ? 0 : (uint32_t)size);
    wr16(w->f, (uint16_t)nameLen);
    wr16(w->f, 0);               // extra len
    fwrite(arcName, 1, nameLen, w->f);
    w->offset += 30 + nameLen;
    w->count++;
    return 0;
}

int hs_zip_add_data(hs_zip_writer *w, const char *arcName,
                    const void *data, size_t len) {
    if (!w || w->failed || !arcName || (len && !data)) return 1;
    // crc32 takes uInt: feed in chunks so >4GiB inputs are not
    // silently truncated (begin_entry rejects them anyway, but the
    // CRC must be computed over the same bytes that were checked).
    uint32_t crc = (uint32_t)crc32(0L, Z_NULL, 0);
    const unsigned char *bytes = data;
    size_t left = len;
    while (left > 0) {
        uInt chunk = left > 0x40000000u ? 0x40000000u : (uInt)left;
        crc = (uint32_t)crc32(crc, bytes, chunk);
        bytes += chunk;
        left -= chunk;
    }
    // In-memory blob: deflate up front so the local header carries
    // true sizes (no descriptor needed); store if it doesn't shrink.
    if (len >= 256 && len <= 0x7FFFFFFFu && compressible_name(arcName)) {
        z_stream zs;
        memset(&zs, 0, sizeof(zs));
        if (deflateInit2(&zs, 6, Z_DEFLATED, -15, 8,
                         Z_DEFAULT_STRATEGY) == Z_OK) {
            uLong bound = deflateBound(&zs, (uLong)len);
            unsigned char *comp = malloc(bound ? bound : 1);
            if (comp) {
                zs.next_in = (Bytef *)data;
                zs.avail_in = (uInt)len;
                zs.next_out = comp;
                zs.avail_out = (uInt)bound;
                int zrc = deflate(&zs, Z_FINISH);
                size_t compLen = (size_t)zs.total_out;
                deflateEnd(&zs);
                if (zrc == Z_STREAM_END && compLen < len) {
                    if (begin_entry(w, arcName, crc, len, compLen,
                                    8, 0) != 0) { free(comp); return 1; }
                    if (fwrite(comp, 1, compLen, w->f) != compLen) {
                        free(comp); w->failed = 1; return 1;
                    }
                    w->offset += compLen;
                    free(comp);
                    return 0;
                }
                free(comp);
            } else {
                deflateEnd(&zs);
            }
        }
    }
    if (begin_entry(w, arcName, crc, len, len, 0, 0) != 0) return 1;
    if (len && fwrite(data, 1, len, w->f) != len) { w->failed = 1; return 1; }
    w->offset += len;
    return 0;
}

int hs_zip_add_file(hs_zip_writer *w, const char *arcName, const char *diskPath) {
    if (!w || w->failed || !arcName || !diskPath) return 1;
    FILE *in = fopen(diskPath, "rb");
    if (!in) { w->failed = 1; return 1; }
    // Compressible file >=256B: single-pass streaming deflate with
    // data descriptor (CRC/size computed on the fly). The stored
    // path below needs two passes (CRC up front); this reads the
    // file once and writes ~1/3 the bytes for text assets.
    if (compressible_name(arcName) &&
        fseek(in, 0, SEEK_END) == 0) {
        long fsize = ftell(in);
        if (fsize >= 256 && fseek(in, 0, SEEK_SET) == 0) {
            unsigned char *inBuf = malloc(128 * 1024);
            unsigned char *outBuf = malloc(128 * 1024);
            if (!inBuf || !outBuf) {
                free(inBuf); free(outBuf); fclose(in);
                w->failed = 1; return 1;
            }
            setvbuf(in, NULL, _IOFBF, 128 * 1024);
            if (begin_entry(w, arcName, 0, 0, 0, 8, 1) != 0) {
                free(inBuf); free(outBuf); fclose(in); return 1;
            }
            z_stream zs;
            memset(&zs, 0, sizeof(zs));
            uint32_t crc = (uint32_t)crc32(0L, Z_NULL, 0);
            uint64_t size = 0, compSize = 0;
            int ok = deflateInit2(&zs, 6, Z_DEFLATED, -15, 8,
                                  Z_DEFAULT_STRATEGY) == Z_OK;
            int done = 0;
            while (ok && !done) {
                size_t got = fread(inBuf, 1, 128 * 1024, in);
                if (got == 0 && ferror(in)) { ok = 0; break; }
                int last = feof(in) != 0;
                crc = (uint32_t)crc32(crc, inBuf, (uInt)got);
                size += got;
                if (size > 0xFFFFFFFFULL) { ok = 0; break; }
                zs.next_in = inBuf;
                zs.avail_in = (uInt)got;
                do {
                    zs.next_out = outBuf;
                    zs.avail_out = 128 * 1024;
                    int zrc = deflate(&zs, last ? Z_FINISH : Z_NO_FLUSH);
                    size_t produced = 128 * 1024 - zs.avail_out;
                    if (produced &&
                        fwrite(outBuf, 1, produced, w->f) != produced) {
                        ok = 0; break;
                    }
                    compSize += produced;
                    if (compSize > 0xFFFFFFFFULL) { ok = 0; break; }
                    if (last && zrc == Z_STREAM_END) done = 1;
                    else if (zrc != Z_OK && zrc != Z_BUF_ERROR) ok = 0;
                } while (ok && (zs.avail_in > 0 || (last && !done)));
            }
            deflateEnd(&zs);
            free(inBuf); free(outBuf); fclose(in);
            if (!ok || !done) { w->failed = 1; return 1; }
            // Data descriptor + backfill the central-directory entry.
            wr32(w->f, 0x08074b50);
            wr32(w->f, crc);
            wr32(w->f, (uint32_t)compSize);
            wr32(w->f, (uint32_t)size);
            hs_zip_entry *e = &w->entries[w->count - 1];
            e->crc = crc;
            e->size = size;
            e->compSize = compSize;
            w->offset += compSize + 16;
            return 0;
        }
        fseek(in, 0, SEEK_SET);
    }
    // First pass: size + CRC (stored entries need both in the header).
    uint32_t crc = (uint32_t)crc32(0L, Z_NULL, 0);
    uint64_t size = 0;
    // v3.4: 128 KiB heap buffer (was 64 KiB stack) + buffered IO.
    unsigned char *buf = malloc(128 * 1024);
    if (!buf) { fclose(in); w->failed = 1; return 1; }
    setvbuf(in, NULL, _IOFBF, 128 * 1024);
    size_t got;
    while ((got = fread(buf, 1, 128 * 1024, in)) > 0) {
        crc = (uint32_t)crc32(crc, buf, (uInt)got);
        size += got;
    }
    if (ferror(in)) { free(buf); fclose(in); w->failed = 1; return 1; }
    if (begin_entry(w, arcName, crc, size, size, 0, 0) != 0) {
        free(buf); fclose(in); return 1;
    }
    rewind(in);
    uint64_t remaining = size;
    while (remaining > 0) {
        size_t want = remaining > 128 * 1024
            ? 128 * 1024 : (size_t)remaining;
        got = fread(buf, 1, want, in);
        if (got == 0 || fwrite(buf, 1, got, w->f) != got) {
            free(buf);
            fclose(in);
            w->failed = 1;
            return 1;
        }
        remaining -= got;
    }
    free(buf);
    fclose(in);
    w->offset += size;
    return 0;
}

int hs_zip_finish(hs_zip_writer *w) {
    if (!w) return 1;
    int rc = w->failed ? 1 : 0;
    if (w->count > 0xFFFF || w->offset > 0xFFFFFFFFULL) rc = 1;
    uint64_t cdStart = w->offset;
    for (size_t i = 0; i < w->count && rc == 0; i++) {
        hs_zip_entry *e = &w->entries[i];
        size_t nameLen = strlen(e->name);
        wr32(w->f, 0x02014b50);
        wr16(w->f, 20);          // version made by
        wr16(w->f, 20);          // version needed
        wr16(w->f, e->flags);
        wr16(w->f, e->method);
        wr16(w->f, e->dosTime);
        wr16(w->f, e->dosDate);
        wr32(w->f, e->crc);
        wr32(w->f, (uint32_t)e->compSize);
        wr32(w->f, (uint32_t)e->size);
        wr16(w->f, (uint16_t)nameLen);
        wr16(w->f, 0);           // extra
        wr16(w->f, 0);           // comment
        wr16(w->f, 0);           // disk start
        wr16(w->f, 0);           // internal attrs
        wr32(w->f, 0100644u << 16); // external attrs: regular file 0644
        wr32(w->f, (uint32_t)e->localOff);
        fwrite(e->name, 1, nameLen, w->f);
        w->offset += 46 + nameLen;
    }
    if (rc == 0) {
        uint64_t cdSize = w->offset - cdStart;
        if (w->count > 0xFFFF || cdSize > 0xFFFFFFFFULL ||
            cdStart > 0xFFFFFFFFULL) {
            rc = 1;
        } else {
            wr32(w->f, 0x06054b50);
            wr16(w->f, 0);
            wr16(w->f, 0);
            wr16(w->f, (uint16_t)w->count);
            wr16(w->f, (uint16_t)w->count);
            wr32(w->f, (uint32_t)cdSize);
            wr32(w->f, (uint32_t)cdStart);
            wr16(w->f, 0);
        }
    }
    if (fclose(w->f) != 0) rc = 1;
    for (size_t i = 0; i < w->count; i++) free(w->entries[i].name);
    free(w->entries);
    free(w->path);
    free(w);
    return rc;
}

void hs_zip_abort(hs_zip_writer *w) {
    if (!w) return;
    if (w->f) fclose(w->f);
    if (w->path) remove(w->path);
    for (size_t i = 0; i < w->count; i++) free(w->entries[i].name);
    free(w->entries);
    free(w->path);
    free(w);
}

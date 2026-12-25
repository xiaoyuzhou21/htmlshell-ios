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
    uint64_t size;
    uint64_t localOff;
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

static int begin_entry(hs_zip_writer *w, const char *arcName,
                       uint32_t crc, uint64_t size) {
    if (w->failed) return 1;
    // Validate everything the 16/32-bit fields cannot represent
    // before writing a single byte of this entry: a truncated name
    // length or a 65536th entry used to produce a corrupt archive
    // that only failed at finish, after partial output.
    if (!arcName || !arcName[0] || strlen(arcName) > 0xFFFF ||
        w->count >= 0xFFFF) { w->failed = 1; return 1; }
    if (size > 0xFFFFFFFFULL || w->offset > 0xFFFFFFFFULL ||
        size > 0xFFFFFFFFULL - w->offset) { w->failed = 1; return 1; }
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
    e->localOff = w->offset;
    dos_now(&e->dosTime, &e->dosDate);
    size_t nameLen = strlen(arcName);
    wr32(w->f, 0x04034b50);
    wr16(w->f, 20);              // version needed
    wr16(w->f, 0x800);           // UTF-8 filename flag
    wr16(w->f, 0);               // stored
    wr16(w->f, e->dosTime);
    wr16(w->f, e->dosDate);
    wr32(w->f, crc);
    wr32(w->f, (uint32_t)size);  // compressed == stored size
    wr32(w->f, (uint32_t)size);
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
    if (begin_entry(w, arcName, crc, len) != 0) return 1;
    if (len && fwrite(data, 1, len, w->f) != len) { w->failed = 1; return 1; }
    w->offset += len;
    return 0;
}

int hs_zip_add_file(hs_zip_writer *w, const char *arcName, const char *diskPath) {
    if (!w || w->failed || !arcName || !diskPath) return 1;
    FILE *in = fopen(diskPath, "rb");
    if (!in) { w->failed = 1; return 1; }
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
    if (begin_entry(w, arcName, crc, size) != 0) {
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
        wr16(w->f, 0x800);
        wr16(w->f, 0);
        wr16(w->f, e->dosTime);
        wr16(w->f, e->dosDate);
        wr32(w->f, e->crc);
        wr32(w->f, (uint32_t)e->size);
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

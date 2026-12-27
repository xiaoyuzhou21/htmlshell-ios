// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
#include "unzip_min.h"

#include <errno.h>
#include <fcntl.h>
#include <iconv.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <time.h>
#include <unistd.h>
#include <utime.h>
#include <zlib.h>

#define HS_MAX_ENTRIES 20000
/* 解压总量 512MB、单文件 256MB，与桌面 zip.js LIMITS 对齐
 * （原总量 2GB，审计 P2 收紧；正常大站不受影响）。 */
#define HS_MAX_TOTAL_BYTES (512ULL * 1024 * 1024)
#define HS_MAX_FILE_BYTES (256ULL * 1024 * 1024)
/* zip 炸弹：>128MB 且压缩比 >100:1（真站文本约 3-10:1）。 */
#define HS_BOMB_MIN_BYTES (128ULL * 1024 * 1024)
#define HS_BOMB_RATIO 100ULL
#define HS_MAX_NAME 1024
#define HS_MAX_CD_BYTES (64ULL * 1024 * 1024)

static int fail(char *errBuf, size_t errLen, const char *msg) {
    if (errBuf && errLen > 0) snprintf(errBuf, errLen, "%s", msg);
    return 1;
}
static int failf(char *errBuf, size_t errLen, const char *fmt, const char *arg) {
    if (errBuf && errLen > 0) snprintf(errBuf, errLen, fmt, arg);
    return 1;
}

static uint16_t rd16(const unsigned char *p) {
    return (uint16_t)(p[0] | (p[1] << 8));
}
static uint32_t rd32(const unsigned char *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) |
           ((uint32_t)p[3] << 24);
}

// mkdir -p for a directory path. Existing components that are
// symlinks or non-directories are refused (lstat, never followed):
// a pre-planted symlink parent inside the extraction root must not
// redirect writes outside it. Ancestors above the caller's root
// may legitimately be symlinks (iOS /var -> /private/var), so the
// entry-parent variant below only verifies components at/below
// the extraction root.
static int make_dirs_checked(const char *path, const char *root) {
    char tmp[4096];
    size_t len = strlen(path);
    if (len == 0 || len >= sizeof(tmp)) return -1;
    memcpy(tmp, path, len + 1);
    size_t rootLen = root ? strlen(root) : 0;
    for (size_t i = 1; i <= len; i++) {
        if (tmp[i] == '/' || tmp[i] == '\0') {
            char save = tmp[i];
            tmp[i] = '\0';
            if (mkdir(tmp, 0755) != 0 && errno != EEXIST) return -1;
            if (!root || i >= rootLen) {
                struct stat st;
                if (lstat(tmp, &st) != 0 || S_ISLNK(st.st_mode) ||
                    !S_ISDIR(st.st_mode))
                    return -1;
            }
            tmp[i] = save;
        }
    }
    return 0;
}
static int make_dirs(const char *path) {
    char tmp[4096];
    size_t len = strlen(path);
    if (len == 0 || len >= sizeof(tmp)) return -1;
    memcpy(tmp, path, len + 1);
    for (size_t i = 1; i < len; i++) {
        if (tmp[i] == '/') {
            tmp[i] = '\0';
            if (mkdir(tmp, 0755) != 0 && errno != EEXIST) return -1;
            tmp[i] = '/';
        }
    }
    if (mkdir(tmp, 0755) != 0 && errno != EEXIST) return -1;
    return 0;
}

static int valid_utf8(const unsigned char *s, size_t n) {
    size_t i = 0;
    while (i < n) {
        unsigned char c = s[i];
        if (c < 0x80) { i++; continue; }
        int extra;
        uint32_t cp;
        if ((c & 0xE0) == 0xC0) { extra = 1; cp = c & 0x1F; if (cp < 2) return 0; }
        else if ((c & 0xF0) == 0xE0) { extra = 2; cp = c & 0x0F; }
        else if ((c & 0xF8) == 0xF0) { extra = 3; cp = c & 0x07; }
        else return 0;
        if (i + extra >= n + 1 || i + extra > n - 1) {
            if (i + (size_t)extra >= n) return 0;
        }
        for (int k = 1; k <= extra; k++) {
            if ((s[i + k] & 0xC0) != 0x80) return 0;
            cp = (cp << 6) | (s[i + k] & 0x3F);
        }
        if (extra == 2 && cp < 0x800) return 0;
        if (extra == 3 && (cp < 0x10000 || cp > 0x10FFFF)) return 0;
        if (cp >= 0xD800 && cp <= 0xDFFF) return 0;
        i += extra + 1;
    }
    return 1;
}

// Decode an entry name to UTF-8. Returns malloc'd string or NULL.
static char *decode_name(const unsigned char *raw, size_t len, int utf8Flag) {
    if (utf8Flag || valid_utf8(raw, len)) {
        char *out = malloc(len + 1);
        if (!out) return NULL;
        memcpy(out, raw, len);
        out[len] = '\0';
        return out;
    }
    // Legacy Chinese zip: name bytes are GBK/GB18030.
    iconv_t cd = iconv_open("UTF-8", "GB18030");
    if (cd == (iconv_t)-1) return NULL;
    size_t outCap = len * 3 + 8;
    char *out = malloc(outCap);
    if (!out) { iconv_close(cd); return NULL; }
    char *inPtr = (char *)raw;
    size_t inLeft = len;
    char *outPtr = out;
    size_t outLeft = outCap - 1;
    size_t r = iconv(cd, &inPtr, &inLeft, &outPtr, &outLeft);
    iconv_close(cd);
    if (r == (size_t)-1 && inLeft > 0) { free(out); return NULL; }
    *outPtr = '\0';
    return out;
}

// Validate a relative entry path, aligned with desktop
// shared.js sanitizeEntryPath: rejects absolute paths, "..",
// drive letters, colon (NTFS ADS), control chars, segments
// ending in dot/space (Windows strips them: ".. " lands as
// parent traversal) and Windows reserved device names.
// Normalises backslashes to slashes. Modifies in place.
static int hs_reserved_segment(const char *p, size_t len) {
    // Base name before first dot, ASCII case-insensitive.
    size_t base = 0;
    while (base < len && p[base] != '.') base++;
    char buf[8];
    if (base == 0 || base >= sizeof(buf)) return 0;
    for (size_t i = 0; i < base; i++) {
        char c = p[i];
        if (c >= 'A' && c <= 'Z') c = (char)(c - 'A' + 'a');
        buf[i] = c;
    }
    buf[base] = '\0';
    if (strcmp(buf, "con") == 0 || strcmp(buf, "prn") == 0 ||
        strcmp(buf, "aux") == 0 || strcmp(buf, "nul") == 0)
        return 1;
    if (base == 4 && (strncmp(buf, "com", 3) == 0 ||
                      strncmp(buf, "lpt", 3) == 0) &&
        buf[3] >= '1' && buf[3] <= '9')
        return 1;
    return 0;
}
static int safe_relative_path(char *path) {
    if (!path[0] || path[0] == '/' || path[0] == '\\') return 0;
    for (char *p = path; *p; p++) if (*p == '\\') *p = '/';
    // Reject drive-letter style "C:/..."
    if (path[0] && path[1] == ':') return 0;
    const char *p = path;
    int anySegment = 0;
    while (*p) {
        const char *slash = strchr(p, '/');
        size_t compLen = slash ? (size_t)(slash - p) : strlen(p);
        if (compLen > 0 &&
            !(compLen == 1 && p[0] == '.')) {
            anySegment = 1;
            if (compLen == 2 && p[0] == '.' && p[1] == '.')
                return 0;
            if (p[compLen - 1] == '.' ||
                p[compLen - 1] == ' ')
                return 0;
            for (size_t i = 0; i < compLen; i++) {
                unsigned char c = (unsigned char)p[i];
                if (c < 0x20 || c == 0x7f || c == ':')
                    return 0;
            }
            if (hs_reserved_segment(p, compLen)) return 0;
        }
        if (!slash) break;
        p = slash + 1;
    }
    return anySegment;
}

static time_t dos_time_to_unix(uint16_t dosTime, uint16_t dosDate) {
    if (dosDate == 0) return 0;
    struct tm tmv;
    memset(&tmv, 0, sizeof(tmv));
    tmv.tm_year = ((dosDate >> 9) & 0x7F) + 80;   // years since 1900 (1980 base)
    tmv.tm_mon  = ((dosDate >> 5) & 0x0F) - 1;
    tmv.tm_mday = dosDate & 0x1F;
    tmv.tm_hour = (dosTime >> 11) & 0x1F;
    tmv.tm_min  = (dosTime >> 5) & 0x3F;
    tmv.tm_sec  = (dosTime & 0x1F) * 2;
    tmv.tm_isdst = -1;
    if (tmv.tm_mon < 0 || tmv.tm_mon > 11 || tmv.tm_mday < 1) return 0;
    return mktime(&tmv);
}

// v3.4: central directory is streamed entry-by-entry from disk
// instead of malloc'ing the whole directory (was up to 64 MiB for a
// crafted archive). Only the current entry's name (<=64 KiB by the
// format) and the first 1 KiB of its extra field (enough for the
// ZIP64 sizes, which lead the extra field in practice) are held.
typedef struct {
    uint16_t flags, method, dosTime, dosDate;
    uint32_t crc, extAttrs;
    uint64_t compSize, rawSize, localOff;
    uint16_t nameLen, extraLen, commentLen;
    unsigned char *rawName;      // malloc'd, caller frees
    unsigned char extra[1024];
    uint16_t extraRead;
} hs_cd_entry;

// Returns 0 on success, -1 if the directory is corrupt/truncated.
static int read_cd_entry(FILE *f, uint64_t cdOffset, uint64_t cdSize,
                         uint64_t pos, hs_cd_entry *e, uint64_t *nextPos) {
    memset(e, 0, sizeof(*e));
    if (pos + 46 > cdSize) return -1;
    unsigned char head[46];
    if (fseek(f, (long)(cdOffset + pos), SEEK_SET) != 0) return -1;
    if (fread(head, 1, 46, f) != 46 || rd32(head) != 0x02014b50) return -1;
    e->flags = rd16(head + 8);
    e->method = rd16(head + 10);
    e->dosTime = rd16(head + 12);
    e->dosDate = rd16(head + 14);
    e->crc = rd32(head + 16);
    e->compSize = rd32(head + 20);
    e->rawSize = rd32(head + 24);
    e->nameLen = rd16(head + 28);
    e->extraLen = rd16(head + 30);
    e->commentLen = rd16(head + 32);
    e->extAttrs = rd32(head + 38);
    e->localOff = rd32(head + 42);
    uint64_t total = 46ULL + e->nameLen + e->extraLen + e->commentLen;
    if (pos + total > cdSize) return -1;
    if (e->nameLen > 0) {
        e->rawName = malloc(e->nameLen);
        if (!e->rawName) return -1;
        if (fread(e->rawName, 1, e->nameLen, f) != e->nameLen) {
            free(e->rawName); e->rawName = NULL; return -1;
        }
    }
    e->extraRead = e->extraLen < sizeof(e->extra)
        ? e->extraLen : (uint16_t)sizeof(e->extra);
    if (e->extraRead > 0 &&
        fread(e->extra, 1, e->extraRead, f) != e->extraRead) {
        free(e->rawName); e->rawName = NULL; return -1;
    }
    // ZIP64 extra (0x0001): rawSize, compSize, localOff in order,
    // only for fields that are 0xFFFFFFFF.
    if (e->rawSize == 0xFFFFFFFFULL || e->compSize == 0xFFFFFFFFULL ||
        e->localOff == 0xFFFFFFFFULL) {
        // q must be wider than uint16_t: a crafted sz=65532 used to
        // wrap q back to 0 and spin forever (P0-2). Every extra field
        // must fit inside the bytes actually read; anything else is
        // a corrupt directory, not a skippable quirk.
        size_t q = 0;
        int resolved = 0;
        while (q + 4 <= e->extraRead) {
            uint16_t tag = rd16(e->extra + q);
            uint16_t sz = rd16(e->extra + q + 2);
            if (q + 4 + (size_t)sz > e->extraRead) {
                free(e->rawName); e->rawName = NULL; return -1;
            }
            if (tag == 0x0001) {
                const unsigned char *v = e->extra + q + 4;
                const unsigned char *vend = v + sz;
                if (e->rawSize == 0xFFFFFFFFULL) {
                    if (v + 8 > vend) break;
                    e->rawSize = (uint64_t)rd32(v) |
                                 ((uint64_t)rd32(v + 4) << 32); v += 8;
                }
                if (e->compSize == 0xFFFFFFFFULL) {
                    if (v + 8 > vend) break;
                    e->compSize = (uint64_t)rd32(v) |
                                  ((uint64_t)rd32(v + 4) << 32); v += 8;
                }
                if (e->localOff == 0xFFFFFFFFULL) {
                    if (v + 8 > vend) break;
                    e->localOff = (uint64_t)rd32(v) |
                                  ((uint64_t)rd32(v + 4) << 32); v += 8;
                }
                resolved = 1;
                break;
            }
            q += 4 + (size_t)sz;
        }
        if (!resolved) {
            // ZIP64 sentinel(s) with no usable ZIP64 extra in the
            // bytes read (missing, truncated, or beyond the 1 KiB
            // window): refuse instead of trusting sentinel sizes.
            free(e->rawName); e->rawName = NULL; return -1;
        }
    }
    if (nextPos) *nextPos = pos + total;
    return 0;
}

// Duplicate / colliding entry names (exact, ASCII case-insensitive,
// backslash-normalised) are rejected: last-wins overwriting let a
// second manifest.json/index.html silently replace the confirmed
// one, and case collisions overwrite on APFS.
typedef struct {
    char **names;
    size_t count, cap;
} hs_seen_names;
// Collision key: backslash-normalised, ASCII case-folded, and
// Unicode-normalisation-folded so NFC/NFD twins (e.g. U+00E9
// vs e + U+0301) collide here instead of overwriting each
// other on normalisation-insensitive filesystems (APFS).
// Folding: combining marks (U+0300-036F, U+20D0-20FF) are
// dropped and precomposed Latin letters map to their base
// letter; other codepoints pass through (lowercased where
// ASCII). This is a collision detector, not a full NFC
// implementation -- false positives only refuse the archive.
static uint32_t hs_utf8_decode(const unsigned char *s, size_t n,
                               size_t *used) {
    if (n == 0) { *used = 0; return 0; }
    unsigned char c = s[0];
    if (c < 0x80) { *used = 1; return c; }
    int extra;
    uint32_t cp;
    if ((c & 0xE0) == 0xC0) { extra = 1; cp = c & 0x1F; }
    else if ((c & 0xF0) == 0xE0) { extra = 2; cp = c & 0x0F; }
    else if ((c & 0xF8) == 0xF0) { extra = 3; cp = c & 0x07; }
    else { *used = 1; return c; }
    if ((size_t)extra >= n) { *used = 1; return c; }
    for (int k = 1; k <= extra; k++) {
        if ((s[k] & 0xC0) != 0x80) { *used = 1; return c; }
        cp = (cp << 6) | (s[k] & 0x3F);
    }
    *used = (size_t)extra + 1;
    return cp;
}
static char hs_latin_base(uint32_t cp) {
    // Latin-1 Supplement + Latin Extended-A precomposed letters
    // folded to base ASCII (both cases). 0 = no folding.
    if ((cp >= 0xC0 && cp <= 0xC5) || (cp >= 0xE0 && cp <= 0xE5) ||
        (cp >= 0x100 && cp <= 0x105)) return 'a';
    if (cp == 0xC6 || cp == 0xE6) return 'a'; // ae ligature ~ a
    if (cp == 0xC7 || cp == 0xE7 ||
        (cp >= 0x106 && cp <= 0x10D)) return 'c';
    if ((cp >= 0x10E && cp <= 0x111) || cp == 0xD0 || cp == 0xF0)
        return 'd';
    if ((cp >= 0xC8 && cp <= 0xCB) || (cp >= 0xE8 && cp <= 0xEB) ||
        (cp >= 0x112 && cp <= 0x11B)) return 'e';
    if (cp >= 0x11C && cp <= 0x123) return 'g';
    if (cp >= 0x124 && cp <= 0x127) return 'h';
    if ((cp >= 0xCC && cp <= 0xCF) || (cp >= 0xEC && cp <= 0xEF) ||
        (cp >= 0x128 && cp <= 0x131)) return 'i';
    if (cp == 0x134 || cp == 0x135) return 'j';
    if (cp == 0x136 || cp == 0x137) return 'k';
    if (cp >= 0x139 && cp <= 0x142) return 'l';
    if (cp == 0xD1 || cp == 0xF1 ||
        (cp >= 0x143 && cp <= 0x14B)) return 'n';
    if ((cp >= 0xD2 && cp <= 0xD6) || (cp >= 0xF2 && cp <= 0xF6) ||
        (cp >= 0x14C && cp <= 0x151) || cp == 0xD8 || cp == 0xF8)
        return 'o';
    if (cp == 0x152 || cp == 0x153) return 'o'; // oe ligature ~ o
    if (cp >= 0x154 && cp <= 0x159) return 'r';
    if (cp >= 0x15A && cp <= 0x161) return 's';
    if (cp == 0xDF) return 's';
    if (cp >= 0x162 && cp <= 0x167) return 't';
    if ((cp >= 0xD9 && cp <= 0xDC) || (cp >= 0xF9 && cp <= 0xFC) ||
        (cp >= 0x168 && cp <= 0x173)) return 'u';
    if (cp == 0xDD || cp == 0xFD || cp == 0xFF ||
        cp == 0x176 || cp == 0x177) return 'y';
    if (cp == 0xDE || cp == 0xFE) return 't';
    if (cp >= 0x179 && cp <= 0x17E) return 'z';
    return 0;
}
static char *hs_normalised_name_key(const char *name) {
    size_t len = strlen(name);
    while (len > 0 && name[len - 1] == '/') len--;
    char *key = malloc(len + 1);
    if (!key) return NULL;
    size_t out = 0;
    size_t i = 0;
    while (i < len) {
        size_t used = 1;
        uint32_t cp = hs_utf8_decode(
            (const unsigned char *)name + i, len - i, &used);
        if ((cp >= 0x300 && cp <= 0x36F) ||
            (cp >= 0x20D0 && cp <= 0x20FF)) {
            i += used; // combining mark: NFD twin folds away
            continue;
        }
        char base = hs_latin_base(cp);
        if (base) {
            key[out++] = base;
        } else if (cp < 0x80) {
            char c = (char)cp;
            if (c == '\\') c = '/';
            if (c >= 'A' && c <= 'Z') c = (char)(c - 'A' + 'a');
            key[out++] = c;
        } else {
            memcpy(key + out, name + i, used);
            out += used;
        }
        i += used;
    }
    key[out] = '\0';
    return key;
}
// Returns 1 if name is new (and records it), 0 if duplicate, -1 OOM.
static int hs_seen_names_add(hs_seen_names *seen, const char *name) {
    char *key = hs_normalised_name_key(name);
    if (!key) return -1;
    for (size_t i = 0; i < seen->count; i++) {
        if (strcmp(seen->names[i], key) == 0) { free(key); return 0; }
    }
    if (seen->count == seen->cap) {
        size_t ncap = seen->cap ? seen->cap * 2 : 64;
        char **nn = realloc(seen->names, ncap * sizeof(*nn));
        if (!nn) { free(key); return -1; }
        seen->names = nn;
        seen->cap = ncap;
    }
    seen->names[seen->count++] = key;
    return 1;
}
static void hs_seen_names_free(hs_seen_names *seen) {
    for (size_t i = 0; i < seen->count; i++) free(seen->names[i]);
    free(seen->names);
    seen->names = NULL;
    seen->count = seen->cap = 0;
}

int hs_unzip2(const char *zipPath, const char *destDir,
              char *errBuf, size_t errLen,
              hs_unzip_progress_fn progress, void *progressCtx,
              hs_unzip_result *result) {
    if (!zipPath || !destDir)
        return fail(errBuf, errLen, "ZIP 路径无效");
    hs_unzip_result localResult;
    memset(&localResult, 0, sizeof(localResult));
    if (!result) result = &localResult;
    memset(result, 0, sizeof(*result));
    FILE *f = fopen(zipPath, "rb");
    if (!f) return fail(errBuf, errLen, "打不开 ZIP 文件");
    fseek(f, 0, SEEK_END);
    long fileSizeL = ftell(f);
    if (fileSizeL < 22) { fclose(f); return fail(errBuf, errLen, "文件太小，不是有效的 ZIP"); }
    uint64_t fileSize = (uint64_t)fileSizeL;

    // --- locate End Of Central Directory ---
    uint64_t tailLen = fileSize < (22 + 65536) ? fileSize : (22 + 65536);
    unsigned char *tail = malloc(tailLen);
    if (!tail) { fclose(f); return fail(errBuf, errLen, "内存不足"); }
    fseek(f, (long)(fileSize - tailLen), SEEK_SET);
    if (fread(tail, 1, tailLen, f) != tailLen) {
        free(tail); fclose(f);
        return fail(errBuf, errLen, "读取 ZIP 失败");
    }
    long eocdPos = -1;
    for (long i = (long)tailLen - 22; i >= 0; i--) {
        if (rd32(tail + i) == 0x06054b50) {
            uint16_t commentLen = rd16(tail + i + 20);
            if (i + 22 + commentLen == (long)tailLen) { eocdPos = i; break; }
        }
    }
    if (eocdPos < 0) {
        free(tail); fclose(f);
        return fail(errBuf, errLen, "找不到 ZIP 目录（可能不是 ZIP，或文件损坏）");
    }
    const unsigned char *eocd = tail + eocdPos;
    uint32_t totalEntries = rd16(eocd + 10);
    uint64_t cdSize = rd32(eocd + 12);
    uint64_t cdOffset = rd32(eocd + 16);
    // Read every EOCD field into locals before freeing tail: eocd
    // points into it (reading after free was a heap-use-after-free
    // on every archive, caught by ASan in round-2 review).
    uint16_t diskNo = rd16(eocd + 4);
    uint16_t cdStartDisk = rd16(eocd + 6);
    uint16_t entriesThisDisk = rd16(eocd + 8);
    free(tail);

    if (totalEntries == 0xFFFF || cdOffset == 0xFFFFFFFFULL ||
        cdSize == 0xFFFFFFFFULL || diskNo != 0 ||
        cdStartDisk != 0 || entriesThisDisk != totalEntries) {
        fclose(f);
        return fail(errBuf, errLen, "ZIP64 整包暂不支持，请重新压缩为普通 ZIP");
    }
    if (totalEntries > HS_MAX_ENTRIES) {
        fclose(f);
        return fail(errBuf, errLen, "ZIP 内文件太多（超过 20000 个）");
    }
    if (cdSize > HS_MAX_CD_BYTES) {
        fclose(f);
        return fail(errBuf, errLen, "ZIP 目录过大，疑似损坏或恶意构造，已拒绝");
    }
    if (cdOffset > fileSize || cdSize > fileSize - cdOffset) {
        fclose(f);
        return fail(errBuf, errLen, "ZIP 目录损坏");
    }

    setvbuf(f, NULL, _IOFBF, 256 * 1024);
    {
        struct stat dst;
        if (lstat(destDir, &dst) == 0 &&
            (S_ISLNK(dst.st_mode) || !S_ISDIR(dst.st_mode))) {
            fclose(f);
            return fail(errBuf, errLen,
                        "ZIP 解压目标是符号链接/非目录，已拒绝");
        }
    }
    if (make_dirs(destDir) != 0) {
        fclose(f);
        return fail(errBuf, errLen, "无法创建解压目录");
    }
    // Reused streaming buffers (stored + deflate share them).
    unsigned char *inBuf = malloc(128 * 1024);
    unsigned char *outBuf = malloc(128 * 1024);
    if (!inBuf || !outBuf) {
        free(inBuf); free(outBuf); fclose(f);
        return fail(errBuf, errLen, "内存不足");
    }

    // Pre-scan central directory (streamed): totals for progress +
    // zip-bomb ratio.
    {
        uint64_t scanPos = 0;
        uint64_t declaredTotal = 0;
        uint64_t declaredComp = 0;
        int fileEntries = 0;
        int scanCorrupt = 0;
        for (uint32_t i = 0; i < totalEntries; i++) {
            hs_cd_entry e;
            uint64_t nextPos = scanPos;
            if (read_cd_entry(f, cdOffset, cdSize, scanPos, &e,
                              &nextPos) != 0) { scanCorrupt = 1; break; }
            int isDirEntry = e.nameLen > 0 &&
                             e.rawName[e.nameLen - 1] == '/';
            if (!isDirEntry) {
                fileEntries++;
                // Saturating adds: two 2^63 declarations used to wrap
                // the totals back under every cap (preflight bypass).
                declaredTotal = declaredTotal > HS_MAX_TOTAL_BYTES ||
                        e.rawSize > HS_MAX_TOTAL_BYTES - declaredTotal
                    ? HS_MAX_TOTAL_BYTES + 1 : declaredTotal + e.rawSize;
                declaredComp = declaredComp > HS_MAX_TOTAL_BYTES ||
                        e.compSize > HS_MAX_TOTAL_BYTES - declaredComp
                    ? HS_MAX_TOTAL_BYTES + 1 : declaredComp + e.compSize;
            }
            free(e.rawName);
            scanPos = nextPos;
        }
        if (scanCorrupt) {
            free(inBuf); free(outBuf); fclose(f);
            return fail(errBuf, errLen, "ZIP 目录条目损坏");
        }
        result->totalEntries = fileEntries;
        result->totalBytes = declaredTotal;
        if (declaredTotal > HS_MAX_TOTAL_BYTES) {
            free(inBuf); free(outBuf); fclose(f);
            return fail(errBuf, errLen, "ZIP 解压后太大（超过 512MB），已拒绝");
        }
        // Extreme compression ratio at large scale = zip bomb pattern
        // (declared compressed size 0 with a huge output is the
        // same pattern, not an exemption).
        if (declaredTotal > HS_BOMB_MIN_BYTES &&
            (declaredComp == 0 ||
             declaredTotal / declaredComp > HS_BOMB_RATIO)) {
            free(inBuf); free(outBuf); fclose(f);
            return fail(errBuf, errLen, "ZIP 压缩比异常（疑似 zip 炸弹），已拒绝");
        }
    }

    hs_seen_names seenNames;
    memset(&seenNames, 0, sizeof(seenNames));
    // 已写出文件清单：拒绝/取消时全部 unlink，不留 staging
    // 残留给调用方擦屁股（审计 P2；空目录由调用方删 staging）。
    hs_seen_names writtenPaths;
    memset(&writtenPaths, 0, sizeof(writtenPaths));
    uint64_t totalOut = 0;      // declared uncompressed, cumulative
    uint64_t totalWritten = 0;  // actual bytes written, cumulative
    int extracted = 0;
    int skipped = 0;
    uint64_t pos = 0;
    int rc = 0;

    for (uint32_t idx = 0; idx < totalEntries && rc == 0; idx++) {
        hs_cd_entry entry;
        uint64_t nextPos = pos;
        if (read_cd_entry(f, cdOffset, cdSize, pos, &entry,
                          &nextPos) != 0) {
            rc = fail(errBuf, errLen, "ZIP 目录条目损坏");
            break;
        }
        pos = nextPos;
        uint16_t flags    = entry.flags;
        uint16_t method   = entry.method;
        uint16_t dosTime  = entry.dosTime;
        uint16_t dosDate  = entry.dosDate;
        uint32_t crc      = entry.crc;
        uint64_t compSize = entry.compSize;
        uint64_t rawSize  = entry.rawSize;
        uint16_t nameLen  = entry.nameLen;
        uint32_t extAttrs = entry.extAttrs;
        uint64_t localOff = entry.localOff;
        const unsigned char *rawName = entry.rawName;

        if (nameLen == 0 || nameLen > HS_MAX_NAME) {
            free(entry.rawName);
            rc = fail(errBuf, errLen, "ZIP 内有空文件名或文件名过长，已拒绝");
            break;
        }
        // Embedded NUL: decode_name would truncate at the NUL (a
        // single 0x00 name byte decoded to "" and name[-1] was read).
        if (memchr(rawName, 0, nameLen) != NULL) {
            free(entry.rawName);
            rc = fail(errBuf, errLen, "ZIP 内文件名含非法字符，已拒绝");
            break;
        }
        // Local-header consistency, checked while the raw CD name is
        // still at hand: name bytes, method and flags must agree
        // with the central directory (CD/local differential packs
        // otherwise confirm one entry and extract another).
        int rawIsDir = rawName[nameLen - 1] == '/';
        if (!rawIsDir) {
            unsigned char lh[30];
            if (localOff > fileSize || fileSize - localOff < 30 ||
                fseek(f, (long)localOff, SEEK_SET) != 0 ||
                fread(lh, 1, 30, f) != 30 || rd32(lh) != 0x04034b50 ||
                rd16(lh + 8) != method ||
                (rd16(lh + 6) & ~0x0008) != (flags & ~0x0008) ||
                rd16(lh + 26) != nameLen) {
                free(entry.rawName);
                rc = fail(errBuf, errLen, "ZIP 本地文件头与目录不一致，已拒绝");
                break;
            }
            unsigned char *localName = malloc(nameLen);
            if (!localName ||
                fread(localName, 1, nameLen, f) != nameLen ||
                memcmp(localName, rawName, nameLen) != 0) {
                free(localName);
                free(entry.rawName);
                rc = fail(errBuf, errLen, "ZIP 本地文件头与目录不一致，已拒绝");
                break;
            }
            free(localName);
        }
        char *name = decode_name(rawName, nameLen, (flags & 0x800) != 0);
        free(entry.rawName); entry.rawName = NULL;
        if (!name) { rc = fail(errBuf, errLen, "ZIP 内文件名编码无法识别"); break; }
        if (name[0] == '\0') {
            free(name);
            rc = fail(errBuf, errLen, "ZIP 内有空文件名，已拒绝");
            break;
        }
        // Control characters in names are never legitimate site files.
        {
            int badName = 0;
            for (const unsigned char *p = (const unsigned char *)name; *p; p++)
                if (*p < 0x20 || *p == 0x7f) { badName = 1; break; }
            if (badName) {
                free(name);
                rc = fail(errBuf, errLen, "ZIP 内文件名含非法字符，已拒绝");
                break;
            }
        }

        int isDir = name[strlen(name) - 1] == '/';
        // Skip macOS metadata.
        if (strncmp(name, "__MACOSX/", 9) == 0 ||
            strcmp(name, ".DS_Store") == 0 ||
            strstr(name, "/.DS_Store") != NULL) {
            skipped++;
            free(name);
            continue;
        }
        if (!safe_relative_path(name)) {
            rc = failf(errBuf, errLen, "ZIP 内有不安全路径，已拒绝：%s", name);
            free(name);
            break;
        }
        if (!isDir) {
            int added = hs_seen_names_add(&seenNames, name);
            if (added == 0) {
                rc = failf(errBuf, errLen,
                           "ZIP 内有重复文件，已拒绝：%s", name);
                free(name);
                break;
            }
            if (added < 0) {
                rc = fail(errBuf, errLen, "内存不足");
                free(name);
                break;
            }
        }
        // Symlink and other non-regular entries (FIFO/device/socket)
        // reject the whole archive, per the package spec; silently
        // skipping them produced sites with missing files.
        uint32_t unixMode = extAttrs >> 16;
        uint32_t fileType = unixMode & 0170000;
        if (fileType == 0120000) {
            rc = failf(errBuf, errLen,
                       "ZIP 内含符号链接，已拒绝：%s", name);
            free(name);
            break;
        }
        if (fileType != 0 && fileType != 0100000 && fileType != 0040000) {
            rc = failf(errBuf, errLen,
                       "ZIP 内含特殊文件，已拒绝：%s", name);
            free(name);
            break;
        }
        if (flags & 0x1) {
            rc = failf(errBuf, errLen, "ZIP 有加密文件，本壳不支持密码 ZIP：%s。请先在原处解压后重新打包为无密码 ZIP 再导入", name);
            free(name);
            break;
        }

        char outPath[4096];
        if (snprintf(outPath, sizeof(outPath), "%s/%s", destDir, name) >= (int)sizeof(outPath)) {
            rc = fail(errBuf, errLen, "ZIP 内路径太长");
            free(name);
            break;
        }

        if (isDir) {
            // strip trailing slash for mkdir
            size_t l = strlen(outPath);
            if (l > 0 && outPath[l - 1] == '/') outPath[l - 1] = '\0';
            if (make_dirs_checked(outPath, destDir) != 0) {
                rc = failf(errBuf, errLen,
                           "ZIP 解压路径父级是符号链接/非目录，已拒绝：%s",
                           name);
                free(name);
                break;
            }
            free(name);
            continue;
        }

        if (rawSize > HS_MAX_FILE_BYTES) {
            rc = fail(errBuf, errLen,
                      "ZIP 内单文件太大（超过 256MB），已拒绝");
            free(name);
            break;
        }
        if (rawSize > HS_MAX_TOTAL_BYTES - totalOut) {
            rc = fail(errBuf, errLen, "ZIP 解压后太大（超过 512MB）");
            free(name);
            break;
        }
        totalOut += rawSize;
        if (totalOut > HS_MAX_TOTAL_BYTES) {
            rc = fail(errBuf, errLen, "ZIP 解压后太大（超过 512MB）");
            free(name);
            break;
        }
        // Per-entry ratio cap (desktop/Android aligned): one entry
        // over 16MB at >100:1 is a bomb pattern on its own.
        if (rawSize > 16ULL * 1024 * 1024 &&
            (compSize == 0 || rawSize / compSize > HS_BOMB_RATIO)) {
            rc = fail(errBuf, errLen,
                      "ZIP 压缩比异常（疑似 zip 炸弹），已拒绝");
            free(name);
            break;
        }
        if (method == 0 && compSize != rawSize) {
            rc = failf(errBuf, errLen,
                       "ZIP 存储条目大小不一致，已拒绝：%s", name);
            free(name);
            break;
        }
        if (method != 0 && method != 8) {
            const char *methodName = method == 12 ? "bzip2" :
                                     method == 14 ? "LZMA" :
                                     method == 93 ? "zstd" :
                                     method == 95 ? "xz" : "未知";
            char msg[1200];
            snprintf(msg, sizeof(msg),
                     "ZIP 压缩方式不支持（%s，只支持 stored/deflate）：%s。"
                     "请重新压缩为普通 ZIP（deflate）再导入", methodName, name);
            rc = fail(errBuf, errLen, msg);
            free(name);
            break;
        }

        // --- local header ---
        unsigned char lh[30];
        fseek(f, (long)localOff, SEEK_SET);
        if (fread(lh, 1, 30, f) != 30 || rd32(lh) != 0x04034b50) {
            rc = failf(errBuf, errLen, "ZIP 本地文件头损坏：%s", name);
            free(name);
            break;
        }
        uint16_t lNameLen = rd16(lh + 26);
        uint16_t lExtraLen = rd16(lh + 28);
        uint64_t dataOff = localOff + 30 + lNameLen + lExtraLen;
        if (dataOff < localOff || dataOff > fileSize ||
            compSize > fileSize - dataOff) {
            rc = failf(errBuf, errLen, "ZIP 文件数据不完整：%s", name);
            free(name);
            break;
        }

        // parent dirs
        char parent[4096];
        snprintf(parent, sizeof(parent), "%s", outPath);
        char *lastSlash = strrchr(parent, '/');
        if (lastSlash) {
            *lastSlash = '\0';
            if (make_dirs_checked(parent, destDir) != 0) {
                rc = failf(errBuf, errLen,
                           "ZIP 解压路径父级是符号链接/非目录，已拒绝：%s",
                           name);
                free(name);
                break;
            }
        }

        if (progress && progress(progressCtx, extracted, result->totalEntries,
                                 totalWritten, result->totalBytes, name)) {
            result->cancelled = 1;
            rc = 2;
            fail(errBuf, errLen, "已取消导入");
            free(name);
            break;
        }
        // O_EXCL|O_NOFOLLOW: never write through a pre-existing
        // symlink or over an earlier entry in the staging tree.
        int outFD = open(outPath, O_WRONLY | O_CREAT | O_EXCL |
                        O_NOFOLLOW, 0644);
        FILE *out = outFD >= 0 ? fdopen(outFD, "wb") : NULL;
        if (!out && outFD >= 0) close(outFD);
        if (out) setvbuf(out, NULL, _IOFBF, 128 * 1024);
        if (!out) {
            rc = failf(errBuf, errLen, "无法写入文件：%s", name);
            free(name);
            break;
        }

        uint32_t crcActual = crc32(0L, Z_NULL, 0);
        uint64_t written = 0;
        uint64_t nextCancelCheck = 16ULL * 1024 * 1024;
        fseek(f, (long)dataOff, SEEK_SET);

        if (method == 0) {
            uint64_t remaining = compSize;
            while (remaining > 0 && rc == 0) {
                size_t want = remaining > 128 * 1024
                    ? 128 * 1024 : (size_t)remaining;
                size_t got = fread(inBuf, 1, want, f);
                if (got == 0) { rc = failf(errBuf, errLen, "ZIP 读取中断：%s", name); break; }
                if (got > rawSize - written) {
                    rc = failf(errBuf, errLen,
                               "ZIP 实际解压量超过声明大小，已中止：%s", name);
                    break;
                }
                if (fwrite(inBuf, 1, got, out) != got) {
                    rc = failf(errBuf, errLen, "无法写入文件：%s", name);
                    break;
                }
                crcActual = crc32(crcActual, inBuf, (uInt)got);
                written += got;
                if (totalWritten + written > HS_MAX_TOTAL_BYTES) {
                    rc = fail(errBuf, errLen, "ZIP 实际解压总量超过 512MB，已中止");
                    break;
                }
                if (progress && written >= nextCancelCheck) {
                    nextCancelCheck += 16ULL * 1024 * 1024;
                    if (progress(progressCtx, extracted, result->totalEntries,
                                 totalWritten + written, result->totalBytes, name)) {
                        result->cancelled = 1;
                        rc = 2;
                        fail(errBuf, errLen, "已取消导入");
                        break;
                    }
                }
                remaining -= got;
            }
        } else {
            z_stream zs;
            memset(&zs, 0, sizeof(zs));
            if (inflateInit2(&zs, -MAX_WBITS) != Z_OK) {
                fclose(out);
                rc = fail(errBuf, errLen, "解压引擎初始化失败");
                free(name);
                break;
            }
            uint64_t remaining = compSize;
            int zret = Z_OK;
            while (zret == Z_OK) {
                if (zs.avail_in == 0) {
                    if (remaining == 0) { zret = Z_BUF_ERROR; break; }
                    size_t want = remaining > 128 * 1024
                        ? 128 * 1024 : (size_t)remaining;
                    size_t got = fread(inBuf, 1, want, f);
                    if (got == 0) { zret = Z_BUF_ERROR; break; }
                    remaining -= got;
                    zs.next_in = inBuf;
                    zs.avail_in = (uInt)got;
                }
                // Never produce more than the declared size (+1 byte
                // of slack to detect overflow): a lying entry is
                // stopped before the excess reaches disk.
                uint64_t room = rawSize - written;
                uInt outCap = room >= 128 * 1024
                    ? 128 * 1024 : (uInt)(room + 1);
                zs.next_out = outBuf;
                zs.avail_out = outCap;
                zret = inflate(&zs, Z_NO_FLUSH);
                size_t produced = outCap - zs.avail_out;
                if (produced > room) {
                    rc = failf(errBuf, errLen,
                               "ZIP 实际解压量超过声明大小，已中止：%s", name);
                    break;
                }
                if (produced > 0) {
                    if (fwrite(outBuf, 1, produced, out) != produced) {
                        rc = failf(errBuf, errLen, "无法写入文件：%s", name);
                        break;
                    }
                    crcActual = crc32(crcActual, outBuf, (uInt)produced);
                    written += produced;
                    if (totalWritten + written > HS_MAX_TOTAL_BYTES) { zret = Z_BUF_ERROR; break; }
                    if (progress && written >= nextCancelCheck) {
                        nextCancelCheck += 16ULL * 1024 * 1024;
                        if (progress(progressCtx, extracted, result->totalEntries,
                                     totalWritten + written, result->totalBytes, name)) {
                            result->cancelled = 1;
                            rc = 2;
                            fail(errBuf, errLen, "已取消导入");
                            break;
                        }
                    }
                }
                if (zret != Z_OK && zret != Z_STREAM_END) break;
            }
            inflateEnd(&zs);
            if (rc != 0) {
                // cancelled / size-lie / write error: keep that message
            } else if (zret != Z_STREAM_END) {
                rc = failf(errBuf, errLen, "ZIP 解压失败（deflate 数据损坏）：%s", name);
            }
        }
        if (fclose(out) != 0 && rc == 0) {
            // Flush/close failure (disk full, IO error) means the
            // bytes may not be on disk: never report success.
            rc = failf(errBuf, errLen, "无法写入文件：%s", name);
        }

        if (rc == 0 && written != rawSize) {
            rc = failf(errBuf, errLen, "ZIP 解压大小不一致：%s", name);
        }
        if (rc == 0 && crcActual != crc) {
            rc = failf(errBuf, errLen, "ZIP CRC 校验失败（文件损坏）：%s", name);
        }
        if (rc != 0) {
            unlink(outPath); // never leave a partial/lying file behind
            free(name);
            break;
        }

        time_t mt = dos_time_to_unix(dosTime, dosDate);
        if (mt > 0) {
            struct utimbuf tb;
            tb.actime = mt;
            tb.modtime = mt;
            utime(outPath, &tb);
        }
        totalWritten += written;
        extracted++;
        // Record exact path for failure cleanup (key folding in
        // hs_seen_names_add would corrupt the path, so append
        // the raw string directly).
        {
            if (writtenPaths.count == writtenPaths.cap) {
                size_t ncap = writtenPaths.cap
                    ? writtenPaths.cap * 2 : 64;
                char **nn = realloc(writtenPaths.names,
                                    ncap * sizeof(*nn));
                if (nn) {
                    writtenPaths.names = nn;
                    writtenPaths.cap = ncap;
                }
            }
            if (writtenPaths.count < writtenPaths.cap) {
                size_t plen = strlen(outPath);
                char *copy = malloc(plen + 1);
                if (copy) {
                    memcpy(copy, outPath, plen + 1);
                    writtenPaths.names[writtenPaths.count++] =
                        copy;
                }
            }
        }
        if (progress && progress(progressCtx, extracted, result->totalEntries,
                                 totalWritten, result->totalBytes, name)) {
            result->cancelled = 1;
            rc = 2;
            fail(errBuf, errLen, "已取消导入");
            free(name);
            break;
        }
        free(name);
    }

    if (rc != 0) {
        for (size_t i = 0; i < writtenPaths.count; i++)
            unlink(writtenPaths.names[i]);
    }
    hs_seen_names_free(&writtenPaths);
    hs_seen_names_free(&seenNames);
    free(inBuf);
    free(outBuf);
    fclose(f);
    if (rc == 0 && extracted == 0) {
        rc = fail(errBuf, errLen, "ZIP 里没有可解压的文件");
    }
    result->extracted = extracted;
    result->skipped = skipped;
    return rc;
}

int hs_unzip(const char *zipPath, const char *destDir,
             char *errBuf, size_t errLen, int *fileCount) {
    hs_unzip_result r;
    int rc = hs_unzip2(zipPath, destDir, errBuf, errLen, NULL, NULL, &r);
    if (fileCount) *fileCount = r.extracted;
    return rc;
}

// Preflight: reuse the extractor's directory parsing by scanning the
// central directory directly (no extraction).
int hs_unzip_info(const char *zipPath, char *errBuf, size_t errLen,
                  int *totalEntries, uint64_t *totalBytes) {
    if (totalEntries) *totalEntries = 0;
    if (totalBytes) *totalBytes = 0;
    if (!zipPath) return fail(errBuf, errLen, "ZIP 路径无效");
    FILE *f = fopen(zipPath, "rb");
    if (!f) return fail(errBuf, errLen, "打不开 ZIP 文件");
    fseek(f, 0, SEEK_END);
    long fileSizeL = ftell(f);
    if (fileSizeL < 22) { fclose(f); return fail(errBuf, errLen, "文件太小，不是有效的 ZIP"); }
    uint64_t fileSize = (uint64_t)fileSizeL;
    uint64_t tailLen = fileSize < (22 + 65536) ? fileSize : (22 + 65536);
    unsigned char *tail = malloc(tailLen);
    if (!tail) { fclose(f); return fail(errBuf, errLen, "内存不足"); }
    fseek(f, (long)(fileSize - tailLen), SEEK_SET);
    if (fread(tail, 1, tailLen, f) != tailLen) {
        free(tail); fclose(f);
        return fail(errBuf, errLen, "读取 ZIP 失败");
    }
    long eocdPos = -1;
    for (long i = (long)tailLen - 22; i >= 0; i--) {
        if (rd32(tail + i) == 0x06054b50) {
            uint16_t commentLen = rd16(tail + i + 20);
            if (i + 22 + commentLen == (long)tailLen) { eocdPos = i; break; }
        }
    }
    if (eocdPos < 0) {
        free(tail); fclose(f);
        return fail(errBuf, errLen, "找不到 ZIP 目录（可能不是 ZIP，或文件损坏）");
    }
    const unsigned char *eocd = tail + eocdPos;
    uint32_t entries = rd16(eocd + 10);
    uint64_t cdSize = rd32(eocd + 12);
    uint64_t cdOffset = rd32(eocd + 16);
    // Locals before free(tail): eocd points into tail (UAF fix,
    // same as hs_unzip2 above).
    uint16_t diskNo = rd16(eocd + 4);
    uint16_t cdStartDisk = rd16(eocd + 6);
    uint16_t entriesThisDisk = rd16(eocd + 8);
    free(tail);
    if (entries == 0xFFFF || cdOffset == 0xFFFFFFFFULL ||
        cdSize == 0xFFFFFFFFULL || diskNo != 0 ||
        cdStartDisk != 0 || entriesThisDisk != entries) {
        fclose(f);
        return fail(errBuf, errLen, "ZIP64 整包暂不支持，请重新压缩为普通 ZIP");
    }
    if (entries > HS_MAX_ENTRIES) {
        fclose(f);
        return fail(errBuf, errLen, "ZIP 内文件太多（超过 20000 个）");
    }
    if (cdSize > HS_MAX_CD_BYTES || cdOffset > fileSize ||
        cdSize > fileSize - cdOffset) {
        fclose(f);
        return fail(errBuf, errLen, "ZIP 目录损坏或过大");
    }
    setvbuf(f, NULL, _IOFBF, 128 * 1024);
    uint64_t pos = 0;
    int files = 0;
    uint64_t total = 0;
    for (uint32_t i = 0; i < entries; i++) {
        hs_cd_entry e;
        uint64_t nextPos = pos;
        if (read_cd_entry(f, cdOffset, cdSize, pos, &e, &nextPos) != 0) {
            fclose(f);
            return fail(errBuf, errLen, "ZIP 目录条目损坏");
        }
        int isDirEntry = e.nameLen > 0 && e.rawName[e.nameLen - 1] == '/';
        if (!isDirEntry) {
            files++;
            total = total > HS_MAX_TOTAL_BYTES ||
                    e.rawSize > HS_MAX_TOTAL_BYTES - total
                ? HS_MAX_TOTAL_BYTES + 1 : total + e.rawSize;
        }
        free(e.rawName);
        pos = nextPos;
    }
    fclose(f);
    if (totalEntries) *totalEntries = files;
    if (totalBytes) *totalBytes = total;
    return 0;
}

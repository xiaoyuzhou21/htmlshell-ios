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
#define HS_MAX_TOTAL_BYTES (2ULL * 1024 * 1024 * 1024)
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

// mkdir -p for a directory path.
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

// Validate a relative entry path; rejects absolute paths and "..".
// Also normalises backslashes to slashes. Modifies in place.
static int safe_relative_path(char *path) {
    if (path[0] == '/' || path[0] == '\\') return 0;
    for (char *p = path; *p; p++) if (*p == '\\') *p = '/';
    // Reject drive-letter style "C:/..."
    if (path[0] && path[1] == ':') return 0;
    const char *p = path;
    while (*p) {
        const char *slash = strchr(p, '/');
        size_t compLen = slash ? (size_t)(slash - p) : strlen(p);
        if (compLen == 2 && p[0] == '.' && p[1] == '.') return 0;
        if (!slash) break;
        p = slash + 1;
    }
    return 1;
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
        uint16_t q = 0;
        while (q + 4 <= e->extraRead) {
            uint16_t tag = rd16(e->extra + q);
            uint16_t sz = rd16(e->extra + q + 2);
            if (tag == 0x0001) {
                const unsigned char *v = e->extra + q + 4;
                const unsigned char *vend = v + sz;
                if (vend > e->extra + e->extraRead)
                    vend = e->extra + e->extraRead;
                if (e->rawSize == 0xFFFFFFFFULL && v + 8 <= vend) {
                    e->rawSize = (uint64_t)rd32(v) |
                                 ((uint64_t)rd32(v + 4) << 32); v += 8;
                }
                if (e->compSize == 0xFFFFFFFFULL && v + 8 <= vend) {
                    e->compSize = (uint64_t)rd32(v) |
                                  ((uint64_t)rd32(v + 4) << 32); v += 8;
                }
                if (e->localOff == 0xFFFFFFFFULL && v + 8 <= vend) {
                    e->localOff = (uint64_t)rd32(v) |
                                  ((uint64_t)rd32(v + 4) << 32); v += 8;
                }
                break;
            }
            q += 4 + sz;
        }
    }
    if (nextPos) *nextPos = pos + total;
    return 0;
}

int hs_unzip2(const char *zipPath, const char *destDir,
              char *errBuf, size_t errLen,
              hs_unzip_progress_fn progress, void *progressCtx,
              hs_unzip_result *result) {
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
    free(tail);

    if (totalEntries == 0xFFFF || cdOffset == 0xFFFFFFFFULL) {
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
    if (cdOffset + cdSize > fileSize) {
        fclose(f);
        return fail(errBuf, errLen, "ZIP 目录损坏");
    }

    setvbuf(f, NULL, _IOFBF, 256 * 1024);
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
        for (uint32_t i = 0; i < totalEntries; i++) {
            hs_cd_entry e;
            uint64_t nextPos = scanPos;
            if (read_cd_entry(f, cdOffset, cdSize, scanPos, &e,
                              &nextPos) != 0) break;
            int isDirEntry = e.nameLen > 0 &&
                             e.rawName[e.nameLen - 1] == '/';
            if (!isDirEntry) {
                fileEntries++;
                declaredTotal += e.rawSize;
                declaredComp += e.compSize;
            }
            free(e.rawName);
            scanPos = nextPos;
        }
        result->totalEntries = fileEntries;
        result->totalBytes = declaredTotal;
        if (declaredTotal > HS_MAX_TOTAL_BYTES) {
            free(inBuf); free(outBuf); fclose(f);
            return fail(errBuf, errLen, "ZIP 解压后太大（超过 2GB），已拒绝");
        }
        // Extreme compression ratio at large scale = zip bomb pattern.
        if (declaredTotal > 512ULL * 1024 * 1024 && declaredComp > 0 &&
            declaredTotal / declaredComp > 500) {
            free(inBuf); free(outBuf); fclose(f);
            return fail(errBuf, errLen, "ZIP 压缩比异常（疑似 zip 炸弹），已拒绝");
        }
    }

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
            free(entry.rawName); skipped++; continue;
        }
        char *name = decode_name(rawName, nameLen, (flags & 0x800) != 0);
        free(entry.rawName); entry.rawName = NULL;
        if (!name) { rc = fail(errBuf, errLen, "ZIP 内文件名编码无法识别"); break; }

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
        // Symlink entries are rejected (unix mode in external attrs).
        uint32_t unixMode = extAttrs >> 16;
        if ((unixMode & 0170000) == 0120000) {
            skipped++;
            free(name);
            continue;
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
            make_dirs(outPath);
            free(name);
            continue;
        }

        totalOut += rawSize;
        if (totalOut > HS_MAX_TOTAL_BYTES) {
            rc = fail(errBuf, errLen, "ZIP 解压后太大（超过 2GB）");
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
        if (dataOff + compSize > fileSize) {
            rc = failf(errBuf, errLen, "ZIP 文件数据不完整：%s", name);
            free(name);
            break;
        }

        // parent dirs
        char parent[4096];
        snprintf(parent, sizeof(parent), "%s", outPath);
        char *lastSlash = strrchr(parent, '/');
        if (lastSlash) { *lastSlash = '\0'; make_dirs(parent); }

        if (progress && progress(progressCtx, extracted, result->totalEntries,
                                 totalWritten, result->totalBytes, name)) {
            result->cancelled = 1;
            rc = 2;
            fail(errBuf, errLen, "已取消导入");
            free(name);
            break;
        }
        FILE *out = fopen(outPath, "wb");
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
                if (fwrite(inBuf, 1, got, out) != got) {
                    rc = failf(errBuf, errLen, "无法写入文件：%s", name);
                    break;
                }
                crcActual = crc32(crcActual, inBuf, (uInt)got);
                written += got;
                if (totalWritten + written > HS_MAX_TOTAL_BYTES) {
                    rc = fail(errBuf, errLen, "ZIP 实际解压总量超过 2GB，已中止");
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
                zs.next_out = outBuf;
                zs.avail_out = 128 * 1024;
                zret = inflate(&zs, Z_NO_FLUSH);
                size_t produced = 128 * 1024 - zs.avail_out;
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
            if (rc == 2) {
                // cancelled mid-file; keep the cancel message
            } else if (zret != Z_STREAM_END) {
                rc = failf(errBuf, errLen, "ZIP 解压失败（deflate 数据损坏）：%s", name);
            }
        }
        fclose(out);

        if (rc == 0 && written != rawSize) {
            rc = failf(errBuf, errLen, "ZIP 解压大小不一致：%s", name);
        }
        if (rc == 0 && crc != 0 && crcActual != crc) {
            rc = failf(errBuf, errLen, "ZIP CRC 校验失败（文件损坏）：%s", name);
        }
        if (rc != 0) { free(name); break; }

        time_t mt = dos_time_to_unix(dosTime, dosDate);
        if (mt > 0) {
            struct utimbuf tb;
            tb.actime = mt;
            tb.modtime = mt;
            utime(outPath, &tb);
        }
        totalWritten += written;
        extracted++;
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
    free(tail);
    if (entries == 0xFFFF || cdOffset == 0xFFFFFFFFULL) {
        fclose(f);
        return fail(errBuf, errLen, "ZIP64 整包暂不支持，请重新压缩为普通 ZIP");
    }
    if (cdSize > HS_MAX_CD_BYTES || cdOffset + cdSize > fileSize) {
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
        if (read_cd_entry(f, cdOffset, cdSize, pos, &e, &nextPos) != 0)
            break;
        int isDirEntry = e.nameLen > 0 && e.rawName[e.nameLen - 1] == '/';
        if (!isDirEntry) {
            files++;
            total += e.rawSize;
        }
        free(e.rawName);
        pos = nextPos;
    }
    fclose(f);
    if (totalEntries) *totalEntries = files;
    if (totalBytes) *totalBytes = total;
    return 0;
}

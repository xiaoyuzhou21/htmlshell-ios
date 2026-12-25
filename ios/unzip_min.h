// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// unzip_min — minimal ZIP extractor (stored + deflate), no dependencies
// beyond zlib and iconv. Written for HTMLShell "全解析导入".
// Supports: central-directory parsing, ZIP64 size/offset extras,
// UTF-8 filenames (flag bit 11) with GB18030 fallback for legacy
// Chinese zips, CRC32 verification, path-traversal rejection,
// symlink rejection, encrypted-entry rejection.
// v3: progress callback + cancellation, skipped-entry reporting,
// cumulative actual-written cap, preflight info (entries/total size).
#ifndef UNZIP_MIN_H
#define UNZIP_MIN_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// Progress callback. Return non-zero to cancel extraction.
// doneFiles/totalFiles count regular-file entries; doneBytes/totalBytes
// are uncompressed bytes. currentName is the entry being extracted
// (UTF-8, may be NULL). Called on the extracting thread.
typedef int (*hs_unzip_progress_fn)(void *ctx, int doneFiles, int totalFiles,
                                    uint64_t doneBytes, uint64_t totalBytes,
                                    const char *currentName);

typedef struct {
    int extracted;       // files successfully extracted
    int skipped;         // entries skipped (symlink / over-long name / metadata)
    int totalEntries;    // regular-file entries in the archive
    uint64_t totalBytes; // declared uncompressed total
    int cancelled;       // 1 if cancelled via progress callback
} hs_unzip_result;

// Extract zipPath into destDir (created if needed).
// Returns 0 on success; 2 if cancelled; other non-zero on failure with a
// human-readable (Chinese) reason in errBuf. result may be NULL.
int hs_unzip2(const char *zipPath, const char *destDir,
              char *errBuf, size_t errLen,
              hs_unzip_progress_fn progress, void *progressCtx,
              hs_unzip_result *result);

// Preflight: parse the central directory only. Fills totalEntries and
// totalBytes (declared uncompressed size). Returns 0 on success.
int hs_unzip_info(const char *zipPath, char *errBuf, size_t errLen,
                  int *totalEntries, uint64_t *totalBytes);

// Back-compatible v2 entry point.
int hs_unzip(const char *zipPath, const char *destDir,
             char *errBuf, size_t errLen, int *fileCount);

#ifdef __cplusplus
}
#endif
#endif

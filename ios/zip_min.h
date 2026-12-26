// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial License 1.0.0 (commercial use requires written permission from the author)
// zip_min — minimal ZIP writer (UTF-8 names) for HTMLShell profile
// export / backup packages. No dependencies beyond zlib. Text-like
// entries (html/js/css/json/...) are deflated at level 6 — a
// realistic site corpus shrinks to ~31% — while already-compressed
// media and unknown extensions stay stored (no CPU/heat spent for
// ~0 gain). Streaming file deflate uses a data descriptor; all
// project readers take sizes from the central directory.
#ifndef ZIP_MIN_H
#define ZIP_MIN_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct hs_zip_writer hs_zip_writer;

// Create a new zip file at path (truncates). NULL on failure.
hs_zip_writer *hs_zip_create(const char *path);

// Add a regular file from disk under arcName (relative, '/'-separated).
// Returns 0 on success.
int hs_zip_add_file(hs_zip_writer *w, const char *arcName, const char *diskPath);

// Add an in-memory blob under arcName. Returns 0 on success.
int hs_zip_add_data(hs_zip_writer *w, const char *arcName,
                    const void *data, size_t len);

// Finish central directory and close. Returns 0 on success.
int hs_zip_finish(hs_zip_writer *w);

// Abort and delete the partial file.
void hs_zip_abort(hs_zip_writer *w);

#ifdef __cplusplus
}
#endif
#endif

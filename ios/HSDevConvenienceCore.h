/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 *
 * Developer-convenience pure logic (host-testable C, no Foundation):
 * clipboard HTML/URL classification for the one-tap import hint and
 * the recent-imports ordering rules. Mirrors Android
 * DevConvenience.java semantics.
 *
 * Nothing here imports anything or grants a permission: classifying
 * clipboard text only decides whether to SHOW a hint. The import
 * itself still goes through the normal confirmation flow
 * (overwrite confirm / undeclared-permission notice / .stardock
 * permission dialog), which this header cannot bypass.
 */
#ifndef HS_DEV_CONVENIENCE_CORE_H
#define HS_DEV_CONVENIENCE_CORE_H

#include <stddef.h>
#include <string.h>

enum {
    HS_CLIP_NONE = 0,
    HS_CLIP_HTML = 1,
    HS_CLIP_URL = 2
};

/* Clipboard text longer than this is never auto-hinted (the manual
 * paste/clipboard entries keep their own limits). */
#define HS_CLIP_MAX_HINT_BYTES (2 * 1024 * 1024)
/* Only the head is scanned for HTML markers/title. */
#define HS_CLIP_SCAN_BYTES 65536
#define HS_RECENT_MAX 8

static inline int hs_ascii_lower(int c) {
    return (c >= 'A' && c <= 'Z') ? c + ('a' - 'A') : c;
}

static inline int hs_is_space(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\r'
        || c == '\f' || c == '\v';
}

/* Case-insensitive substring search over the first n bytes. The
 * needle must already be lowercase ASCII. */
static inline int hs_contains_ci(const char *text, size_t n,
                                 const char *needle) {
    size_t m = strlen(needle);
    if (m == 0 || n < m) return 0;
    for (size_t i = 0; i + m <= n; i++) {
        size_t j = 0;
        while (j < m
               && hs_ascii_lower((unsigned char)text[i + j])
                   == needle[j]) {
            j++;
        }
        if (j == m) return 1;
    }
    return 0;
}

static inline int hs_starts_ci(const char *text, size_t n,
                               const char *prefix) {
    size_t m = strlen(prefix);
    if (n < m) return 0;
    for (size_t i = 0; i < m; i++) {
        if (hs_ascii_lower((unsigned char)text[i]) != prefix[i]) {
            return 0;
        }
    }
    return 1;
}

/**
 * Classify clipboard UTF-8 text. URL = a single http(s) token (a
 * link buried in prose is not auto-hinted). HTML = a doctype/html/
 * head/body marker, or a matched pair of block tags, so a stray
 * "<div>" in a chat message does not trigger the hint.
 * Returns HS_CLIP_*.
 */
static inline int hs_classify_clipboard(const char *text, size_t len) {
    if (!text || len == 0 || len > HS_CLIP_MAX_HINT_BYTES) {
        return HS_CLIP_NONE;
    }
    size_t begin = 0, end = len;
    while (begin < end && hs_is_space(text[begin])) begin++;
    while (end > begin && hs_is_space(text[end - 1])) end--;
    if (begin >= end) return HS_CLIP_NONE;
    const char *t = text + begin;
    size_t n = end - begin;
    if (n <= 4096
        && (hs_starts_ci(t, n, "http://")
            || hs_starts_ci(t, n, "https://"))) {
        int has_space = 0;
        for (size_t i = 0; i < n; i++) {
            if (hs_is_space(t[i])) { has_space = 1; break; }
        }
        if (!has_space) return HS_CLIP_URL;
    }
    size_t scan = n > HS_CLIP_SCAN_BYTES ? HS_CLIP_SCAN_BYTES : n;
    if (hs_contains_ci(t, scan, "<!doctype html")
        || hs_contains_ci(t, scan, "<html")
        || hs_contains_ci(t, scan, "<head")
        || hs_contains_ci(t, scan, "<body")) {
        return HS_CLIP_HTML;
    }
    static const char *const pairs[][2] = {
        {"<div", "</div>"},
        {"<script", "</script>"},
        {"<style", "</style>"},
        {"<section", "</section>"},
        {"<main", "</main>"},
    };
    for (size_t i = 0; i < sizeof(pairs) / sizeof(pairs[0]); i++) {
        if (hs_contains_ci(t, scan, pairs[i][0])
            && hs_contains_ci(t, scan, pairs[i][1])) {
            return HS_CLIP_HTML;
        }
    }
    return HS_CLIP_NONE;
}

/**
 * Extract the first <title>…</title> text into out (NUL-terminated,
 * whitespace-collapsed, byte-capped without splitting a UTF-8
 * sequence). Returns the byte length written (0 = no title).
 * Entities are left as-is except &amp; — display-only text.
 */
static inline size_t hs_extract_title(const char *text, size_t len,
                                      char *out, size_t out_cap) {
    if (!text || !out || out_cap < 2) return 0;
    out[0] = '\0';
    size_t scan = len > HS_CLIP_SCAN_BYTES ? HS_CLIP_SCAN_BYTES : len;
    /* Locate "<title" case-insensitively. */
    size_t open = (size_t)-1;
    for (size_t i = 0; i + 6 <= scan; i++) {
        if (hs_starts_ci(text + i, scan - i, "<title")) {
            open = i;
            break;
        }
    }
    if (open == (size_t)-1) return 0;
    size_t gt = open;
    while (gt < scan && text[gt] != '>') gt++;
    if (gt >= scan) return 0;
    size_t close = (size_t)-1;
    for (size_t i = gt + 1; i + 8 <= scan; i++) {
        if (hs_starts_ci(text + i, scan - i, "</title>")) {
            close = i;
            break;
        }
    }
    if (close == (size_t)-1 || close <= gt + 1) return 0;
    size_t written = 0;
    int pending_space = 0;
    for (size_t i = gt + 1; i < close; i++) {
        char c = text[i];
        if (hs_is_space(c)) {
            pending_space = written > 0;
            continue;
        }
        if (pending_space) {
            if (written + 1 >= out_cap) break;
            out[written++] = ' ';
            pending_space = 0;
        }
        if (written + 1 >= out_cap) break;
        out[written++] = c;
    }
    /* Do not leave a split UTF-8 tail. */
    while (written > 0
           && ((unsigned char)out[written - 1] & 0xC0) == 0x80) {
        written--;
    }
    if (written > 0
        && ((unsigned char)out[written - 1] & 0xE0) == 0xC0) {
        written--;
    }
    out[written] = '\0';
    return written;
}

/** FNV-1a over length + head/tail sample: cheap, stable. The
 *  "ignore this clipboard content" memory keys on this. */
static inline unsigned long long hs_clip_fingerprint(
        const char *text, size_t len) {
    unsigned long long hash = 0xcbf29ce484222325ULL;
    if (!text) return hash;
    size_t head = len < 4096 ? len : 4096;
    for (size_t i = 0; i < head; i++) {
        hash ^= (unsigned char)text[i];
        hash *= 0x100000001b3ULL;
    }
    size_t tail_begin = len > 1024 ? len - 1024 : head;
    if (tail_begin < head) tail_begin = head;
    for (size_t i = tail_begin; i < len; i++) {
        hash ^= (unsigned char)text[i];
        hash *= 0x100000001b3ULL;
    }
    hash ^= (unsigned long long)len;
    hash *= 0x100000001b3ULL;
    return hash;
}

/**
 * Recent-imports ordering rule, shared with Android: newest first,
 * deduped by profile id, capped at HS_RECENT_MAX. Given the stored
 * id list (newest first) and the id just imported, writes the new
 * order as indices into a virtual list where index -1 means "the
 * just-imported id" and 0..count-1 mean stored ids. Returns the
 * new count. Pure index math so it is host-testable; the caller
 * materialises dictionaries from it.
 */
static inline int hs_recent_push_order(const char *const *ids,
                                       int count,
                                       const char *new_id,
                                       int *order_out,
                                       int order_cap) {
    if (!new_id || !new_id[0] || !order_out || order_cap <= 0) {
        return 0;
    }
    int written = 0;
    order_out[written++] = -1;
    for (int i = 0; i < count && written < HS_RECENT_MAX
             && written < order_cap; i++) {
        if (!ids || !ids[i] || !ids[i][0]) continue;
        if (strcmp(ids[i], new_id) == 0) continue;
        order_out[written++] = i;
    }
    return written;
}

#endif /* HS_DEV_CONVENIENCE_CORE_H */

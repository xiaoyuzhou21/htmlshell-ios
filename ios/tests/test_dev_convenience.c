/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 *
 * Host tests for HSDevConvenienceCore.h (clipboard classification,
 * title extraction, fingerprint, recent-imports ordering).
 * Run via tests/run_tests.sh.
 */
#include <assert.h>
#include <stdio.h>
#include <string.h>

#include "../HSDevConvenienceCore.h"

static int passed = 0;
#define CHECK(cond, name) do { \
    if (!(cond)) { \
        fprintf(stderr, "FAIL: %s\n", name); \
        return 1; \
    } \
    passed++; \
    printf("ok - %s\n", name); \
} while (0)

static int classify(const char *s) {
    return hs_classify_clipboard(s, strlen(s));
}

int main(void) {
    CHECK(classify("") == HS_CLIP_NONE, "empty -> none");
    CHECK(classify("   \n ") == HS_CLIP_NONE, "blank -> none");
    CHECK(classify("hello world") == HS_CLIP_NONE,
          "plain text -> none");
    CHECK(classify("<div>hi") == HS_CLIP_NONE,
          "lone unclosed div -> none (no chat false positive)");
    CHECK(classify("<!DOCTYPE html><html><head><title>x</title>"
                   "</head><body>hi</body></html>") == HS_CLIP_HTML,
          "doctype -> html");
    CHECK(classify("<DIV class=\"a\">x</DIV>") == HS_CLIP_HTML,
          "paired div (any case) -> html");
    CHECK(classify("<script>var a=1;</script>") == HS_CLIP_HTML,
          "paired script -> html");
    CHECK(classify("https://example.com/app.stardock")
              == HS_CLIP_URL,
          "bare link -> url");
    CHECK(classify("  https://example.com/a.html \n")
              == HS_CLIP_URL,
          "padded bare link -> url");
    CHECK(classify("see https://example.com/a.html please")
              == HS_CLIP_NONE,
          "link buried in prose -> none");
    CHECK(classify("javascript:alert(1)") == HS_CLIP_NONE,
          "javascript: -> none");
    CHECK(hs_classify_clipboard(NULL, 0) == HS_CLIP_NONE,
          "null -> none");

    char title[128];
    const char *doc = "<html><head><title>  My   App </title>"
                      "</head></html>";
    size_t n = hs_extract_title(doc, strlen(doc),
                                title, sizeof(title));
    CHECK(n == strlen("My App") && strcmp(title, "My App") == 0,
          "title extracted + whitespace collapsed");
    CHECK(hs_extract_title("<p>none</p>", 11,
                           title, sizeof(title)) == 0,
          "no title -> empty");
    char tiny[4];
    hs_extract_title(doc, strlen(doc), tiny, sizeof(tiny));
    CHECK(strlen(tiny) < sizeof(tiny), "title respects cap");

    const char *a = "<html><body>a</body></html>";
    const char *b = "<html><body>b</body></html>";
    CHECK(hs_clip_fingerprint(a, strlen(a))
              == hs_clip_fingerprint(a, strlen(a)),
          "fingerprint stable for same content");
    CHECK(hs_clip_fingerprint(a, strlen(a))
              != hs_clip_fingerprint(b, strlen(b)),
          "fingerprint differs across content");

    const char *ids[] = {"p1", "p2", "p3"};
    int order[HS_RECENT_MAX];
    int count = hs_recent_push_order(ids, 3, "p2",
                                     order, HS_RECENT_MAX);
    CHECK(count == 3 && order[0] == -1 && order[1] == 0
              && order[2] == 2,
          "re-import dedupes and moves to front");
    count = hs_recent_push_order(ids, 3, "p9",
                                 order, HS_RECENT_MAX);
    CHECK(count == 4 && order[0] == -1 && order[3] == 2,
          "new profile prepends, order kept");
    const char *many[] = {"a", "b", "c", "d",
                          "e", "f", "g", "h", "i", "j"};
    count = hs_recent_push_order(many, 10, "z",
                                 order, HS_RECENT_MAX);
    CHECK(count == HS_RECENT_MAX, "recent capped");
    CHECK(hs_recent_push_order(ids, 3, "", order,
                               HS_RECENT_MAX) == 0,
          "empty id rejected");

    printf("ALL %d CHECKS PASSED\n", passed);
    return 0;
}

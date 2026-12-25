/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Share-card poster (content fission): a 1080x1440 image with the
 * package icon, name and author plus the public share link.
 * Curated picks link to the share page with their catalog id;
 * local-only content links to the install/share page and is
 * labelled as such (the content itself is not uploaded).
 *
 * No QR library is bundled (zero third-party dependencies) and a
 * hand-rolled QR encoder is out of scope for this version, so the
 * poster carries the link as readable text instead of a QR code.
 */
final class ShareCard {

    static final String SHARE_BASE =
            "https://xiaoyuzhou21.github.io/htmlshell-ios/share/";

    private ShareCard() {
    }

    /** Share link for a curated pick id, or the plain share page
     *  for local content (null/blank id). Pure (unit-tested). */
    static String linkFor(String catalogId) {
        if (catalogId == null || catalogId.trim().isEmpty()) {
            return SHARE_BASE;
        }
        try {
            return SHARE_BASE + "?id=" + URLEncoder.encode(
                    catalogId.trim(), "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return SHARE_BASE;
        }
    }

    /** Poster text bundle, localised by the caller. */
    static final class Labels {
        String byAuthor;      // e.g. "作者 %s" already formatted, or ""
        String localNote;     // shown for local-only content
        String openNote;      // shown above the link
        String footer;        // e.g. "星坞 StarDock"
    }

    /**
     * Render the poster. icon may be null (star placeholder).
     * name/author/link are length-capped and wrapped; nothing here
     * trusts catalog/profile strings beyond drawing them.
     */
    static Bitmap render(Bitmap icon, String name, String author,
                         String link, boolean localOnly,
                         Labels labels) {
        final int w = 1080;
        final int h = 1440;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Deep-navy gradient backdrop (design system 1.2).
        p.setShader(new LinearGradient(0, 0, w, h,
                new int[]{Color.rgb(10, 15, 36), Color.rgb(22, 32, 74),
                        Color.rgb(13, 43, 69)},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // Glass card.
        RectF card = new RectF(72, 120, w - 72, h - 120);
        p.setColor(Color.argb(38, 255, 255, 255));
        c.drawRoundRect(card, 56, 56, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f);
        p.setColor(Color.argb(110, 255, 255, 255));
        c.drawRoundRect(card, 56, 56, p);
        p.setStyle(Paint.Style.FILL);

        float cx = w / 2f;
        // Icon (rounded) or cream star placeholder.
        float iconSize = 300;
        RectF iconRect = new RectF(cx - iconSize / 2, 230,
                cx + iconSize / 2, 230 + iconSize);
        if (icon != null && !icon.isRecycled()) {
            Path clip = new Path();
            clip.addRoundRect(iconRect, 72, 72, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            c.drawBitmap(icon, null, iconRect, p);
            c.restore();
        } else {
            p.setColor(Color.argb(46, 255, 255, 255));
            c.drawRoundRect(iconRect, 72, 72, p);
            p.setColor(Color.rgb(255, 233, 168));
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(190);
            c.drawText("★", cx, 230 + iconSize / 2 + 68, p);
        }

        float y = 230 + iconSize + 118;
        // Name, wrapped to at most two lines.
        p.setColor(Color.rgb(245, 247, 255));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("sans-serif-medium",
                Typeface.BOLD));
        p.setTextSize(76);
        String safeName = cap(name, 60);
        if (safeName.isEmpty()) safeName = "StarDock";
        for (String line : wrap(safeName, p, w - 260, 2)) {
            c.drawText(line, cx, y, p);
            y += 92;
        }

        // Author line.
        String safeAuthor = cap(author, 40);
        if (!safeAuthor.isEmpty() && labels != null
                && labels.byAuthor != null
                && !labels.byAuthor.isEmpty()) {
            p.setTypeface(Typeface.create("sans-serif",
                    Typeface.NORMAL));
            p.setTextSize(42);
            p.setColor(Color.argb(200, 245, 247, 255));
            c.drawText(ellipsize(String.format(Locale.ROOT,
                    labels.byAuthor, safeAuthor), p, w - 260), cx, y, p);
            y += 66;
        }

        // Link block pinned near the card bottom: note + link text
        // (QR downgrade — see class doc).
        float linkY = h - 120 - 250;
        p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        p.setTextSize(40);
        p.setColor(Color.rgb(127, 231, 196));
        String note = localOnly
                ? (labels == null ? "" : labels.localNote)
                : (labels == null ? "" : labels.openNote);
        if (note != null && !note.isEmpty()) {
            for (String line : wrap(note, p, w - 280, 2)) {
                c.drawText(line, cx, linkY, p);
                linkY += 54;
            }
            linkY += 10;
        }
        p.setTextSize(38);
        p.setColor(Color.rgb(255, 233, 168));
        String safeLink = cap(link, 200);
        for (String line : wrap(safeLink, p, w - 280, 3)) {
            c.drawText(line, cx, linkY, p);
            linkY += 50;
        }

        // Footer brand.
        if (labels != null && labels.footer != null
                && !labels.footer.isEmpty()) {
            p.setTextSize(40);
            p.setColor(Color.argb(170, 245, 247, 255));
            c.drawText(labels.footer, cx, h - 120 - 64, p);
        }
        return bmp;
    }

    private static String cap(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    /** Greedy wrap by measured width (works for CJK without
     *  spaces); overflow past maxLines is ellipsised. */
    static List<String> wrap(String text, Paint paint, float maxWidth,
                             int maxLines) {
        List<String> lines = new ArrayList<>();
        String rest = text == null ? "" : text;
        while (!rest.isEmpty() && lines.size() < maxLines) {
            if (paint.measureText(rest) <= maxWidth) {
                lines.add(rest);
                rest = "";
                break;
            }
            int n = paint.breakText(rest, true, maxWidth, null);
            if (n <= 0) n = 1;
            // Prefer breaking at a space or '/' near the edge.
            int cut = n;
            for (int i = n - 1; i > n / 2; i--) {
                char ch = rest.charAt(i);
                if (ch == ' ' || ch == '/' || ch == '-') {
                    cut = i + 1;
                    break;
                }
            }
            lines.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        if (!rest.isEmpty() && !lines.isEmpty()) {
            int last = lines.size() - 1;
            lines.set(last, ellipsize(lines.get(last) + rest, paint,
                    maxWidth));
        }
        if (lines.isEmpty()) lines.add("");
        return lines;
    }

    private static String ellipsize(String text, Paint paint,
                                    float maxWidth) {
        if (paint.measureText(text) <= maxWidth) return text;
        int n = paint.breakText(text, true,
                maxWidth - paint.measureText("…"), null);
        return (n <= 0 ? "" : text.substring(0, n)) + "…";
    }
}

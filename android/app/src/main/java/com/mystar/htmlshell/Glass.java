/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;

/**
 * Liquid-glass approximation for the Android framework (1.2).
 *
 * Apple Liquid Glass layers, mapped to what framework views can do:
 *  - translucent fill so background colour shows through (the floating
 *    dock additionally gets a real RenderEffect backdrop blur +
 *    saturation boost on API 31+, see MainActivity.captureDockBackdrop);
 *  - specular gloss: a soft white sheen across the top half, brightest
 *    at the top edge, simulating mirror reflection on a curved surface;
 *  - gradient rim light: the stroke is a linear gradient, bright
 *    (near-white) at the top-left where light hits, fading to a faint
 *    tint at the bottom-right — the "edge highlight" of real glass;
 *  - inner shadow along the bottom edge + inner highlight along the
 *    top edge, giving the slab perceived thickness/refraction;
 *  - continuous ("squircle") corners: corner curves use a superellipse
 *    exponent instead of a circular arc, so curvature changes gradually
 *    into the straight edges like iOS continuous corners;
 *  - pressed state: brighter fill, stronger gloss and rim (glass under
 *    pressure catching more light), combined in MainActivity with a
 *    0.96 scale so taps feel like pressing into the material;
 *  - chromatic fringe: a cool (mint) inner rim toward the light and
 *    a warm (cream) one opposite, the colour split thick glass
 *    edges show (dispersion cue), plus a narrow specular band
 *    inside the broad sheen for a sharper mirror reflection.
 *    Android has no system refraction material; the dock's real
 *    RenderEffect backdrop blur (API 31+) is the closest base.
 *
 * Contrast rule: glass is only ever a surface. Text colours are chosen
 * by the caller against the *darkest/lightest* expected composite. The
 * dock follows the system mode (1.2.1): dark navy glass + white labels
 * in dark mode, milky-white glass + navy labels in light mode; in both
 * modes the overlay tint adapts to the sampled backdrop luminance so
 * labels stay readable over any imported site (see
 * MainActivity.dockOverlaySpec).
 */
final class Glass {

    private Glass() {
    }

    /**
     * Parameters for one glass surface. Fill and rim are multi-stop
     * directional gradients (design spec section 3.2/3.3): flat fills
     * and uniform strokes are exactly what made the old glass look
     * like frosted plastic, so they are not representable here.
     * Angles are CSS degrees (0 = up, 90 = right, 135 = bottom-right).
     */
    static final class Spec {
        float radiusPx;
        int[] fillColors;
        float[] fillPositions;
        float fillAngle = 135f;
        int[] rimColors;
        float[] rimPositions;
        float rimAngle = 140f;
        /** 0..255 peak alpha of the 115-degree specular sheen. */
        int glossAlpha = 87; // rgba(255,255,255,.34)
        /** 0..255 peak alpha of the bottom inner shadow. */
        int innerShadowAlpha = 60;
        /**
         * Mirror-rim width in physical pixels. Callers MUST pass a
         * density-converted value (MainActivity.dp(1)): the spec rim is
         * 1dp, and 1.2 shipped a raw 1f here, which rendered as a
         * ~0.25dp hairline on high-density screens (QA 1.2 section 7).
         * There is deliberately no default, so a raw-pixel rim cannot
         * be reintroduced by omission.
         */
        final float strokePx;

        Spec(float radiusPx, float strokePx, int[] fillColors,
             float[] fillPositions, int[] rimColors,
             float[] rimPositions) {
            this.radiusPx = radiusPx;
            this.strokePx = strokePx;
            this.fillColors = fillColors;
            this.fillPositions = fillPositions;
            this.rimColors = rimColors;
            this.rimPositions = rimPositions;
        }

        /** Convenience: two-stop fill, spec rim. */
        Spec(float radiusPx, float strokePx, int fillTop,
             int fillBottom, boolean dark) {
            this(radiusPx, strokePx, new int[]{fillTop, fillBottom},
                    null, rimStops(dark), rimPositions());
        }

        Spec gloss(int alpha, int innerShadow) {
            glossAlpha = alpha;
            innerShadowAlpha = innerShadow;
            return this;
        }

        /**
         * Pressed: sheen +0.18 alpha, rim highlight up to .95, fill
         * brightened — glass under pressure catching more light
         * (spec 3.5), combined with the 0.96 scale in MainActivity.
         */
        Spec pressed() {
            int[] fill = new int[fillColors.length];
            for (int i = 0; i < fill.length; i++) {
                fill[i] = brighten(fillColors[i], 22);
            }
            int[] rim = rimColors.clone();
            if (rim.length > 0) {
                rim[0] = Color.argb(242, Color.red(rim[0]),
                        Color.green(rim[0]), Color.blue(rim[0]));
            }
            Spec s = new Spec(radiusPx, strokePx, fill, fillPositions,
                    rim, rimPositions);
            s.fillAngle = fillAngle;
            s.rimAngle = rimAngle;
            s.glossAlpha = Math.min(255, glossAlpha + 46);
            s.innerShadowAlpha = innerShadowAlpha;
            return s;
        }

        private static int brighten(int color, int add) {
            return Color.argb(
                    Math.min(255, Color.alpha(color) + add),
                    Math.min(255, Color.red(color) + add),
                    Math.min(255, Color.green(color) + add),
                    Math.min(255, Color.blue(color) + add));
        }
    }

    /** Spec 3.3 mirror rim: white .95 -> .38 -> .08 -> mint .45 ->
     *  cream .75 at 140 degrees. Light mode alphas x0.8 (spec 3.6). */
    static int[] rimStops(boolean dark) {
        float k = dark ? 1f : 0.8f;
        return new int[]{
                Color.argb((int) (242 * k), 255, 255, 255),
                Color.argb((int) (97 * k), 255, 255, 255),
                Color.argb((int) (20 * k), 255, 255, 255),
                Color.argb((int) (115 * k), 127, 231, 196),
                Color.argb((int) (191 * k), 255, 233, 168)};
    }

    static float[] rimPositions() {
        return new float[]{0f, 0.28f, 0.52f, 0.78f, 1f};
    }

    /** Glass-strong (cards / hero), spec 3.2 + 3.6. */
    static Spec strong(float radiusPx, float strokePx, boolean dark) {
        if (dark) {
            return new Spec(radiusPx, strokePx,
                    new int[]{Color.argb(51, 255, 255, 255),
                            Color.argb(23, 255, 255, 255),
                            Color.argb(18, 127, 231, 196),
                            Color.argb(26, 255, 233, 168)},
                    new float[]{0f, 0.38f, 0.72f, 1f},
                    rimStops(true), rimPositions()).gloss(87, 70);
        }
        return new Spec(radiusPx, strokePx,
                new int[]{Color.argb(184, 255, 255, 255),
                        Color.argb(107, 255, 255, 255),
                        Color.argb(51, 127, 231, 196)},
                new float[]{0f, 0.45f, 1f},
                rimStops(false), rimPositions()).gloss(87, 26);
    }

    /** Glass-soft (cards / secondary rows), spec 3.2 + 3.6. */
    static Spec soft(float radiusPx, float strokePx, boolean dark) {
        if (dark) {
            return new Spec(radiusPx, strokePx,
                    new int[]{Color.argb(33, 255, 255, 255),
                            Color.argb(13, 255, 255, 255),
                            Color.argb(13, 127, 231, 196)},
                    new float[]{0f, 0.45f, 1f},
                    rimStops(true), rimPositions()).gloss(64, 52);
        }
        return new Spec(radiusPx, strokePx,
                new int[]{Color.argb(150, 255, 255, 255),
                        Color.argb(96, 255, 255, 255),
                        Color.argb(40, 127, 231, 196)},
                new float[]{0f, 0.45f, 1f},
                rimStops(false), rimPositions()).gloss(80, 20);
    }

    /**
     * Dialog glass (1.2.1): the same five-stop 140-degree mirror rim
     * and sheen as every other glass surface, over a near-opaque
     * directional fill so dialog text stays readable over any page
     * (fill alphas carried over from the old dialog_bg.xml). In 1.2
     * dialogs used that XML shape alone -- a single-colour stroke,
     * not a mirror rim; the XML is now only a pre-show fallback with
     * a three-stop gradient rim, and MainActivity.builder() replaces
     * the window background with this spec on every dialog.
     */
    static Spec dialog(float radiusPx, float strokePx, boolean dark) {
        if (dark) {
            return new Spec(radiusPx, strokePx,
                    new int[]{Color.argb(230, 27, 38, 80),
                            Color.argb(230, 22, 32, 74),
                            Color.argb(230, 14, 21, 51)},
                    new float[]{0f, 0.45f, 1f},
                    rimStops(true), rimPositions()).gloss(87, 64);
        }
        return new Spec(radiusPx, strokePx,
                new int[]{Color.argb(242, 246, 255, 255),
                        Color.argb(240, 234, 240, 254),
                        Color.argb(228, 235, 252, 242)},
                new float[]{0f, 0.45f, 1f},
                rimStops(false), rimPositions()).gloss(87, 26);
    }

    /** Non-interactive glass surface (cards, banners, inputs). */
    static Drawable surface(Spec spec) {
        return new GlassDrawable(spec);
    }

    /**
     * Interactive glass: pressed-state brightening + ripple clipped to
     * the squircle silhouette, so feedback never spills past the rim.
     */
    static Drawable button(Spec spec, int rippleColor) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                new GlassDrawable(spec.pressed()));
        states.addState(new int[]{}, new GlassDrawable(spec));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                states, new GlassDrawable(
                        maskSpec(spec.radiusPx, spec.strokePx)));
    }

    private static Spec maskSpec(float radiusPx, float strokePx) {
        Spec s = new Spec(radiusPx, strokePx,
                new int[]{Color.WHITE, Color.WHITE}, null,
                new int[]{Color.TRANSPARENT, Color.TRANSPARENT}, null);
        s.glossAlpha = 0;
        s.innerShadowAlpha = 0;
        return s;
    }

    /** Shift the sheen phase (-1..1) for the highlight-sweep animation. */
    static void setGlossShift(Drawable d, float shift) {
        if (d instanceof GlassDrawable) {
            ((GlassDrawable) d).glossShift = shift;
            d.invalidateSelf();
        }
    }

    /** Continuous-corner (superellipse) rounded-rect path. */
    static Path squirclePath(RectF r, float radiusPx) {
        float rad = Math.min(radiusPx, Math.min(r.width(), r.height()) / 2f);
        Path p = new Path();
        if (rad <= 0.5f) {
            p.addRect(r, Path.Direction.CW);
            return p;
        }
        // Corner centres; each corner is sampled from a superellipse
        // (|x|^n+|y|^n=1, n=4) so the curve meets the straight edges
        // tangentially with gradually changing curvature.
        float[][] corners = {
                {r.right - rad, r.top + rad, -90},    // top-right
                {r.right - rad, r.bottom - rad, 0},   // bottom-right
                {r.left + rad, r.bottom - rad, 90},   // bottom-left
                {r.left + rad, r.top + rad, 180},     // top-left
        };
        p.moveTo(r.left + rad, r.top);
        for (float[] c : corners) {
            float cx = c[0], cy = c[1], start = c[2];
            // Straight edge up to the corner start point.
            double a0 = Math.toRadians(start);
            p.lineTo(cx + rad * superellipse(Math.cos(a0)),
                    cy + rad * superellipse(Math.sin(a0)));
            int steps = 14;
            for (int i = 1; i <= steps; i++) {
                double a = Math.toRadians(start + 90.0 * i / steps);
                p.lineTo(cx + rad * superellipse(Math.cos(a)),
                        cy + rad * superellipse(Math.sin(a)));
            }
        }
        p.close();
        return p;
    }

    private static float superellipse(double v) {
        // sign(v) * |v|^(2/n) with n=4.
        return (float) (Math.signum(v) * Math.sqrt(Math.abs(v)));
    }

    /** Gradient endpoints for a CSS angle across rect r. */
    private static float[] gradientEnds(RectF r, float cssAngleDeg) {
        double a = Math.toRadians(cssAngleDeg);
        float dx = (float) Math.sin(a);
        float dy = (float) -Math.cos(a);
        float cx = r.centerX(), cy = r.centerY();
        float half = (Math.abs(r.width() * dx) + Math.abs(r.height() * dy)) / 2f;
        return new float[]{cx - dx * half, cy - dy * half,
                cx + dx * half, cy + dy * half};
    }

    private static final class GlassDrawable extends Drawable {
        private final Spec spec;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int alpha = 255;
        private ColorFilter colorFilter;
        /** Sheen phase shift for highlight sweep (-1..1). */
        float glossShift = 0f;

        // 1.3 allocation cache: draw() used to rebuild the squircle
        // path (56 line segments) plus four LinearGradients on every
        // frame for every glass surface. Bounds only change on layout,
        // so cache path + shaders keyed by bounds; the gloss shader is
        // additionally keyed by a quantized glossShift so the sweep
        // animation rebuilds at most ~50 shaders instead of one per
        // vsync, with no visible stepping.
        private Rect cachedBounds;
        private RectF cachedRect;
        private Path cachedPath;
        private Path cachedInnerPath;
        private RectF cachedInnerRect;
        private LinearGradient fillShader;
        private LinearGradient rimShader;
        private LinearGradient glossShader;
        private float glossShaderShift = Float.NaN;
        private LinearGradient innerShadowShader;
        private LinearGradient innerHighlightShader;
        private LinearGradient fringeShader;
        private Path cachedFringePath;

        GlassDrawable(Spec spec) {
            this.spec = spec;
        }

        private void ensureCache(Rect b) {
            if (cachedBounds != null && cachedBounds.equals(b)) return;
            cachedBounds = new Rect(b);
            float inset = spec.strokePx / 2f;
            cachedRect = new RectF(b.left + inset, b.top + inset,
                    b.right - inset, b.bottom - inset);
            cachedPath = squirclePath(cachedRect, spec.radiusPx);
            float[] fe = gradientEnds(cachedRect, spec.fillAngle);
            fillShader = new LinearGradient(fe[0], fe[1], fe[2], fe[3],
                    spec.fillColors, spec.fillPositions,
                    Shader.TileMode.CLAMP);
            float[] re = gradientEnds(cachedRect, spec.rimAngle);
            rimShader = new LinearGradient(re[0], re[1], re[2], re[3],
                    spec.rimColors, spec.rimPositions,
                    Shader.TileMode.CLAMP);
            glossShader = null;
            glossShaderShift = Float.NaN;
            float innerInset = spec.strokePx * 1.6f;
            cachedInnerRect = new RectF(cachedRect.left + innerInset,
                    cachedRect.top + innerInset,
                    cachedRect.right - innerInset,
                    cachedRect.bottom - innerInset);
            if (cachedInnerRect.width() > 0 && cachedInnerRect.height() > 0) {
                cachedInnerPath = squirclePath(cachedInnerRect,
                        Math.max(0, spec.radiusPx - innerInset));
                innerShadowShader = new LinearGradient(0, cachedRect.top,
                        0, cachedRect.bottom,
                        Color.argb(0, 10, 15, 36),
                        Color.argb(spec.innerShadowAlpha, 10, 15, 36),
                        Shader.TileMode.CLAMP);
                innerHighlightShader = new LinearGradient(0, cachedRect.top,
                        0, cachedRect.top + cachedRect.height() * 0.4f,
                        Color.argb(Math.min(255,
                                (int) (spec.glossAlpha * 2.2f)),
                                255, 255, 255),
                        Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP);
            } else {
                cachedInnerPath = null;
                innerShadowShader = null;
                innerHighlightShader = null;
            }
            // Chromatic fringe just inside the rim: mint toward
            // the light (top-left), cream opposite (bottom-right).
            float fringeInset = spec.strokePx * 1.1f;
            RectF fr = new RectF(cachedRect.left + fringeInset,
                    cachedRect.top + fringeInset,
                    cachedRect.right - fringeInset,
                    cachedRect.bottom - fringeInset);
            if (fr.width() > 0 && fr.height() > 0
                    && spec.glossAlpha > 0) {
                cachedFringePath = squirclePath(fr,
                        Math.max(0, spec.radiusPx - fringeInset));
                float[] fe2 = gradientEnds(fr, 140f);
                fringeShader = new LinearGradient(fe2[0], fe2[1],
                        fe2[2], fe2[3],
                        new int[]{Color.argb(90, 170, 240, 255),
                                Color.argb(0, 170, 240, 255),
                                Color.argb(0, 255, 220, 170),
                                Color.argb(80, 255, 220, 170)},
                        new float[]{0f, 0.35f, 0.65f, 1f},
                        Shader.TileMode.CLAMP);
            } else {
                cachedFringePath = null;
                fringeShader = null;
            }
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            ensureCache(b);
            RectF r = cachedRect;
            Path path = cachedPath;

            // 1) Directional translucent fill (135 deg, multi-stop):
            //    bright toward the light, mint/cream environment tint
            //    opposite. Never a flat fill (spec 3.2).
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(fillShader);
            paint.setAlpha(alpha);
            paint.setColorFilter(colorFilter);
            canvas.drawPath(path, paint);

            // Clip only when a clipped layer actually draws: the
            // save/clip/restore pair forces a layer boundary on
            // every glass surface every frame.
            boolean clipped = spec.glossAlpha > 0
                    || (cachedInnerPath != null
                            && r.height() > spec.strokePx * 24f);
            if (clipped) {
                canvas.save();
                canvas.clipPath(path);
            }

            // 2) Specular sheen at 115 deg: .34 -> .10 at 26% -> 0 at
            //    46% (spec 3.4). glossShift sweeps it during the dock
            //    expand/collapse so light flows over the surface.
            if (spec.glossAlpha > 0) {
                // Quantize to 8 steps: under the blur/tint the
                // sweep rebuilds at most 8 gradient shaders per
                // animation instead of one per vsync.
                float quantized = Math.round(glossShift * 8f) / 8f;
                if (glossShader == null || quantized != glossShaderShift) {
                    float[] ge = gradientEnds(r, 115f);
                    float shift = quantized * r.width() * 0.35f;
                    glossShader = new LinearGradient(
                            ge[0] + shift, ge[1], ge[2] + shift, ge[3],
                            new int[]{
                                    Color.argb(spec.glossAlpha, 255, 255, 255),
                                    Color.argb((int) (spec.glossAlpha * 0.29f),
                                            255, 255, 255),
                                    Color.argb(0, 255, 255, 255),
                                    Color.argb(0, 255, 255, 255)},
                            new float[]{0f, 0.26f, 0.46f, 1f},
                            Shader.TileMode.CLAMP);
                    glossShaderShift = quantized;
                }
                paint.setShader(glossShader);
                canvas.drawRect(r, paint);
            }

            // 3) Inner top highlight + inner bottom shadow (slab
            //    thickness, spec 3.4), gradient strokes just inside
            //    the rim, clipped to the silhouette.
            // Derived from the (density-converted) rim width, so the
            // inner highlight/shadow band scales with density too.
            float innerInset = spec.strokePx * 1.6f;
            // 1.8.2: skip the two inner gradient strokes on small
            // surfaces (pills/discs, < ~24dp tall): the band is a
            // couple of pixels there and invisible under the rim,
            // but each stroke is a full gradient path draw.
            if (cachedInnerPath != null
                    && r.height() > spec.strokePx * 24f) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(innerInset * 2f);
                if (spec.innerShadowAlpha > 0) {
                    paint.setShader(innerShadowShader);
                    canvas.drawPath(cachedInnerPath, paint);
                }
                paint.setShader(innerHighlightShader);
                canvas.drawPath(cachedInnerPath, paint);
            }
            if (clipped) canvas.restore();

            // 4) Mirror rim at 140 deg, five stops (spec 3.3): near
            //    white top-left, vanishing mid-curve, mint -> cream
            //    environment reflection bottom-right.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(spec.strokePx);
            paint.setShader(rimShader);
            canvas.drawPath(path, paint);
            // 5) Chromatic fringe inside the rim (dispersion cue).
            if (cachedFringePath != null && fringeShader != null) {
                paint.setStrokeWidth(spec.strokePx * 0.9f);
                paint.setShader(fringeShader);
                canvas.drawPath(cachedFringePath, paint);
            }
            paint.setShader(null);
        }

        @Override
        public void getOutline(Outline outline) {
            Rect b = getBounds();
            float rad = Math.min(spec.radiusPx,
                    Math.min(b.width(), b.height()) / 2f);
            outline.setRoundRect(b, rad);
            outline.setAlpha(0.9f);
        }

        @Override
        public void setAlpha(int alpha) {
            if (this.alpha == alpha) return;
            this.alpha = alpha;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            if (colorFilter == cf) return;
            colorFilter = cf;
            invalidateSelf();
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}

// 星坞 StarDock — performance mode / thermal governor core.
//
// Pure C (no Foundation/UIKit) so the mode-resolution, thermal
// downgrade and recovery-hysteresis rules are host-testable
// (tests/test_performance.c) and shared verbatim by main.m.
//
// Modes (user-selected, global default + optional per-profile):
//   0 performance  full glass, uncapped native animation frame
//                  rate, preload/warm-up on, largest caches
//   1 balanced     device-tier glass (the pre-existing automatic
//                  behaviour), 60fps native animations
//   2 saver        lite glass (no live blur), 30fps native
//                  animations, no perpetual animation, smallest
//                  caches, background work deferred
//
// Smart thermal control: the *effective* mode is the selected mode
// raised to a floor imposed by the device thermal state and Low
// Power Mode:
//   thermal nominal  -> no floor
//   thermal fair     -> at least balanced (performance steps down)
//   thermal serious  -> saver
//   thermal critical -> saver (plus cache purge / snapshot skip
//                       handled by the caller)
//   Low Power Mode   -> at least balanced
// Downgrades apply immediately. Upgrades (recovery) are stepwise
// and dwell-gated: the lower target must hold continuously for a
// per-step dwell (hs_perf_recovery_dwell), so a device hovering
// on a thermal boundary does not flap glass/frame-rate every few
// seconds. The dwell is asymmetric: leaving saver after serious
// or critical heat waits longer than the base dwell (the chassis
// is heat-soaked and re-entering saver seconds later is the flap
// users actually feel), while balanced -> performance after mere
// fair warmth recovers sooner. The user-selected mode itself is
// never rewritten.
#ifndef HS_PERFORMANCE_CORE_H
#define HS_PERFORMANCE_CORE_H

#ifdef __cplusplus
extern "C" {
#endif

typedef enum {
    HSPerfModePerformance = 0,
    HSPerfModeBalanced = 1,
    HSPerfModeSaver = 2,
} HSPerfMode;

// Mirrors NSProcessInfoThermalState ordering.
typedef enum {
    HSThermalNominal = 0,
    HSThermalFair = 1,
    HSThermalSerious = 2,
    HSThermalCritical = 3,
} HSThermalLevel;

// Seconds a cooler target must hold before each recovery step.
#define HS_PERF_RECOVERY_DWELL_SECONDS 20.0

static inline int hs_perf_clamp_mode(int mode) {
    if (mode < HSPerfModePerformance) return HSPerfModePerformance;
    if (mode > HSPerfModeSaver) return HSPerfModeSaver;
    return mode;
}

static inline int hs_perf_clamp_thermal(int thermal) {
    if (thermal < HSThermalNominal) return HSThermalNominal;
    if (thermal > HSThermalCritical) return HSThermalCritical;
    return thermal;
}

// Lowest (numerically highest) mode the environment allows.
static inline int hs_perf_floor(int thermal, int low_power) {
    int floor_mode = HSPerfModePerformance;
    switch (hs_perf_clamp_thermal(thermal)) {
        case HSThermalFair:
            floor_mode = HSPerfModeBalanced;
            break;
        case HSThermalSerious:
        case HSThermalCritical:
            floor_mode = HSPerfModeSaver;
            break;
        default:
            break;
    }
    if (low_power && floor_mode < HSPerfModeBalanced)
        floor_mode = HSPerfModeBalanced;
    return floor_mode;
}

// Mode the governor aims for right now, before hysteresis.
static inline int hs_perf_target(int selected, int thermal,
                                 int low_power) {
    int mode = hs_perf_clamp_mode(selected);
    int floor_mode = hs_perf_floor(thermal, low_power);
    return mode > floor_mode ? mode : floor_mode;
}

typedef struct {
    int effective;       // current effective HSPerfMode
    int initialized;     // 0 until the first update
    int pending_target;  // cooler target awaiting dwell, or -1
    double pending_since; // clock value when pending_target appeared
    int peak_thermal;    // hottest level seen while degraded by the
                         // environment (drives the recovery dwell)
} HSPerfGovernor;

// Dwell for one recovery step out of from_mode, given the hottest
// thermal level that forced the degradation. base is the caller's
// HS_PERF_RECOVERY_DWELL_SECONDS; scaling keeps tests able to use
// a short base without changing the shape of the policy.
static inline double hs_perf_recovery_dwell(double base, int from_mode,
                                            int peak_thermal) {
    if (base <= 0) return 0;
    switch (hs_perf_clamp_mode(from_mode)) {
        case HSPerfModeSaver:
            switch (hs_perf_clamp_thermal(peak_thermal)) {
                case HSThermalCritical: return base * 2.25; // 45s @20
                case HSThermalSerious:  return base * 1.5;  // 30s @20
                default:                return base;
            }
        case HSPerfModeBalanced:
            return base * 0.6; // 12s @20: fair warmth is mild
        default:
            return base;
    }
}

// Combined environmental pressure 0..4 for status UI / deferral
// decisions: thermal level plus a low-power bump, capped.
static inline int hs_perf_thermal_pressure(int thermal, int low_power) {
    int pressure = hs_perf_clamp_thermal(thermal) + (low_power ? 1 : 0);
    return pressure > 4 ? 4 : pressure;
}

static inline void hs_perf_governor_init(HSPerfGovernor *g) {
    g->effective = HSPerfModeBalanced;
    g->initialized = 0;
    g->pending_target = -1;
    g->pending_since = 0;
    g->peak_thermal = HSThermalNominal;
}

// Explicit selection change (user picked a mode, or switched to a
// profile with a different override): the next update adopts the
// target immediately instead of dwell-gating it — the dwell exists
// to stop thermal flapping, not to make the settings switch feel
// broken. The thermal/low-power floor still applies, so a user
// cannot force performance mode past a hot device.
static inline void hs_perf_governor_reset(HSPerfGovernor *g) {
    g->initialized = 0;
    g->pending_target = -1;
    g->peak_thermal = HSThermalNominal;
}

// Dwell governing the pending recovery step (for scheduling the
// wake-up timer); 0 when no recovery is pending.
static inline double hs_perf_governor_pending_dwell(
        const HSPerfGovernor *g, double base) {
    if (g->pending_target < 0) return 0;
    return hs_perf_recovery_dwell(base, g->effective, g->peak_thermal);
}

// Feed the current selection + environment + a monotonic clock
// (seconds). Returns the effective mode; *changed (if non-NULL) is
// set when the effective mode moved during this call. The first
// call adopts the target directly (launch state is not a "change"
// worth toasting about) and reports changed=0.
static inline int hs_perf_governor_update(HSPerfGovernor *g,
                                          int selected, int thermal,
                                          int low_power, double now,
                                          double dwell_seconds,
                                          int *changed) {
    int target = hs_perf_target(selected, thermal, low_power);
    int level = hs_perf_clamp_thermal(thermal);
    if (changed) *changed = 0;
    if (!g->initialized) {
        g->initialized = 1;
        g->effective = target;
        g->pending_target = -1;
        g->peak_thermal =
            target > hs_perf_clamp_mode(selected) ? level
                                                  : HSThermalNominal;
        return g->effective;
    }
    if (target > g->effective) {
        // Hotter / lower power: step down immediately, all the way.
        g->effective = target;
        g->pending_target = -1;
        if (level > g->peak_thermal) g->peak_thermal = level;
        if (changed) *changed = 1;
    } else if (target < g->effective) {
        // Cooler: recover one step per continuous dwell period.
        // The dwell scales with how hot the device got (peak) and
        // which step is being taken.
        double dwell = hs_perf_recovery_dwell(dwell_seconds,
                                              g->effective,
                                              g->peak_thermal);
        if (g->pending_target != target) {
            g->pending_target = target;
            g->pending_since = now;
        } else if (now - g->pending_since >= dwell) {
            g->effective -= 1;
            if (changed) *changed = 1;
            if (g->effective > target) {
                // Next step needs its own dwell.
                g->pending_since = now;
            } else {
                g->pending_target = -1;
                g->peak_thermal = HSThermalNominal;
            }
        }
    } else {
        g->pending_target = -1;
        // Still degraded by the environment (e.g. held in saver by
        // serious heat): keep tracking the peak for the eventual
        // recovery dwell. Fully recovered: forget it.
        if (target > hs_perf_clamp_mode(selected)) {
            if (level > g->peak_thermal) g->peak_thermal = level;
        } else {
            g->peak_thermal = HSThermalNominal;
        }
    }
    return g->effective;
}

// Per-mode cost budget. Every lever the shell can actually pull
// from native code lives here so the three modes stay coherent;
// web-content rendering itself is governed by WebKit + the system
// thermal/Low-Power display throttling.
typedef struct {
    int animation_fps;        // 0 = display maximum (ProMotion)
    int perpetual_animations; // star breathing etc.
    int data_detector_level;  // 2 all, 1 link+phone, 0 none
    int url_cache_memory_mb;  // native NSURLCache (update/sync/…)
    int url_cache_disk_mb;
    int thumb_cache_count;    // suspended-page preview cache
    int thumb_cache_cost_mb;
    int snapshot_width;       // suspended-page snapshot cap (pt)
    int snapshot_jpeg_percent;
    int scheme_chunk_kb;      // app:// file streaming chunk
    int scheme_fast_path_kb;  // app:// single-shot read ceiling
    int scheme_cache_mb;      // app:// L1 body-cache budget
    int scheme_max_concurrent; // app:// in-flight serve cap
    int preload_level;        // 2 warm pool+store, 1 pool, 0 none
    int update_check_delay_s; // silent launch update check delay
    int background_defer_min; // extra BG sync deferral
    double timer_tolerance_s; // coalescing for non-critical timers
    double save_coalesce_s;   // profile-store write debounce window
    double save_max_delay_s;  // hard cap: flush at least this often
} HSPerfParams;

static inline HSPerfParams hs_perf_params(int mode) {
    HSPerfParams p;
    switch (hs_perf_clamp_mode(mode)) {
        case HSPerfModePerformance:
            p.animation_fps = 0;
            p.perpetual_animations = 1;
            p.data_detector_level = 2;
            p.url_cache_memory_mb = 32;
            p.url_cache_disk_mb = 128;
            p.thumb_cache_count = 24;
            p.thumb_cache_cost_mb = 24;
            p.snapshot_width = 480;
            p.snapshot_jpeg_percent = 80;
            p.scheme_chunk_kb = 1024;
            p.scheme_fast_path_kb = 512;
            p.scheme_cache_mb = 24;
            p.scheme_max_concurrent = 16;
            p.preload_level = 2;
            p.update_check_delay_s = 3;
            p.background_defer_min = 0;
            p.timer_tolerance_s = 0.0;
            p.save_coalesce_s = 0.25;
            p.save_max_delay_s = 1.0;
            break;
        case HSPerfModeSaver:
            p.animation_fps = 30;
            p.perpetual_animations = 0;
            p.data_detector_level = 0;
            p.url_cache_memory_mb = 4;
            p.url_cache_disk_mb = 16;
            p.thumb_cache_count = 6;
            p.thumb_cache_cost_mb = 6;
            p.snapshot_width = 240;
            p.snapshot_jpeg_percent = 55;
            p.scheme_chunk_kb = 128;
            p.scheme_fast_path_kb = 128;
            p.scheme_cache_mb = 4;
            p.scheme_max_concurrent = 6;
            p.preload_level = 0;
            p.update_check_delay_s = 60;
            p.background_defer_min = 30;
            p.timer_tolerance_s = 0.5;
            p.save_coalesce_s = 0.6;
            p.save_max_delay_s = 2.0;
            break;
        case HSPerfModeBalanced:
        default:
            p.animation_fps = 60;
            p.perpetual_animations = 1;
            p.data_detector_level = 1;
            p.url_cache_memory_mb = 16;
            p.url_cache_disk_mb = 64;
            p.thumb_cache_count = 12;
            p.thumb_cache_cost_mb = 12;
            p.snapshot_width = 360;
            p.snapshot_jpeg_percent = 72;
            p.scheme_chunk_kb = 256;
            p.scheme_fast_path_kb = 256;
            p.scheme_cache_mb = 12;
            p.scheme_max_concurrent = 12;
            p.preload_level = 1;
            p.update_check_delay_s = 10;
            p.background_defer_min = 0;
            p.timer_tolerance_s = 0.1;
            p.save_coalesce_s = 0.35;
            p.save_max_delay_s = 1.5;
            break;
    }
    return p;
}

// Glass tier (0 full / 1 balanced / 2 lite) for an effective mode
// on a device whose automatic tier is device_tier. Balanced keeps
// the device tier exactly (no visual change for existing users);
// performance lifts one tier above the device default; saver is
// always lite. Manual glass-quality override and Reduce
// Transparency are applied by the caller, above this.
static inline int hs_perf_glass_tier(int effective_mode,
                                     int device_tier) {
    int tier = device_tier;
    if (tier < 0) tier = 0;
    if (tier > 2) tier = 2;
    switch (hs_perf_clamp_mode(effective_mode)) {
        case HSPerfModePerformance:
            return tier > 0 ? tier - 1 : 0;
        case HSPerfModeSaver:
            return 2;
        case HSPerfModeBalanced:
        default:
            return tier;
    }
}

// Native animation frame-rate range for an effective mode on a
// display whose maximum is display_max_fps (60 or 120 ProMotion).
// Preferred is the cap; minimum is half of it so Core Animation
// can step down under load instead of dropping whole frames.
// Saver's 30fps cap halves the compositor wake-ups of the
// perpetual/star and spring animations on any display.
typedef struct {
    float min_fps;
    float max_fps;
    float preferred_fps;
} HSFrameRateRange;

static inline HSFrameRateRange hs_perf_frame_rate_range(
        int effective_mode, float display_max_fps) {
    float display = display_max_fps > 0 ? display_max_fps : 60.0f;
    float cap;
    switch (hs_perf_clamp_mode(effective_mode)) {
        case HSPerfModePerformance: cap = display; break;
        case HSPerfModeSaver:       cap = 30.0f;   break;
        case HSPerfModeBalanced:
        default:                    cap = 60.0f;   break;
    }
    if (cap > display) cap = display;
    HSFrameRateRange r;
    r.max_fps = cap;
    r.preferred_fps = cap;
    r.min_fps = cap / 2.0f;
    return r;
}

// Glass layer budget per tier (0 full / 1 balanced / 2 lite): the
// single place that decides which layers exist, so applyGlassTier,
// the colour refresh and the install helper cannot drift apart.
// Live backdrop blur is the expensive offscreen pass; vibrancy a
// second one; gradient layers are cheap fills but still composite.
typedef struct {
    int blur;          // UIVisualEffectView backdrop blur
    int vibrancy;      // vibrancy sheen over the blur
    int tint;          // colour-bleed gradient
    int shade;         // bottom inner-shadow gradient
    int gloss;         // specular sheen gradient
    int inner_edge;    // secondary refraction edge
    int shadow_radius; // host shadow blur radius (pt)
} HSGlassParams;

static inline HSGlassParams hs_perf_glass_params(int tier) {
    HSGlassParams g;
    if (tier < 0) tier = 0;
    if (tier > 2) tier = 2;
    g.blur = tier < 2;
    g.vibrancy = tier < 1;
    g.tint = tier < 1;
    g.shade = tier < 1;
    g.gloss = tier < 2;
    g.inner_edge = tier < 2;
    g.shadow_radius = tier >= 2 ? 12 : (tier == 1 ? 20 : 32);
    return g;
}

// Extra minutes background sync is deferred for an effective mode
// under a thermal state (on top of the registration's own
// interval). Serious/critical heat defers even a performance-mode
// device; the work is postponed, never dropped.
static inline int hs_perf_background_defer_minutes(int effective_mode,
                                                   int thermal) {
    int defer = hs_perf_params(effective_mode).background_defer_min;
    switch (hs_perf_clamp_thermal(thermal)) {
        case HSThermalSerious:
            defer += 30;
            break;
        case HSThermalCritical:
            defer += 60;
            break;
        default:
            break;
    }
    return defer;
}

// Whether a silent (non-user-initiated) launch update check may
// run: never while the device is seriously hot — it can wait for
// the next launch; a manual check from Settings always runs.
static inline int hs_perf_silent_update_allowed(int thermal) {
    return hs_perf_clamp_thermal(thermal) < HSThermalSerious;
}

#ifdef __cplusplus
}
#endif

#endif // HS_PERFORMANCE_CORE_H

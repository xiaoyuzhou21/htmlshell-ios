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
// and dwell-gated: the lower target must hold continuously for
// HS_PERF_RECOVERY_DWELL_SECONDS per step, so a device hovering on
// a thermal boundary does not flap glass/frame-rate every few
// seconds. The user-selected mode itself is never rewritten.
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
} HSPerfGovernor;

static inline void hs_perf_governor_init(HSPerfGovernor *g) {
    g->effective = HSPerfModeBalanced;
    g->initialized = 0;
    g->pending_target = -1;
    g->pending_since = 0;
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
    if (changed) *changed = 0;
    if (!g->initialized) {
        g->initialized = 1;
        g->effective = target;
        g->pending_target = -1;
        return g->effective;
    }
    if (target > g->effective) {
        // Hotter / lower power: step down immediately, all the way.
        g->effective = target;
        g->pending_target = -1;
        if (changed) *changed = 1;
    } else if (target < g->effective) {
        // Cooler: recover one step per continuous dwell period.
        if (g->pending_target != target) {
            g->pending_target = target;
            g->pending_since = now;
        } else if (now - g->pending_since >= dwell_seconds) {
            g->effective -= 1;
            if (changed) *changed = 1;
            if (g->effective > target) {
                // Next step needs its own dwell.
                g->pending_since = now;
            } else {
                g->pending_target = -1;
            }
        }
    } else {
        g->pending_target = -1;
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
    int preload_level;        // 2 warm pool+store, 1 pool, 0 none
    int update_check_delay_s; // silent launch update check delay
    int background_defer_min; // extra BG sync deferral
    double timer_tolerance_s; // coalescing for non-critical timers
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
            p.preload_level = 2;
            p.update_check_delay_s = 3;
            p.background_defer_min = 0;
            p.timer_tolerance_s = 0.0;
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
            p.preload_level = 0;
            p.update_check_delay_s = 60;
            p.background_defer_min = 30;
            p.timer_tolerance_s = 0.5;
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
            p.preload_level = 1;
            p.update_check_delay_s = 10;
            p.background_defer_min = 0;
            p.timer_tolerance_s = 0.1;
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

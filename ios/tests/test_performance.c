// Host-side unit tests for HSPerformanceCore.h (mode resolution,
// thermal floor, recovery hysteresis, per-mode cost budget).
// No iOS SDK needed: cc -O2 -Wall -Wextra -Werror \
//   tests/test_performance.c -o /tmp/test_performance
#include <stdio.h>
#include "../HSPerformanceCore.h"

static int failures = 0;
#define CHECK(cond, msg) do { \
    if (cond) { printf("OK   %s\n", msg); } \
    else { printf("FAIL %s\n", msg); failures++; } \
} while (0)

int main(void) {
    // --- thermal / low-power floor ---
    CHECK(hs_perf_floor(HSThermalNominal, 0) == HSPerfModePerformance,
          "nominal: no floor");
    CHECK(hs_perf_floor(HSThermalFair, 0) == HSPerfModeBalanced,
          "fair: at least balanced");
    CHECK(hs_perf_floor(HSThermalSerious, 0) == HSPerfModeSaver,
          "serious: saver");
    CHECK(hs_perf_floor(HSThermalCritical, 0) == HSPerfModeSaver,
          "critical: saver");
    CHECK(hs_perf_floor(HSThermalNominal, 1) == HSPerfModeBalanced,
          "low power: at least balanced");
    CHECK(hs_perf_floor(HSThermalSerious, 1) == HSPerfModeSaver,
          "low power + serious: saver");
    CHECK(hs_perf_floor(99, 0) == HSPerfModeSaver,
          "out-of-range thermal clamps to critical");
    CHECK(hs_perf_floor(-3, 0) == HSPerfModePerformance,
          "negative thermal clamps to nominal");

    // --- target = max(selected, floor); selection never raised
    //     above what the user picked when the device is cool ---
    CHECK(hs_perf_target(HSPerfModePerformance, HSThermalNominal, 0)
              == HSPerfModePerformance,
          "performance stays performance when cool");
    CHECK(hs_perf_target(HSPerfModePerformance, HSThermalFair, 0)
              == HSPerfModeBalanced,
          "performance steps to balanced when fair");
    CHECK(hs_perf_target(HSPerfModeBalanced, HSThermalFair, 0)
              == HSPerfModeBalanced,
          "balanced unaffected by fair");
    CHECK(hs_perf_target(HSPerfModeBalanced, HSThermalSerious, 0)
              == HSPerfModeSaver,
          "balanced steps to saver when serious");
    CHECK(hs_perf_target(HSPerfModeSaver, HSThermalNominal, 0)
              == HSPerfModeSaver,
          "saver stays saver when cool (user choice respected)");
    CHECK(hs_perf_target(HSPerfModePerformance, HSThermalNominal, 1)
              == HSPerfModeBalanced,
          "low power caps performance at balanced");
    CHECK(hs_perf_target(7, HSThermalNominal, 0) == HSPerfModeSaver,
          "out-of-range selected mode clamps");

    // --- governor: immediate downgrade, dwell-gated stepwise
    //     recovery, no flapping on the boundary ---
    HSPerfGovernor g;
    int changed = -1;
    hs_perf_governor_init(&g);
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 100.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModePerformance && changed == 0,
          "launch adopts target without a change event");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalSerious, 0, 101.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeSaver && changed == 1,
          "serious heat downgrades immediately to saver");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 102.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeSaver && changed == 0,
          "cooling starts dwell, still saver");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 131.9,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeSaver && changed == 0,
          "serious-peak dwell (1.5x base) not yet met: still saver");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 132.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeBalanced && changed == 1,
          "one recovery step after dwell (saver -> balanced)");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 143.9,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeBalanced && changed == 0,
          "second step needs its own (shorter) dwell");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 144.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModePerformance && changed == 1,
          "fully recovered to selected performance mode");
    // Critical peak: leaving saver waits 2.25x base (45s).
    hs_perf_governor_init(&g);
    hs_perf_governor_update(&g, HSPerfModePerformance,
        HSThermalNominal, 0, 0.0, HS_PERF_RECOVERY_DWELL_SECONDS,
        &changed);
    hs_perf_governor_update(&g, HSPerfModePerformance,
        HSThermalCritical, 0, 1.0, HS_PERF_RECOVERY_DWELL_SECONDS,
        &changed);
    hs_perf_governor_update(&g, HSPerfModePerformance,
        HSThermalNominal, 0, 2.0, HS_PERF_RECOVERY_DWELL_SECONDS,
        &changed);
    CHECK(hs_perf_governor_pending_dwell(
              &g, HS_PERF_RECOVERY_DWELL_SECONDS) == 45.0,
          "critical peak schedules a 45s recovery dwell");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 46.9,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeSaver,
          "critical-peak dwell not met at 44.9s: still saver");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 47.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeBalanced,
          "critical-peak dwell met at 45s: one step up");
    CHECK(hs_perf_recovery_dwell(20.0, HSPerfModeSaver,
              HSThermalFair) == 20.0 &&
          hs_perf_recovery_dwell(20.0, HSPerfModeBalanced,
              HSThermalSerious) == 12.0 &&
          hs_perf_recovery_dwell(0.0, HSPerfModeSaver,
              HSThermalCritical) == 0.0,
          "recovery dwell scales by step + peak, zero base = zero");
    CHECK(hs_perf_thermal_pressure(HSThermalNominal, 0) == 0 &&
          hs_perf_thermal_pressure(HSThermalFair, 1) == 2 &&
          hs_perf_thermal_pressure(HSThermalCritical, 1) == 4,
          "thermal pressure combines heat + low power, capped");
    hs_perf_governor_update(&g, HSPerfModePerformance,
        HSThermalNominal, 0, 59.0, HS_PERF_RECOVERY_DWELL_SECONDS,
        &changed);
    CHECK(g.effective == HSPerfModePerformance,
          "balanced -> performance after the short dwell");
    // Boundary flap: fair/nominal oscillation must not bounce the
    // effective mode back up between downgrades.
    hs_perf_governor_update(&g, HSPerfModePerformance,
        HSThermalFair, 0, 200.0, HS_PERF_RECOVERY_DWELL_SECONDS, &changed);
    CHECK(g.effective == HSPerfModeBalanced && changed == 1,
          "fair downgrades performance to balanced");
    hs_perf_governor_update(&g, HSPerfModePerformance,
        HSThermalNominal, 0, 205.0, HS_PERF_RECOVERY_DWELL_SECONDS, &changed);
    hs_perf_governor_update(&g, HSPerfModePerformance,
        HSThermalFair, 0, 210.0, HS_PERF_RECOVERY_DWELL_SECONDS, &changed);
    CHECK(g.effective == HSPerfModeBalanced,
          "oscillating thermal state does not flap effective mode");
    // User switching to saver applies immediately even when cool;
    // switching back up is dwell-gated like thermal recovery.
    hs_perf_governor_init(&g);
    hs_perf_governor_update(&g, HSPerfModeBalanced, HSThermalNominal,
        0, 0.0, HS_PERF_RECOVERY_DWELL_SECONDS, &changed);
    CHECK(hs_perf_governor_update(&g, HSPerfModeSaver,
              HSThermalNominal, 0, 1.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeSaver && changed == 1,
          "user switch to saver is immediate");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 2.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeSaver && changed == 0,
          "ambient upgrade waits out the dwell");
    hs_perf_governor_reset(&g); // explicit user/profile switch
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 3.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModePerformance,
          "explicit switch applies immediately when cool");
    hs_perf_governor_reset(&g);
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalSerious, 0, 4.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeSaver,
          "explicit switch cannot force past the thermal floor");

    // --- per-mode budget monotonicity: saver never costs more
    //     than balanced, balanced never more than performance ---
    HSPerfParams perf = hs_perf_params(HSPerfModePerformance);
    HSPerfParams bal = hs_perf_params(HSPerfModeBalanced);
    HSPerfParams sav = hs_perf_params(HSPerfModeSaver);
    CHECK(perf.animation_fps == 0 && bal.animation_fps == 60 &&
          sav.animation_fps == 30,
          "animation fps: uncapped / 60 / 30");
    CHECK(perf.perpetual_animations && bal.perpetual_animations &&
          !sav.perpetual_animations,
          "perpetual animations off only in saver");
    CHECK(perf.data_detector_level > bal.data_detector_level &&
          bal.data_detector_level > sav.data_detector_level,
          "data detectors scale down per mode");
    CHECK(perf.url_cache_memory_mb > bal.url_cache_memory_mb &&
          bal.url_cache_memory_mb > sav.url_cache_memory_mb &&
          perf.url_cache_disk_mb > bal.url_cache_disk_mb &&
          bal.url_cache_disk_mb > sav.url_cache_disk_mb,
          "URL cache budget scales down per mode");
    CHECK(perf.thumb_cache_count > bal.thumb_cache_count &&
          bal.thumb_cache_count > sav.thumb_cache_count &&
          perf.snapshot_width > bal.snapshot_width &&
          bal.snapshot_width > sav.snapshot_width,
          "suspended preview budget scales down per mode");
    CHECK(perf.preload_level > bal.preload_level &&
          bal.preload_level > sav.preload_level &&
          perf.update_check_delay_s < bal.update_check_delay_s &&
          bal.update_check_delay_s < sav.update_check_delay_s,
          "preload / silent update check scale down per mode");
    CHECK(sav.background_defer_min > 0 &&
          perf.background_defer_min == 0 &&
          bal.background_defer_min == 0,
          "only saver defers background sync by itself");
    CHECK(hs_perf_params(42).animation_fps == sav.animation_fps,
          "out-of-range params mode clamps to saver");

    // --- glass tier mapping ---
    CHECK(hs_perf_glass_tier(HSPerfModeBalanced, 0) == 0 &&
          hs_perf_glass_tier(HSPerfModeBalanced, 1) == 1 &&
          hs_perf_glass_tier(HSPerfModeBalanced, 2) == 2,
          "balanced keeps the device glass tier (no visual change)");
    CHECK(hs_perf_glass_tier(HSPerfModePerformance, 2) == 1 &&
          hs_perf_glass_tier(HSPerfModePerformance, 0) == 0,
          "performance lifts glass one tier above device default");
    CHECK(hs_perf_glass_tier(HSPerfModeSaver, 0) == 2,
          "saver is always lite glass");

    // --- background deferral + silent update gate ---
    CHECK(hs_perf_background_defer_minutes(HSPerfModePerformance,
              HSThermalNominal) == 0,
          "cool performance device: no background deferral");
    CHECK(hs_perf_background_defer_minutes(HSPerfModePerformance,
              HSThermalSerious) == 30,
          "serious heat defers background sync 30 min");
    CHECK(hs_perf_background_defer_minutes(HSPerfModeSaver,
              HSThermalCritical) == 90,
          "saver + critical defers background sync 90 min");
    CHECK(hs_perf_silent_update_allowed(HSThermalFair) &&
          !hs_perf_silent_update_allowed(HSThermalSerious) &&
          !hs_perf_silent_update_allowed(HSThermalCritical),
          "silent update check paused while seriously hot");

    // --- app:// cache/concurrency + save coalescing budgets ---
    CHECK(perf.scheme_cache_mb > bal.scheme_cache_mb &&
          bal.scheme_cache_mb > sav.scheme_cache_mb &&
          sav.scheme_cache_mb > 0,
          "app:// L1 body-cache budget scales down per mode");
    CHECK(perf.scheme_max_concurrent > bal.scheme_max_concurrent &&
          bal.scheme_max_concurrent > sav.scheme_max_concurrent &&
          sav.scheme_max_concurrent > 0,
          "app:// serve concurrency cap scales down per mode");
    CHECK(perf.save_coalesce_s < bal.save_coalesce_s &&
          bal.save_coalesce_s < sav.save_coalesce_s &&
          perf.save_max_delay_s < bal.save_max_delay_s &&
          bal.save_max_delay_s < sav.save_max_delay_s &&
          perf.save_coalesce_s < perf.save_max_delay_s,
          "profile-save coalescing widens as mode gets thriftier");

    // --- frame-rate range scheduling ---
    HSFrameRateRange r120 =
        hs_perf_frame_rate_range(HSPerfModePerformance, 120.0f);
    HSFrameRateRange r60 =
        hs_perf_frame_rate_range(HSPerfModePerformance, 60.0f);
    HSFrameRateRange rBal =
        hs_perf_frame_rate_range(HSPerfModeBalanced, 120.0f);
    HSFrameRateRange rSav =
        hs_perf_frame_rate_range(HSPerfModeSaver, 120.0f);
    CHECK(r120.max_fps == 120.0f && r120.min_fps == 60.0f &&
          r60.max_fps == 60.0f && rBal.max_fps == 60.0f &&
          rSav.max_fps == 30.0f && rSav.min_fps == 15.0f,
          "frame-rate cap: display max / 60 / 30 by mode");
    CHECK(hs_perf_frame_rate_range(HSPerfModeBalanced, 0).max_fps
              == 60.0f,
          "unknown display max falls back to 60Hz");

    // --- glass layer budget ---
    HSGlassParams g0 = hs_perf_glass_params(0);
    HSGlassParams g1 = hs_perf_glass_params(1);
    HSGlassParams g2 = hs_perf_glass_params(2);
    CHECK(g0.blur && g0.vibrancy && g0.tint && g0.gloss &&
          g0.shadow_radius == 32,
          "full glass: blur+vibrancy+tint+gloss, 32pt shadow");
    CHECK(g1.blur && !g1.vibrancy && !g1.tint && g1.gloss &&
          g1.shadow_radius == 20,
          "balanced glass: blur+gloss only, 20pt shadow");
    CHECK(!g2.blur && !g2.gloss && !g2.inner_edge &&
          g2.shadow_radius == 12,
          "lite glass: no blur/gloss/edge, 12pt shadow");

    printf(failures ? "FAILURES %d\n" : "ALL PERFORMANCE TESTS OK\n",
           failures);
    return failures ? 1 : 0;
}

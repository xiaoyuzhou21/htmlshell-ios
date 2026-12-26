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
              HSThermalNominal, 0, 121.9,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeSaver && changed == 0,
          "dwell not yet met: still saver");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 122.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeBalanced && changed == 1,
          "one recovery step after dwell (saver -> balanced)");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 141.9,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModeBalanced && changed == 0,
          "second step needs its own dwell");
    CHECK(hs_perf_governor_update(&g, HSPerfModePerformance,
              HSThermalNominal, 0, 142.0,
              HS_PERF_RECOVERY_DWELL_SECONDS, &changed)
              == HSPerfModePerformance && changed == 1,
          "fully recovered to selected performance mode");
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

    printf(failures ? "FAILURES %d\n" : "ALL PERFORMANCE TESTS OK\n",
           failures);
    return failures ? 1 : 0;
}

/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

/**
 * Write-coalescing policy for high-frequency, low-criticality
 * persistence (permission access-log entries): the first dirty mark
 * arms a deadline, further marks inside the window are absorbed,
 * and the caller flushes once when the deadline passes (or
 * immediately on pause/destroy/profile switch via flushNow).
 *
 * Previously every access-log entry ran Profiles.save() inline —
 * two fsync'd atomic writes (profiles.json + .bak) per denied
 * subresource / tier decision, on whatever thread hit the gate.
 * A page hammering a denied host could therefore turn the
 * permission pipeline into a disk-sync loop. Metadata changes the
 * user made (grant/revoke/rename/import) still save synchronously;
 * only the metadata-only access log rides this coalescer, so the
 * worst case of a kill inside the window is losing the last
 * window's log lines, never a grant or a profile.
 *
 * Pure state machine (clock injected): unit-tested on the desktop
 * JVM. Thread-safe; the caller owns the actual timer (Handler).
 */
final class IoCoalescer {

    private long deadlineMs = -1L;
    private int absorbed;

    /**
     * Mark dirty at {@code nowMs}. Returns the delay after which
     * the caller should flush, or -1 when a flush is already armed
     * inside the current window (this mark was absorbed).
     */
    synchronized long markDirty(long nowMs, long windowMs) {
        if (deadlineMs >= 0 && nowMs < deadlineMs) {
            absorbed++;
            return -1L;
        }
        long window = Math.max(0L, windowMs);
        deadlineMs = nowMs + window;
        return window;
    }

    /** True when a flush is armed and its deadline has passed.
     *  Consumes the arming when it returns true. */
    synchronized boolean consumeDue(long nowMs) {
        if (deadlineMs >= 0 && nowMs >= deadlineMs) {
            deadlineMs = -1L;
            absorbed = 0;
            return true;
        }
        return false;
    }

    /** Flush immediately (pause/destroy/switch): true when there
     *  was anything pending, so the caller can skip a clean save. */
    synchronized boolean consumePending() {
        boolean pending = deadlineMs >= 0;
        deadlineMs = -1L;
        absorbed = 0;
        return pending;
    }

    synchronized boolean isPending() {
        return deadlineMs >= 0;
    }

    /** Marks absorbed into the current window (measurability). */
    synchronized int absorbedCount() {
        return absorbed;
    }
}

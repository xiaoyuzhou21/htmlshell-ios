/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Global crash capture + the shared self-check log (shell.log, shown in
 * Settings -> Self-check log).
 *
 * 1.1.1: previously there was NO uncaught-exception handler at all, so a
 * failure while creating/switching a profile killed the app silently and
 * left nothing to diagnose from. Now every uncaught exception is appended
 * to shell.log (time, last operation tag, thread, exception class, scrubbed
 * message, stack summary) and a last_crash.txt marker makes the next launch
 * tell the user a crash was recorded. Records contain no private data:
 * messages are scrubbed of URLs, file paths, quoted strings and long digit
 * runs, and operation tags are internal constants, never user content.
 * After logging we delegate to the previous handler, so the process still
 * dies the normal way instead of limping on in a corrupt state; failures
 * that CAN be recovered from are caught at the operation site instead.
 */
public final class CrashLog {
    private static final long MAX_LOG_BYTES = 256 * 1024;
    // 1.3: routine log lines go through a serial background queue
    // (appendLog fsyncs, and log() is called on the main thread from
    // dock/import/flush paths). Crash records still write
    // synchronously via appendLog before the process dies.
    private static final java.util.concurrent.ExecutorService LOG_QUEUE =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "stardock-log");
                t.setDaemon(true);
                return t;
            });
    private static final ThreadLocal<SimpleDateFormat> LOG_TIME =
            ThreadLocal.withInitial(() ->
                    new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT));
    private static volatile String lastOp = "startup";
    private static boolean installed = false;

    private CrashLog() {
    }

    /** Internal operation tag only (e.g. "create-profile"); no user data. */
    public static void setLastOp(String op) {
        if (op != null) lastOp = op;
    }

    public static String lastOp() {
        return lastOp;
    }

    public static synchronized void install(final Context ctx) {
        if (installed) return;
        installed = true;
        final File dir = ctx.getFilesDir();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                appendLog(dir, formatCrash(thread.getName(), error, lastOp,
                        System.currentTimeMillis()));
                writeMarker(dir, error);
            } catch (Throwable ignored) {
                // Never let the crash handler itself crash.
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            } else {
                // No system handler (should not happen on Android): make
                // sure the process does not survive in a broken state.
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });
    }

    /** True (once) if the previous run crashed; consumes the marker. */
    public static boolean consumeCrashMarker(File dir) {
        try {
            File marker = new File(dir, "last_crash.txt");
            if (!marker.exists()) return false;
            //noinspection ResultOfMethodCallIgnored
            marker.delete();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void writeMarker(File dir, Throwable error) {
        try {
            FileOutputStream out = new FileOutputStream(
                    new File(dir, "last_crash.txt"), false);
            out.write((System.currentTimeMillis() + " op=" + lastOp + " "
                    + error.getClass().getName() + "\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.getFD().sync();
            out.close();
        } catch (Exception ignored) {
        }
    }

    /** Async routine log (1.3). Order is preserved by the serial
     *  queue; a process kill may lose the last queued line or two,
     *  which is acceptable for diagnostics (never for user data). */
    /** Bounded async queue depth: a page spamming bridgeLog must
     *  not pile unbounded runnables (audit 9.2). */
    private static final java.util.concurrent.atomic.AtomicInteger
            LOG_PENDING = new java.util.concurrent.atomic
            .AtomicInteger(0);
    private static final int MAX_LOG_PENDING = 256;

    public static void appendLogAsync(final File dir, final String line) {
        if (line == null) return;
        String capped = line.length() > 2048
                ? line.substring(0, 2048) : line;
        if (LOG_PENDING.incrementAndGet() > MAX_LOG_PENDING) {
            LOG_PENDING.decrementAndGet();
            return; // drop routine lines under flood, never block
        }
        try {
            LOG_QUEUE.execute(() -> {
                try {
                    appendLog(dir, capped);
                } finally {
                    LOG_PENDING.decrementAndGet();
                }
            });
        } catch (Throwable ignored) {
            LOG_PENDING.decrementAndGet();
            appendLog(dir, capped);
        }
    }

    /** Wait briefly for queued lines (before showing the log). */
    public static void awaitLogQueue(long timeoutMs) {
        try {
            java.util.concurrent.CountDownLatch latch =
                    new java.util.concurrent.CountDownLatch(1);
            LOG_QUEUE.execute(latch::countDown);
            //noinspection ResultOfMethodCallIgnored
            latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
        }
    }

    static String logTimestamp(long millis) {
        return LOG_TIME.get().format(new Date(millis));
    }

    /** Append one line to shell.log with size rotation; synced to
     *  disk. Synchronized: the async queue, ShellApp and the crash
     *  handler can otherwise interleave rotation + append. */
    public static synchronized void appendLog(File dir, String line) {
        if (dir == null || line == null) return;
        if (line.length() > 8192) line = line.substring(0, 8192);
        try {
            File log = new File(dir, "shell.log");
            if (log.length() > MAX_LOG_BYTES) {
                File old = new File(dir, "shell.log.1");
                //noinspection ResultOfMethodCallIgnored
                old.delete();
                //noinspection ResultOfMethodCallIgnored
                log.renameTo(old);
            }
            FileOutputStream out = new FileOutputStream(log, true);
            out.write(line.getBytes(StandardCharsets.UTF_8));
            if (!line.endsWith("\n")) out.write('\n');
            out.flush();
            out.getFD().sync();
            out.close();
        } catch (Exception ignored) {
        }
    }

    /** Pure formatting (unit-tested on the desktop JVM). */
    public static String formatCrash(String threadName, Throwable error,
                                     String op, long timeMillis) {
        StringBuilder sb = new StringBuilder();
        sb.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                .format(new Date(timeMillis)));
        sb.append(" CRASH op=").append(op == null ? "?" : op);
        sb.append(" thread=").append(threadName == null ? "?" : threadName);
        Throwable t = error;
        int depth = 0;
        while (t != null && depth < 3) {
            sb.append(depth == 0 ? " " : " caused-by ");
            sb.append(t.getClass().getName());
            String msg = scrub(t.getMessage());
            if (!msg.isEmpty()) sb.append(": ").append(msg);
            StackTraceElement[] frames = t.getStackTrace();
            int shown = Math.min(frames.length, depth == 0 ? 12 : 4);
            for (int i = 0; i < shown; i++) {
                sb.append("\n  at ").append(frames[i].getClassName())
                        .append('.').append(frames[i].getMethodName())
                        .append('(').append(frames[i].getFileName())
                        .append(':').append(frames[i].getLineNumber())
                        .append(')');
            }
            if (frames.length > shown) {
                sb.append("\n  ... ").append(frames.length - shown).append(" more");
            }
            t = t.getCause();
            depth++;
        }
        return sb.toString();
    }

    /**
     * Strip anything that could be private from an exception message:
     * URLs, absolute paths, quoted strings, long digit runs; cap length.
     * Pure function (unit-tested).
     */
    public static String scrub(String message) {
        if (message == null) return "";
        // Truncate BEFORE the regexes: an exception message can be
        // megabytes and this runs inside the crash handler.
        String s = message.length() > 2048
                ? message.substring(0, 2048) : message;
        s = s.replaceAll("https?://\\S+", "<url>");
        s = s.replaceAll("content://\\S+", "<uri>");
        s = s.replaceAll("file://\\S+", "<uri>");
        s = s.replaceAll("/[\\w.\\-]+(?:/[\\w.\\-]+)+", "<path>");
        s = s.replaceAll("'[^']*'", "<...>");
        s = s.replaceAll("\"[^\"]*\"", "<...>");
        s = s.replaceAll("\\d{6,}", "<num>");
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() > 200) s = s.substring(0, 200) + "...";
        return s;
    }
}

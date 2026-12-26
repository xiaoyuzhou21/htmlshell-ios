package com.mystar.htmlshell;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 1.6 DevPush receiver engine (channel A): while the app is in the
 * foreground, advertise NSD {@code _stardock-dev._tcp} and listen
 * on a system-assigned TCP port for desktop pushes (protocol v1,
 * see DevPush). One push at a time; the file body is only read
 * after the user confirms (or a pair-auth-v2 mutual HMAC proof
 * applies), sha256 is verified before import, and
 * every connection is cleaned up so the next push can reconnect
 * immediately.
 *
 * LAN reliability notes (vendor ROMs differ a lot here):
 *  - start() is idempotent and always re-registers NSD from
 *    scratch (unregister-then-register): several OEM ROMs keep a
 *    stale registration after backgrounding and then never answer
 *    discovery again until the service is re-registered.
 *  - Registration failure retries with backoff while running;
 *    even if NSD never comes up, the TCP listener stays alive and
 *    the panel shows the manual IP:port fallback.
 *  - A Wi-Fi multicast lock is held while listening (many ROMs
 *    filter mDNS otherwise), released on stop.
 *  - The listen port is re-read after every start; the panel
 *    always shows the current IP:port for manual entry.
 */
final class DevPushManager {

    interface Listener {
        /**
         * pair-auth-v2 gate: stored tokenHash for this
         * sender/project when the hot push may proceed to the
         * HMAC challenge (global switch + unexpired grant +
         * approved-permission subset), else null = fail closed.
         * The hash never leaves the manager's proof computation.
         */
        String pairAuthTokenHash(DevPush.Header header);

        /**
         * Ask the user (main thread). Must call exactly one of
         * accept/reject; if neither happens within 60s the push is
         * auto-rejected with reason "timeout".
         */
        void requestConfirmation(DevPush.Header header, String remoteIp,
                                 ConfirmCallback callback);

        /**
         * Import a verified package file (background thread).
         * Returns null on success, else a short error string that
         * is reported to the desktop in the done line.
         */
        String importPackage(File file, DevPush.Header header,
                             boolean silent);

        /**
         * Persist a fresh auto-sync grant for this header and
         * return the pairing token to carry in the done reply.
         * Called only after the user authorised auto-sync in the
         * confirmation AND the import succeeded — confirming
         * alone grants nothing, and a failed import must leave
         * no grant behind. Only the token's SHA-256 may be
         * stored. Return null when persisting failed: the done
         * reply then carries no token and the next push simply
         * asks for manual confirmation again.
         */
        String issuePairToken(DevPush.Header header,
                              long expiresAt);

        /** Diagnostics for the self-check log / panel refresh. */
        void onEvent(String code, String detail);
    }

    interface ConfirmCallback {
        void accept(boolean rememberAutoSync);

        void reject();
    }

    /** Idle timeout while reading the header line. */
    private static final int HEADER_TIMEOUT_MS = 15_000;
    /** Idle timeout while streaming the body (per read). */
    private static final int BODY_TIMEOUT_MS = 60_000;
    /** Min gap between confirmation prompts from the same IP. */
    private static final long PROMPT_THROTTLE_MS = 3_000L;
    private static final int NSD_MAX_RETRIES = 5;
    /** Partial-transfer cache (断点续传): one .part per sha256,
     *  kept a day so an interrupted push resumes; bounded count
     *  so abandoned partials cannot fill the cache. */
    private static final long PARTIAL_TTL_MS =
            24L * 60 * 60 * 1000;
    private static final int PARTIAL_MAX_FILES = 8;

    private final Context appContext;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final Map<String, Long> lastPromptAt = new HashMap<>();

    private volatile boolean running = false;
    private volatile int listenPort = 0;
    private volatile boolean nsdRegistered = false;
    private String deviceName = "StarDock";
    private String instanceSuffix = "000000";

    private ServerSocket serverSocket;
    private Thread acceptThread;
    /** Accept bound (audit 6.1): header readers are capped;
     *  excess connections close without a thread. One real push
     *  at a time is still enforced by busy. */
    private final java.util.concurrent.Semaphore acceptPermits =
            new java.util.concurrent.Semaphore(8);
    private final java.util.Set<Socket> activeSockets =
            java.util.Collections.synchronizedSet(
                    new java.util.HashSet<>());
    private volatile CountDownLatch pendingConfirmLatch;
    private volatile boolean[] pendingConfirmAccepted;
    private Runnable nsdRetryRunnable;
    private NsdManager nsd;
    private NsdManager.RegistrationListener regListener;
    private int nsdRetries = 0;
    private WifiManager.MulticastLock multicastLock;

    DevPushManager(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
    }

    boolean isRunning() {
        return running;
    }

    boolean isNsdRegistered() {
        return nsdRegistered;
    }

    int port() {
        return listenPort;
    }

    /** "192.168.1.5:54321" for manual entry, or null when unknown. */
    String manualAddress() {
        if (!running || listenPort <= 0) return null;
        String ip = LanManager.localIpv4();
        return ip == null ? null : ip + ":" + listenPort;
    }

    /**
     * Start listening + advertising. Safe to call on every
     * foreground resume: a fresh socket/registration each time is
     * exactly what flaky ROMs need, and the desktop re-discovers.
     */
    synchronized void start(String name, String suffix) {
        deviceName = DevPush.sanitizeDisplay(name, 64, "StarDock");
        instanceSuffix = suffix == null ? "000000" : suffix;
        if (running) {
            // Already up (e.g. resume after a dialog): refresh the
            // NSD registration anyway — cheap, and heals ROMs that
            // silently dropped it while we were paused.
            registerNsd();
            return;
        }
        ServerSocket ss;
        try {
            ss = new ServerSocket(0);
            ss.setReuseAddress(true);
        } catch (IOException e) {
            listener.onEvent("listen_failed", String.valueOf(e.getMessage()));
            return;
        }
        serverSocket = ss;
        listenPort = ss.getLocalPort();
        running = true;
        acquireMulticastLock();
        acceptThread = new Thread(() -> acceptLoop(ss), "devpush-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        nsdRetries = 0;
        registerNsd();
        listener.onEvent("listening", manualAddress());
    }

    /** Stop listening + advertising; in-flight pushes are dropped:
     *  active sockets close and a pending confirmation is rejected
     *  immediately instead of hanging to the 60s timeout. */
    synchronized void stop() {
        if (!running && serverSocket == null) return;
        running = false;
        if (nsdRetryRunnable != null) {
            main.removeCallbacks(nsdRetryRunnable);
            nsdRetryRunnable = null;
        }
        CountDownLatch latch = pendingConfirmLatch;
        if (latch != null) {
            if (pendingConfirmAccepted != null) {
                pendingConfirmAccepted[0] = false;
            }
            latch.countDown();
        }
        synchronized (activeSockets) {
            for (Socket s : new java.util.ArrayList<>(
                    activeSockets)) {
                try {
                    s.close();
                } catch (IOException ignored) {
                }
            }
        }
        unregisterNsd();
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
        listenPort = 0;
        releaseMulticastLock();
        listener.onEvent("stopped", null);
    }

    // ---------------------------------------------------------- accept

    private void acceptLoop(ServerSocket ss) {
        int consecutiveFailures = 0;
        while (running && !ss.isClosed()) {
            Socket socket;
            try {
                socket = ss.accept();
                consecutiveFailures = 0;
            } catch (IOException e) {
                if (!running || ss.isClosed()) return;
                // Back off: fd exhaustion must not busy-loop.
                if (++consecutiveFailures >= 20) {
                    listener.onEvent("listen_failed",
                            "accept_failed");
                    return;
                }
                try {
                    Thread.sleep(Math.min(1000L,
                            100L * consecutiveFailures));
                } catch (InterruptedException ie) {
                    return;
                }
                continue;
            }
            if (!acceptPermits.tryAcquire()) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
                continue;
            }
            final Socket accepted = socket;
            Thread t = new Thread(() -> {
                activeSockets.add(accepted);
                try {
                    handleConnection(accepted);
                } catch (Throwable ignored) {
                    try {
                        accepted.close();
                    } catch (IOException ignored2) {
                    }
                } finally {
                    activeSockets.remove(accepted);
                    acceptPermits.release();
                }
            }, "devpush-conn");
            t.setDaemon(true);
            t.start();
        }
    }

    private void handleConnection(Socket socket) {
        File temp = null;
        boolean claimed = false;
        try {
            String remoteIp = socket.getInetAddress() == null ? ""
                    : socket.getInetAddress().getHostAddress();
            // LAN-only by design (protocol security section).
            if (!LanProtocol.isLanAddress(remoteIp)) {
                listener.onEvent("rejected_not_lan", remoteIp);
                return;
            }
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(HEADER_TIMEOUT_MS);
            InputStream in = new BufferedInputStream(
                    socket.getInputStream(), 64 * 1024);
            OutputStream out = new BufferedOutputStream(
                    socket.getOutputStream());

            String line;
            try {
                line = LanProtocol.readLineLimited(
                        in, DevPush.MAX_HEADER_BYTES);
            } catch (IOException e) {
                sendLine(out, DevPush.rejectLine("bad_header"));
                return;
            }
            if (line == null) return; // peer went away silently
            DevPush.HeaderResult parsed = DevPush.parseHeader(line);
            if (parsed.header == null) {
                sendLine(out, DevPush.rejectLine(parsed.error));
                listener.onEvent("rejected_header", parsed.error);
                return;
            }
            DevPush.Header header = parsed.header;

            // One push at a time: a second sender gets a clear
            // "busy" reject and can retry, instead of queueing a
            // confirmation prompt behind the current one.
            if (!busy.compareAndSet(false, true)) {
                sendLine(out, DevPush.rejectLine("busy"));
                listener.onEvent("rejected_busy", header.name);
                return;
            }
            claimed = true;

            File partial = partialFile(header.sha256);
            long resumeOffset = header.resume
                    ? validPartialLength(partial, header.size) : 0;
            header.resumeOffset = resumeOffset;
            long usable = appContext.getCacheDir().getUsableSpace();
            if (usable > 0 && usable < header.size - resumeOffset
                    + Importer.SPACE_RESERVE_BYTES) {
                sendLine(out, DevPush.rejectLine("no_space"));
                listener.onEvent("rejected_no_space", header.name);
                return;
            }

            // pair-auth-v2: a hot push with a challenge nonce
            // must mutually prove pairing before accept/body;
            // no grant/expired/permissions-grown fails closed
            // (manual re-pair), never a silent prompt. A legacy
            // hot push without pairAuth (bearer era) downgrades
            // to manual confirmation; its pairToken is ignored.
            boolean silent = false;
            // pair-rotate-v1 transcript inputs, captured before
            // the nonce fields are stripped below: the sealed
            // rotation binds the complete head line hash and
            // both auth nonces under the old tokenHash.
            String rotateHeadHash = DevPush.headHash(line);
            String rotateOldTokenHash = null;
            String rotateClientNonce = null;
            String rotateServerNonce = null;
            if (header.hot && header.pairAuthClientNonce != null) {
                String tokenHash =
                        listener.pairAuthTokenHash(header);
                if (tokenHash == null) {
                    sendLine(out, DevPush.rejectLine(
                            "pairing_required"));
                    listener.onEvent("rejected_pairing",
                            header.name);
                    return;
                }
                String clientNonce = header.pairAuthClientNonce;
                String serverNonce = DevPush.newPairAuthNonce();
                String serverProof = DevPush.pairAuthProof(
                        tokenHash, "server", clientNonce,
                        serverNonce, header.sender,
                        header.projectId, header.sha256,
                        header.size);
                sendLine(out, DevPush.authChallengeLine(
                        serverNonce, serverProof));
                socket.setSoTimeout(HEADER_TIMEOUT_MS);
                String proofLine;
                try {
                    proofLine = LanProtocol.readLineLimited(
                            in, 4096);
                } catch (IOException e) {
                    proofLine = null;
                }
                String clientProof =
                        DevPush.parseAuthProof(proofLine);
                if (!DevPush.verifyPairAuthProof(tokenHash,
                        "client", clientNonce, serverNonce,
                        header.sender, header.projectId,
                        header.sha256, header.size, clientProof)) {
                    sendLine(out, DevPush.rejectLine(
                            "auth_failed"));
                    listener.onEvent("rejected_auth",
                            header.name);
                    return;
                }
                silent = true;
                rotateOldTokenHash = tokenHash;
                rotateClientNonce = clientNonce;
                rotateServerNonce = serverNonce;
            }
            // Bearer/nonce have done their job; never let them
            // reach the confirmation dialog, import or logs.
            header.pairToken = null;
            header.pairAuthClientNonce = null;
            boolean rememberAutoSync = false;
            if (!silent) {
                if (promptThrottled(remoteIp)) {
                    sendLine(out, DevPush.rejectLine("throttled"));
                    listener.onEvent("rejected_throttled", remoteIp);
                    return;
                }
                boolean[] remember = {false};
                Boolean accepted = awaitConfirmation(
                        header, remoteIp, remember);
                if (accepted == null) {
                    sendLine(out, DevPush.rejectLine("timeout"));
                    listener.onEvent("rejected_timeout", header.name);
                    return;
                }
                if (!accepted) {
                    sendLine(out, DevPush.rejectLine("rejected_by_user"));
                    listener.onEvent("rejected_user", header.name);
                    return;
                }
                // Persisted only after the body verifies and the
                // import succeeds (below); confirming alone
                // grants nothing.
                rememberAutoSync = remember[0];
            }

            // Confirmation is in — only now do we accept the
            // body, telling a resume-capable sender how many
            // bytes of this sha256 we already hold.
            sendLine(out, DevPush.acceptLine(resumeOffset));
            socket.setSoTimeout(BODY_TIMEOUT_MS);
            temp = partial;
            DevPush.ReceiveResult received;
            try (InputStream prefixIn = resumeOffset > 0
                            ? new BufferedInputStream(
                                    new FileInputStream(partial),
                                    64 * 1024)
                            : null;
                 OutputStream fileOut = new BufferedOutputStream(
                         new FileOutputStream(partial,
                                 resumeOffset > 0), 64 * 1024)) {
                received = DevPush.receiveBodyResumed(
                        in, prefixIn, fileOut, resumeOffset,
                        header.size, header.sha256);
            }
            if (!received.ok) {
                // sha256_mismatch: the held bytes are wrong,
                // discard them. truncated / io_error: keep the
                // partial so the retry resumes from here.
                if ("sha256_mismatch".equals(received.error)) {
                    //noinspection ResultOfMethodCallIgnored
                    partial.delete();
                    temp = null;
                } else if (partial.length() > 0) {
                    //noinspection ResultOfMethodCallIgnored
                    partial.setLastModified(
                            System.currentTimeMillis());
                    temp = null; // kept for resume
                }
                sendLine(out, DevPush.doneLineWithOffset(
                        received.error, received.bytes));
                listener.onEvent("receive_failed",
                        received.error + " " + header.name
                                + " offset=" + received.bytes);
                return;
            }

            String importError = listener.importPackage(
                    temp, header, silent);
            if (importError != null) {
                // Keep the verified complete file: a resume
                // retry re-imports without re-sending the body.
                temp = null;
                sendLine(out, DevPush.doneLineWithOffset(
                        importError, header.size));
                listener.onEvent("import_failed",
                        importError + " " + header.name);
                return;
            }
            // Import succeeded: only now may an authorised
            // auto-sync grant be persisted and its pairing token
            // issued in the done reply (desktop stores it per
            // sender+project and presents it on later hot
            // pushes). A persistence failure degrades to a plain
            // done — next push asks manually, nothing breaks.
            // Rotate on every authorised success: manual
            // remember (first pairing) and silent hot alike.
            String issuedToken = null;
            long issuedExpiresAt = System.currentTimeMillis()
                    + DevPush.PAIR_TOKEN_TTL_MS;
            if (rememberAutoSync || silent) {
                try {
                    issuedToken = listener.issuePairToken(header,
                            issuedExpiresAt);
                } catch (Throwable ignored) {
                    issuedToken = null;
                }
            }
            if (silent && issuedToken != null) {
                // Authenticated rotation: sealed under the old
                // token, never plaintext. Sealing failure
                // degrades to a token-less done (manual
                // re-pair next time), not a plaintext leak.
                String sealed = DevPush.rotateDoneLine(
                        issuedToken, issuedExpiresAt,
                        rotateOldTokenHash, rotateHeadHash,
                        rotateClientNonce, rotateServerNonce,
                        header.sender, header.projectId,
                        header.sha256, header.size);
                sendLine(out, sealed != null ? sealed
                        : DevPush.doneLine(true, null));
            } else {
                // First/manual pairing: plaintext, labelled
                // manual-plain by doneLine.
                sendLine(out, DevPush.doneLine(true, null,
                        issuedToken,
                        issuedToken == null ? 0
                                : issuedExpiresAt));
            }
            listener.onEvent(silent ? "hot_synced" : "imported",
                    header.name);
        } catch (Throwable e) {
            // Connection dropped mid-push, disk full, import blew
            // up: log and clean up; the listener keeps running so
            // the desktop can simply reconnect and retry.
            listener.onEvent("connection_error",
                    e.getClass().getSimpleName());
        } finally {
            if (temp != null) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
            if (claimed) busy.set(false);
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** Partial file for one package sha256 (name is the hash,
     *  already validated hex, so no path games are possible). */
    private File partialFile(String sha256) {
        File dir = new File(appContext.getCacheDir(),
                "devpush-partial");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        prunePartials(dir);
        return new File(dir, sha256 + ".part");
    }

    /** Held byte count when the partial is usable for a package
     *  of this size; stale/oversize partials are discarded. */
    private long validPartialLength(File partial, long size) {
        if (!partial.isFile()) return 0;
        long len = partial.length();
        long age = System.currentTimeMillis()
                - partial.lastModified();
        if (len <= 0 || len > size || age > PARTIAL_TTL_MS) {
            //noinspection ResultOfMethodCallIgnored
            partial.delete();
            return 0;
        }
        return len;
    }

    private void prunePartials(File dir) {
        try {
            File[] files = dir.listFiles();
            if (files == null) return;
            long now = System.currentTimeMillis();
            java.util.Arrays.sort(files, (a, b) -> Long.compare(
                    a.lastModified(), b.lastModified()));
            int kept = 0;
            for (int i = files.length - 1; i >= 0; i--) {
                File f = files[i];
                if (now - f.lastModified() > PARTIAL_TTL_MS
                        || ++kept > PARTIAL_MAX_FILES) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private boolean promptThrottled(String remoteIp) {
        long now = System.currentTimeMillis();
        synchronized (lastPromptAt) {
            if (lastPromptAt.size() >= 1024) {
                lastPromptAt.entrySet().removeIf(
                        e -> now - e.getValue() > 60_000L);
            }
            if (lastPromptAt.size() >= 1024
                    && !lastPromptAt.containsKey(remoteIp)) {
                return true; // table full: throttle new sources
            }
            Long last = lastPromptAt.get(remoteIp);
            lastPromptAt.put(remoteIp, now);
            return last != null && now - last < PROMPT_THROTTLE_MS;
        }
    }

    /**
     * Show the confirmation on the main thread and block this
     * connection thread for the answer. Returns TRUE/FALSE, or
     * null on the 60s protocol timeout. The remember-auto-sync
     * choice is reported via rememberOut and acted on by the
     * caller only after a successful import — never at click
     * time.
     */
    private Boolean awaitConfirmation(DevPush.Header header,
                                      String remoteIp,
                                      boolean[] rememberOut) {
        CountDownLatch latch = new CountDownLatch(1);
        boolean[] accepted = {false};
        ConfirmCallback callback = new ConfirmCallback() {
            @Override
            public void accept(boolean rememberAutoSync) {
                accepted[0] = true;
                rememberOut[0] = rememberAutoSync;
                latch.countDown();
            }

            @Override
            public void reject() {
                accepted[0] = false;
                latch.countDown();
            }
        };
        pendingConfirmAccepted = accepted;
        pendingConfirmLatch = latch;
        main.post(() -> listener.requestConfirmation(
                header, remoteIp, callback));
        try {
            boolean answered = latch.await(
                    DevPush.CONFIRM_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            return answered ? accepted[0] : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (pendingConfirmLatch == latch) {
                pendingConfirmLatch = null;
                pendingConfirmAccepted = null;
            }
        }
    }

    private static void sendLine(OutputStream out, String line)
            throws IOException {
        out.write(line.getBytes(StandardCharsets.UTF_8));
        out.write('\n');
        out.flush();
    }

    // ------------------------------------------------------------- NSD

    private NsdManager nsd() {
        if (nsd == null) {
            nsd = (NsdManager) appContext.getSystemService(
                    Context.NSD_SERVICE);
        }
        return nsd;
    }

    /**
     * (Re)register the NSD service. Always unregisters the previous
     * registration first: re-registering over a stale one is the
     * classic "desktop can't see the phone after backgrounding"
     * failure on several OEM ROMs. Failures retry with backoff
     * while running; the TCP listener + manual IP:port keep
     * working regardless.
     */
    private synchronized void registerNsd() {
        if (!running) return;
        NsdManager mgr = nsd();
        if (mgr == null) {
            listener.onEvent("nsd_unavailable", null);
            return;
        }
        unregisterNsdLocked(mgr);

        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName("StarDock-" + instanceSuffix);
        info.setServiceType(DevPush.SERVICE_TYPE);
        info.setPort(listenPort);
        for (String[] kv : DevPush.txtAttributes(deviceName)) {
            info.setAttribute(kv[0], kv[1]);
        }
        final NsdManager.RegistrationListener[] self =
                new NsdManager.RegistrationListener[1];
        self[0] = new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo i) {
                if (regListener != self[0]) return;
                nsdRegistered = true;
                nsdRetries = 0;
                listener.onEvent("nsd_registered", i.getServiceName());
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo i,
                                             int errorCode) {
                if (regListener != self[0]) return;
                nsdRegistered = false;
                listener.onEvent("nsd_failed",
                        "code=" + errorCode);
                scheduleNsdRetry();
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo i) {
                if (regListener == self[0]) {
                    nsdRegistered = false;
                }
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo i,
                                               int errorCode) {
                if (regListener == self[0]) {
                    nsdRegistered = false;
                }
            }
        };
        regListener = self[0];
        try {
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD,
                    regListener);
        } catch (Exception e) {
            nsdRegistered = false;
            listener.onEvent("nsd_failed", e.getClass().getSimpleName());
            scheduleNsdRetry();
        }
    }

    private void scheduleNsdRetry() {
        if (!running || nsdRetries >= NSD_MAX_RETRIES) return;
        nsdRetries++;
        long delay = Math.min(30_000L, 2_000L << (nsdRetries - 1));
        if (nsdRetryRunnable != null) {
            main.removeCallbacks(nsdRetryRunnable);
        }
        nsdRetryRunnable = () -> {
            nsdRetryRunnable = null;
            if (running && !nsdRegistered) registerNsd();
        };
        main.postDelayed(nsdRetryRunnable, delay);
    }

    private synchronized void unregisterNsd() {
        NsdManager mgr = nsd;
        if (mgr != null) unregisterNsdLocked(mgr);
    }

    private void unregisterNsdLocked(NsdManager mgr) {
        if (regListener != null) {
            try {
                mgr.unregisterService(regListener);
            } catch (Exception ignored) {
                // Already gone (ROM restarted the NSD daemon, etc.)
            }
            regListener = null;
        }
        nsdRegistered = false;
    }

    // --------------------------------------------------- multicast lock

    private void acquireMulticastLock() {
        try {
            WifiManager wifi = (WifiManager) appContext
                    .getSystemService(Context.WIFI_SERVICE);
            if (wifi == null) return;
            if (multicastLock == null) {
                multicastLock = wifi.createMulticastLock("stardock-devpush");
                multicastLock.setReferenceCounted(false);
            }
            if (!multicastLock.isHeld()) multicastLock.acquire();
        } catch (Exception ignored) {
            // No lock: NSD may still work; manual IP:port is the
            // fallback either way.
        }
    }

    private void releaseMulticastLock() {
        try {
            if (multicastLock != null && multicastLock.isHeld()) {
                multicastLock.release();
            }
        } catch (Exception ignored) {
        }
    }
}

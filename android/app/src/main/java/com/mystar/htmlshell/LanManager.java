/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Experimental LAN multiplayer engine, protocol v2 (standardized
 * dialect shared with iOS/desktop; parameters live in
 * LanProtocol's standard table):
 *
 *  - Discovery: NSD/mDNS service "_stardock._tcp", instance name
 *    "StarDock-<shortid>", TXT v=1 / room / host. Rooms whose TXT
 *    version is incompatible are still listed, flagged
 *    incompatible, so the UI can say "needs upgrade" instead of
 *    silently hiding them.
 *  - Transport: TCP, newline-delimited JSON, UTF-8, at most
 *    256KB per line (LanProtocol.MAX_LINE_BYTES).
 *  - Client first packet:
 *      {"t":"hello","v":1,"code":"1234","name":"...","id":"uuid",
 *       "caps":["resume","sync-hook","bye-reason",...],
 *       "devicePub":"..." (device-proof cap),
 *       "resumeToken":"..." (reconnect only)}
 *    Host replies {"t":"welcome","v":1,"id":..,"name":..,
 *    "room":..,"peers":[{"id":..,"name":..,"host":bool,
 *    "away":true?}, ...],"resumeToken":..,"caps":[...]} (full
 *    roster, host first, including the joining client) or
 *    {"t":"reject","reason":"bad_code"|"rate_limited"|
 *    "bad_hello"|"bad_version"|"room_full"} and closes.
 *    hello.id must be non-empty, at most 64 chars and never the
 *    host's id; names are sanitised and capped at 32 chars; the
 *    room holds 16 people including the host (held resume seats
 *    count). The hello deadline is an absolute 5s — drip-feeding
 *    bytes does not extend it.
 *  - Messages: {"t":"msg","data":<any JSON>,"to":<peer id,
 *    optional>}. The host relays, stamping "from" (and
 *    "fromName"); without "to" it broadcasts to everyone else
 *    (plus the host's own page), with "to" it delivers only to
 *    that peer ("to" == host id delivers to the host's page).
 *  - Roster updates: {"t":"peers","peers":[...]} from the host
 *    on every join/leave/away/return. When a member joins or
 *    resumes, the host's page also gets a {"t":"sync",...}
 *    hook so it can push a state snapshot to the newcomer.
 *  - Keepalive {"t":"ping","ts":..} / {"t":"pong","ts":..}
 *    (ts echoed) both ways every 10s; a peer with no complete
 *    inbound line for 30s is dropped.
 *  - {"t":"bye","reason":"host_left"|"left"|...} before a clean
 *    close. An unexpected drop is different: the host holds the
 *    member's seat for 90s (roster shows away:true) and the
 *    joining side auto-reconnects with backoff 1/2/4/8/15s for
 *    up to 120s, presenting its resumeToken to reclaim the seat
 *    without the pairing code. Page sends queue (at most 100)
 *    while reconnecting.
 *
 * Safety: LAN-only (join targets must resolve to a private /
 * link-local address, see LanProtocol.isLanAddress), 4-digit
 * pairing code with per-address throttling (5 failures, then a
 * 30s cooldown answered rate_limited), line-size cap with
 * consecutive-violation disconnects, application-message rate
 * limit (300/s, burst 600), unauthenticated/total connection
 * caps, and per-connection async write queues: a member whose
 * queued writes exceed 4MB is disconnected instead of stalling
 * the relay for everyone. No server, no account, nothing leaves
 * the local network.
 *
 * All Listener callbacks are posted to the main thread. Socket
 * work runs on short-lived daemon threads.
 */
final class LanManager {

    static final String SERVICE_TYPE = "_stardock._tcp.";
    /** Wire version stays 1 across all three platforms; v2
     *  features (enc / replay-log / chunk) negotiate via caps
     *  and the hello enc block. Peers without enc are legacy
     *  plaintext, labelled as such unless enc-only refuses. */
    static final int PROTOCOL_V = 1;
    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int WELCOME_TIMEOUT_MS = 8_000;

    enum State { IDLE, HOSTING, JOINING, CONNECTED, RECONNECTING }

    static final class Peer {
        final String id;
        final String name;
        final boolean host;
        final boolean away;
        /** v2 security label: encrypted channel, and how it was
         *  authenticated ("qr" verified / "code" unverified /
         *  "none"); legacy = plaintext v1 peer. */
        final boolean encrypted;
        final String auth;
        final boolean legacy;
        final String role;
        final String trust;
        /** Device-proof identity presented: admission required
         *  (and, for a live member, passed) the enc-ack proof.
         *  Named proofRequired on the wire on all three
         *  platforms — never "verified", which claimed the
         *  proof had already passed at request time. */
        final boolean proofRequired;

        Peer(String id, String name, boolean host, boolean away) {
            this(id, name, host, away, false, "none", false);
        }

        Peer(String id, String name, boolean host, boolean away,
             boolean encrypted, String auth, boolean legacy) {
            this.id = id;
            this.name = name;
            this.host = host;
            this.away = away;
            this.encrypted = encrypted;
            this.auth = auth == null ? "none" : auth;
            this.legacy = legacy;
            this.role = "player";
            this.trust = "code";
            this.proofRequired = false;
        }

        Peer(String id, String name, boolean host, boolean away,
             boolean encrypted, String auth, boolean legacy,
             String role, String trust) {
            this(id, name, host, away, encrypted, auth, legacy,
                    role, trust, false);
        }

        Peer(String id, String name, boolean host, boolean away,
             boolean encrypted, String auth, boolean legacy,
             String role, String trust, boolean proofRequired) {
            this.id = id; this.name = name; this.host = host;
            this.away = away; this.encrypted = encrypted;
            this.auth = auth == null ? "none" : auth;
            this.legacy = legacy;
            this.role = LanProtocol.normalizeRole(role);
            this.trust = trust == null ? "code" : trust;
            this.proofRequired = proofRequired;
        }
    }

    static final class Discovered {
        final String serviceName;
        final String room;
        final String hostName;
        final String address;
        final int port;
        /** TXT protocol version differs from ours: show the room
         *  as needing an upgrade instead of hiding it. */
        final boolean incompatible;
        /** TXT protocol version (wire v, always 1 today). */
        final int version;
        /** TXT caps advertised enc: false = legacy plaintext
         *  room (joinable, labelled 明文 v1 in the UI). */
        final boolean encCapable;

        Discovered(String serviceName, String room, String hostName,
                   String address, int port, boolean incompatible) {
            this(serviceName, room, hostName, address, port,
                    incompatible, PROTOCOL_V);
        }

        Discovered(String serviceName, String room, String hostName,
                   String address, int port, boolean incompatible,
                   int version) {
            this(serviceName, room, hostName, address, port,
                    incompatible, version, true);
        }

        Discovered(String serviceName, String room, String hostName,
                   String address, int port, boolean incompatible,
                   int version, boolean encCapable) {
            this.serviceName = serviceName;
            this.room = room;
            this.hostName = hostName;
            this.address = address;
            this.port = port;
            this.incompatible = incompatible;
            this.version = version;
            this.encCapable = encCapable;
        }
    }

    interface Listener {
        void onLanStateChanged();

        void onLanPeersChanged();

        void onLanDiscoveredChanged();

        /** Envelope to forward to the page: msg / peers / sync.
         *  The injected JS normalises these into the standard
         *  onMessage payload and stardock-lan event kinds. */
        void onLanMessage(JSONObject envelope);

        /** bad_code / rate_limited / bad_version / room_full /
         *  connect_failed / host_left / host_timeout / not_lan /
         *  discovery_failed / host_failed / nsd_register_failed. */
        void onLanError(String code);

        /** Nearby one-tap join request awaiting host approval. */
        default void onLanJoinRequest(String requestId, String id,
                                      String name, String role,
                                      String fingerprint) {}

        /** Trusted-device set changed (registration happens only
         *  after the enc-ack deviceProof verifies). */
        default void onLanTrustChanged() {}
    }

    /**
     * One TCP connection (a client of ours, or our link to the
     * host) with an async write queue. Relay/UI threads only
     * enqueue; a dedicated writer thread owns the socket writes,
     * so one slow or dead member can never stall broadcasts to
     * the rest of the room. Queued bytes past the backlog limit
     * disconnect that member.
     */
    private static final class Conn {
        final Socket socket;
        final BufferedInputStream in;
        final OutputStream out;
        final LanProtocol.RateLimiter msgRate =
                new LanProtocol.RateLimiter();
        /** All inbound frame types (ping/pong/unknown included):
         *  msg has its own 300/s bucket, this caps total parse
         *  work per connection (fuzz F12). */
        final LanProtocol.RateLimiter inboundRate =
                new LanProtocol.RateLimiter(900, 1800);
        private final ArrayDeque<byte[]> writeQueue =
                new ArrayDeque<>();
        private long queuedBytes = 0;
        private boolean gracefulClose = false;
        volatile boolean open = true;
        volatile String id;
        volatile String name;
        volatile String resumeToken;
        volatile boolean authenticated = false;
        volatile boolean cleanBye = false;
        volatile String byeReason = "";
        volatile boolean timedOut = false;
        volatile long lastPongAtMs = 0;
        // v2 session state.
        volatile LanProtocol.EncSession enc;
        volatile String auth = "none";
        volatile boolean legacy = false;
        volatile boolean activated = false;
        volatile boolean resumedJoin = false;
        volatile long joinLastSeq = -1;
        volatile String role = "player";
        volatile String trust = "code";
        volatile String fingerprint = "";
        /** Self-claimed legacy fingerprint (deviceKey/id hash):
         *  block-list matching only, never trusted. */
        volatile String legacyFingerprint = "";
        /** device-proof state: identity key presented in hello,
         *  proof required before activation, welcome withheld
         *  until the sealed enc-ack proof verifies. */
        volatile String devicePub = "";
        volatile boolean proofRequired = false;
        volatile boolean proofVerified = false;
        volatile boolean proofFirst = false;
        volatile boolean registerTrustAfterProof = false;
        volatile boolean welcomeSent = false;
        volatile String clientNonceB64 = "";
        volatile String hostNonceB64 = "";
        /** Room seq at first activation (replay floor). */
        volatile long joinSeq = -1;
        volatile LanProtocol.ResumeSeats.Seat claimedSeat;
        final Set<String> peerCaps = Collections.newSetFromMap(
                new java.util.concurrent.ConcurrentHashMap<>());
        final LanProtocol.ChunkAssembler chunkAssembler;
        final LanProtocol.SpectatorDelayQueue delayQueue =
                new LanProtocol.SpectatorDelayQueue();
        private final java.util.concurrent.atomic.AtomicLong
                chunkSeq = new java.util.concurrent.atomic
                .AtomicLong(0);

        Conn(Socket socket, LanProtocol.ChunkBudget chunkBudget)
                throws IOException {
            this.chunkAssembler =
                    new LanProtocol.ChunkAssembler(chunkBudget);
            this.socket = socket;
            this.in = new BufferedInputStream(
                    socket.getInputStream(), 32 * 1024);
            this.out = socket.getOutputStream();
            Thread writer = new Thread(this::writeLoop, "lan-write");
            writer.setDaemon(true);
            writer.start();
        }

        boolean sendLine(String line) {
            byte[] bytes = (line + "\n").getBytes(
                    StandardCharsets.UTF_8);
            if (bytes.length - 1 > LanProtocol.MAX_LINE_BYTES) {
                return false;
            }
            synchronized (writeQueue) {
                if (!open || gracefulClose) return false;
                if (queuedBytes + bytes.length
                        <= LanProtocol.WRITE_BACKLOG_LIMIT_BYTES) {
                    writeQueue.add(bytes);
                    queuedBytes += bytes.length;
                    writeQueue.notifyAll();
                    return true;
                }
            }
            // Backpressure: this member is not reading. Drop it
            // rather than letting its queue grow without bound.
            closeNow();
            return false;
        }

        boolean send(JSONObject obj) {
            return sendEnvelope(obj.toString());
        }

        /** Handshake/reject frames only: always plaintext, even
         *  once a session exists (enc-hello precedes it). */
        boolean sendPlain(JSONObject obj) {
            return sendLine(obj.toString());
        }

        /**
         * One application envelope: chunked when large and the
         * peer advertised "chunk", then sealed when this
         * connection negotiated encryption. Chunk frames ride
         * inside the enc layer, so a snapshot is never visible
         * as plaintext slices.
         */
        boolean sendEnvelope(String json) {
            int bytes = json.getBytes(
                    StandardCharsets.UTF_8).length;
            if (bytes > LanProtocol.CHUNK_THRESHOLD_BYTES
                    && peerCaps.contains("chunk")) {
                String id = "c" + chunkSeq.incrementAndGet();
                for (LanProtocol.Chunk chunk
                        : LanProtocol.splitChunks(json, id)) {
                    JSONObject frame = new JSONObject();
                    try {
                        frame.put("t", "chunk");
                        frame.put("id", chunk.id);
                        frame.put("idx", chunk.idx);
                        frame.put("total", chunk.total);
                        frame.put("data", chunk.data);
                    } catch (Exception e) {
                        return false;
                    }
                    if (!sendFrame(frame.toString())) return false;
                }
                return true;
            }
            return sendFrame(json);
        }

        private boolean sendFrame(String json) {
            LanProtocol.EncSession session = enc;
            if (session == null) return sendLine(json);
            try {
                LanProtocol.EncFrame sealed = session.seal(json);
                JSONObject frame = new JSONObject();
                frame.put("t", "enc");
                frame.put("n", sealed.counter);
                frame.put("d", sealed.data);
                return sendLine(frame.toString());
            } catch (Throwable e) {
                return false;
            }
        }

        private void writeLoop() {
            while (true) {
                byte[] next;
                synchronized (writeQueue) {
                    while (open && writeQueue.isEmpty()
                            && !gracefulClose) {
                        try {
                            writeQueue.wait();
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                    if (!open) return;
                    if (writeQueue.isEmpty()) {
                        // Graceful close with the queue drained.
                        closeNow();
                        return;
                    }
                    next = writeQueue.poll();
                    queuedBytes -= next.length;
                }
                try {
                    out.write(next);
                    out.flush();
                } catch (Throwable e) {
                    closeNow();
                    return;
                }
            }
        }

        /** Drain queued writes (bye/reject), then close. A writer
         *  blocked on a dead peer is force-closed after 1s. */
        void closeGracefully() {
            synchronized (writeQueue) {
                if (!open) return;
                gracefulClose = true;
                writeQueue.notifyAll();
            }
            Thread force = new Thread(() -> {
                try {
                    Thread.sleep(1_000);
                } catch (InterruptedException ignored) {
                }
                closeNow();
            }, "lan-close");
            force.setDaemon(true);
            force.start();
        }

        boolean isGracefulClosing() {
            synchronized (writeQueue) {
                return gracefulClose;
            }
        }

        void closeNow() {
            // Release chunk-budget reservations + delayed
            // spectator messages held for this connection.
            chunkAssembler.clear();
            delayQueue.clear();
            synchronized (writeQueue) {
                open = false;
                writeQueue.clear();
                queuedBytes = 0;
                writeQueue.notifyAll();
            }
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private final Context appContext;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SecureRandom random = new SecureRandom();
    private final String selfId;
    private volatile String selfName;

    private volatile State state = State.IDLE;
    private volatile String room = "";
    private volatile String code = "";
    private volatile String hostId = "";
    private volatile int listenPort = 0;
    private volatile boolean discovering = false;
    private volatile String lastSendError = "";

    // Host side.
    private ServerSocket serverSocket;
    private final Map<String, Conn> clients =
            new LinkedHashMap<>();
    private final Set<Conn> hostConns = new HashSet<>();
    private int unauthenticatedConns = 0;
    private final LanProtocol.CodeRateLimiter codeLimiter =
            new LanProtocol.CodeRateLimiter();
    private final LanProtocol.ApproveRateLimiter approveLimiter =
            new LanProtocol.ApproveRateLimiter();
    /** One chunk-reassembly budget for every connection this
     *  manager holds (host members and our link to a host). */
    private final LanProtocol.ChunkBudget chunkBudget =
            new LanProtocol.ChunkBudget(
                    LanProtocol.CHUNK_GLOBAL_BUDGET_BYTES);
    /** Single scheduler draining spectator-delay queues;
     *  bounded queues bound the scheduled tasks too. */
    private volatile ScheduledExecutorService delayScheduler;
    /** Persistent device identity keypair (device-proof). */
    private volatile java.security.KeyPair deviceIdentity;
    private final LanProtocol.ResumeSeats seats =
            new LanProtocol.ResumeSeats();
    // Client side.
    private volatile Conn hostConn;
    private volatile Conn pendingConn;
    private volatile Thread clientThread;
    private volatile String joinHost = "";
    private volatile int joinPort = 0;
    private volatile String joinCode = "";
    private volatile boolean joinApprove = false;
    private volatile String joinRole = "player";
    private volatile String resumeToken = "";
    // v2 security / replay state.
    private volatile boolean encOnly = false;
    private volatile byte[] roomSecret;      // host QR psk
    private volatile byte[] joinSecret;      // scanned QR psk
    private volatile boolean sessionEncrypted = false;
    private volatile String sessionAuth = "none";
    private volatile boolean sessionLegacy = false;
    private final Set<String> hostCaps = Collections.newSetFromMap(
            new java.util.concurrent.ConcurrentHashMap<>());
    private final LanProtocol.SeqDedup seqDedup =
            new LanProtocol.SeqDedup();
    private final LanProtocol.ReplayLog replayLog =
            new LanProtocol.ReplayLog();
    /** Serialises seq assignment + log append + delivery and
     *  resume replay, so a member can never see live messages
     *  ahead of its replayed backlog (dedup would drop them).
     *  Lock order: seqLock -> this. */
    private final Object seqLock = new Object();
    private final Set<Conn> pendingAck = new HashSet<>();
    // Social caps: nearby approval (default off), roles, template.
    private volatile boolean allowApprove = false;
    private volatile String template = "";
    private volatile String selfRole = "player";
    private volatile long spectatorDelayMs = 0;
    private final Set<String> trustedDevices =
            Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());
    private final Set<String> blockedDevices =
            Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());
    private static final class PendingApproval {
        final String requestId; final String peerId;
        final String name; final String role;
        final String fingerprint;
        /** Identity key presented: only proof-bound devices
         *  may be remembered as trusted (a legacy fingerprint
         *  is self-claimed and trivially impersonated). */
        final boolean proofBound;
        final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        volatile boolean approved = false;
        volatile boolean trustRequested = false;
        PendingApproval(String r, String id, String n,
                        String role, String fp,
                        boolean proofBound) {
            requestId = r; peerId = id; name = n;
            this.role = role; fingerprint = fp;
            this.proofBound = proofBound;
        }
    }
    private final Map<String, PendingApproval> pendingApprovals =
            new java.util.concurrent.ConcurrentHashMap<>();

    void setAllowApprove(boolean on) {
        allowApprove = on;
        if (!on) {
            for (String rid : new ArrayList<>(
                    pendingApprovals.keySet())) denyJoin(rid);
        }
    }
    boolean allowApprove() { return allowApprove; }
    void setTemplate(String tpl) {
        template = tpl == null ? "" : tpl;
        long[] preset = LanProtocol.TEMPLATES.get(template);
        if (preset != null) spectatorDelayMs = preset[2];
    }
    String selfRole() { return selfRole; }
    java.util.Set<String> trustedDevices() {
        return new HashSet<>(trustedDevices);
    }
    void setTrustedDevices(java.util.Collection<String> fps) {
        trustedDevices.clear();
        if (fps != null) trustedDevices.addAll(fps);
    }
    java.util.Set<String> blockedDevices() {
        return new HashSet<>(blockedDevices);
    }
    void setBlockedDevices(java.util.Collection<String> fps) {
        blockedDevices.clear();
        if (fps != null) blockedDevices.addAll(fps);
        for (String fp : new ArrayList<>(blockedDevices)) {
            enforceBlocked(fp);
        }
    }

    /** Kick/deny/unseat everything matching a blocked
     *  fingerprint (proven or legacy-claimed). */
    private void enforceBlocked(String fingerprint) {
        seats.removeByFingerprint(fingerprint);
        for (PendingApproval pend : new ArrayList<>(
                pendingApprovals.values())) {
            if (fingerprint.equals(pend.fingerprint)) {
                denyJoin(pend.requestId);
            }
        }
        synchronized (this) {
            for (Conn c : new ArrayList<>(clients.values())) {
                if (fingerprint.equals(c.fingerprint)
                        || fingerprint.equals(
                                c.legacyFingerprint)) {
                    c.closeNow();
                }
            }
            for (Conn c : new ArrayList<>(pendingAck)) {
                if (fingerprint.equals(c.fingerprint)
                        || fingerprint.equals(
                                c.legacyFingerprint)) {
                    c.closeNow();
                }
            }
        }
    }
    boolean approveJoin(String requestId, boolean trust) {
        PendingApproval pend = pendingApprovals.remove(requestId);
        if (pend == null) return false;
        if (blockedDevices.contains(pend.fingerprint)) {
            pend.approved = false;
            pend.latch.countDown();
            return false;
        }
        // Trust registration is deferred until the enc-ack
        // deviceProof verifies (host thread + activation); a
        // claimed fingerprint alone never enters the trusted set.
        pend.trustRequested = trust && pend.proofBound;
        pend.approved = true;
        pend.latch.countDown();
        return true;
    }
    boolean denyJoin(String requestId) {
        PendingApproval pend = pendingApprovals.remove(requestId);
        if (pend == null) return false;
        pend.approved = false;
        pend.latch.countDown();
        return true;
    }
    boolean blockDevice(String fingerprint) {
        if (fingerprint == null || fingerprint.isEmpty()) {
            return false;
        }
        blockedDevices.add(fingerprint);
        trustedDevices.remove(fingerprint);
        enforceBlocked(fingerprint);
        return true;
    }
    /** Host reassigns a member role; pushes {t:role} + peers. */
    boolean setRole(String peerId, String role) {
        Conn c;
        synchronized (this) { c = clients.get(peerId); }
        if (c == null || state != State.HOSTING) return false;
        c.role = LanProtocol.normalizeRole(role);
        JSONObject frame = new JSONObject();
        try {
            frame.put("t", "role");
            frame.put("role", c.role);
        } catch (Exception ignored) {}
        c.send(frame);
        synchronized (this) { rebuildRosterLocked(); }
        broadcastPeers(null);
        postPeers();
        return true;
    }
    private final LanProtocol.SendQueue sendQueue =
            new LanProtocol.SendQueue();
    private final LanProtocol.RateLimiter pageSendRate =
            new LanProtocol.RateLimiter();
    /** Bumped on every join/disconnect so a cancelled attempt
     *  can never hijack a later one when its socket lands. */
    private volatile int joinGen = 0;
    // Roster incl. self (host first) while hosting/connected.
    private volatile List<Peer> roster = Collections.emptyList();

    private ScheduledExecutorService pinger;
    /** Accept-thread bound (audit 6.1): at most this many client
     *  handler threads exist; excess connections are closed in
     *  the accept loop without spawning a thread. */
    private final java.util.concurrent.Semaphore acceptPermits =
            new java.util.concurrent.Semaphore(
                    LanProtocol.MAX_TOTAL_CONNECTIONS);
    /** Bounded main-thread message delivery (audit 6.6). */
    private final java.util.concurrent.atomic.AtomicInteger
            pendingMessages =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private static final int MAX_PENDING_MESSAGES = 240;
    private final java.util.concurrent.atomic.AtomicBoolean
            statePostPending =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicBoolean
            peersPostPending =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicBoolean
            discoveredPostPending =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    // NSD.
    private NsdManager nsd;
    private NsdManager.RegistrationListener regListener;
    private NsdManager.DiscoveryListener discListener;
    private volatile String registeredName = "";
    private final Map<String, Discovered> discovered =
            new LinkedHashMap<>();
    private final ArrayDeque<NsdServiceInfo> resolveQueue =
            new ArrayDeque<>();
    private boolean resolving = false;
    private WifiManager.MulticastLock multicastLock;

    LanManager(Context context, Listener listener, String selfId,
               String selfName) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
        this.selfId = selfId;
        this.selfName = LanProtocol.sanitizeName(selfName, "StarDock");
    }

    // ------------------------------------------------------ accessors

    State state() {
        return state;
    }

    boolean isActive() {
        return state != State.IDLE;
    }

    boolean isDiscovering() {
        return discovering;
    }

    String code() {
        return code;
    }

    String room() {
        return room;
    }

    String selfId() {
        return selfId;
    }

    String selfName() {
        return selfName;
    }

    String lastSendError() {
        return lastSendError;
    }

    /** Host enc-only switch: refuse plaintext (v1 / no-enc)
     *  joins. Existing members are unaffected. */
    void setEncOnly(boolean on) {
        encOnly = on;
    }

    boolean encOnly() {
        return encOnly;
    }

    /** Base64url QR secret for the pairing link, or null when
     *  not hosting. Holding the link = holding the credential. */
    String roomSecretB64() {
        byte[] secret = roomSecret;
        return state == State.HOSTING && secret != null
                ? LanProtocol.encodeSecret(secret) : null;
    }

    boolean sessionEncrypted() {
        return sessionEncrypted;
    }

    String sessionAuth() {
        return sessionAuth;
    }

    boolean sessionLegacy() {
        return sessionLegacy;
    }

    int encryptedPeerCount() {
        int n = 0;
        synchronized (this) {
            for (Conn c : clients.values()) {
                if (c.enc != null) n++;
            }
        }
        return n;
    }

    int plaintextPeerCount() {
        int n = 0;
        synchronized (this) {
            for (Conn c : clients.values()) {
                if (c.enc == null) n++;
            }
        }
        return n;
    }

    void setSelfName(String name) {
        if (state == State.IDLE) {
            selfName = LanProtocol.sanitizeName(name, selfName);
        }
    }

    List<Peer> peers() {
        return new ArrayList<>(roster);
    }

    boolean isHostPeer(String peerId) {
        if (state == State.HOSTING) return selfId.equals(peerId);
        return hostId.equals(peerId);
    }

    List<Discovered> discoveredRooms() {
        synchronized (discovered) {
            return new ArrayList<>(discovered.values());
        }
    }

    /** "192.168.1.5:54321" for manual join, or null. */
    String localAddress() {
        if (state != State.HOSTING || listenPort == 0) return null;
        String ip = localIpv4();
        return ip == null ? null : ip + ":" + listenPort;
    }

    private static volatile String cachedLocalIp;
    private static volatile long cachedLocalIpAtMs = 0;

    static String localIpv4() {
        long nowMs = System.currentTimeMillis();
        String cached = cachedLocalIp;
        if (cached != null && nowMs - cachedLocalIpAtMs < 5000) {
            return cached;
        }
        String result = scanLocalIpv4();
        cachedLocalIp = result;
        cachedLocalIpAtMs = nowMs;
        return result;
    }

    private static String scanLocalIpv4() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifaces =
                    NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!(a instanceof Inet4Address)) continue;
                    String ip = a.getHostAddress();
                    if (ip == null || !LanProtocol.isLanAddress(ip)) {
                        continue;
                    }
                    if (ni.getName().startsWith("wlan")) return ip;
                    if (fallback == null) fallback = ip;
                }
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    // ----------------------------------------------------------- host

    synchronized boolean startHosting(String roomName) {
        if (state != State.IDLE) return false;
        room = LanProtocol.sanitizeName(roomName, selfName);
        code = LanProtocol.generateCode(random);
        roomSecret = LanProtocol.generateSecret(random);
        replayLog.clear();
        pendingAck.clear();
        hostId = selfId;
        clients.clear();
        seats.clear();
        codeLimiter.clear(); // fresh room, fresh pairing code
        approveLimiter.clear();
        try {
            serverSocket = new ServerSocket(0);
            serverSocket.setReuseAddress(true);
            listenPort = serverSocket.getLocalPort();
        } catch (IOException e) {
            state = State.IDLE;
            postError("host_failed");
            return false;
        }
        state = State.HOSTING;
        rebuildRosterLocked();
        acquireMulticastLock();
        registerNsd();
        startPinger();
        final ServerSocket ss = serverSocket;
        Thread accept = new Thread(() -> acceptLoop(ss), "lan-accept");
        accept.setDaemon(true);
        accept.start();
        postState();
        postPeers();
        return true;
    }

    private void acceptLoop(ServerSocket ss) {
        int consecutiveFailures = 0;
        while (state == State.HOSTING && !ss.isClosed()) {
            Socket s;
            try {
                s = ss.accept();
                consecutiveFailures = 0;
            } catch (IOException e) {
                if (state != State.HOSTING || ss.isClosed()) {
                    return; // closed by disconnect()
                }
                if (++consecutiveFailures >= 10) {
                    disconnect();
                    postError("host_failed");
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
                    s.close();
                } catch (IOException ignored) {
                }
                continue;
            }
            Thread t = new Thread(() -> {
                try {
                    handleClient(s);
                } catch (Throwable ignored) {
                    try {
                        s.close();
                    } catch (IOException ignored2) {
                    }
                } finally {
                    acceptPermits.release();
                }
            }, "lan-client");
            t.setDaemon(true);
            t.start();
        }
    }

    private void handleClient(Socket socket) {
        Conn conn = null;
        boolean counted = false;
        try {
            socket.setTcpNoDelay(true);
            synchronized (this) {
                if (state != State.HOSTING
                        || hostConns.size()
                        >= LanProtocol.MAX_TOTAL_CONNECTIONS
                        || unauthenticatedConns
                        >= LanProtocol.MAX_UNAUTHENTICATED) {
                    socket.close();
                    return;
                }
                conn = new Conn(socket, chunkBudget);
                hostConns.add(conn);
                unauthenticatedConns++;
                counted = true;
            }
            String remoteIp = socket.getInetAddress() == null ? ""
                    : socket.getInetAddress().getHostAddress();
            // Absolute hello deadline: the frame reader re-arms
            // the socket timeout to the remaining time per byte,
            // so drip-feeding cannot stretch the 5s window.
            long deadline = System.currentTimeMillis()
                    + LanProtocol.HELLO_TIMEOUT_MS;
            LanProtocol.Frame frame = LanProtocol.readFrame(
                    conn.in, LanProtocol.MAX_LINE_BYTES, deadline,
                    ms -> socket.setSoTimeout(ms));
            if (frame.kind == LanProtocol.FrameKind.EOF) return;
            JSONObject hello = frame.kind
                    == LanProtocol.FrameKind.LINE
                    ? parseObject(frame.line) : null;
            if (hello == null || !"hello".equals(
                    hello.optString("t"))) {
                reject(conn, "bad_hello");
                return;
            }
            int helloV = hello.optInt("v", 0);
            if (helloV != PROTOCOL_V) {
                reject(conn, "bad_version");
                return;
            }
            String peerId = hello.optString("id").trim();
            if (!LanProtocol.isValidPeerId(peerId, selfId)) {
                reject(conn, "bad_hello");
                return;
            }
            String peerName = LanProtocol.sanitizeName(
                    hello.optString("name"), "StarDock");
            parseCaps(hello.optJSONArray("caps"), conn.peerCaps);
            // device-proof: identity key in hello, possession
            // proven later in the sealed enc-ack. A malformed /
            // off-curve key is a hard failure, never a silent
            // fall-back to the self-claimed legacy fingerprint.
            String devicePub = hello.optString("devicePub").trim();
            boolean proofBound = conn.peerCaps.contains(
                    "device-proof") && !devicePub.isEmpty();
            // Also computed for legacy claims so a blocked
            // device cannot evade by dropping the cap.
            String pubFingerprint = devicePub.isEmpty() ? ""
                    : LanProtocol.deviceFingerprintForPublicB64(
                            devicePub);
            if (proofBound && pubFingerprint.isEmpty()) {
                reject(conn, "bad_hello");
                return;
            }
            if (proofBound) {
                conn.devicePub = devicePub;
                conn.proofRequired = true;
                conn.proofFirst = true;
            }

            // v2 encryption negotiation. A present-but-malformed
            // enc block is a hard failure (bad_enc), never a
            // silent plaintext downgrade; an absent enc block is
            // a plaintext peer, refused only under enc-only.
            JSONObject encBlock = hello.optJSONObject("enc");
            LanProtocol.EncHandshake handshake = null;
            String auth = "none";
            if (encBlock != null) {
                auth = encBlock.optString("auth", "none");
                if (!"qr".equals(auth) && !"code".equals(auth)
                        && !"none".equals(auth)) {
                    reject(conn, "bad_enc");
                    return;
                }
                if (!capsContain(encBlock.optJSONArray("suites"),
                        LanProtocol.ENC_SUITE)) {
                    reject(conn, "bad_enc");
                    return;
                }
                if ("qr".equals(auth) && roomSecret == null) {
                    // Never label a join QR-verified when this
                    // room has no QR secret to verify against.
                    reject(conn, "bad_enc");
                    return;
                }
                handshake = new LanProtocol.EncHandshake(random);
                byte[] clientNonceRaw = LanProtocol.unb64(
                        encBlock.optString("nonce"));
                conn.clientNonceB64 = clientNonceRaw == null
                        ? encBlock.optString("nonce")
                        : LanProtocol.b64(clientNonceRaw);
                conn.hostNonceB64 = handshake.nonceBase64();
                try {
                    conn.enc = handshake.finish(
                            encBlock.optString("eph"),
                            encBlock.optString("nonce"),
                            "qr".equals(auth) ? roomSecret : null,
                            false, random);
                } catch (Throwable e) {
                    conn.enc = null;
                    reject(conn, "bad_enc");
                    return;
                }
                conn.auth = auth;
            } else {
                conn.legacy = !conn.peerCaps.contains("enc");
                conn.auth = "none";
                if (encOnly || proofBound) {
                    // Proof rides the sealed enc-ack; a
                    // device-proof join without enc cannot prove
                    // possession and must not be admitted on the
                    // strength of the claimed key alone.
                    reject(conn, "enc_required");
                    return;
                }
            }

            long now = System.currentTimeMillis();
            String deviceKey = hello.optString("deviceKey");
            conn.legacyFingerprint = LanProtocol
                    .deviceFingerprint(deviceKey.isEmpty()
                            ? peerId : deviceKey);
            conn.fingerprint = proofBound ? pubFingerprint
                    : conn.legacyFingerprint;
            // Block list applies to EVERY join path (code, QR,
            // approve, trusted, resume), matched on both the
            // proven fingerprint and the legacy claimed one, and
            // is checked before any seat is claimed/consumed.
            if (blockedDevices.contains(conn.fingerprint)
                    || blockedDevices.contains(
                            conn.legacyFingerprint)
                    || (!pubFingerprint.isEmpty()
                            && blockedDevices.contains(
                                    pubFingerprint))) {
                reject(conn, "blocked");
                return;
            }
            // Resume: a valid token reclaims the held seat
            // without the pairing code. A seat bound to a proven
            // device identity additionally requires that same
            // identity (proof verified at activation), so a
            // sniffed token alone cannot hijack it; an unbound
            // claim attempt leaves the seat untouched and falls
            // through to the code/approve path.
            String offeredToken =
                    hello.optString("resumeToken").trim();
            LanProtocol.ResumeSeats.Seat held = offeredToken
                    .isEmpty() ? null : seats.live(peerId, now);
            LanProtocol.ResumeSeats.Seat claimed = null;
            if (held != null && (held.fingerprint.isEmpty()
                    || (proofBound && held.fingerprint.equals(
                            pubFingerprint)))) {
                claimed = seats.claim(peerId, offeredToken, now,
                        proofBound ? pubFingerprint : null);
            }
            boolean resumed = claimed != null;
            String requestedRole = conn.peerCaps.contains("roles")
                    ? LanProtocol.normalizeRole(
                            hello.optString("role")) : "player";
            // Roles are granted, not self-selected: resume
            // restores the seat role; fresh joins may only
            // self-select read-only roles (controller needs
            // host consent, see grantedJoinRole / setRole).
            conn.role = resumed ? claimed.role
                    : LanProtocol.grantedJoinRole(
                            requestedRole, false);
            conn.trust = resumed ? "resume"
                    : "qr".equals(auth) ? "qr" : "code";
            if (!resumed) {
                // Pairing-code cooldown covers approve/trusted
                // too: flipping approve=true must not bypass
                // throttling earned by wrong-code guessing.
                if (codeLimiter.isCoolingDown(remoteIp, now)) {
                    reject(conn, "rate_limited");
                    return;
                }
                // A presented code is always judged as a code:
                // a non-empty wrong code records a pairing-code
                // failure and is refused, even with approve=true
                // — otherwise the approve flag turns code
                // guessing into an uncounted oracle (right code
                // joins, wrong code falls through to a prompt).
                // Only a code-less hello may take the approve
                // path. Mirrors desktop _handleHello / iOS.
                Object codeValue = hello.opt("code");
                if (codeValue != null
                        && codeValue != JSONObject.NULL
                        && !(codeValue instanceof String)) {
                    reject(conn, "bad_hello");
                    return;
                }
                String offeredCode = codeValue instanceof String
                        ? (String) codeValue : "";
                boolean hasCode = !offeredCode.isEmpty();
                boolean codeOk = hasCode
                        && LanProtocol.codeEquals(code, offeredCode);
                if (hasCode && !codeOk) {
                    boolean cooling = codeLimiter.recordFailure(
                            remoteIp, now);
                    reject(conn, cooling
                            ? "rate_limited" : "bad_code");
                    return;
                }
                boolean approveReq = !hasCode
                        && hello.optBoolean("approve", false)
                        && conn.peerCaps.contains("approve");
                if (approveReq) {
                    // Count first, judge second: disabled /
                    // trusted / over-capacity attempts all
                    // spend per-IP + whole-room approve quota,
                    // so toggling allowApprove or rotating
                    // addresses cannot reset the budget.
                    if (!approveLimiter.tryAcquire(
                            remoteIp, now)) {
                        reject(conn, "rate_limited");
                        return;
                    }
                    if (!allowApprove) {
                        reject(conn, "approve_disabled");
                        return;
                    }
                    // Online seat with the same id: refuse
                    // id_in_use before trusted auto-admit or
                    // prompting the host (§12.8; desktop/iOS
                    // parity). The live member is never evicted
                    // by an approve-path claim.
                    if (approveIdInUse(peerId)) {
                        reject(conn, "id_in_use");
                        return;
                    }
                    if (proofBound && trustedDevices.contains(
                            pubFingerprint)) {
                        // Auto-admit only a proven identity;
                        // activation still waits for the
                        // deviceProof in enc-ack. A legacy
                        // self-claimed fingerprint never matches
                        // here, however it was trusted before.
                        conn.trust = "trusted";
                    } else {
                        if (pendingApprovals.size()
                                >= LanProtocol
                                        .MAX_PENDING_APPROVALS) {
                            reject(conn, "rate_limited");
                            return;
                        }
                        // One prompt per peerId: a repeat request
                        // is refused, never replacing (denying)
                        // the first — a claimant who merely
                        // copies a peerId must not kick the real
                        // request off the host's prompt.
                        for (PendingApproval stale
                                : pendingApprovals.values()) {
                            if (peerId.equals(stale.peerId)) {
                                reject(conn,
                                        "approval_pending");
                                return;
                            }
                        }
                        String requestId = Long.toHexString(
                                random.nextLong());
                        PendingApproval pend =
                                new PendingApproval(requestId,
                                        peerId, peerName,
                                        requestedRole,
                                        conn.fingerprint,
                                        proofBound);
                        pendingApprovals.put(requestId, pend);
                        JSONObject pending = new JSONObject();
                        pending.put("t", "pending");
                        pending.put("reason",
                                "awaiting_approval");
                        conn.sendPlain(pending);
                        listener.onLanJoinRequest(requestId,
                                peerId, peerName, requestedRole,
                                conn.fingerprint);
                        boolean decided;
                        try {
                            decided = pend.latch.await(
                                    LanProtocol
                                            .APPROVE_TIMEOUT_MS,
                                    java.util.concurrent
                                            .TimeUnit.MILLISECONDS);
                        } catch (InterruptedException e) {
                            decided = false;
                        }
                        pendingApprovals.remove(requestId);
                        if (!decided) {
                            reject(conn, "approval_timeout");
                            return;
                        }
                        if (!pend.approved) {
                            reject(conn, "approval_denied");
                            return;
                        }
                        // The id may have come online while
                        // the prompt was open (desktop
                        // approveJoin re-checks the same way).
                        if (approveIdInUse(peerId)) {
                            reject(conn, "id_in_use");
                            return;
                        }
                        conn.trust = "approve";
                        conn.registerTrustAfterProof =
                                pend.trustRequested;
                        // Approved join keeps its requested
                        // read-only/player role. Controller is
                        // still not granted here: the approval
                        // prompt does not distinguish it from
                        // player, so consent would not be
                        // informed — host setRole assigns it.
                        conn.role = LanProtocol.grantedJoinRole(
                                requestedRole, false);
                    }
                } else if (!codeOk) {
                    // No code and no approve request: a failed
                    // credential attempt, counted like a wrong
                    // code (wrong non-empty codes returned
                    // above, before the approve branch).
                    boolean cooling = codeLimiter.recordFailure(
                            remoteIp, now);
                    reject(conn, cooling
                            ? "rate_limited" : "bad_code");
                    return;
                } else {
                    codeLimiter.recordSuccess(remoteIp);
                }
                // Any away seat for this id is dropped only at
                // activation (activateClient), never on the
                // strength of an unproven hello.
            }
            String newToken =
                    LanProtocol.generateResumeToken(random);
            conn.id = peerId;
            conn.name = peerName;
            conn.resumeToken = newToken;
            conn.resumedJoin = resumed;
            conn.claimedSeat = claimed;
            conn.joinLastSeq = hello.has("lastSeq")
                    ? hello.optLong("lastSeq", -1) : -1;
            if (conn.joinLastSeq < 0) conn.joinLastSeq = -1;

            // Capacity check before welcome (pending-ack
            // connections hold their spot too).
            synchronized (this) {
                if (state != State.HOSTING) {
                    conn.closeNow();
                    return;
                }
                int people = 1;
                for (LanProtocol.ResumeSeats.Seat seat
                        : seats.seats(now)) {
                    if (!seat.id.equals(peerId)) people++;
                }
                int spectators = 0;
                for (Conn c : clients.values()) {
                    if (LanProtocol.isReadonlyRole(c.role)) {
                        spectators++;
                    } else {
                        people++;
                    }
                }
                for (Conn c : pendingAck) {
                    if (LanProtocol.isReadonlyRole(c.role)) {
                        spectators++;
                    } else {
                        people++;
                    }
                }
                boolean full = LanProtocol.isReadonlyRole(conn.role)
                        ? spectators >= LanProtocol.MAX_SPECTATORS
                        : people >= LanProtocol.MAX_ROOM_PEOPLE;
                boolean replacing = clients.containsKey(peerId);
                for (Conn c : pendingAck) {
                    if (peerId.equals(c.id)) replacing = true;
                }
                if (!replacing && full) {
                    if (claimed != null) seats.reserve(claimed);
                    conn.claimedSeat = null;
                    reject(conn, "room_full");
                    return;
                }
            }

            if (handshake != null) {
                // enc-hello (plaintext handshake), then the
                // welcome sealed. The seat activates only when
                // the client's first sealed frame (enc-ack)
                // proves it derived the same keys — for auth=qr
                // that proves possession of the QR secret.
                JSONObject encHello = new JSONObject();
                encHello.put("t", "enc-hello");
                encHello.put("v", PROTOCOL_V);
                encHello.put("caps", capsJson());
                encHello.put("enc", encBlockJson(handshake, auth));
                synchronized (this) {
                    pendingAck.add(conn);
                }
                if (!conn.sendPlain(encHello)) {
                    conn.cleanBye = true;
                    return;
                }
                if (!conn.proofFirst) {
                    // Legacy enc peer: welcome now, activation
                    // on first sealed frame (existing dialect).
                    JSONObject welcome = welcomeJson(conn, helloV);
                    if (!conn.send(welcome)) {
                        conn.cleanBye = true; // never welcomed
                        return;
                    }
                    conn.welcomeSent = true;
                }
                // device-proof peer: enc-hello only. Welcome
                // (roster, resumeToken, seq, trust label) and
                // replay are withheld until the sealed enc-ack
                // proves QR-secret / device-key possession;
                // activateClient sends the welcome then.
                readLoop(conn, true);
                return;
            }

            // Plaintext (v1 legacy or v2 without enc): activate
            // immediately, welcome + replay under seqLock so no
            // live message can overtake them.
            if (!activateClient(conn, helloV, true)) {
                conn.cleanBye = true;
                return;
            }
            broadcastPeers(conn.id);
            postPeers();
            postMessage(peersEnvelope());
            postMessage(syncEnvelope(conn, resumed));
            readLoop(conn, true);
        } catch (Throwable ignored) {
            // Timeout / unbounded line / reset / hostile payload:
            // drop the peer, never the process.
        } finally {
            if (conn != null) {
                boolean wasMember;
                synchronized (this) {
                    if (counted) {
                        hostConns.remove(conn);
                        if (!conn.authenticated) {
                            unauthenticatedConns--;
                        }
                    }
                    pendingAck.remove(conn);
                    wasMember = conn.id != null
                            && clients.get(conn.id) == conn;
                    if (wasMember) {
                        clients.remove(conn.id);
                        // Unexpected drop: hold the seat for
                        // resume. A clean bye leaves for good.
                        if (state == State.HOSTING
                                && !conn.cleanBye
                                && conn.resumeToken != null) {
                            seats.reserve(
                                    new LanProtocol.ResumeSeats.Seat(
                                            conn.id, conn.name,
                                            conn.resumeToken,
                                            System.currentTimeMillis()
                                                    + LanProtocol
                                                    .RESUME_SEAT_MS,
                                            conn.enc != null,
                                            conn.auth, conn.legacy,
                                            conn.proofVerified
                                                    ? conn.fingerprint
                                                    : "",
                                            conn.role,
                                            Math.max(0,
                                                    conn.joinSeq)));
                        }
                        rebuildRosterLocked();
                    } else if (conn.claimedSeat != null
                            && state == State.HOSTING) {
                        // Never activated (unproven, rejected or
                        // a plaintext bye from an unauthenticated
                        // connection): hand the held seat back
                        // untouched, token and expiry included.
                        seats.reserve(conn.claimedSeat);
                    }
                    conn.claimedSeat = null;
                }
                if (!conn.isGracefulClosing()) conn.closeNow();
                if (wasMember && state == State.HOSTING) {
                    broadcastPeers(null);
                    postPeers();
                    postMessage(peersEnvelope());
                }
            } else {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private JSONObject encBlockJson(
            LanProtocol.EncHandshake handshake, String auth)
            throws Exception {
        JSONObject enc = new JSONObject();
        JSONArray suites = new JSONArray();
        suites.put(LanProtocol.ENC_SUITE);
        enc.put("suites", suites);
        enc.put("eph", handshake.ephBase64());
        enc.put("nonce", handshake.nonceBase64());
        enc.put("auth", auth);
        return enc;
    }

    /** Welcome envelope; roster includes the joining member
     *  even while its enc-ack is still pending. */
    private JSONObject welcomeJson(Conn conn, int helloV)
            throws Exception {
        JSONObject welcome = new JSONObject();
        welcome.put("t", "welcome");
        welcome.put("v", helloV);
        welcome.put("id", selfId);
        welcome.put("name", selfName);
        welcome.put("room", room);
        welcome.put("peers", rosterJsonWith(conn));
        welcome.put("resumeToken", conn.resumeToken);
        welcome.put("caps", capsJson());
        welcome.put("seq", replayLog.currentSeq());
        welcome.put("encrypted", conn.enc != null);
        welcome.put("auth", conn.auth);
        welcome.put("role", conn.role);
        welcome.put("trust", conn.trust);
        if (!template.isEmpty()) {
            welcome.put("template", template);
        }
        if (conn.enc != null) {
            JSONObject encInfo = new JSONObject();
            encInfo.put("suite", LanProtocol.ENC_SUITE);
            encInfo.put("auth", conn.auth);
            welcome.put("enc", encInfo);
        }
        return welcome;
    }

    /**
     * Move a welcomed connection into the room and deliver its
     * replay backlog (or need_snapshot) atomically against live
     * routing. sendWelcome=true for the plaintext path (welcome
     * inside the lock); the encrypted path already sent it.
     */
    private boolean activateClient(Conn conn, int helloV,
                                   boolean sendWelcome) {
        if (conn.proofRequired && !conn.proofVerified) {
            return false; // proof gate, defence in depth
        }
        synchronized (seqLock) {
            synchronized (this) {
                if (state != State.HOSTING) return false;
                Conn old = clients.get(conn.id);
                if (old != null && old != conn) old.closeNow();
                // Duplicate pre-activation connections for the
                // same id lose to the one that proved itself.
                for (Conn dup : new ArrayList<>(pendingAck)) {
                    if (dup != conn
                            && conn.id.equals(dup.id)) {
                        pendingAck.remove(dup);
                        dup.closeNow();
                    }
                }
                clients.put(conn.id, conn);
                if (!conn.authenticated) {
                    conn.authenticated = true;
                    unauthenticatedConns--;
                }
                pendingAck.remove(conn);
                conn.activated = true;
                if (conn.resumedJoin
                        && conn.claimedSeat != null) {
                    conn.joinSeq = conn.claimedSeat.joinSeq;
                } else if (conn.joinSeq < 0) {
                    conn.joinSeq = replayLog.currentSeq();
                }
                conn.claimedSeat = null;
                // Authenticated now: any away seat under this
                // id is superseded by the live member.
                seats.remove(conn.id);
                rebuildRosterLocked();
            }
            try {
                if (sendWelcome
                        && !conn.send(welcomeJson(conn, helloV))) {
                    return false;
                }
                if (sendWelcome) conn.welcomeSent = true;
                replayTo(conn);
            } catch (Exception e) {
                return false;
            }
        }
        return true;
    }

    /** Caller holds seqLock. Replay what the member missed, or
     *  answer need_snapshot when the gap left the ring. Fresh
     *  joins (no lastSeq, not resumed) get neither — the host
     *  page's sync hook pushes them a snapshot instead. */
    private void replayTo(Conn conn) {
        if (!conn.peerCaps.contains("replay-log")) {
            return;
        }
        long floor = LanProtocol.replayFromSeq(
                conn.resumedJoin, conn.joinSeq, conn.joinLastSeq);
        if (floor < 0) {
            // Fresh join: no pre-join history, ever. Answer
            // need_snapshot when it asked with a lastSeq so its
            // dedup floor advances; the sync hook snapshot is
            // its source of current state.
            if (conn.joinLastSeq >= 0) {
                JSONObject need = new JSONObject();
                try {
                    need.put("t", "need_snapshot");
                    need.put("seq", replayLog.currentSeq());
                } catch (Exception ignored) {
                }
                conn.send(need);
            }
            return;
        }
        List<LanProtocol.ReplayLog.Entry> missed =
                replayLog.since(floor, conn.id);
        if (missed == null) {
            JSONObject need = new JSONObject();
            try {
                need.put("t", "need_snapshot");
                need.put("seq", replayLog.currentSeq());
            } catch (Exception ignored) {
            }
            conn.send(need);
            return;
        }
        for (LanProtocol.ReplayLog.Entry e : missed) {
            JSONObject env = parseObject(e.envelope);
            String json;
            if (env != null) {
                try {
                    env.put("replay", true);
                } catch (Exception ignored) {
                }
                json = env.toString();
            } else {
                json = e.envelope;
            }
            // Spectator delay covers replay too: reconnecting
            // must not become a live-feed bypass.
            deliver(conn, json);
        }
    }

    /** True when an approve-path join claims an id that is
     *  already online (host itself, an activated member, or a
     *  member mid-admission awaiting enc-ack): §12.8 id_in_use.
     *  Away resume seats are not online and do not count. */
    private boolean approveIdInUse(String peerId) {
        java.util.List<String> pendingIds =
                new java.util.ArrayList<>();
        synchronized (this) {
            for (Conn c : pendingAck) {
                if (c.id != null) pendingIds.add(c.id);
            }
            return selfId.equals(peerId)
                    || LanProtocol.approveIdInUse(
                            clients.keySet(), pendingIds, peerId);
        }
    }

    private void reject(Conn conn, String reason) {
        try {
            JSONObject r = new JSONObject();
            r.put("t", "reject");
            r.put("reason", reason);
            conn.sendPlain(r);
        } catch (Exception ignored) {
        }
        conn.closeGracefully();
    }

    private static JSONArray capsJson() {
        JSONArray caps = new JSONArray();
        for (String cap : LanProtocol.CAPS_V2) caps.put(cap);
        return caps;
    }

    private static void parseCaps(JSONArray arr, Set<String> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length() && i < 32; i++) {
            String cap = arr.optString(i).trim();
            if (!cap.isEmpty() && cap.length() <= 32) out.add(cap);
        }
    }

    private static boolean capsContain(JSONArray arr, String want) {
        if (arr == null) return false;
        for (int i = 0; i < arr.length() && i < 32; i++) {
            if (want.equals(arr.optString(i))) return true;
        }
        return false;
    }

    /** Host-page hook: a member joined/resumed, push a snapshot. */
    private JSONObject syncEnvelope(Conn member, boolean resumed) {
        JSONObject env = new JSONObject();
        try {
            env.put("t", "sync");
            JSONObject peer = new JSONObject();
            peer.put("id", member.id);
            peer.put("name", member.name);
            peer.put("host", false);
            peer.put("away", false);
            peer.put("encrypted", member.enc != null);
            peer.put("auth", member.auth);
            peer.put("legacy", member.legacy);
            env.put("peer", peer);
            env.put("peers", rosterJson());
            env.put("resumed", resumed);
        } catch (Exception ignored) {
        }
        return env;
    }


    /**
     * Persistent device identity for device-proof joins. The
     * private key stays in app-private preferences; only the
     * public key (hello.devicePub) and per-session signatures
     * ever leave the device. Regenerated when stored material
     * is missing/corrupt (trusted/blocked entries for the old
     * identity then simply stop matching — fail safe).
     */
    private java.security.KeyPair ensureDeviceIdentity() {
        java.security.KeyPair cached = deviceIdentity;
        if (cached != null) return cached;
        synchronized (this) {
            if (deviceIdentity != null) return deviceIdentity;
            try {
                SharedPreferences prefs = appContext
                        .getSharedPreferences(
                                "lan-device-identity",
                                Context.MODE_PRIVATE);
                String privB64 = prefs.getString("priv", null);
                String pubB64 = prefs.getString("pub", null);
                if (privB64 != null && pubB64 != null) {
                    byte[] privRaw = LanProtocol.unb64(privB64);
                    byte[] pubRaw = LanProtocol.unb64(pubB64);
                    java.security.PrivateKey priv =
                            java.security.KeyFactory
                                    .getInstance("EC")
                                    .generatePrivate(
                                            new java.security.spec
                                                    .PKCS8EncodedKeySpec(
                                                            privRaw));
                    java.security.PublicKey pub =
                            LanProtocol.decodePublicKey(pubRaw);
                    // Self-test: stored pair must actually match.
                    byte[] probe = LanProtocol
                            .deviceProofTranscript(
                                    selfId, "probe", "probe");
                    String sig = LanProtocol.signDeviceProof(
                            priv, probe);
                    if (LanProtocol.verifyDeviceProof(
                            pubB64, probe, sig)) {
                        deviceIdentity =
                                new java.security.KeyPair(pub, priv);
                        return deviceIdentity;
                    }
                }
                java.security.KeyPair fresh = LanProtocol
                        .generateDeviceKeyPair(random);
                prefs.edit()
                        .putString("priv", LanProtocol.b64(
                                fresh.getPrivate().getEncoded()))
                        .putString("pub", LanProtocol
                                .devicePublicB64(fresh.getPublic()))
                        .apply();
                deviceIdentity = fresh;
                return fresh;
            } catch (Throwable e) {
                try {
                    deviceIdentity = LanProtocol
                            .generateDeviceKeyPair(random);
                } catch (Throwable ignored) {
                    deviceIdentity = null;
                }
                return deviceIdentity;
            }
        }
    }

    /** Sealed enc-ack proving enc keys (+ device identity). */
    private boolean sendEncAck(Conn conn,
                               LanProtocol.EncHandshake handshake,
                               String hostNonceB64,
                               long lastSeq) {
        try {
            JSONObject ack = new JSONObject();
            ack.put("t", "enc-ack");
            ack.put("lastSeq", lastSeq);
            java.security.KeyPair identity = deviceIdentity;
            if (identity != null) {
                ack.put("deviceProof", LanProtocol.signDeviceProof(
                        identity.getPrivate(),
                        LanProtocol.deviceProofTranscript(selfId,
                                handshake.nonceBase64(),
                                hostNonceB64)));
            }
            return conn.send(ack);
        } catch (Throwable e) {
            return false;
        }
    }

    // --------------------------------------------------------- client

    synchronized boolean join(String host, int port, String joinCode,
                              String roomHint) {
        return join(host, port, joinCode, roomHint, null);
    }

    /** secretB64: base64url QR secret from the pairing link
     *  (auth=qr, verified), or null for a manual-code join
     *  (auth=code, encrypted but unverified). */
    /** Nearby one-tap join: no code, host approves (or trusted
     *  device). role: player/spectator/display/controller. */
    synchronized boolean joinApprove(String host, int port,
                                     String roomHint,
                                     String role) {
        joinApprove = true;
        joinRole = LanProtocol.normalizeRole(role);
        return join(host, port, "0000", roomHint, null);
    }

    synchronized boolean join(String host, int port, String joinCode,
                              String roomHint, String secretB64) {
        if (state != State.IDLE) return false;
        if (!joinApprove && !LanProtocol.isValidCode(joinCode)) {
            postError("bad_code");
            return false;
        }
        if (host == null || host.trim().isEmpty()
                || host.trim().length() > 255
                || port < 1 || port > 65535) {
            postError("connect_failed");
            return false;
        }
        state = State.JOINING;
        room = roomHint == null ? ""
                : roomHint.length() > 64
                ? roomHint.substring(0, 64) : roomHint;
        code = "";
        joinHost = host.trim();
        joinPort = port;
        this.joinCode = joinCode;
        joinSecret = secretB64 == null || secretB64.isEmpty()
                ? null : LanProtocol.decodeSecret(secretB64);
        if (secretB64 != null && !secretB64.isEmpty()
                && joinSecret == null) {
            postError("enc_failed");
            return false;
        }
        sessionEncrypted = false;
        sessionAuth = "none";
        sessionLegacy = false;
        hostCaps.clear();
        seqDedup.reset();
        resumeToken = "";
        sendQueue.clear();
        final int gen = ++joinGen;
        postState();
        Thread t = new Thread(() -> clientLoop(gen), "lan-join");
        t.setDaemon(true);
        clientThread = t;
        t.start();
        return true;
    }

    private enum Attempt { TERMINAL, RETRY, SESSION_DROPPED }

    private void clientLoop(int gen) {
        Attempt result = attemptConnect(gen, false);
        if (result != Attempt.SESSION_DROPPED) return;
        // Unexpected drop after a live session: auto-reconnect
        // with backoff for up to RECONNECT_WINDOW_MS. A session
        // that reconnects and later drops again starts a fresh
        // window.
        long windowStart = System.currentTimeMillis();
        int attempt = 0;
        while (gen == joinGen && state == State.RECONNECTING) {
            long delay = LanProtocol.reconnectDelayMs(attempt++);
            long now = System.currentTimeMillis();
            if (now + delay > windowStart
                    + LanProtocol.RECONNECT_WINDOW_MS) {
                break;
            }
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                return; // disconnect() bumped the generation
            }
            if (gen != joinGen || state != State.RECONNECTING) {
                return;
            }
            result = attemptConnect(gen, true);
            if (result == Attempt.TERMINAL) return;
            if (result == Attempt.SESSION_DROPPED) {
                windowStart = System.currentTimeMillis();
                attempt = 0;
            }
        }
        // Window exhausted.
        synchronized (this) {
            if (gen != joinGen || state != State.RECONNECTING) {
                return;
            }
            state = State.IDLE;
            roster = Collections.emptyList();
            room = "";
            hostId = "";
            resumeToken = "";
            joinSecret = null;
            sessionEncrypted = false;
            sessionAuth = "none";
            sessionLegacy = false;
            seqDedup.reset();
            sendQueue.clear();
            stopPinger();
        }
        postState();
        postPeers();
        postError("host_timeout");
    }

    /**
     * One connect + hello + (on welcome) session read loop.
     * Initial attempts report failures immediately; reconnect
     * attempts stay quiet and return RETRY for transient causes
     * so the backoff loop can try again.
     *
     * Wire v stays 1; hello carries caps + enc{...}. A v2 host
     * answers enc-hello + sealed welcome and we prove the keys
     * with a sealed enc-ack. A legacy host ignores enc and
     * answers a plaintext welcome: accepted only without a QR
     * secret (a scanned secret must never be downgraded away)
     * and labelled legacy plaintext in the UI.
     */
    private Attempt attemptConnect(int gen, boolean reconnecting) {
        Conn conn = null;
        boolean welcomed = false;
        boolean ackSent = false;
        String hostNonceB64 = "";
        try {
            InetAddress addr = InetAddress.getByName(joinHost);
            String ip = addr.getHostAddress();
            if (!LanProtocol.isLanAddress(ip)) {
                if (!reconnecting) failJoin(gen, "not_lan");
                return Attempt.TERMINAL;
            }
            Socket socket = new Socket();
            socket.connect(new java.net.InetSocketAddress(
                    addr, joinPort), CONNECT_TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            conn = new Conn(socket, chunkBudget);
            pendingConn = conn;
            boolean hadPriorSession = !resumeToken.isEmpty()
                    || seqDedup.last() > 0;
            String auth = joinSecret != null ? "qr"
                    : joinApprove ? "none" : "code";
            LanProtocol.EncHandshake handshake =
                    new LanProtocol.EncHandshake(random);
            JSONObject hello = new JSONObject();
            hello.put("t", "hello");
            hello.put("v", PROTOCOL_V);
            hello.put("code", joinCode);
            hello.put("name", selfName);
            hello.put("id", selfId);
            hello.put("caps", capsJson());
            hello.put("role", joinRole);
            java.security.KeyPair identity =
                    ensureDeviceIdentity();
            if (identity != null) {
                hello.put("devicePub", LanProtocol
                        .devicePublicB64(identity.getPublic()));
            }
            if (joinApprove) {
                hello.put("approve", true);
            }
            hello.put("enc", encBlockJson(handshake, auth));
            if (hadPriorSession) {
                hello.put("lastSeq", seqDedup.last());
            }
            if (!resumeToken.isEmpty()) {
                hello.put("resumeToken", resumeToken);
            }
            if (!conn.sendPlain(hello)) {
                return attemptFailed(gen, reconnecting,
                        "connect_failed");
            }
            long deadline = System.currentTimeMillis()
                    + WELCOME_TIMEOUT_MS
                    + (joinApprove
                            ? LanProtocol.APPROVE_TIMEOUT_MS : 0);
            JSONObject reply = readHandshakeFrame(conn, socket,
                    deadline);
            if (reply != null
                    && "pending".equals(reply.optString("t"))) {
                // Awaiting host approval; next frame decides.
                reply = readHandshakeFrame(conn, socket, deadline);
            }
            if (reply == null) {
                return attemptFailed(gen, reconnecting,
                        "connect_failed");
            }
            if ("reject".equals(reply.optString("t"))) {
                String reason = reply.optString("reason");
                if (reconnecting && ("rate_limited".equals(reason)
                        || "room_full".equals(reason))) {
                    return Attempt.RETRY;
                }
                return attemptFailed(gen, reconnecting,
                        mapRejectReason(reason));
            }
            JSONObject welcome;
            boolean encryptedSession =
                    "enc-hello".equals(reply.optString("t"));
            if (encryptedSession) {
                JSONObject encBlock = reply.optJSONObject("enc");
                if (encBlock == null || !capsContain(
                        encBlock.optJSONArray("suites"),
                        LanProtocol.ENC_SUITE)) {
                    return attemptFailed(gen, reconnecting,
                            "enc_failed");
                }
                hostCaps.clear();
                parseCaps(reply.optJSONArray("caps"), hostCaps);
                try {
                    conn.enc = handshake.finish(
                            encBlock.optString("eph"),
                            encBlock.optString("nonce"),
                            joinSecret, true, random);
                } catch (Throwable e) {
                    return attemptFailed(gen, reconnecting,
                            "enc_failed");
                }
                conn.auth = auth;
                byte[] hostNonceRaw = LanProtocol.unb64(
                        encBlock.optString("nonce"));
                hostNonceB64 = hostNonceRaw == null
                        ? encBlock.optString("nonce")
                        : LanProtocol.b64(hostNonceRaw);
                if (hostCaps.contains("device-proof")) {
                    // Proof-first host withholds welcome until
                    // this sealed ack verifies; send it now.
                    long ackSeq = hadPriorSession
                            ? seqDedup.last() : -1;
                    if (!sendEncAck(conn, handshake,
                            hostNonceB64, ackSeq)) {
                        return attemptFailed(gen, reconnecting,
                                "enc_failed");
                    }
                    ackSent = true;
                }
                JSONObject sealed = readHandshakeFrame(conn,
                        socket, deadline);
                if (sealed == null
                        || !"enc".equals(sealed.optString("t"))) {
                    return attemptFailed(gen, reconnecting,
                            "enc_failed");
                }
                try {
                    String plain = conn.enc.open(
                            sealed.optLong("n", -1),
                            sealed.optString("d"));
                    welcome = parseObject(plain);
                } catch (Throwable e) {
                    // Wrong QR secret or a man in the middle:
                    // the welcome does not open. Never retry
                    // as plaintext.
                    return attemptFailed(gen, reconnecting,
                            "enc_auth_failed");
                }
                if (welcome == null) {
                    return attemptFailed(gen, reconnecting,
                            "enc_failed");
                }
            } else if ("welcome".equals(reply.optString("t"))) {
                // Legacy host ignored enc. With a QR secret this
                // is a downgrade and is refused; a code join
                // proceeds as labelled plaintext v1.
                if (joinSecret != null) {
                    return attemptFailed(gen, reconnecting,
                            "enc_auth_failed");
                }
                welcome = reply;
                conn.legacy = true;
                conn.auth = "none";
                hostCaps.clear();
            } else {
                return attemptFailed(gen, reconnecting,
                        "enc_failed");
            }
            if (!"welcome".equals(welcome.optString("t"))) {
                return attemptFailed(gen, reconnecting,
                        "connect_failed");
            }
            int welcomeV = welcome.optInt("v", 0);
            if (welcomeV != PROTOCOL_V) {
                return attemptFailed(gen, reconnecting,
                        "bad_version");
            }
            parseCaps(welcome.optJSONArray("caps"), hostCaps);
            long welcomeSeq = welcome.optLong("seq", 0);
            synchronized (this) {
                if (gen != joinGen || (state != State.JOINING
                        && state != State.RECONNECTING)) {
                    conn.closeNow(); // cancelled / superseded
                    return Attempt.TERMINAL;
                }
                hostConn = conn;
                pendingConn = null;
                hostId = truncate(welcome.optString("id"), 64);
                String welcomeRoom =
                        truncate(welcome.optString("room"), 64);
                if (!welcomeRoom.isEmpty()) room = welcomeRoom;
                selfRole = LanProtocol.normalizeRole(
                        welcome.optString("role", joinRole));
                template = welcome.optString("template", "");
                roster = parseRoster(
                        welcome.optJSONArray("peers"));
                resumeToken = truncate(
                        welcome.optString("resumeToken"), 128);
                sessionEncrypted = conn.enc != null;
                sessionAuth = conn.auth;
                sessionLegacy = conn.legacy;
                state = State.CONNECTED;
            }
            welcomed = true;
            if (!hadPriorSession) {
                // Fresh join: history before the welcome is the
                // sync snapshot's job, not replay's.
                seqDedup.advanceTo(welcomeSeq);
            }
            if (encryptedSession && !ackSent) {
                // Legacy host: prove key (and QR secret)
                // possession after welcome; the host activates
                // the seat and replays from lastSeq.
                if (!sendEncAck(conn, handshake, hostNonceB64,
                        hadPriorSession
                                ? seqDedup.last() : welcomeSeq)) {
                    return sessionEnded(gen, conn);
                }
            }
            synchronized (this) {
                if (gen == joinGen && state == State.CONNECTED) {
                    startPinger();
                }
            }
            postState();
            postPeers();
            postMessage(peersEnvelope());
            flushSendQueue(conn);
            readLoop(conn, false);
            return sessionEnded(gen, conn);
        } catch (Throwable e) {
            if (!welcomed) {
                return attemptFailed(gen, reconnecting,
                        "connect_failed");
            }
            return sessionEnded(gen, conn);
        } finally {
            if (pendingConn == conn) pendingConn = null;
            if (conn != null && !conn.isGracefulClosing()) {
                conn.closeNow();
            }
        }
    }

    private JSONObject readHandshakeFrame(Conn conn, Socket socket,
                                          long deadline) {
        try {
            LanProtocol.Frame frame = LanProtocol.readFrame(
                    conn.in, LanProtocol.MAX_LINE_BYTES, deadline,
                    ms -> socket.setSoTimeout(ms));
            return frame.kind == LanProtocol.FrameKind.LINE
                    ? parseObject(frame.line) : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String mapRejectReason(String reason) {
        if ("bad_code".equals(reason)
                || "rate_limited".equals(reason)
                || "bad_version".equals(reason)
                || "room_full".equals(reason)
                || "enc_required".equals(reason)
                || "bad_enc".equals(reason)) {
            return reason;
        }
        return "connect_failed";
    }

    private Attempt attemptFailed(int gen, boolean reconnecting,
                                  String error) {
        if (reconnecting) {
            // Transient reconnect failures retry quietly; a
            // definitive refusal (wrong code, version) ends it.
            if ("connect_failed".equals(error)
                    || "rate_limited".equals(error)
                    || "room_full".equals(error)) {
                return Attempt.RETRY;
            }
            failReconnect(gen, error);
            return Attempt.TERMINAL;
        }
        failJoin(gen, error);
        return Attempt.TERMINAL;
    }

    /**
     * A welcomed session ended. Clean bye (host closed / kicked)
     * is terminal; anything else enters RECONNECTING, keeping
     * the roster and room so the page retains context.
     */
    private Attempt sessionEnded(int gen, Conn conn) {
        boolean live;
        synchronized (this) {
            live = gen == joinGen && hostConn == conn
                    && state == State.CONNECTED;
            if (hostConn == conn) hostConn = null;
            if (live && conn.cleanBye) {
                state = State.IDLE;
                roster = Collections.emptyList();
                room = "";
                hostId = "";
                resumeToken = "";
                joinSecret = null;
                sessionEncrypted = false;
                sessionAuth = "none";
                sessionLegacy = false;
                seqDedup.reset();
                sendQueue.clear();
            } else if (live) {
                state = State.RECONNECTING;
            }
            if (live) stopPinger();
        }
        if (!live) return Attempt.TERMINAL; // user disconnect()
        postState();
        postPeers();
        if (conn.cleanBye) {
            postError("kicked".equals(conn.byeReason)
                    ? "kicked" : "host_left");
            return Attempt.TERMINAL;
        }
        return Attempt.SESSION_DROPPED;
    }

    private void failReconnect(int gen, String error) {
        synchronized (this) {
            if (gen != joinGen) return;
            state = State.IDLE;
            roster = Collections.emptyList();
            room = "";
            hostId = "";
            resumeToken = "";
            joinSecret = null;
            sessionEncrypted = false;
            sessionAuth = "none";
            sessionLegacy = false;
            seqDedup.reset();
            sendQueue.clear();
            stopPinger();
        }
        postState();
        postPeers();
        postError(error);
    }

    private void failJoin(int gen, String error) {
        synchronized (this) {
            if (gen != joinGen) return; // superseded attempt
            if (state == State.JOINING) {
                state = State.IDLE;
                room = "";
                joinSecret = null;
            }
        }
        postState();
        postError(error);
    }

    private void flushSendQueue(Conn conn) {
        String[] next;
        while ((next = sendQueue.peek()) != null) {
            if (!sendToHost(conn, next[0], next[1])) return;
            sendQueue.poll();
        }
    }

    // ------------------------------------------------------ read loop

    private void readLoop(Conn conn, boolean asHost) {
        // Encrypted host-side joins must prove themselves with
        // enc-ack promptly; the ack deadline is absolute too.
        long ackDeadline = asHost && conn.enc != null
                && !conn.activated
                ? System.currentTimeMillis() + WELCOME_TIMEOUT_MS
                : 0;
        long deadline = System.currentTimeMillis()
                + LanProtocol.DEAD_AFTER_MS;
        if (ackDeadline > 0) deadline = Math.min(deadline,
                ackDeadline);
        int badJson = 0;
        int oversize = 0;
        while (conn.open) {
            LanProtocol.Frame frame;
            try {
                final Socket socket = conn.socket;
                frame = LanProtocol.readFrame(conn.in,
                        LanProtocol.MAX_LINE_BYTES, deadline,
                        ms -> socket.setSoTimeout(ms));
            } catch (java.net.SocketTimeoutException e) {
                conn.timedOut = true;
                return;
            } catch (IOException e) {
                return; // reset / unbounded line / closed
            }
            if (frame.kind == LanProtocol.FrameKind.EOF) return;
            deadline = System.currentTimeMillis()
                    + LanProtocol.DEAD_AFTER_MS;
            if (ackDeadline > 0 && !conn.activated) {
                if (System.currentTimeMillis() > ackDeadline) {
                    return; // never proved the keys
                }
                deadline = Math.min(deadline, ackDeadline);
            }
            if (frame.kind == LanProtocol.FrameKind.OVERSIZE) {
                if (++oversize
                        >= LanProtocol.OVERSIZE_LINE_LIMIT) {
                    return;
                }
                continue;
            }
            oversize = 0;
            String line = frame.line;
            if (line.isEmpty()) continue;
            JSONObject obj = parseObject(line);
            if (obj == null) {
                if (++badJson >= LanProtocol.BAD_JSON_LIMIT) {
                    return;
                }
                continue;
            }
            badJson = 0;
            if (!conn.inboundRate.tryAcquire(
                    System.currentTimeMillis())) {
                continue; // flood: drop frame, keep connection
            }
            if (!handleWireFrame(conn, asHost, obj)) return;
        }
    }

    /**
     * One wire frame: unseal enc, reassemble chunk, then handle
     * the inner envelope. Returns false when the connection must
     * close (plaintext on an encrypted connection, failed tag,
     * replayed counter, hostile chunking, bye).
     */
    private boolean handleWireFrame(Conn conn, boolean asHost,
                                    JSONObject obj) {
        String t = obj.optString("t");
        if ("enc".equals(t)) {
            if (conn.enc == null) return false;
            final String plain;
            try {
                plain = conn.enc.open(obj.optLong("n", -1),
                        obj.optString("d"));
            } catch (Throwable e) {
                return false; // tag failure / counter replay
            }
            JSONObject inner = parseObject(plain);
            if (inner == null) return false;
            return handleEnvelope(conn, asHost, inner);
        }
        if (conn.enc != null) {
            return false; // plaintext after enc handshake
        }
        return handleEnvelope(conn, asHost, obj);
    }

    private boolean handleEnvelope(Conn conn, boolean asHost,
                                   JSONObject obj) {
        String t = obj.optString("t");
        if (asHost && conn.enc != null && !conn.activated
                && !"enc-ack".equals(t) && !"bye".equals(t)) {
            if (conn.proofRequired && !conn.proofVerified) {
                // device-proof peer must prove identity in
                // enc-ack first; no other frame activates it.
                return false;
            }
            // First valid sealed frame = proof of key/secret
            // possession (some platforms send no enc-ack).
            if (!activateClient(conn, PROTOCOL_V,
                    !conn.welcomeSent)) {
                conn.cleanBye = true;
                return false;
            }
            broadcastPeers(conn.id);
            postPeers();
            postMessage(peersEnvelope());
            postMessage(syncEnvelope(conn, conn.resumedJoin));
        }
        switch (t) {
            case "chunk": {
                if (!conn.open) return false;
                final String complete;
                try {
                    complete = conn.chunkAssembler.accept(
                            new LanProtocol.Chunk(
                                    obj.optString("id"),
                                    obj.optInt("idx", -1),
                                    obj.optInt("total", -1),
                                    obj.optString("data")),
                            System.currentTimeMillis());
                } catch (Throwable e) {
                    return false; // hostile chunking
                }
                if (complete == null) return true;
                JSONObject inner = parseObject(complete);
                if (inner == null) return false;
                if ("chunk".equals(inner.optString("t"))
                        || "enc".equals(inner.optString("t"))) {
                    return false; // no nested wrapping
                }
                return handleEnvelope(conn, asHost, inner);
            }
            case "enc-ack": {
                if (!asHost || conn.activated) return true;
                if (conn.proofRequired && !conn.proofVerified) {
                    byte[] transcript = LanProtocol
                            .deviceProofTranscript(conn.id,
                                    conn.clientNonceB64,
                                    conn.hostNonceB64);
                    if (!LanProtocol.verifyDeviceProof(
                            conn.devicePub, transcript,
                            obj.optString("deviceProof"))) {
                        return false; // impersonation attempt
                    }
                    conn.proofVerified = true;
                    if (conn.registerTrustAfterProof) {
                        conn.registerTrustAfterProof = false;
                        if (trustedDevices.add(conn.fingerprint)) {
                            listener.onLanTrustChanged();
                        }
                    }
                }
                if (obj.has("lastSeq")) {
                    long ackSeq = obj.optLong("lastSeq", -1);
                    if (ackSeq >= 0) conn.joinLastSeq = ackSeq;
                }
                if (!activateClient(conn, PROTOCOL_V,
                        !conn.welcomeSent)) {
                    conn.cleanBye = true;
                    return false;
                }
                broadcastPeers(conn.id);
                postPeers();
                postMessage(peersEnvelope());
                postMessage(syncEnvelope(conn, conn.resumedJoin));
                return true;
            }
            case "ping": {
                // Legit pings arrive every 10s; cap pong
                // replies so a ping flood cannot amplify.
                long nowMs = System.currentTimeMillis();
                if (nowMs - conn.lastPongAtMs < 500) return true;
                conn.lastPongAtMs = nowMs;
                JSONObject pong = new JSONObject();
                try {
                    pong.put("t", "pong");
                    if (obj.has("ts")) {
                        pong.put("ts", obj.get("ts"));
                    }
                } catch (Exception ignored) {
                }
                conn.send(pong);
                return true;
            }
            case "pong":
                return true;
            case "bye":
                conn.cleanBye = true;
                conn.byeReason =
                        truncate(obj.optString("reason"), 64);
                return false;
            case "msg": {
                if (!conn.msgRate.tryAcquire(
                        System.currentTimeMillis())) {
                    return true; // over 300/s: drop, stay connected
                }
                if (asHost) {
                    relayFromClient(conn, obj);
                } else {
                    // Seq de-duplication: replay overlap and
                    // retransmits never reach the page twice.
                    if (obj.has("seq") && !seqDedup.accept(
                            obj.optLong("seq", 0))) {
                        return true;
                    }
                    postMessage(obj);
                }
                return true;
            }
            case "peers":
                if (!asHost) {
                    roster = parseRoster(
                            obj.optJSONArray("peers"));
                    postPeers();
                    postMessage(obj);
                }
                return true;
            case "need_snapshot":
                if (!asHost) {
                    seqDedup.advanceTo(obj.optLong("seq", 0));
                    postMessage(obj);
                }
                return true;
            default:
                return true; // unknown types ignored (forward-compat)
        }
    }

    /** Host relay: stamp sender, route by optional "to". */
    private void relayFromClient(Conn from, JSONObject obj) {
        if (LanProtocol.isReadonlyRole(from.role)) {
            JSONObject err = new JSONObject();
            try {
                err.put("t", "error");
                err.put("reason", "role_readonly");
            } catch (Exception ignored) {}
            from.send(err);
            return;
        }
        try {
            JSONObject env = new JSONObject();
            env.put("t", "msg");
            env.put("data", obj.has("data")
                    ? obj.get("data") : JSONObject.NULL);
            env.put("from", from.id);
            env.put("fromName", from.name);
            String to = obj.optString("to").trim();
            if (!to.isEmpty()) env.put("to", to);
            routeFromHost(env, to, from.id);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Assign the next room seq, append to the replay log and
     * deliver — atomically under seqLock, so per-connection
     * delivery order always matches seq order and resume replay
     * cannot interleave with live traffic.
     */
    /**
     * Spectator delay (anti screen-peek) for app messages,
     * live and replayed alike. Delayed messages sit in the
     * member's bounded queue (drop on overflow) drained by one
     * shared scheduler thread — never a thread per message,
     * so a message flood cannot exhaust threads or memory.
     */
    private void deliver(Conn c, String json) {
        if ("spectator".equals(c.role) && spectatorDelayMs > 0) {
            long now = System.currentTimeMillis();
            long due = c.delayQueue.offer(
                    json, now, spectatorDelayMs);
            if (due < 0) return; // queue bound: drop
            ScheduledExecutorService scheduler =
                    ensureDelayScheduler();
            if (scheduler == null) {
                c.delayQueue.clear();
                return;
            }
            try {
                scheduler.schedule(() -> drainDelayed(c),
                        Math.max(0, due - now),
                        TimeUnit.MILLISECONDS);
            } catch (Throwable e) {
                c.delayQueue.clear();
            }
            return;
        }
        c.sendEnvelope(json);
    }

    private void drainDelayed(Conn c) {
        for (LanProtocol.SpectatorDelayQueue.Entry e
                : c.delayQueue.pollDue(
                        System.currentTimeMillis())) {
            if (c.open) c.sendEnvelope(e.json);
        }
        long nextDue = c.delayQueue.nextDueMs();
        if (nextDue >= 0 && c.open) {
            ScheduledExecutorService scheduler =
                    ensureDelayScheduler();
            if (scheduler != null) {
                try {
                    scheduler.schedule(() -> drainDelayed(c),
                            Math.max(0, nextDue
                                    - System.currentTimeMillis()),
                            TimeUnit.MILLISECONDS);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private ScheduledExecutorService ensureDelayScheduler() {
        ScheduledExecutorService scheduler = delayScheduler;
        if (scheduler != null && !scheduler.isShutdown()) {
            return scheduler;
        }
        synchronized (this) {
            if (state != State.HOSTING) return null;
            scheduler = delayScheduler;
            if (scheduler == null || scheduler.isShutdown()) {
                scheduler = Executors
                        .newSingleThreadScheduledExecutor(r -> {
                            Thread t = new Thread(
                                    r, "lan-spec-delay");
                            t.setDaemon(true);
                            return t;
                        });
                delayScheduler = scheduler;
            }
            return scheduler;
        }
    }

    private void routeFromHost(JSONObject env, String to,
                               String fromId) {
        synchronized (seqLock) {
            try {
                long seq = replayLog.nextSeq();
                env.put("seq", seq);
                replayLog.append(new LanProtocol.ReplayLog.Entry(
                        seq, env.toString(),
                        to == null ? "" : to, fromId));
            } catch (Exception ignored) {
            }
            String json = env.toString();
            if (to != null && !to.isEmpty()) {
                if (to.equals(selfId)) {
                    postMessage(env);
                    return;
                }
                Conn target;
                synchronized (this) {
                    target = clients.get(to);
                }
                // Missing or away target: drop (no offline
                // mailbox; the replay log covers resume).
                if (target != null) deliver(target, json);
                return;
            }
            // Broadcast: host page (unless host is the sender)
            // + every other live client.
            if (!selfId.equals(fromId)) postMessage(env);
            List<Conn> targets;
            synchronized (this) {
                targets = new ArrayList<>(clients.values());
            }
            for (Conn c : targets) {
                if (c.id != null && !c.id.equals(fromId)) {
                    deliver(c, json);
                }
            }
        }
    }

    // ------------------------------------------------------------ send

    /**
     * Page-originated send. dataJson is any JSON value (already
     * stringified by the injected JS). toId empty = broadcast.
     * Returns false (with lastSendError set for the page error
     * event) when not in a room, over the size/rate cap, aimed
     * at a missing/away peer, or when the reconnect queue is
     * full. While RECONNECTING, sends queue up to
     * SEND_QUEUE_LIMIT and flush on resume.
     */
    boolean sendData(String dataJson, String toId) {
        if (dataJson == null) dataJson = "null";
        if (LanProtocol.jsonTooDeep(dataJson,
                LanProtocol.MAX_JSON_DEPTH)) {
            lastSendError = "message_too_deep";
            return false;
        }
        int dataBytes = dataJson.getBytes(
                StandardCharsets.UTF_8).length;
        if (dataBytes > LanProtocol.MAX_PAGE_MSG_BYTES) {
            lastSendError = "message_too_large";
            return false;
        }
        // A large snapshot needs chunk support on the far end;
        // without it the frame would exceed the line cap.
        if (state == State.CONNECTED
                && dataBytes > LanProtocol.CHUNK_THRESHOLD_BYTES
                && !hostCaps.contains("chunk")) {
            lastSendError = "message_too_large";
            return false;
        }
        State now = state;
        if (now != State.HOSTING && now != State.CONNECTED
                && now != State.RECONNECTING) {
            lastSendError = "not_connected";
            return false;
        }
        if (!pageSendRate.tryAcquire(System.currentTimeMillis())) {
            lastSendError = "rate_limited";
            return false;
        }
        String to = toId == null ? "" : toId.trim();
        if (now == State.RECONNECTING) {
            if (sendQueue.offer(dataJson, to)) return true;
            lastSendError = "queue_full";
            return false;
        }
        Object data;
        try {
            data = new JSONTokener(dataJson).nextValue();
        } catch (Throwable e) {
            data = dataJson;
        }
        try {
            if (now == State.HOSTING) {
                if (!to.isEmpty() && !to.equals(selfId)) {
                    synchronized (this) {
                        if (!clients.containsKey(to)) {
                            lastSendError = "peer_unavailable";
                            return false;
                        }
                    }
                }
                JSONObject env = new JSONObject();
                env.put("t", "msg");
                env.put("data", data == null
                        ? JSONObject.NULL : data);
                env.put("from", selfId);
                env.put("fromName", selfName);
                if (!to.isEmpty()) env.put("to", to);
                routeFromHost(env, to, selfId);
                return true;
            }
            Conn conn = hostConn;
            if (conn == null) {
                lastSendError = "not_connected";
                return false;
            }
            if (sendToHost(conn, dataJson, to)) return true;
            lastSendError = "send_failed";
            return false;
        } catch (Throwable e) {
            lastSendError = "send_failed";
            return false;
        }
    }

    private boolean sendToHost(Conn conn, String dataJson,
                               String to) {
        Object data;
        try {
            data = new JSONTokener(dataJson).nextValue();
        } catch (Throwable e) {
            data = dataJson;
        }
        try {
            JSONObject env = new JSONObject();
            env.put("t", "msg");
            env.put("data", data == null ? JSONObject.NULL : data);
            if (to != null && !to.isEmpty()) env.put("to", to);
            return conn.send(env);
        } catch (Throwable e) {
            return false;
        }
    }

    // ------------------------------------------------------- lifecycle

    /** Leave/close the room. Discovery keeps its own on/off. */
    synchronized void disconnect() {
        joinGen++; // cancel any join/reconnect attempt
        ScheduledExecutorService scheduler = delayScheduler;
        delayScheduler = null;
        if (scheduler != null) scheduler.shutdownNow();
        for (String rid : new ArrayList<>(
                pendingApprovals.keySet())) {
            denyJoin(rid);
        }
        Thread t = clientThread;
        if (t != null) t.interrupt();
        if (state == State.HOSTING) {
            JSONObject bye = new JSONObject();
            try {
                bye.put("t", "bye");
                bye.put("reason", "host_left");
            } catch (Exception ignored) {
            }
            List<Conn> targets = new ArrayList<>(hostConns);
            clients.clear();
            seats.clear();
            for (Conn c : targets) {
                if (c.authenticated) {
                    c.send(bye);
                    c.closeGracefully();
                } else {
                    c.closeNow();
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
        } else {
            if (hostConn != null) {
                JSONObject bye = new JSONObject();
                try {
                    bye.put("t", "bye");
                    bye.put("reason", "left");
                } catch (Exception ignored) {
                }
                hostConn.send(bye);
                hostConn.closeGracefully();
                hostConn = null;
            }
            if (pendingConn != null) {
                pendingConn.closeNow();
                pendingConn = null;
            }
        }
        boolean wasActive = state != State.IDLE;
        state = State.IDLE;
        roster = Collections.emptyList();
        room = "";
        code = "";
        roomSecret = null;
        joinSecret = null;
        sessionEncrypted = false;
        sessionAuth = "none";
        sessionLegacy = false;
        hostCaps.clear();
        seqDedup.reset();
        replayLog.clear();
        pendingAck.clear();
        hostId = "";
        resumeToken = "";
        sendQueue.clear();
        stopPinger();
        releaseMulticastLockIfIdle();
        if (wasActive) {
            postState();
            postPeers();
        }
    }

    void shutdown() {
        disconnect();
        stopDiscovery();
        releaseMulticastLockIfIdle();
    }

    private synchronized void startPinger() {
        stopPinger();
        pinger = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "lan-ping");
            t.setDaemon(true);
            return t;
        });
        long intervalSec = LanProtocol.PING_INTERVAL_MS / 1000;
        pinger.scheduleWithFixedDelay(() -> {
            try {
                if (state == State.HOSTING) {
                    // Expired resume seats leave the roster.
                    if (seats.purgeExpired(
                            System.currentTimeMillis())) {
                        synchronized (LanManager.this) {
                            rebuildRosterLocked();
                        }
                        broadcastPeers(null);
                        postPeers();
                        postMessage(peersEnvelope());
                    }
                    JSONObject ping = pingJson();
                    List<Conn> targets;
                    synchronized (LanManager.this) {
                        targets = new ArrayList<>(clients.values());
                    }
                    for (Conn c : targets) c.send(ping);
                } else if (state == State.CONNECTED
                        && hostConn != null) {
                    hostConn.send(pingJson());
                }
            } catch (Exception ignored) {
            }
        }, intervalSec, intervalSec, TimeUnit.SECONDS);
    }

    private static JSONObject pingJson() throws Exception {
        JSONObject ping = new JSONObject();
        ping.put("t", "ping");
        ping.put("ts", System.currentTimeMillis());
        return ping;
    }

    private synchronized void stopPinger() {
        if (pinger != null) {
            pinger.shutdownNow();
            pinger = null;
        }
    }

    // ------------------------------------------------------------ NSD

    private NsdManager nsd() {
        if (nsd == null) {
            nsd = (NsdManager) appContext.getSystemService(
                    Context.NSD_SERVICE);
        }
        return nsd;
    }

    private void registerNsd() {
        NsdManager mgr = nsd();
        if (mgr == null) {
            postError("nsd_register_failed");
            return;
        }
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName("StarDock-" + LanProtocol.shortId(selfId));
        info.setServiceType(SERVICE_TYPE);
        info.setPort(listenPort);
        info.setAttribute("v", Integer.toString(PROTOCOL_V));
        info.setAttribute("caps", String.join(",",
                LanProtocol.CAPS_V2));
        info.setAttribute("enc", encOnly ? "only" : "1");
        info.setAttribute("room", room);
        info.setAttribute("host", selfName);
        final NsdManager.RegistrationListener[] self =
                new NsdManager.RegistrationListener[1];
        self[0] = new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo i) {
                if (regListener == self[0]) {
                    registeredName = i.getServiceName();
                }
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo i,
                                             int errorCode) {
                // Room still works via manual IP:port join.
                postError("nsd_register_failed");
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo i) {
                if (regListener == self[0]) {
                    registeredName = "";
                }
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo i,
                                               int errorCode) {
            }
        };
        regListener = self[0];
        try {
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD,
                    regListener);
        } catch (Exception e) {
            postError("nsd_register_failed");
        }
    }

    private void unregisterNsd() {
        if (nsd != null && regListener != null) {
            try {
                nsd.unregisterService(regListener);
            } catch (Exception ignored) {
            }
            regListener = null;
        }
        registeredName = "";
    }

    synchronized void startDiscovery() {
        if (discovering) return;
        NsdManager mgr = nsd();
        if (mgr == null) {
            postError("discovery_failed");
            return;
        }
        acquireMulticastLock();
        final NsdManager.DiscoveryListener[] self =
                new NsdManager.DiscoveryListener[1];
        self[0] = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String type) {
            }

            @Override
            public void onDiscoveryStopped(String type) {
            }

            @Override
            public void onStartDiscoveryFailed(String type,
                                               int errorCode) {
                if (discListener != self[0]) return;
                discovering = false;
                discListener = null;
                releaseMulticastLockIfIdle();
                postDiscovered();
                postError("discovery_failed");
            }

            @Override
            public void onStopDiscoveryFailed(String type,
                                              int errorCode) {
            }

            @Override
            public void onServiceFound(NsdServiceInfo info) {
                if (discListener != self[0]) return;
                if (!isOurType(info.getServiceType())) return;
                if (info.getServiceName() != null
                        && info.getServiceName()
                        .equals(registeredName)) {
                    return; // our own room
                }
                enqueueResolve(info);
            }

            @Override
            public void onServiceLost(NsdServiceInfo info) {
                if (discListener != self[0]) return;
                synchronized (discovered) {
                    discovered.remove(info.getServiceName());
                }
                postDiscovered();
            }
        };
        discListener = self[0];
        try {
            mgr.discoverServices(SERVICE_TYPE,
                    NsdManager.PROTOCOL_DNS_SD, discListener);
            discovering = true;
            postDiscovered();
        } catch (Exception e) {
            discovering = false;
            discListener = null;
            releaseMulticastLockIfIdle();
            postError("discovery_failed");
        }
    }

    synchronized void stopDiscovery() {
        if (!discovering && discListener == null) return;
        discovering = false;
        if (nsd != null && discListener != null) {
            try {
                nsd.stopServiceDiscovery(discListener);
            } catch (Exception ignored) {
            }
            discListener = null;
        }
        synchronized (discovered) {
            discovered.clear();
        }
        synchronized (resolveQueue) {
            resolveQueue.clear();
            resolving = false;
            resolveGen++;
        }
        releaseMulticastLockIfIdle();
        postDiscovered();
    }

    private static boolean isOurType(String type) {
        if (type == null) return false;
        String t = type.endsWith(".") ? type : type + ".";
        return SERVICE_TYPE.equalsIgnoreCase(t);
    }

    private int resolveGen = 0;

    /** NSD resolve is one-at-a-time on older Android; queue it.
     *  Bounded + de-duplicated by service name (audit 6.3). */
    private void enqueueResolve(NsdServiceInfo info) {
        String name = info.getServiceName();
        synchronized (resolveQueue) {
            if (resolveQueue.size()
                    >= LanProtocol.MAX_DISCOVERED) {
                return;
            }
            for (NsdServiceInfo queued : resolveQueue) {
                if (name != null
                        && name.equals(queued.getServiceName())) {
                    return;
                }
            }
            resolveQueue.add(info);
        }
        resolveNext();
    }

    private void resolveNext() {
        final NsdServiceInfo next;
        final int gen;
        synchronized (resolveQueue) {
            if (resolving) return;
            next = resolveQueue.poll();
            if (next == null) return;
            resolving = true;
            gen = ++resolveGen;
        }
        main.postDelayed(() -> {
            synchronized (resolveQueue) {
                if (!resolving || resolveGen != gen) return;
                resolving = false;
            }
            resolveNext();
        }, 10_000);
        NsdManager mgr = nsd();
        if (mgr == null) {
            synchronized (resolveQueue) {
                resolving = false;
            }
            return;
        }
        try {
            // resolveService is deprecated on API 34+ in favour of
            // registerServiceInfoCallback, but still works and is
            // the only API covering minSdk 28 without two paths.
            @SuppressWarnings("deprecation")
            NsdManager.ResolveListener rl =
                    new NsdManager.ResolveListener() {
                        @Override
                        public void onResolveFailed(
                                NsdServiceInfo info, int errorCode) {
                            finishResolve();
                        }

                        @Override
                        public void onServiceResolved(
                                NsdServiceInfo info) {
                            try {
                                addDiscovered(info);
                            } finally {
                                finishResolve();
                            }
                        }
                    };
            //noinspection deprecation
            mgr.resolveService(next, rl);
        } catch (Exception e) {
            finishResolve();
        }
    }

    private void finishResolve() {
        synchronized (resolveQueue) {
            if (!resolving) return;
            resolving = false;
            resolveGen++;
        }
        resolveNext();
    }

    private void addDiscovered(NsdServiceInfo info) {
        if (!discovering) return; // late resolve after stop
        if (info.getHost() == null || info.getPort() <= 0) return;
        String address = info.getHost().getHostAddress();
        if (address == null) return;
        Map<String, byte[]> attrs = info.getAttributes();
        String v = attr(attrs, "v");
        int version = PROTOCOL_V;
        try {
            if (v != null) version = Integer.parseInt(v.trim());
        } catch (NumberFormatException ignored) {
            version = -1;
        }
        // Other-version rooms stay visible, flagged
        // incompatible, so the user learns an upgrade is
        // needed instead of seeing an empty list. Rooms whose
        // TXT caps lack enc are legacy plaintext, labelled.
        boolean incompatible = version != PROTOCOL_V;
        String txtCaps = attr(attrs, "caps");
        boolean encCapable = txtCaps != null
                && ("," + txtCaps + ",").contains(",enc,");
        String roomName = attr(attrs, "room");
        String hostName = attr(attrs, "host");
        String serviceName = info.getServiceName() == null
                ? "" : info.getServiceName();
        if (serviceName.equals(registeredName)) return;
        Discovered d = new Discovered(
                serviceName,
                LanProtocol.sanitizeName(roomName,
                        hostName == null ? serviceName : hostName),
                LanProtocol.sanitizeName(hostName, ""),
                address, info.getPort(), incompatible, version,
                encCapable);
        synchronized (discovered) {
            if (!discovered.containsKey(serviceName)
                    && discovered.size()
                    >= LanProtocol.MAX_DISCOVERED) {
                return;
            }
            discovered.put(serviceName, d);
        }
        postDiscovered();
    }

    private static String attr(Map<String, byte[]> attrs, String key) {
        if (attrs == null) return null;
        byte[] v = attrs.get(key);
        return v == null ? null
                : new String(v, StandardCharsets.UTF_8);
    }

    private void acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                WifiManager wifi = (WifiManager) appContext
                        .getSystemService(Context.WIFI_SERVICE);
                if (wifi == null) return;
                multicastLock = wifi.createMulticastLock(
                        "stardock-lan");
                multicastLock.setReferenceCounted(false);
            }
            if (!multicastLock.isHeld()) multicastLock.acquire();
        } catch (Exception ignored) {
            // Some OEM ROMs restrict this; NSD may still work, and
            // manual IP:port join always does.
        }
    }

    private void releaseMulticastLockIfIdle() {
        if (state == State.HOSTING || discovering) return;
        try {
            if (multicastLock != null && multicastLock.isHeld()) {
                multicastLock.release();
            }
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------- roster

    /** Caller holds this (host side). Host first, then live
     *  members in join order, then away seats. */
    private void rebuildRosterLocked() {
        List<Peer> list = new ArrayList<>();
        list.add(new Peer(selfId, selfName, true, false,
                true, "none", false));
        for (Conn c : clients.values()) {
            list.add(new Peer(c.id, c.name, false, false,
                    c.enc != null, c.auth, c.legacy,
                    c.role, c.trust, c.proofRequired));
        }
        List<LanProtocol.ResumeSeats.Seat> away =
                seats.seats(System.currentTimeMillis());
        away.sort((a, b) -> a.id.compareTo(b.id));
        for (LanProtocol.ResumeSeats.Seat s : away) {
            list.add(new Peer(s.id, s.name, false, true,
                    s.encrypted, s.auth, s.legacy));
        }
        roster = list;
    }

    /** Wire roster: every entry carries id/name/host, plus
     *  away:true for held resume seats. */
    private JSONArray rosterJson() {
        return rosterJsonWith(null);
    }

    /** Roster JSON; extra (a joining member whose enc-ack is
     *  still pending) is appended when not already present. */
    private JSONArray rosterJsonWith(Conn extra) {
        JSONArray arr = new JSONArray();
        boolean extraSeen = extra == null;
        for (Peer p : roster) {
            if (extra != null && p.id.equals(extra.id)) {
                extraSeen = true;
            }
            arr.put(peerJson(p.id, p.name,
                    p.host || isHostPeer(p.id), p.away,
                    p.encrypted, p.auth, p.legacy,
                    p.role, p.trust, p.proofRequired));
        }
        if (!extraSeen) {
            arr.put(peerJson(extra.id, extra.name, false, false,
                    extra.enc != null, extra.auth, extra.legacy,
                    extra.role, extra.trust,
                    extra.proofRequired));
        }
        return arr;
    }

    private static JSONObject peerJson(String id, String name,
                                       boolean host, boolean away,
                                       boolean encrypted,
                                       String auth, boolean legacy,
                                       String role, String trust,
                                       boolean proofRequired) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("name", name);
            o.put("host", host);
            if (away) o.put("away", true);
            o.put("encrypted", encrypted);
            o.put("auth", auth);
            // iOS/desktop roster shape: enc = auth level/plain.
            o.put("enc", encrypted ? auth : "plain");
            if (legacy) o.put("legacy", true);
            o.put("role", LanProtocol.normalizeRole(role));
            if (trust != null) o.put("trust", trust);
            o.put("proofRequired", proofRequired);
            o.put("proofBound", proofRequired);
        } catch (Exception ignored) {
        }
        return o;
    }

    private JSONObject peersEnvelope() {
        JSONObject env = new JSONObject();
        try {
            env.put("t", "peers");
            env.put("peers", rosterJson());
        } catch (Exception ignored) {
        }
        return env;
    }

    private void broadcastPeers(String excludeId) {
        JSONObject env = peersEnvelope();
        List<Conn> targets;
        synchronized (this) {
            targets = new ArrayList<>(clients.values());
        }
        for (Conn c : targets) {
            if (excludeId == null || !excludeId.equals(c.id)) {
                c.send(env);
            }
        }
    }

    private List<Peer> parseRoster(JSONArray arr) {
        List<Peer> list = new ArrayList<>();
        if (arr == null) return list;
        Set<String> seen = new HashSet<>();
        boolean anyHost = false;
        for (int i = 0; i < arr.length()
                && list.size() < LanProtocol.MAX_ROOM_PEOPLE; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id").trim();
            if (id.isEmpty() || id.length() > 64
                    || !seen.add(id)) {
                continue;
            }
            boolean host = o.optBoolean("host", false);
            anyHost |= host;
            String peerAuth = o.optString("auth", "none");
            boolean peerEncrypted =
                    o.optBoolean("encrypted", false);
            boolean peerLegacy = o.optBoolean("legacy", false);
            String encLabel = o.optString("enc", "");
            if (peerAuth.equals("none")
                    && ("qr".equals(encLabel)
                    || "code".equals(encLabel)
                    || "none".equals(encLabel))) {
                // iOS/desktop roster: enc carries the auth level.
                peerAuth = encLabel;
                peerEncrypted = true;
            } else if ("plain".equals(encLabel)
                    && !o.has("encrypted")) {
                peerLegacy = true;
            }
            if (!"qr".equals(peerAuth) && !"code".equals(peerAuth)) {
                peerAuth = "none";
            }
            String peerTrust = o.optString("trust", "code");
            if (!"code".equals(peerTrust)
                    && !"qr".equals(peerTrust)
                    && !"approve".equals(peerTrust)
                    && !"trusted".equals(peerTrust)
                    && !"resume".equals(peerTrust)) {
                peerTrust = "code";
            }
            // proofRequired is the current name; legacy hosts
            // sent the same value as "verified"/"proofBound".
            boolean peerProofRequired = o.has("proofRequired")
                    ? o.optBoolean("proofRequired", false)
                    : o.optBoolean("proofBound",
                            o.optBoolean("verified", false));
            list.add(new Peer(id, LanProtocol.sanitizeName(
                    o.optString("name"), "StarDock"),
                    host, o.optBoolean("away", false),
                    peerEncrypted, peerAuth, peerLegacy,
                    o.optString("role", "player"), peerTrust,
                    peerProofRequired));
        }
        // Older hosts omitted the wire host flag; the roster is
        // host-first by convention, so infer it.
        if (!anyHost && !list.isEmpty()) {
            Peer first = list.get(0);
            list.set(0, new Peer(first.id, first.name,
                    true, first.away, first.encrypted,
                    first.auth, first.legacy,
                    first.role, first.trust,
                    first.proofRequired));
        }
        return list;
    }

    // ------------------------------------------------------- JS-facing

    /**
     * Standard state() shape {connected, role:'host'|'peer'|
     * 'none', room, selfId, peerCount}, with the legacy Android
     * fields kept for one compatibility cycle: state, id, name,
     * peers (headcount), code (host only), v. isHost mirrors
     * the iOS dialect.
     */
    String stateJson() {
        JSONObject o = new JSONObject();
        try {
            boolean connected = state == State.HOSTING
                    || state == State.CONNECTED;
            o.put("connected", connected);
            o.put("role", state == State.HOSTING ? "host"
                    : state == State.IDLE ? "none" : "peer");
            o.put("room", room);
            o.put("selfId", selfId);
            o.put("peerCount", roster.size());
            o.put("state", state.name().toLowerCase(
                    java.util.Locale.ROOT));
            o.put("id", selfId);
            o.put("name", selfName);
            o.put("isHost", state == State.HOSTING);
            if (state == State.HOSTING) o.put("code", code);
            o.put("peers", roster.size());
            o.put("v", PROTOCOL_V);
            // v2 security label for the page/UI.
            o.put("encrypted", state == State.HOSTING
                    ? plaintextPeerCount() == 0
                    : sessionEncrypted);
            o.put("auth", state == State.HOSTING
                    ? "none" : sessionAuth);
            o.put("legacy", sessionLegacy);
            o.put("encOnly", encOnly);
            o.put("lastSeq", state == State.HOSTING
                    ? replayLog.currentSeq() : seqDedup.last());
            o.put("selfRole", state == State.HOSTING
                    ? "player" : selfRole);
        } catch (Exception ignored) {
        }
        return o.toString();
    }

    /** peers(): [{id, name, host, self, away}]. */
    String peersJson() {
        JSONArray arr = new JSONArray();
        for (Peer p : roster) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("host", p.host || isHostPeer(p.id));
                o.put("self", selfId.equals(p.id));
                o.put("away", p.away);
                o.put("encrypted", p.encrypted);
                o.put("auth", p.auth);
                o.put("legacy", p.legacy);
                o.put("role", p.role);
                o.put("trust", p.trust);
                o.put("proofRequired", p.proofRequired);
                o.put("proofBound", p.proofRequired);
            } catch (Exception ignored) {
            }
            arr.put(o);
        }
        return arr.toString();
    }

    // --------------------------------------------------------- helpers

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static JSONObject parseObject(String line) {
        if (line == null || line.isEmpty()) return null;
        if (LanProtocol.jsonTooDeep(line,
                LanProtocol.MAX_JSON_DEPTH)) {
            return null;
        }
        try {
            return new JSONObject(line);
        } catch (Throwable e) {
            return null;
        }
    }

    private void postState() {
        if (!statePostPending.compareAndSet(false, true)) return;
        main.post(() -> {
            statePostPending.set(false);
            listener.onLanStateChanged();
        });
    }

    private void postPeers() {
        if (!peersPostPending.compareAndSet(false, true)) return;
        main.post(() -> {
            peersPostPending.set(false);
            listener.onLanPeersChanged();
        });
    }

    private void postDiscovered() {
        if (!discoveredPostPending.compareAndSet(false, true)) {
            return;
        }
        main.post(() -> {
            discoveredPostPending.set(false);
            listener.onLanDiscoveredChanged();
        });
    }

    private void postMessage(JSONObject env) {
        if (pendingMessages.incrementAndGet()
                > MAX_PENDING_MESSAGES) {
            pendingMessages.decrementAndGet();
            return;
        }
        main.post(() -> {
            pendingMessages.decrementAndGet();
            listener.onLanMessage(env);
        });
    }

    private void postError(String error) {
        main.post(() -> listener.onLanError(error));
    }
}

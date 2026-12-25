/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.content.Context;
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
 * Experimental LAN multiplayer engine, protocol v1 (standardized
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
 *       "caps":["resume","sync-hook","bye-reason"],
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
    static final int PROTOCOL_V = 1;
    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int WELCOME_TIMEOUT_MS = 8_000;

    enum State { IDLE, HOSTING, JOINING, CONNECTED, RECONNECTING }

    static final class Peer {
        final String id;
        final String name;
        final boolean host;
        final boolean away;

        Peer(String id, String name, boolean host, boolean away) {
            this.id = id;
            this.name = name;
            this.host = host;
            this.away = away;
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

        Discovered(String serviceName, String room, String hostName,
                   String address, int port, boolean incompatible) {
            this.serviceName = serviceName;
            this.room = room;
            this.hostName = hostName;
            this.address = address;
            this.port = port;
            this.incompatible = incompatible;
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

        Conn(Socket socket) throws IOException {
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
            return sendLine(obj.toString());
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
    private final LanProtocol.ResumeSeats seats =
            new LanProtocol.ResumeSeats();
    // Client side.
    private volatile Conn hostConn;
    private volatile Conn pendingConn;
    private volatile Thread clientThread;
    private volatile String joinHost = "";
    private volatile int joinPort = 0;
    private volatile String joinCode = "";
    private volatile String resumeToken = "";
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
        hostId = selfId;
        clients.clear();
        seats.clear();
        codeLimiter.clear(); // fresh room, fresh pairing code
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
                conn = new Conn(socket);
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
            if (hello.optInt("v", 0) != PROTOCOL_V) {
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
            long now = System.currentTimeMillis();
            // Resume first: a valid token reclaims the held seat
            // without the pairing code and bypasses code
            // throttling. An invalid/expired token falls through
            // to the code path (the client also sends its code).
            String offeredToken =
                    hello.optString("resumeToken").trim();
            LanProtocol.ResumeSeats.Seat claimed = offeredToken
                    .isEmpty() ? null
                    : seats.claim(peerId, offeredToken, now);
            boolean resumed = claimed != null;
            if (!resumed) {
                if (codeLimiter.isCoolingDown(remoteIp, now)) {
                    reject(conn, "rate_limited");
                    return;
                }
                if (!LanProtocol.codeEquals(code,
                        hello.optString("code"))) {
                    boolean cooling = codeLimiter.recordFailure(
                            remoteIp, now);
                    reject(conn, cooling
                            ? "rate_limited" : "bad_code");
                    return;
                }
                codeLimiter.recordSuccess(remoteIp);
                // A fresh code join supersedes any held seat.
                seats.remove(peerId);
            }
            String newToken =
                    LanProtocol.generateResumeToken(random);
            synchronized (this) {
                if (state != State.HOSTING) {
                    conn.closeNow();
                    return;
                }
                Conn old = clients.get(peerId);
                int people = 1 + clients.size()
                        + seats.size(now);
                if (old == null
                        && people >= LanProtocol.MAX_ROOM_PEOPLE) {
                    if (claimed != null) seats.reserve(claimed);
                    reject(conn, "room_full");
                    return;
                }
                if (old != null) old.closeNow(); // same id returns
                conn.id = peerId;
                conn.name = peerName;
                conn.resumeToken = newToken;
                conn.authenticated = true;
                clients.put(peerId, conn);
                unauthenticatedConns--;
                rebuildRosterLocked();
            }
            JSONObject welcome = new JSONObject();
            welcome.put("t", "welcome");
            welcome.put("v", PROTOCOL_V);
            welcome.put("id", selfId);
            welcome.put("name", selfName);
            welcome.put("room", room);
            welcome.put("peers", rosterJson());
            welcome.put("resumeToken", newToken);
            welcome.put("caps", capsJson());
            if (!conn.send(welcome)) {
                conn.cleanBye = true; // never welcomed: no seat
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
                                                    .RESUME_SEAT_MS));
                        }
                        rebuildRosterLocked();
                    }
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

    private void reject(Conn conn, String reason) {
        try {
            JSONObject r = new JSONObject();
            r.put("t", "reject");
            r.put("reason", reason);
            conn.send(r);
        } catch (Exception ignored) {
        }
        conn.closeGracefully();
    }

    private static JSONArray capsJson() {
        JSONArray caps = new JSONArray();
        caps.put("resume");
        caps.put("sync-hook");
        caps.put("bye-reason");
        return caps;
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
            env.put("peer", peer);
            env.put("peers", rosterJson());
            env.put("resumed", resumed);
        } catch (Exception ignored) {
        }
        return env;
    }

    // --------------------------------------------------------- client

    synchronized boolean join(String host, int port, String joinCode,
                              String roomHint) {
        if (state != State.IDLE) return false;
        if (!LanProtocol.isValidCode(joinCode)) {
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
     */
    private Attempt attemptConnect(int gen, boolean reconnecting) {
        Conn conn = null;
        boolean welcomed = false;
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
            conn = new Conn(socket);
            pendingConn = conn;
            JSONObject hello = new JSONObject();
            hello.put("t", "hello");
            hello.put("v", PROTOCOL_V);
            hello.put("code", joinCode);
            hello.put("name", selfName);
            hello.put("id", selfId);
            hello.put("caps", capsJson());
            if (!resumeToken.isEmpty()) {
                hello.put("resumeToken", resumeToken);
            }
            if (!conn.send(hello)) {
                return attemptFailed(gen, reconnecting,
                        "connect_failed");
            }
            long deadline = System.currentTimeMillis()
                    + WELCOME_TIMEOUT_MS;
            LanProtocol.Frame frame = LanProtocol.readFrame(
                    conn.in, LanProtocol.MAX_LINE_BYTES, deadline,
                    ms -> socket.setSoTimeout(ms));
            JSONObject reply = frame.kind
                    == LanProtocol.FrameKind.LINE
                    ? parseObject(frame.line) : null;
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
            if (!"welcome".equals(reply.optString("t"))) {
                return attemptFailed(gen, reconnecting,
                        "connect_failed");
            }
            if (reply.optInt("v", 0) != PROTOCOL_V) {
                return attemptFailed(gen, reconnecting,
                        "bad_version");
            }
            synchronized (this) {
                if (gen != joinGen || (state != State.JOINING
                        && state != State.RECONNECTING)) {
                    conn.closeNow(); // cancelled / superseded
                    return Attempt.TERMINAL;
                }
                hostConn = conn;
                pendingConn = null;
                hostId = truncate(reply.optString("id"), 64);
                String welcomeRoom =
                        truncate(reply.optString("room"), 64);
                if (!welcomeRoom.isEmpty()) room = welcomeRoom;
                roster = parseRoster(reply.optJSONArray("peers"));
                resumeToken = truncate(
                        reply.optString("resumeToken"), 128);
                state = State.CONNECTED;
            }
            welcomed = true;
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

    private static String mapRejectReason(String reason) {
        if ("bad_code".equals(reason)
                || "rate_limited".equals(reason)
                || "bad_version".equals(reason)
                || "room_full".equals(reason)) {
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

    /**
     * Shared per-connection read loop. asHost=true: this conn is
     * a client of our room (relay its messages); false: this
     * conn is our link to the host (deliver to the page).
     *
     * The dead-peer deadline is absolute per frame: only a
     * complete inbound line proves liveness, so a drip of
     * partial bytes cannot keep a dead peer alive past
     * DEAD_AFTER_MS. Consecutive invalid JSON (10) and
     * consecutive oversize lines (3) disconnect the sender;
     * application messages are rate-limited per connection.
     */
    private void readLoop(Conn conn, boolean asHost) {
        long deadline = System.currentTimeMillis()
                + LanProtocol.DEAD_AFTER_MS;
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
            String t = obj.optString("t");
            switch (t) {
                case "ping": {
                    // Legit pings arrive every 10s; cap pong
                    // replies so a ping flood cannot amplify.
                    long nowMs = System.currentTimeMillis();
                    if (nowMs - conn.lastPongAtMs < 500) break;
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
                    break;
                }
                case "pong":
                    break;
                case "bye":
                    conn.cleanBye = true;
                    conn.byeReason =
                            truncate(obj.optString("reason"), 64);
                    return;
                case "msg":
                    if (!conn.msgRate.tryAcquire(
                            System.currentTimeMillis())) {
                        break; // over 300/s: drop, stay connected
                    }
                    if (asHost) {
                        relayFromClient(conn, obj);
                    } else {
                        postMessage(obj);
                    }
                    break;
                case "peers":
                    if (!asHost) {
                        roster = parseRoster(
                                obj.optJSONArray("peers"));
                        postPeers();
                        postMessage(obj);
                    }
                    break;
                default:
                    break; // unknown types ignored (forward-compat)
            }
        }
    }

    /** Host relay: stamp sender, route by optional "to". */
    private void relayFromClient(Conn from, JSONObject obj) {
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

    private void routeFromHost(JSONObject env, String to,
                               String excludeId) {
        if (to != null && !to.isEmpty()) {
            if (to.equals(selfId)) {
                postMessage(env);
                return;
            }
            Conn target;
            synchronized (this) {
                target = clients.get(to);
            }
            // Missing or away target: drop (no offline mailbox).
            if (target != null) target.send(env);
            return;
        }
        // Broadcast: host page (unless host is the sender, handled
        // by caller) + every other live client.
        if (!selfId.equals(excludeId)) postMessage(env);
        List<Conn> targets;
        synchronized (this) {
            targets = new ArrayList<>(clients.values());
        }
        for (Conn c : targets) {
            if (c.id != null && !c.id.equals(excludeId)) c.send(env);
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
        if (dataJson.getBytes(StandardCharsets.UTF_8).length
                > LanProtocol.MAX_LINE_BYTES - 512) {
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
                if (to.equals(selfId)) {
                    postMessage(env);
                    return true;
                }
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
        // Incompatible rooms stay visible, flagged, so the user
        // learns an upgrade is needed instead of seeing an
        // empty list and blaming the network.
        boolean incompatible = v != null
                && !v.equals(Integer.toString(PROTOCOL_V));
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
                address, info.getPort(), incompatible);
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
        list.add(new Peer(selfId, selfName, true, false));
        for (Conn c : clients.values()) {
            list.add(new Peer(c.id, c.name, false, false));
        }
        List<LanProtocol.ResumeSeats.Seat> away =
                seats.seats(System.currentTimeMillis());
        away.sort((a, b) -> a.id.compareTo(b.id));
        for (LanProtocol.ResumeSeats.Seat s : away) {
            list.add(new Peer(s.id, s.name, false, true));
        }
        roster = list;
    }

    /** Wire roster: every entry carries id/name/host, plus
     *  away:true for held resume seats. */
    private JSONArray rosterJson() {
        JSONArray arr = new JSONArray();
        for (Peer p : roster) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("host", p.host || isHostPeer(p.id));
                if (p.away) o.put("away", true);
            } catch (Exception ignored) {
            }
            arr.put(o);
        }
        return arr;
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
            list.add(new Peer(id, LanProtocol.sanitizeName(
                    o.optString("name"), "StarDock"),
                    host, o.optBoolean("away", false)));
        }
        // Older hosts omitted the wire host flag; the roster is
        // host-first by convention, so infer it.
        if (!anyHost && !list.isEmpty()) {
            Peer first = list.get(0);
            list.set(0, new Peer(first.id, first.name,
                    true, first.away));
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

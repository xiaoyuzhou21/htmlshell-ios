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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Experimental LAN multiplayer engine (1.5), protocol v1 shared
 * with iOS:
 *
 *  - Discovery: NSD/mDNS service "_stardock._tcp", instance name
 *    "StarDock-<shortid>", TXT v=1 / room / host.
 *  - Transport: TCP, newline-delimited JSON, UTF-8, at most
 *    256KB per line (LanProtocol.MAX_LINE_BYTES).
 *  - Client first packet:
 *      {"t":"hello","v":1,"code":"1234","name":"...","id":"uuid"}
 *    Host replies {"t":"welcome","v":1,"id":..,"name":..,
 *    "room":..,"peers":[{"id":..,"name":..}, ...]} (full roster,
 *    host first, including the joining client) or
 *    {"t":"reject","reason":"bad_code"|"bad_hello"|"bad_version"|
 *    "room_full"} and closes.
 *  - Messages: {"t":"msg","data":<any JSON>,"to":<peer id,
 *    optional>}. The host relays, stamping "from" (and
 *    "fromName"); without "to" it broadcasts to everyone else
 *    (plus the host's own page), with "to" it delivers only to
 *    that peer ("to" == host id delivers to the host's page).
 *  - Roster updates: {"t":"peers","peers":[...]} from the host on
 *    every join/leave. Keepalive {"t":"ping","ts":..} /
 *    {"t":"pong","ts":..} both ways every 20s; a peer silent for
 *    70s is dropped. {"t":"bye"} before a clean close; the host
 *    sends it to all clients when the room closes.
 *
 * Safety: LAN-only (join targets must resolve to a private /
 * link-local address, see LanProtocol.isLanAddress), 4-digit
 * pairing code with per-address failure throttling, line-size
 * cap, client cap, full cleanup on disconnect. No server, no
 * account, nothing leaves the local network.
 *
 * All Listener callbacks are posted to the main thread. Socket
 * work runs on short-lived daemon threads.
 */
final class LanManager {

    static final String SERVICE_TYPE = "_stardock._tcp.";
    static final int PROTOCOL_V = 1;
    static final int MAX_CLIENTS = 16;
    private static final int HELLO_TIMEOUT_MS = 10_000;
    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int READ_TIMEOUT_MS = 70_000;
    private static final int PING_SECONDS = 20;

    enum State { IDLE, HOSTING, JOINING, CONNECTED }

    static final class Peer {
        final String id;
        final String name;

        Peer(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    static final class Discovered {
        final String serviceName;
        final String room;
        final String hostName;
        final String address;
        final int port;

        Discovered(String serviceName, String room, String hostName,
                   String address, int port) {
            this.serviceName = serviceName;
            this.room = room;
            this.hostName = hostName;
            this.address = address;
            this.port = port;
        }
    }

    interface Listener {
        void onLanStateChanged();

        void onLanPeersChanged();

        void onLanDiscoveredChanged();

        /** msg / peers envelope to forward to the page. */
        void onLanMessage(JSONObject envelope);

        /** bad_code / room_full / connect_failed / host_closed /
         *  not_lan / discovery_failed / host_failed /
         *  nsd_register_failed. */
        void onLanError(String code);
    }

    /** One TCP connection (a client of ours, or our link to host). */
    private static final class Conn {
        final Socket socket;
        final BufferedInputStream in;
        final OutputStream out;
        final Object writeLock = new Object();
        volatile String id;
        volatile String name;
        volatile boolean open = true;

        Conn(Socket socket) throws IOException {
            this.socket = socket;
            this.in = new BufferedInputStream(
                    socket.getInputStream(), 32 * 1024);
            this.out = socket.getOutputStream();
        }

        boolean sendLine(String line) {
            if (!open) return false;
            byte[] bytes = (line + "\n").getBytes(
                    StandardCharsets.UTF_8);
            if (bytes.length - 1 > LanProtocol.MAX_LINE_BYTES) {
                return false;
            }
            synchronized (writeLock) {
                try {
                    out.write(bytes);
                    out.flush();
                    return true;
                } catch (IOException e) {
                    close();
                    return false;
                }
            }
        }

        boolean send(JSONObject obj) {
            return sendLine(obj.toString());
        }

        void close() {
            open = false;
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

    // Host side.
    private ServerSocket serverSocket;
    private final Map<String, Conn> clients =
            new LinkedHashMap<>();
    private final Map<String, long[]> helloFailures = new HashMap<>();
    // Client side.
    private volatile Conn hostConn;
    /** Bumped on every join/disconnect so a cancelled join attempt
     *  can never hijack a later one when its socket finally lands. */
    private volatile int joinGen = 0;
    // Roster incl. self (host first) while hosting/connected.
    private volatile List<Peer> roster = Collections.emptyList();

    private ScheduledExecutorService pinger;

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
        return state == State.HOSTING || state == State.CONNECTED
                || state == State.JOINING;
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

    static String localIpv4() {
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
        while (state == State.HOSTING && !ss.isClosed()) {
            try {
                Socket s = ss.accept();
                Thread t = new Thread(() -> handleClient(s),
                        "lan-client");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                break; // closed by disconnect()
            }
        }
    }

    private void handleClient(Socket socket) {
        Conn conn = null;
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(HELLO_TIMEOUT_MS);
            conn = new Conn(socket);
            String remoteIp = socket.getInetAddress() == null ? ""
                    : socket.getInetAddress().getHostAddress();
            if (helloThrottled(remoteIp)) {
                conn.close();
                return;
            }
            String line = LanProtocol.readLineLimited(
                    conn.in, LanProtocol.MAX_LINE_BYTES);
            JSONObject hello = parseObject(line);
            if (hello == null || !"hello".equals(
                    hello.optString("t"))) {
                reject(conn, "bad_hello");
                noteHelloFailure(remoteIp);
                return;
            }
            if (hello.optInt("v", 0) != PROTOCOL_V) {
                reject(conn, "bad_version");
                noteHelloFailure(remoteIp);
                return;
            }
            if (!LanProtocol.codeEquals(code,
                    hello.optString("code"))) {
                reject(conn, "bad_code");
                noteHelloFailure(remoteIp);
                return;
            }
            String peerId = hello.optString("id").trim();
            if (peerId.isEmpty() || peerId.length() > 64
                    || peerId.equals(selfId)) {
                reject(conn, "bad_hello");
                noteHelloFailure(remoteIp);
                return;
            }
            conn.id = peerId;
            conn.name = LanProtocol.sanitizeName(
                    hello.optString("name"), "StarDock");
            synchronized (this) {
                if (state != State.HOSTING) {
                    conn.close();
                    return;
                }
                Conn old = clients.get(peerId);
                if (old == null && clients.size() >= MAX_CLIENTS) {
                    reject(conn, "room_full");
                    return;
                }
                if (old != null) old.close(); // same id reconnects
                clients.put(peerId, conn);
                rebuildRosterLocked();
            }
            JSONObject welcome = new JSONObject();
            welcome.put("t", "welcome");
            welcome.put("v", PROTOCOL_V);
            welcome.put("id", selfId);
            welcome.put("name", selfName);
            welcome.put("room", room);
            welcome.put("peers", rosterJson());
            if (!conn.send(welcome)) {
                removeClient(conn);
                return;
            }
            broadcastPeers(conn.id);
            postPeers();
            postMessage(peersEnvelope());

            socket.setSoTimeout(READ_TIMEOUT_MS);
            readLoop(conn, true);
        } catch (Exception ignored) {
            // Timeout / oversize line / reset: drop the peer.
        } finally {
            if (conn != null) {
                boolean wasMember;
                synchronized (this) {
                    wasMember = conn.id != null
                            && clients.get(conn.id) == conn;
                    if (wasMember) {
                        clients.remove(conn.id);
                        rebuildRosterLocked();
                    }
                }
                conn.close();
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

    private void removeClient(Conn conn) {
        synchronized (this) {
            if (conn.id != null && clients.get(conn.id) == conn) {
                clients.remove(conn.id);
                rebuildRosterLocked();
            }
        }
        conn.close();
    }

    private void reject(Conn conn, String reason) {
        try {
            JSONObject r = new JSONObject();
            r.put("t", "reject");
            r.put("reason", reason);
            conn.send(r);
        } catch (Exception ignored) {
        }
        conn.close();
    }

    /** Per-address hello failure throttle: 10 failures / minute. */
    private boolean helloThrottled(String ip) {
        synchronized (helloFailures) {
            long[] rec = helloFailures.get(ip);
            if (rec == null) return false;
            if (System.currentTimeMillis() - rec[1] > 60_000) {
                helloFailures.remove(ip);
                return false;
            }
            return rec[0] >= 10;
        }
    }

    private void noteHelloFailure(String ip) {
        synchronized (helloFailures) {
            long now = System.currentTimeMillis();
            long[] rec = helloFailures.get(ip);
            if (rec == null || now - rec[1] > 60_000) {
                helloFailures.put(ip, new long[]{1, now});
            } else {
                rec[0]++;
            }
        }
    }

    // --------------------------------------------------------- client

    synchronized boolean join(String host, int port, String joinCode,
                              String roomHint) {
        if (state != State.IDLE) return false;
        if (!LanProtocol.isValidCode(joinCode)) {
            postError("bad_code");
            return false;
        }
        state = State.JOINING;
        room = roomHint == null ? "" : roomHint;
        code = "";
        final int gen = ++joinGen;
        postState();
        Thread t = new Thread(
                () -> joinLoop(host, port, joinCode, gen), "lan-join");
        t.setDaemon(true);
        t.start();
        return true;
    }

    private void joinLoop(String host, int port, String joinCode,
                          int gen) {
        Conn conn = null;
        boolean welcomed = false;
        try {
            InetAddress addr = InetAddress.getByName(host);
            String ip = addr.getHostAddress();
            if (!LanProtocol.isLanAddress(ip)) {
                failJoin(gen, "not_lan");
                return;
            }
            Socket socket = new Socket();
            socket.connect(new java.net.InetSocketAddress(addr, port),
                    CONNECT_TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(CONNECT_TIMEOUT_MS);
            conn = new Conn(socket);
            JSONObject hello = new JSONObject();
            hello.put("t", "hello");
            hello.put("v", PROTOCOL_V);
            hello.put("code", joinCode);
            hello.put("name", selfName);
            hello.put("id", selfId);
            if (!conn.send(hello)) {
                failJoin(gen, "connect_failed");
                return;
            }
            String line = LanProtocol.readLineLimited(
                    conn.in, LanProtocol.MAX_LINE_BYTES);
            JSONObject reply = parseObject(line);
            if (reply == null) {
                failJoin(gen, "connect_failed");
                return;
            }
            if ("reject".equals(reply.optString("t"))) {
                String reason = reply.optString("reason");
                failJoin(gen, "room_full".equals(reason)
                        ? "room_full" : "bad_code");
                return;
            }
            if (!"welcome".equals(reply.optString("t"))
                    || reply.optInt("v", 0) != PROTOCOL_V) {
                failJoin(gen, "connect_failed");
                return;
            }
            synchronized (this) {
                if (state != State.JOINING || gen != joinGen) {
                    conn.close(); // cancelled / superseded attempt
                    return;
                }
                hostConn = conn;
                hostId = reply.optString("id");
                if (room.isEmpty()) room = reply.optString("room");
                roster = parseRoster(reply.optJSONArray("peers"));
                state = State.CONNECTED;
            }
            welcomed = true;
            startPinger();
            postState();
            postPeers();
            postMessage(peersEnvelope());
            socket.setSoTimeout(READ_TIMEOUT_MS);
            readLoop(conn, false);
            // EOF / bye / timeout after a good session.
            finishClientSession(conn);
        } catch (Exception e) {
            if (!welcomed) {
                failJoin(gen, "connect_failed");
            } else {
                finishClientSession(conn);
            }
        } finally {
            if (conn != null) conn.close();
        }
    }

    /**
     * Client session ended. Only reports host_closed when the
     * session was still live — a user-initiated disconnect() has
     * already cleared hostConn/state and must not toast.
     */
    private void finishClientSession(Conn conn) {
        boolean wasLive;
        synchronized (this) {
            wasLive = hostConn == conn && state == State.CONNECTED;
            if (hostConn == conn) {
                hostConn = null;
                state = State.IDLE;
                roster = Collections.emptyList();
                room = "";
                hostId = "";
            }
        }
        stopPinger();
        if (wasLive) {
            postState();
            postPeers();
            postError("host_closed");
        }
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

    // ------------------------------------------------------ read loop

    /**
     * Shared per-connection read loop. asHost=true: this conn is a
     * client of our room (relay its messages); false: this conn is
     * our link to the host (deliver to the page).
     */
    private void readLoop(Conn conn, boolean asHost)
            throws IOException {
        String line;
        while (conn.open && (line = LanProtocol.readLineLimited(
                conn.in, LanProtocol.MAX_LINE_BYTES)) != null) {
            if (line.isEmpty()) continue;
            JSONObject obj = parseObject(line);
            if (obj == null) continue;
            String t = obj.optString("t");
            switch (t) {
                case "ping": {
                    JSONObject pong = new JSONObject();
                    try {
                        pong.put("t", "pong");
                        if (obj.has("ts")) pong.put("ts", obj.get("ts"));
                    } catch (Exception ignored) {
                    }
                    conn.send(pong);
                    break;
                }
                case "pong":
                    break;
                case "bye":
                    return;
                case "msg":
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
        } catch (Exception ignored) {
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
            if (target != null) target.send(env);
            return;
        }
        // Broadcast: host page (unless host is the sender, handled
        // by caller) + every other client.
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
     * Returns false when not in a room or over the size cap.
     */
    boolean sendData(String dataJson, String toId) {
        if (state != State.HOSTING && state != State.CONNECTED) {
            return false;
        }
        if (dataJson == null) dataJson = "null";
        if (dataJson.getBytes(StandardCharsets.UTF_8).length
                > LanProtocol.MAX_LINE_BYTES - 512) {
            return false;
        }
        Object data;
        try {
            data = new JSONTokener(dataJson).nextValue();
        } catch (Exception e) {
            data = dataJson;
        }
        String to = toId == null ? "" : toId.trim();
        try {
            if (state == State.HOSTING) {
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
            if (conn == null) return false;
            JSONObject env = new JSONObject();
            env.put("t", "msg");
            env.put("data", data == null ? JSONObject.NULL : data);
            if (!to.isEmpty()) env.put("to", to);
            return conn.send(env);
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------- lifecycle

    /** Leave/close the room. Discovery keeps its own on/off. */
    synchronized void disconnect() {
        joinGen++; // cancel any in-flight join attempt
        if (state == State.HOSTING) {
            JSONObject bye = new JSONObject();
            try {
                bye.put("t", "bye");
            } catch (Exception ignored) {
            }
            List<Conn> targets = new ArrayList<>(clients.values());
            clients.clear();
            for (Conn c : targets) {
                c.send(bye);
                c.close();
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
        } else if (hostConn != null) {
            JSONObject bye = new JSONObject();
            try {
                bye.put("t", "bye");
            } catch (Exception ignored) {
            }
            hostConn.send(bye);
            hostConn.close();
            hostConn = null;
        }
        boolean wasActive = state != State.IDLE;
        state = State.IDLE;
        roster = Collections.emptyList();
        room = "";
        code = "";
        hostId = "";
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

    private void startPinger() {
        stopPinger();
        pinger = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "lan-ping");
            t.setDaemon(true);
            return t;
        });
        pinger.scheduleWithFixedDelay(() -> {
            try {
                JSONObject ping = new JSONObject();
                ping.put("t", "ping");
                ping.put("ts", System.currentTimeMillis());
                if (state == State.HOSTING) {
                    List<Conn> targets;
                    synchronized (LanManager.this) {
                        targets = new ArrayList<>(clients.values());
                    }
                    for (Conn c : targets) c.send(ping);
                } else if (state == State.CONNECTED
                        && hostConn != null) {
                    hostConn.send(ping);
                }
            } catch (Exception ignored) {
            }
        }, PING_SECONDS, PING_SECONDS, TimeUnit.SECONDS);
    }

    private void stopPinger() {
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
        regListener = new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo i) {
                registeredName = i.getServiceName();
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo i,
                                             int errorCode) {
                // Room still works via manual IP:port join.
                postError("nsd_register_failed");
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo i) {
                registeredName = "";
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo i,
                                               int errorCode) {
            }
        };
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
        discListener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String type) {
            }

            @Override
            public void onDiscoveryStopped(String type) {
            }

            @Override
            public void onStartDiscoveryFailed(String type,
                                               int errorCode) {
                discovering = false;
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
                synchronized (discovered) {
                    discovered.remove(info.getServiceName());
                }
                postDiscovered();
            }
        };
        try {
            mgr.discoverServices(SERVICE_TYPE,
                    NsdManager.PROTOCOL_DNS_SD, discListener);
            discovering = true;
            postDiscovered();
        } catch (Exception e) {
            discovering = false;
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
        }
        releaseMulticastLockIfIdle();
        postDiscovered();
    }

    private static boolean isOurType(String type) {
        if (type == null) return false;
        String t = type.endsWith(".") ? type : type + ".";
        return SERVICE_TYPE.equalsIgnoreCase(t);
    }

    /** NSD resolve is one-at-a-time on older Android; queue it. */
    private void enqueueResolve(NsdServiceInfo info) {
        synchronized (resolveQueue) {
            resolveQueue.add(info);
        }
        resolveNext();
    }

    private void resolveNext() {
        final NsdServiceInfo next;
        synchronized (resolveQueue) {
            if (resolving) return;
            next = resolveQueue.poll();
            if (next == null) return;
            resolving = true;
        }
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
            resolving = false;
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
        if (v != null && !v.equals(Integer.toString(PROTOCOL_V))) {
            return; // incompatible protocol version
        }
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
                address, info.getPort());
        synchronized (discovered) {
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

    /** Caller holds this (host side). Host first, then join order. */
    private void rebuildRosterLocked() {
        List<Peer> list = new ArrayList<>();
        list.add(new Peer(selfId, selfName));
        for (Conn c : clients.values()) {
            list.add(new Peer(c.id, c.name));
        }
        roster = list;
    }

    private JSONArray rosterJson() {
        JSONArray arr = new JSONArray();
        for (Peer p : roster) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", p.id);
                o.put("name", p.name);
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
        for (int i = 0; i < arr.length() && i < MAX_CLIENTS + 1; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id").trim();
            if (id.isEmpty() || id.length() > 64) continue;
            list.add(new Peer(id, LanProtocol.sanitizeName(
                    o.optString("name"), "StarDock")));
        }
        return list;
    }

    // ------------------------------------------------------- JS-facing

    String stateJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("state", state.name().toLowerCase(
                    java.util.Locale.ROOT));
            o.put("role", state == State.HOSTING ? "host"
                    : state == State.CONNECTED
                    || state == State.JOINING ? "client" : "none");
            o.put("id", selfId);
            o.put("name", selfName);
            o.put("room", room);
            if (state == State.HOSTING) o.put("code", code);
            o.put("peers", roster.size());
            o.put("v", PROTOCOL_V);
        } catch (Exception ignored) {
        }
        return o.toString();
    }

    String peersJson() {
        JSONArray arr = new JSONArray();
        for (Peer p : roster) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("self", p.id.equals(selfId));
                o.put("host", isHostPeer(p.id));
            } catch (Exception ignored) {
            }
            arr.put(o);
        }
        return arr.toString();
    }

    // --------------------------------------------------------- helpers

    private static JSONObject parseObject(String line) {
        if (line == null || line.isEmpty()) return null;
        try {
            return new JSONObject(line);
        } catch (Exception e) {
            return null;
        }
    }

    private void postState() {
        main.post(listener::onLanStateChanged);
    }

    private void postPeers() {
        main.post(listener::onLanPeersChanged);
    }

    private void postDiscovered() {
        main.post(listener::onLanDiscoveredChanged);
    }

    private void postMessage(JSONObject env) {
        main.post(() -> listener.onLanMessage(env));
    }

    private void postError(String error) {
        main.post(() -> listener.onLanError(error));
    }
}

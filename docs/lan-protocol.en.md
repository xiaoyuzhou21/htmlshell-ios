# StarDock LAN Multiplayer Protocol v1

> ⚠️ **Experimental**: This is the fixed protocol v1 for StarDock v4 experimental LAN multiplayer. Local network only (same Wi-Fi); never exposed to the public internet and never relayed through a cloud server. v1 traffic is **plaintext** — do not send sensitive data. Shared by iOS, Android, and the future desktop builds (DMG/EXE).
>
> 中文版：[lan-protocol.md](lan-protocol.md)

## 1. Overview

- **Discovery**: mDNS / DNS-SD (Bonjour on iOS, NSD on Android, system mDNS on desktop), service type `_stardock._tcp`.
- **Transport**: one TCP connection, UTF-8, newline-delimited JSON (one complete JSON object per line, terminated by `\n`), max 256KB per line.
- **Topology**: star. The room creator is the **host**; everyone else is a **peer**. All messages are relayed by the host (broadcast or directed); peers never connect to each other directly.
- **Trust**: a 4-digit pairing code shown by the host and typed by the joiner. Connections that fail the code check never enter the room.
- **App layer**: HTML pages send/receive arbitrary JSON via the JS API `window.StarDockLAN`; native code owns discovery, connection, handshake, heartbeat, and relay. Pages never touch sockets.

## 2. Service Discovery

The host advertises an mDNS service when creating a room:

| Item | Value |
|---|---|
| Service type | `_stardock._tcp` (domain `local.`) |
| Instance name | `StarDock-<short-id>` (short form of the host device id, e.g. first 6 hex chars; name collisions follow normal mDNS renaming) |
| Port | Host TCP listen port (system-assigned or fixed; the SRV record is authoritative) |
| TXT records | `v=1` (protocol version), `room=<room name>`, `host=<host device name>` |

Rules:

- TXT carries display/version info only — **never the pairing code, the full device id, or any secret**. Discovery is not trust: seeing a room does not grant entry.
- Joiners browse `_stardock._tcp`, render the room list from TXT `room`/`host`, and on selection resolve SRV/A/AAAA to the host address/port, then open TCP.
- When the host leaves the room, is reclaimed in the background, or disables multiplayer, it must unregister the mDNS service; joiners remove vanished rooms from the list (for an established connection, TCP disconnect is authoritative).
- Platform notes: iOS uses `NWListener` (advertise + listen) / `NWBrowser` (browse); Info.plist must contain `NSLocalNetworkUsageDescription` and `NSBonjourServices` including `_stardock._tcp`. Android uses `NsdManager.registerService` / `discoverServices` / `resolveService`; mind the Wi-Fi `MulticastLock` on older releases. Desktop uses system mDNS (Bonjour/Avahi/Windows mDNS) with the same service type.
- If multicast is blocked (AP isolation / guest network), discovery fails; the UI must show troubleshooting hints. Manual IP:port entry is a reserved v1.x fallback and does not change the handshake.

## 3. Transport

- TCP, UTF-8, **one JSON object per line**, separated by `\n` (0x0A); newlines inside JSON strings must be escaped (standard JSON serialization guarantees this).
- **Max 256KB per line** (bytes before the newline). Oversized lines are dropped and counted; a connection whose buffer keeps growing past the limit without a newline, or that repeatedly sends oversized lines, is closed.
- Senders must not split one JSON object across lines; receivers must buffer by line and tolerate arbitrary TCP segmentation/coalescing.
- After connecting, the joiner must send the first packet `hello` within **5 seconds**, or the host disconnects it.
- `TCP_NODELAY` is recommended for small messages. Heartbeat: see §5.

## 4. Handshake and Pairing

### 4.1 Pairing code

- On room creation the host generates a **4-digit** code (`0000`–`9999`, leading zeros kept) and shows it prominently; the joiner types it on their own device.
- The code only proves "the joiner can see the host's screen" (physical presence). With only 10,000 combinations, the host must:
  - rate-limit failures per source: after a threshold (e.g. 5 failures), cool down (e.g. 30s) or rotate the code;
  - never put the code in TXT records, logs, or any broadcast message;
  - generate a fresh code whenever the room closes or is recreated.
- QR pairing is reserved for v2: the QR code may encode the room identifier + pairing code (and, in later versions, a certificate fingerprint); handshake semantics stay unchanged.

### 4.2 First packet and reply

The joiner's first packet (and only the first) is:

```json
{"t":"hello","v":1,"code":"1234","name":"Device name","id":"uuid"}
```

| Field | Meaning |
|---|---|
| `t` | Always `"hello"` |
| `v` | Protocol version; `1` for v1 |
| `code` | The 4-digit pairing code as typed (string, leading zeros kept) |
| `name` | Joiner device name (display only; host truncates and sanitizes) |
| `id` | Joiner device id (UUID string; stable across reconnects of the same device) |

After checking version and code, the host replies with one of:

```json
{"t":"welcome","room":"Room name","peers":[{"id":"...","name":"...","host":true}]}
{"t":"reject","reason":"bad_code"}
```

- `welcome.peers` lists all current members (including the host and the new joiner); element shape is defined in §5 `peers`.
- `reject.reason` values in v1: `bad_code` (wrong pairing code), `bad_version` (unsupported protocol version), `room_full` (member cap reached, if the implementation sets one), `bad_hello` (malformed first packet). The host closes the connection after `reject`; the joiner UI must translate the reason into a human hint (e.g. "Wrong code — check the host's screen and try again").
- A repeated connection with the same `id` (reconnect) replaces the old connection; the member list does not duplicate, and the host broadcasts one `peers` update.

## 5. Messages

After a successful handshake, either side may send (one JSON object per line):

### 5.1 App message `msg`

```json
{"t":"msg","data":<any JSON>}
{"t":"msg","data":<any JSON>,"to":"<peerId>"}
```

- `data` is any JSON value (object/array/string/number/boolean/null) whose semantics are defined by the HTML page; native code neither parses nor rewrites it.
- Without `to`: broadcast. The host forwards to **everyone except the sender**; when the host itself sends, it goes to all joiners.
- With `to`: directed. The host forwards only to the member whose id equals `to`; if no such member exists, the message is dropped (an error reply is optional in v1).
- When relaying, the host **adds `from`** (the sender's peer id) so receivers can tell who sent it:

```json
{"t":"msg","data":{...},"from":"<senderPeerId>"}
{"t":"msg","data":{...},"to":"<peerId>","from":"<senderPeerId>"}
```

- Joiners cannot forge `from`: the host always overwrites it with the id bound to that connection. The host's own messages carry the host id as `from`.
- No local echo: pages render their own sent messages themselves if needed (the example does this).

### 5.2 Member list `peers`

```json
{"t":"peers","peers":[{"id":"...","name":"Device name","host":true},{"id":"...","name":"...","host":false}]}
```

- The host broadcasts the full, latest list to all members whenever someone joins, leaves, drops, or reconnect-replaces (full list, not deltas, to avoid state drift).
- Exactly one member has `host:true` (the host). Order is not guaranteed; UIs sort as they like (host first recommended).

### 5.3 Heartbeat `ping` / `pong`

```json
{"t":"ping"}
{"t":"pong"}
```

- Either side may send `ping`; the other must reply `pong`. Recommended: the host pings each joiner every 10s; 2 missed `pong`s (or 25s with no inbound data) means the peer is dropped, removed, and a `peers` update is broadcast.
- Joiners may likewise probe the host; if the host stops responding, the UI shows "connection to host lost" and returns to the unconnected state.

### 5.4 Leaving `bye`

```json
{"t":"bye"}
```

- Send `bye` before closing when leaving/closing the room if possible; the receiver cleans up that member immediately (host broadcasts `peers`). A disconnect without `bye` is handled as a drop — same semantics, one heartbeat slower.
- `bye` from the host means the room is dissolved; joiner UIs must say so clearly and return to the room list.

### 5.5 Unknown and malformed messages

- Unknown `t` values are ignored (room for version evolution); no error, no disconnect.
- Malformed JSON lines are dropped and counted; a flood of malformed lines may close the connection (abuse prevention).
- Any non-`hello` message before the handshake closes the connection immediately.

## 6. JS API (HTML page side)

Native code injects into every opened HTML page:

```js
window.StarDockLAN = {
  available: true,            // boolean: does this app build provide LAN multiplayer?
  send(data, to),             // directed send (to = peerId; omit to = broadcast, see below)
  broadcast(data),            // broadcast to other room members
  onMessage(cb),              // subscribe cb({data, from, to?}); returns an unsubscribe function
  peers(),                    // current members [{id, name, host}] incl. self; [] when unconnected
  state()                     // state object (see below)
};
```

Contract:

- When `available === false` or `window.StarDockLAN` is absent, the page must show a clear hint (e.g. "Open this in the StarDock app and create/join a room first") and never fail silently. `examples/lan-party.html` demonstrates this.
- `send(data)` without `to` equals `broadcast(data)`; `send(data, peerId)` is directed. `data` must be JSON-serializable and fit the 256KB line limit after serialization; oversized sends are refused and reported via the error event below.
- `state()` example: `{"connected":true,"role":"host"|"peer"|"none","room":"Room name","selfId":"...","peerCount":3}`. When unconnected: `connected:false, role:"none"`.
- Native code also dispatches a DOM event; pages may use either or both:

```js
window.addEventListener('stardock-lan', (e) => {
  // e.detail: {kind:'message', data, from, to?}
  //           {kind:'peers', peers:[...]}
  //           {kind:'state', state:{...}}
  //           {kind:'error', reason:'...'}
});
```

- `onMessage` and `kind:'message'` deliver the same app messages (the `data`/`from` of §5.1), excluding protocol-internal `ping/pong/peers`; member/state changes are pulled via `peers()/state()` or pushed via `kind:'peers'/'state'` events.
- Creating/joining rooms and entering the pairing code happen in the **native app UI**, not the JS API: pages only decide "what to play once connected". No page needs to implement discovery/pairing, and no page can impersonate a host.

## 7. Security Design

1. **LAN only**: listening and discovery stay on local interfaces; no port mapping, no public-internet connection, no server relay. Docs and UI must not imply cross-network use.
2. **Plaintext boundary (labelled experimental)**: v1 has no encryption; a device on the same LAN with packet-capture ability can read message contents. UI must prominently label "Experimental · plaintext on your LAN — do not send sensitive information". Never describe v1 as encrypted/secure transport.
3. **Pairing code**: see §4.1 — rate limiting, cooldown, never in TXT/logs, invalidated when the room closes.
4. **Unforgeable in-room identity**: `from` is overwritten by the host per connection; `name` is display-only, sanitized/truncated, and must never be treated as a credential.
5. **Resource caps**: 256KB max per line; hosts should cap room size and per-connection message rate/queue, dropping or disconnecting abusers so one bad client cannot take down the room.
6. **Page isolation**: the JS API exposes only message send/receive and member/state — no sockets, IP lists, pairing code, or filesystem. Treat all peer data as untrusted JSON (escape on render to prevent XSS via multiplayer messages; the example renders chat with `textContent`).
7. **Minimal permissions**: local-network permission only (plus multicast-related permission on older Android); no location, no camera (v2 QR scanning will request it separately with an explanation), nothing unrelated.

## 8. Error Handling

| Scenario | Behavior |
|---|---|
| No rooms found | UI hints: same Wi-Fi, avoid guest networks/AP isolation, check iOS local-network permission; offer "Search again" |
| Wrong pairing code | Host replies `reject/bad_code` and rate-limits; joiner is asked to retype, no automatic retry storm |
| Unsupported version | Host replies `reject/bad_version`; UI suggests updating the app |
| Host drops/dissolves | Joiner gets `bye` or heartbeat timeout → clear notice, state back to `none`, page receives a `state` event |
| Joiner drops | Host removes the member and broadcasts `peers`; directed messages to them are dropped |
| Oversized/malformed message | Dropped and counted; oversized sends are reported to the page via the `error` event |
| Reconnect | Same `id` replaces the old connection; page state syncs via events; the app layer decides whether to resync state (e.g. full canvas snapshot) |

## 9. Version Evolution

- Version is marked twice — TXT `v` and `hello.v`: discovery can pre-filter incompatible rooms; the handshake checks strictly.
- Compatibility rule: old peers ignore unknown message types/fields (§5.5); breaking changes must bump `v`, and a new host answers old joiners with `bad_version` instead of silent corruption.
- Reserved directions: v1.x manual-IP fallback and QR pairing; v2 TLS encryption + fingerprint confirmation, a WebSocket gateway (browser/desktop join), and an optional cross-network mode (separate research and security review before any spec).

## 10. Desktop Reservation (DMG/EXE)

- Desktop builds implement the same discovery (`_stardock._tcp` + same TXT), the same TCP NDJSON, and the same handshake/message/JS API semantics; phones and computers can host and join each other.
- Desktop firewalls prompt on first listen; install/first-host copy must explain this in advance. On Windows, mind the network profile (Private/Public) effects on mDNS and inbound connections.
- A computer can act as the "big-screen host": open the same HTML example on desktop as the room screen while phones join to play — zero protocol changes.
- If browsers join via a future WebSocket gateway, the gateway only converts transport; `hello/welcome/msg/peers/ping/pong/bye` semantics remain unchanged.

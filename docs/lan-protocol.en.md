# StarDock LAN Protocol v1 (with v1.1 backward-compatible additions)

> ⚠️ **Experimental**: same LAN (same Wi-Fi) only; never exposed to the internet, no cloud server involved. v1 transport is **plaintext** — do not send sensitive data. iOS, Android and desktop share this protocol.
>
> 中文版：[lan-protocol.md](lan-protocol.md) (the parameter tables in both files MUST stay identical; edit both together)
>
> This file is the **single normative specification** for the LAN protocol. The research/design drafts under `docs/lan/` are **non-normative**; on conflict this file wins.
> Machine-readable test vectors: [lan-test-vectors.json](lan-test-vectors.json).

## 0. Normative language and versioning

- **MUST**: parameters and fields affecting interop or security; no platform may deviate.
- **SHOULD**: follow by default; record reasons for deviations. **MAY**: optional.
- Three version numbers, three jobs:
  - Protocol major `v` (integer; TXT `v` + `hello.v` + `welcome.v`): bump only for breaking changes; reply `bad_version` on mismatch, never silently corrupt.
  - Capability set `caps` (new in v1.1; `hello.caps[]` / `welcome.caps[]`): optional features, append-only, intersected by both sides, unknown caps ignored. Current caps: `resume`, `clock`, `sync-hook`, `bye-reason`.
  - App version `app` (new in v1.1; `hello.app{platform,version}`): diagnostics only, never part of negotiation.
- Fields are only added, never removed or redefined; removing/redefining a field means bumping `v`. Features ship via caps, never via quietly changed fields.
- Unknown `t` values and unknown fields are ignored: no error reply, no disconnect (forward compatibility).

## 1. Overview

- **Discovery**: mDNS / DNS-SD (iOS Bonjour, Android NSD, desktop mDNS), service type `_stardock._tcp`.
- **Transport**: long-lived TCP, UTF-8, newline-delimited JSON (one complete JSON object per line, `\n`-terminated).
- **Topology**: star. The room creator is the **host**; everyone else is a **peer**. All messages relay through the host; peers never connect directly. Host leaving ends the room (no host migration).
- **Trust**: 4-digit pairing code shown by the host and typed by joiners. Unverified connections never enter the room.
- **App layer**: HTML pages send/receive arbitrary JSON via the JS API `window.StarDockLAN` (§6); native code owns discovery, connection, handshake, heartbeat, reconnect and relay. Pages never touch sockets.

## 2. Parameter table (MUST, single source of truth)

All platform constants MUST match this table; vector certification is judged against it.

| Parameter | Standard value |
|---|---|
| Max line size | 256KB = 262144 bytes (excluding newline, counted in bytes) |
| Max no-newline buffer | 512KB, then disconnect |
| Hello deadline | 5s absolute (from connect; dripped bytes do not reset it) |
| Ping interval / dead-peer | 10s / 30s with no inbound data |
| Room capacity | 16 people (including host and away reserved seats) |
| Pairing-code rate limit | 5 consecutive failures per source → 30s cooldown (`rate_limited` during cooldown) |
| App-message rate limit | 300 msgs/s/connection, token bucket burst 600, excess dropped, no disconnect |
| Invalid JSON lines | 10 consecutive → disconnect |
| Oversize lines | 3 consecutive → disconnect (single oversize line dropped and counted) |
| Write backpressure | >4MB queued per connection → disconnect that member |
| Connection caps | 32 total host connections, 16 unauthenticated (pre-hello) |
| Name / room-name truncation | 32 / 48 characters (control characters stripped) |
| hello.id | non-empty, ≤64 characters, must not equal the host id |
| Resume seat retention | 90s (`peers` marked `away:true`) |
| Auto-reconnect | backoff 1/2/4/8/15s (last value repeats), 120s total window |
| Reconnect send queue | ≤100 messages, overflow raises `send_queue_full` error event |
| Single join-attempt timeout | 5s |

## 3. Discovery and manual join

The host advertises an mDNS service:

| Item | Value |
|---|---|
| Service type | `_stardock._tcp` (domain `local.`) |
| Instance name | `StarDock-<shortid>` (renamed per mDNS rules on conflict) |
| Port | Host TCP listen port (per SRV record) |
| TXT records | `v=1`, `room=<room name>`, `host=<host device name>`, `caps=resume,clock,sync-hook,bye-reason` (optional, v1.1) |

Rules (MUST):

- TXT carries display/version info only, **never the pairing code, resumeToken, full device id, or any secret**. Discovery is not trust.
- Rooms with incompatible TXT `v` are **shown but marked "upgrade needed"** (`compatible:false`, `needsUpgrade:true`), never silently filtered, and cannot be joined.
- The host unregisters mDNS (goodbye) on leaving/closing; connected peers rely on TCP disconnect.
- Platform notes: iOS Info.plist needs `NSLocalNetworkUsageDescription` and `NSBonjourServices` (including `_stardock._tcp`); Android should mind `MulticastLock` on old versions; desktop must mind firewalls and the Windows network profile.
- When multicast is blocked (AP isolation / guest networks), discovery fails: the UI must show troubleshooting guidance and offer **manual IP:port join** as fallback (same handshake).
- Manual join MUST validate private addresses: only loopback, private (10/8, 172.16/12, 192.168/16), link-local (169.254/16, fe80::/10), unique-local IPv6 (fc00::/7) and `.local` names are allowed; public addresses and ordinary hostnames are rejected locally with `not_lan` and no connection is attempted.

## 4. Transport and handshake

### 4.1 Transport

- TCP, UTF-8, one JSON object per line separated by `\n` (0x0A); tolerate arbitrary fragmentation/coalescing and CRLF; ignore empty lines.
- Line-size and invalid-line handling per the parameter table. Senders must not split one JSON object across lines.
- SHOULD enable `TCP_NODELAY`.

### 4.2 Pairing code

- The host generates a 4-digit code (`0000`–`9999`, leading zeros kept), shown prominently; joiners type it on their own device.
- The host MUST: rate-limit failures per source (parameter table), compare in constant time, keep the code out of TXT/logs/broadcasts, invalidate it when the room closes, and generate a new one per room.
- QR pairing is reserved for v2 with unchanged handshake semantics.

### 4.3 First packet and reply (schema)

The joiner's first packet (and only the first; non-`hello` before handshake disconnects):

```json
{"t":"hello","v":1,"code":"1234","name":"device name","id":"uuid",
 "caps":["resume","clock","sync-hook","bye-reason"],
 "app":{"platform":"desktop","version":"1.0.1"},
 "resumeToken":"<optional, v1.1 reconnect>"}
```

| Field | Type | Required | Notes |
|---|---|---|---|
| `t` | string | MUST | fixed `"hello"` |
| `v` | int | MUST | protocol version, `1` for v1; mismatch → `bad_version` |
| `code` | string | MUST* | 4-digit pairing code; *may be empty with a valid resumeToken |
| `name` | string | SHOULD | device name; host strips/truncates to 32 chars |
| `id` | string | MUST | device id, stable across reconnects; empty/>64/equal to host id → `bad_hello` |
| `caps` | string[] | MAY | v1.1 capability set |
| `app` | object | MAY | `{platform,version}`, diagnostics only |
| `resumeToken` | string | MAY | v1.1 code-free resume credential (memory only; never persisted or logged) |

The host replies with one of:

```json
{"t":"welcome","v":1,"id":"<joiner id>","room":"room name",
 "peers":[{"id":"...","name":"...","host":true,"away":false}],
 "host":{"id":"...","name":"..."},
 "caps":["resume","clock","sync-hook","bye-reason"],
 "resumeToken":"<issued when resume negotiated>","resumed":true}
{"t":"reject","reason":"bad_code"}
```

| Field | Required | Notes |
|---|---|---|
| `welcome.v` | MUST | fixed `1` (omitting it breaks some joiners; that is a defect) |
| `welcome.id` | MUST | the joiner's own id |
| `welcome.room` | MUST | room name (truncated to 48) |
| `welcome.peers` | MUST | everyone including host and self; each item MUST carry `id/name/host`, SHOULD carry `away`; exactly one `host:true` |
| `welcome.host` | SHOULD | `{id,name}` host info |
| `welcome.caps` | MAY | negotiated intersection (v1.1) |
| `welcome.resumeToken` | MAY | issued when `resume` negotiated; rotated on every welcome |
| `welcome.resumed` | MAY | `true` when this join resumed a seat |
| `reject.reason` | MUST | error-code table (§8); host closes the connection after reject |

- Same `id` reconnecting: the host replaces the old connection (the old one receives `bye` with reason `replaced` and closes, so it does not auto-reconnect and fight), membership is not duplicated, and one `peers` update is broadcast.
- A full room (including away seats) replies `room_full`; reconnecting/resuming an existing seat takes no new slot.

### 4.4 Caps and resume (v1.1, backward compatible)

- Old peers (no caps) interoperate with new ones: old peers ignore new fields (`caps/resumeToken/away/fromName/ts/reason`); a new host issues no resumeToken to an old joiner, whose seat is released immediately on disconnect.
- When a new joiner drops unexpectedly, the host keeps the seat for 90s marked `away:true` in `peers`; directed messages to away members are dropped. A hello with a valid `resumeToken` within 90s resumes code-free (`resumed:true`); expired seats are released with a `peers` broadcast.
- Joiner auto-reconnect: backoff/window per the parameter table; JS state is `reconnecting` meanwhile (§6) and `send` queues with bounds. Explicit rejects (`bad_code/bad_version/room_full/bad_hello/not_lan`) stop retrying; `rate_limited` and network errors keep backing off; a host `bye` never triggers reconnect.
- The resumeToken is an in-room credential: memory only, never in TXT/logs/broadcasts, invalid once the room closes.

## 5. Messages

### 5.1 App message `msg`

```json
{"t":"msg","data":<any JSON>}
{"t":"msg","data":<any JSON>,"to":"<peerId>"}
{"t":"msg","data":{...},"from":"<senderId>","fromName":"<senderName>","to":"<peerId>"}
```

- No `to` = broadcast: the host relays to all online members except the sender; host-originated broadcasts go to all online joiners. No local echo for the sender.
- With `to` = directed: only that member; missing or away targets are dropped silently without disconnecting anyone.
- Directed to oneself (`to` = sender id): **local loopback** of one copy (with `to/from/fromName`); nobody else receives it. JS `send(data, selfId)` likewise loops back locally and returns `true`.
- The host MUST overwrite `from` and `fromName` with the connection's real identity; joiners cannot forge them. Host-originated messages carry the host id as `from`.
- App-message rate limiting per the parameter table (token bucket, excess dropped).

### 5.2 Member list `peers`

```json
{"t":"peers","peers":[{"id":"...","name":"device name","host":true,"away":false}]}
```

The host broadcasts the **full** list to all online members on join, leave, drop (away), resume, seat expiry and reconnect replacement. Order is unspecified; UIs sort (host first and away marked "temporarily away" recommended).

### 5.3 Heartbeat `ping` / `pong`

```json
{"t":"ping","ts":1730000000000}
{"t":"pong","ts":1730000000000}
```

- Either side may send `ping`; the other MUST reply `pong`. `ping` SHOULD carry a millisecond `ts`; `pong` MUST echo the same `ts` (for RTT/clock-offset estimation).
- Interval and dead-peer timeout per the parameter table (10s / 30s without inbound data). A host marks dead members away/removed; a joiner that declares the host dead enters auto-reconnect and emits a `host_timeout` error event.

### 5.4 Leaving `bye`

```json
{"t":"bye","reason":"host_left"}
```

- Send `bye` before closing when leaving/closing a room. `reason` values: `host_left` (host dissolved the room), `left` (member left voluntarily), `replaced` (same-id new connection), `kicked` (removed by host, reserved).
- Member `bye`: the host releases the seat immediately (no resume retention) and broadcasts `peers`. Host `bye`: the room is dissolved; joiners show a clear notice, return to not-connected, and **do not auto-reconnect**.
- Disconnects without `bye` follow the drop path (away/reconnect).

### 5.5 Unknown and invalid messages

Unknown `t` is ignored; invalid JSON / oversize lines follow the parameter table; non-`hello` before handshake disconnects immediately.

## 6. JS API contract (`window.StarDockLAN`, normative)

```js
window.StarDockLAN = {
  available: true,       // boolean: does this app provide LAN multiplayer
  send(data, to),        // returns bool; omitted to = broadcast; to=peerId directed; to=selfId local loopback
  broadcast(data),       // returns bool
  onMessage(cb),         // cb({data, from, fromName, to?}), app messages only; returns unsubscribe function
  peers(),               // [{id, name, host, away}] (including self; empty when not connected)
  state()                // state object (below)
};
window.addEventListener('stardock-lan', (e) => {
  // e.detail: {kind:'message', data, from, fromName, to?}
  //           {kind:'peers', peers:[...]}
  //           {kind:'state', state:{...}}
  //           {kind:'error', reason:'...'}
  //           {kind:'sync', syncKind:'peer-joined'|'peer-resumed'|'peer-away'|'peer-left'|'reconnected', peer?, peers, reason?}
});
```

Normative `state()` shape (MUST; any bridge deviating is defective):

```json
{"connected":true,"role":"host","state":"hosting","reconnecting":false,
 "room":"room name","selfId":"...","peerCount":3}
```

| Field | Notes |
|---|---|
| `connected` | boolean; `true` while in a room session (including reconnecting, seat kept, send queued) |
| `role` | `'host' \| 'peer' \| 'none'` |
| `state` | `'idle' \| 'joining' \| 'hosting' \| 'connected' \| 'reconnecting'` |
| `reconnecting` | boolean, auto-reconnect in progress |
| `room` | room name or `null` |
| `selfId` | this device's id |
| `peerCount` | member count (including away seats) |

State machine: `idle → joining → connected ⇄ reconnecting → idle`; `idle → hosting → idle`. Host `bye`, explicit rejects, and an exhausted reconnect window return to `idle` with the matching `error` event.

Rules (MUST):

- When `available === false` or the API is absent, pages must show a clear notice, never fail silently (the example demonstrates this).
- `send` data must be JSON-serializable with a single line ≤256KB in bytes; not-connected / oversize / non-serializable / full-queue sends return `false` and dispatch `kind:'error'`, never drop silently.
- `onMessage` and `kind:'message'` carry the same app messages, excluding protocol-internal ones; membership/state come via `peers()/state()` or `kind:'peers'/'state'` events.
- `kind:'sync'` is the state-sync hook: on `peer-joined/peer-resumed` the host page should send that member a directed snapshot; on `reconnected` a joiner may request a resend.
- Creating/joining rooms and entering codes happen in native app UI, not the JS API; pages never see sockets, IPs, pairing codes or resumeTokens.

## 7. State-sync patterns (official app-layer conventions)

The native protocol only guarantees host relay; game-state consistency uses these patterns (examples are reference implementations):

1. **Host-authoritative**: judging/scoring/turns are decided only by the host page and broadcast as results; members send intents only.
2. **Snapshot sync**: after a member joins or resumes (triggered by the `sync` hook), full state is requested from / directed-sent by the host; over 256KB, send directed chunks with app-layer `part/total`.
3. **Incremental events + sequence**: high-frequency increments (strokes, positions) are batched (≤40ms per packet) with an app-layer `seq`; receivers tolerate reordering and drop stale updates.
4. **Clock sync**: estimate offset from `ping/pong` `ts` (minimum-RTT sample); schedule synchronized starts as a future instant on the host clock, converted locally per device — never "start on receipt".

## 8. Error-code table

Shared by `reject.reason`, `bye.reason` and JS `error` events; new codes are append-only.

| Code | Scenario | User-facing direction | Next step |
|---|---|---|---|
| `bad_code` | Wrong pairing code | Wrong code — check the host screen again | Retype |
| `rate_limited` | Failure cooldown | Too many attempts, wait 30 seconds | Wait |
| `bad_version` | Protocol mismatch | Incompatible version — please upgrade StarDock | Upgrade |
| `room_full` | Room at capacity | Room is full (16 people) | Wait for a slot |
| `bad_hello` | Invalid handshake | Connection problem, please retry | Reconnect |
| `host_left` | Host dissolved room | The host closed the room | Back to list |
| `host_timeout` | Host heartbeat dead | Connection to host lost, reconnecting | Auto-reconnect |
| `reconnecting` | Entering auto-reconnect | Connection lost, reconnecting | Wait / leave |
| `disconnected` | Reconnect window exhausted | Connection closed | Reconnect manually |
| `replaced` | Same-id new connection | Joined from another window/device | Back to list |
| `not_lan` | Target not on LAN | Only rooms on the same LAN can be joined | Check Wi-Fi |
| `message_too_large` | Send too large | Content too large, not sent | Chunk at app layer |
| `not_serializable` | Data not serializable | Content cannot be sent | Check the data |
| `not_connected` | Send before joining | Not in a room yet | Create / join |
| `send_queue_full` | Reconnect queue overflow | Too much sent while reconnecting | Resend after recovery |
| `kicked` | Removed by host (reserved) | You were removed by the host | Back to list |

## 9. Security design

1. **LAN only**: no port mapping, no internet, no servers; manual join validates private addresses (§3). Docs and UI must not imply cross-network use.
2. **Plaintext boundary**: v1 has no encryption; anyone capturing on the LAN can read content. UI must prominently label "Experimental · plaintext on your LAN, do not send sensitive information" and never describe v1 as encrypted/secure transport.
3. **Pairing code and resumeToken**: see §4.2/§4.4; rate limiting, constant-time comparison, never in TXT/logs, invalid when the room closes.
4. **Unforgeable in-room identity**: the host overwrites `from/fromName` per connection; `name` is display-only, stripped/truncated, never an identity credential; `hello.id` validation prevents host impersonation.
5. **Resource caps**: every cap in the parameter table (line size, capacity, connections, rate limits, backpressure) MUST be implemented so a bad client cannot drag down the host or room; disconnecting a slow member must not block the host UI or relay to others.
6. **Page isolation**: the JS API exposes only messages and membership/state; page data is untrusted JSON (escape on render; no XSS via LAN messages).
7. **Least privilege**: only local-network permission (plus multicast permission on old Android).

## 10. Compatibility matrix

Goal: all 9 host×joiner cells interoperable, each backed by automated evidence (vectors + cross-device smoke), updated with each release and the CHANGELOG. Versions without cross-device testing must say so explicitly and must not claim interop by default.

| Host ＼ Joiner | iOS | Android | Desktop |
|---|---|---|---|
| **iOS** | vectors+smoke pending | vectors+smoke pending | vectors+smoke pending |
| **Android** | vectors+smoke pending | vectors+smoke pending | vectors+smoke pending |
| **Desktop** | vectors ✓ (desktop side) | vectors ✓ (desktop side, welcome.v fixed) | vectors ✓ |

Protocol-version axis: v1 host × v1.1 joiner and v1.1 host × v1 joiner MUST interoperate (caps intersection, old peers ignore new fields); a future v2 host replies `bad_version` to v1 joiners and discovery marks the room upgrade-needed.

`.stardock` package link: `lan.protocol` is uniformly the string `"stardock-lan/1"`; LAN package authors should omit the single-value `minAppVersion` (it cannot express three platform version schemes) and declare only `lan.protocol`, until the package spec supports a per-platform object.

## 11. Evolution and changelog

- Reserved for v2: TLS/PAKE encryption with fingerprint confirmation, QR pairing, host-migration evaluation; until then keep the honest "experimental plaintext" label.

| Date | Change | Compatibility impact |
|---|---|---|
| 2026-12-25 | v1 finalized: mDNS discovery + TCP NDJSON star relay + 4-digit pairing code + JS API | — |
| 2026-12-25 | v1 convergence: parameter table made MUST; `welcome` gained `v/id/host`, `peers[]` gained `host/away`, `msg` gained `fromName`; `hello.id` validation; directed-to-self local loopback; heartbeat unified at 10s/30s with `ping ts/pong` echo; pairing-code cooldown replies `rate_limited`; app-message limit unified at 300/s token bucket, burst 600; manual-join private-address check `not_lan`; incompatible discovery rooms marked upgrade-needed | No version bump; old peers ignore new fields |
| 2026-12-25 | v1.1 additions: `caps/app` negotiation, resumeToken + 90s away seats, joiner auto-reconnect (backoff 1/2/4/8/15s, 120s window, send queue ≤100), `state:'reconnecting'`, sync hook events, `bye reason`, error-code table, four state-sync patterns, test vectors in repo | Backward compatible with v1 (caps intersection) |

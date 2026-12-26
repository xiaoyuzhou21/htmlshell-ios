# StarDock LAN Protocol v1 + v2 capability additions (caps-negotiated, backward compatible)

> ⚠️ **Experimental**: same LAN (same Wi-Fi) only; never exposed to the internet, no cloud server involved. Since v2, encryption is caps-negotiated (§12: QR-verified / manual-code unverified / old-peer plaintext tiers); without negotiated encryption it stays **plaintext** — do not send sensitive data. iOS, Android and desktop share this protocol.
>
> 中文版：[lan-protocol.md](lan-protocol.md) (the parameter tables in both files MUST stay identical; edit both together)
>
> This file is the **single normative specification** for the LAN protocol. The research/design drafts under `docs/lan/` are **non-normative**; on conflict this file wins.
> Machine-readable test vectors: [lan-test-vectors.json](lan-test-vectors.json) (v2.1.0, 107 vectors); interop conformance check: `node tools/lan-conformance.js` (§13).
>
> **Finalized**: wire `v=1` + caps additions are the current standard (`stardock-lan/1`). New features ship as new append-only caps; breaking changes bump `v` and reply `bad_version`. Parameter table, error-code table and §13 must stay in sync with the Chinese edition.

## 0. Normative language and versioning

- **MUST**: parameters and fields affecting interop or security; no platform may deviate.
- **SHOULD**: follow by default; record reasons for deviations. **MAY**: optional.
- Three version numbers, three jobs:
  - Protocol major `v` (integer; TXT `v` + `hello.v` + `welcome.v`): bump only for breaking changes; reply `bad_version` on mismatch, never silently corrupt.
  - Capability set `caps` (new in v1.1; `hello.caps[]` / `welcome.caps[]`): optional features, append-only, intersected by both sides, unknown caps ignored. Current cap set (10): `resume`, `clock`, `sync-hook`, `bye-reason` (v1.1) + `enc`, `replay-log`, `chunk` (v2, §12) + `approve`, `roles` (social, §12.8) + `device-proof` (device identity proof, §12.9). `clock` is **optional to advertise**: it signals clock estimation via `ping/pong ts`; not advertising it does not waive the §5.3 `ts` echo duty and does not affect interop (currently unadvertised on Android/iOS, advertised on desktop — registered difference, §13.3). The other 9 caps are advertised by all three platforms.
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
| Approve rate limit | 5/min per source, 60/min room-wide (counted before judging; disabled/blocked/trusted attempts also count); ≤8 pending; 30s approval wait (§12.8) |
| device-proof deadline | valid sealed enc-ack+deviceProof within 10s of enc-hello, else disconnect (§12.9) |
| Spectator/display quota | separate +32 (outside the 16 player seats, §12.8) |
| Block IP ban | MAY: temporary same-IP ban on block, 10 min recommended (currently desktop) |

## 3. Discovery and manual join

The host advertises an mDNS service:

| Item | Value |
|---|---|
| Service type | `_stardock._tcp` (domain `local.`) |
| Instance name | `StarDock-<shortid>` (renamed per mDNS rules on conflict) |
| Port | Host TCP listen port (per SRV record) |
| TXT records | `v=1`, `room=<room name>`, `host=<host device name>`, `caps=resume,clock,sync-hook,bye-reason,enc,replay-log,chunk,approve,roles,device-proof` (optional; v2 peers advertise the full set) |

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
- QR pairing: see §12.2/§12.3 (QR secret feeds HKDF, `auth:"qr"` verified tier).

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

Shared by `reject.reason`, `bye.reason` and JS `error` events; new codes are append-only. Two classes: **wire codes** (sent on the connection in `reject`/`bye`/`pending`/`error` frames; all platforms MUST agree, never invent new ones) and **local codes** (this device's JS `error` events/UI only, e.g. `enc_replay`, `host_timeout`; platforms MAY add local codes but must not send them to peers as wire codes). Unknown wire codes: treat as join failure with an upgrade/retry prompt, without asserting specific semantics.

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
| `enc_required` | Encryption-only host, joiner has no enc (§12.3) | This room only allows encrypted joins; please update StarDock | Update |
| `bad_enc` | Malformed enc handshake field (§12.2) | Encryption handshake failed; please retry | Reconnect |
| `enc_replay` | Replayed enc frame dropped (§12.2, local code) | — (internal event) | No action |
| `approve_disabled` | Host has nearby-approve off (§12.8) | Nearby join is off; enter the pairing code | Type code / scan QR |
| `awaiting_approval` | `pending` frame: waiting for host approval (§12.8) | Request sent, waiting for the host | Wait |
| `approval_denied` | Host denied the request (§12.8) | The host denied your request | Type code / scan QR |
| `approval_timeout` | No decision in 30s (§12.8) | The host did not approve in time | Retry / type code |
| `approval_pending` | Same id already pending (§12.8) | Request already sent | Wait |
| `id_in_use` | Approve id is already an online member (§12.8) | This device is already in the room | Check other windows |
| `blocked` | Device blocked by host (§12.8/§12.9, all paths) | You have been blocked by the host | Contact the host |
| `role_readonly` | spectator/display sent msg (§12.8, `error` frame) | Spectator/display is read-only | Ask for a role change |

## 9. Security design

1. **LAN only**: no port mapping, no internet, no servers; manual join validates private addresses (§3). Docs and UI must not imply cross-network use.
2. **Encryption tiers**: connections that negotiate `enc` are encrypted after the handshake (§12); `qr` is verified, `code/none` unverified (passive eavesdropping only, not active MITM), no-enc is plaintext. UI MUST label per §12.3; plaintext must prominently read "Experimental · plaintext on your LAN, do not send sensitive information", and unverified must never be described as verified/secure.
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

Protocol-version axis: any v1/v1.1/v2 combination MUST interoperate (wire `v=1` unchanged, caps intersection, old peers ignore new fields; an encOnly host replies `enc_required` to plaintext joiners, §12.7); a future breaking bump replies `bad_version` and discovery marks the room upgrade-needed.

`.stardock` package link: `lan.protocol` is uniformly the string `"stardock-lan/1"`; LAN package authors should omit the single-value `minAppVersion` (it cannot express three platform version schemes) and declare only `lan.protocol`, until the package spec supports a per-platform object.

## 11. Evolution and changelog

- v2 shipped as caps additions (§12): P256-AES256GCM encryption + QR-secret verification, replay-log catch-up, chunk fragmentation, DevPush resumable transfer. Still reserved: manual-code fingerprint confirmation (PAKE evaluation), host-migration evaluation; honest tier labelling unchanged.

| Date | Change | Compatibility impact |
|---|---|---|
| 2026-12-25 | v1 finalized: mDNS discovery + TCP NDJSON star relay + 4-digit pairing code + JS API | — |
| 2026-12-25 | v1 convergence: parameter table made MUST; `welcome` gained `v/id/host`, `peers[]` gained `host/away`, `msg` gained `fromName`; `hello.id` validation; directed-to-self local loopback; heartbeat unified at 10s/30s with `ping ts/pong` echo; pairing-code cooldown replies `rate_limited`; app-message limit unified at 300/s token bucket, burst 600; manual-join private-address check `not_lan`; incompatible discovery rooms marked upgrade-needed | No version bump; old peers ignore new fields |
| 2026-12-25 | v2 capability additions (§12): caps `enc/replay-log/chunk`; ECDH P-256 + HKDF-SHA256 + AES-256-GCM enc frames (counter anti-replay); QR-secret verified / manual-code unverified / plaintext tiers + host encryption-only `enc_required`; host seq ring-log catch-up and `need_snapshot`; transport-layer chunk fragmentation (≤8MB); DevPush chunk-bitmap/offset resume + HTTP Range; fixed test vectors in the `lan-test-vectors.json` v2 group | Backward compatible with v1 (wire `v=1`, caps intersection) |
| 2026-12-25 | v1.1 additions: `caps/app` negotiation, resumeToken + 90s away seats, joiner auto-reconnect (backoff 1/2/4/8/15s, 120s window, send queue ≤100), `state:'reconnecting'`, sync hook events, `bye reason`, error-code table, four state-sync patterns, test vectors in repo | Backward compatible with v1 (caps intersection) |

## 12. v2 capability additions (enc / replay-log / chunk, caps-negotiated)

> v2 is not a new wire major version: `v` stays `1`; the three capabilities are
> negotiated via the `caps` intersection (§0/§4.4). Old peers ignore unknown caps
> and fields and keep interoperating in plaintext v1. The host may enable
> encryption-only mode (encOnly) to reject plaintext joiners.
> First implemented in iOS 3.10.0 / Android 1.8.0 / Desktop 1.3.0 (v3.10.0, historical, not current); for the current version see `version.json` in the repo root.

### 12.1 Caps and parameters (MUST)

Full cap set: see §0 (10 caps, including §12.8 `approve`/`roles` and
§12.9 `device-proof`; `clock` optional to advertise). The TXT `caps`
record advertises the platform's supported set (still never any secret).

| Parameter | Standard value |
|---|---|
| Cipher suite | `P256-AES256GCM` (only suite; absent from `suites` = treated as no enc) |
| Ephemeral keys | ECDH P-256, fresh per connection; public key uncompressed 65B (`0x04‖X‖Y`), base64 |
| Handshake nonce | 16 random bytes per side, base64 |
| Key derivation | HKDF-SHA256, `ikm=ECDH shared (32B X coordinate)‖psk`, `salt=clientNonce‖hostNonce`, `info="stardock-lan-v2/c2h"` / `"stardock-lan-v2/h2c"`, L=32 |
| Frame encryption | AES-256-GCM, AAD=`"stardock-lan-v2"`, 16B tag |
| GCM nonce | 4 zero bytes ‖ counter as 8-byte big-endian; counters independent per direction, starting at 1, strictly increasing |
| QR secret (psk) | 128-bit (16B) in the QR code `stardock://join?…&s=<base64url 16B>`; mixed into ikm only for `auth:"qr"`, empty otherwise |
| enc decryption failures | disconnect after 3 consecutive; replayed frames (counter not increasing) are dropped without disconnecting |
| Replay log | host ring log ≤500 entries and ≤2MB (by frame JSON), always keeping at least the newest |
| Chunking | ≤96KB inner bytes per fragment (~128KB base64, still under the 256KB line cap after encryption); ≤8MB reassembled; ≤128 fragments per frame; ≤4 concurrent reassemblies per connection; 32MB shared reassembly byte budget across connections; incomplete ones dropped after 30s |
| DevPush resume chunk | 64KB default (negotiated via `chunkSize`) |

### 12.2 enc handshake and enc frames

The joiner carries in `hello` (when `caps` includes `enc`):

```json
{"t":"hello","v":1,"code":"1234","id":"uuid",
 "caps":["resume","clock","sync-hook","bye-reason","enc","replay-log","chunk"],
 "enc":{"suites":["P256-AES256GCM"],"eph":"<base64 65B>","nonce":"<base64 16B>","auth":"qr"}}
```

- When the host accepts encryption it first replies in plaintext with
  `{"t":"enc-hello","enc":{same shape, auth echoing the negotiated result}}`;
  from then on **every frame on that connection (including `welcome`)** is an
  enc frame. The joiner decrypting `welcome` proves the host holds the QR
  secret. Mobile joiners MAY send a sealed `{"t":"enc-ack"}` to prove secret
  possession to the host; the host marks the member verified on the first valid
  enc frame (or enc-ack). Peers that do not know `enc-ack` ignore it as an
  unknown `t` (§5.5).
- Enc frame: `{"t":"enc","n":<counter>,"d":"<base64(nonce12‖ciphertext‖tag16)>"}`;
  plaintext is the inner frame's JSON UTF-8 bytes. Receivers enforce strictly
  increasing counters against replay; the nonce is read from the first 12B of `d`.
- `hello` itself stays plaintext (pairing-code/resumeToken exposure as in v1);
  encryption protects post-handshake content. A malformed `enc` field (eph not
  65B / first byte not `0x04`, nonce not 16B, bad auth) gets `reject bad_enc`
  from the host and fails the join — **never a silent downgrade to plaintext**.
  A `suites` list without `P256-AES256GCM` is treated as no enc capability
  (plaintext, or rejection under encOnly).

### 12.3 Trust tiers (UI MUST label honestly)

| `auth` | Join method | psk | Tier |
|---|---|---|---|
| `qr` | QR scan (code carries the 128-bit secret) | yes | **Encrypted · verified** (resists LAN eavesdropping and MITM) |
| `code` | Manual 4-digit pairing code | no | **Encrypted · unverified** (resists passive eavesdropping; an active MITM can impersonate — no fingerprint check yet) |
| `none` | No credential (e.g. resume) | no | Encrypted · unverified |
| no enc | Old peer / unsupported | — | **Plaintext** (`peers[].enc:"plain"`) |

- Each `peers[]` entry carries `enc:"qr"|"code"|"none"|"plain"` and an
  `encVerified` boolean; old hosts omit the fields and the UI falls back to the
  session-level `encMode`. `state()` gains `encMode` (joiner:
  `qr|code|none|plain`; host: `mixed`, see per-member `peers[].enc`),
  `encVerified`, and `encOnly`.
- **Encryption-only (encOnly)**: with it on, plaintext joiners without enc get
  `reject enc_required`; plaintext members already in the room are unaffected
  (enable it when creating the room).
- Never label `code/none` as "verified/secure"; while any plaintext member is
  present the room as a whole must not be labelled encrypted.

### 12.4 replay-log: seq catch-up and need_snapshot

- The host assigns every broadcast/directed app message a globally monotonic
  `seq` (from 1), stamps it on the frame, and appends it to the ring log
  (caps in §12.1, oldest evicted first). Messages directed at the host or a
  nonexistent target still consume a seq.
- When `replay-log` is negotiated, `welcome` carries `seq` (host's current max);
  a first join aligns to that baseline without replaying history. Joiners dedupe
  by `seq` (drop `seq ≤` highest seen); JS `message` events carry `seq` and a
  `replay` flag.
- On reconnect/resume, `hello` carries `lastSeq` (highest seq seen): if the gap
  is fully in the log, the host replays the entries addressed to that member in
  ascending seq order (frames marked `replay:true`); if the gap exceeds the log
  (or `lastSeq` is ahead of the host, e.g. host restarted) it replies
  `{"t":"need_snapshot","seq":<host current seq>}` and fires the `sync` hook
  (`kind:'need-snapshot'`); the host page then sends a full snapshot to that
  member (chunked if needed).

### 12.5 chunk: transport-layer fragmentation

Inner frames over the 256KB line cap are fragmented at the transport layer
(apps no longer hand-roll `part/total`):

```json
{"t":"chunk","id":"<unique per connection>","idx":0,"total":3,"data":"<base64 inner byte slice>"}
```

- `data` is base64 of a slice of the inner frame's JSON UTF-8 bytes; the
  receiver reassembles and processes it as the inner frame. Duplicate `idx` is
  ignored; mismatched `total`, totals over 8MB, or oversized fragments drop the
  reassembly.
- Fragmentation only toward connections that negotiated `chunk`; without it,
  oversized frames follow v1 rules (send fails with `message_too_large`, never
  silent truncation). On enc connections chunk frames are sealed too
  (fragment first, then encrypt).

### 12.6 DevPush resumable transfer

- The sender's `dev-push` header gains `caps:["chunk-resume"]`, `chunkSize`
  (64KB default), and `chunkCount`. When the receiver already holds part of the
  same `sha256`, its `accept` replies `have:"<base64 bitmap>"` (bit i = chunk i
  held; byte `i>>3`, bit `i&7`, LSB first) and the sender sends only the missing
  chunks as frames `[4B BE idx][4B BE len][data]`, ending with
  `idx=0xFFFFFFFF,len=0`; mobile receivers may also resume by held-byte offset,
  with partial files cached per sha256 and validated before reuse.
- An `accept` without `have` means an old receiver: legacy whole-file raw byte
  stream (backward compatible). On sender auto-retry the receiver reports held
  progress by sha256 — that is the resume path; integrity is still the full-file
  sha256 check, resume never weakens verification.
- The one-time QR HTTP download supports single-range
  `Range: bytes=start-end|start-|-suffix`, replying `206` + `Content-Range`
  (`416` when unsatisfiable) with `Accept-Ranges: bytes`; a client disconnect
  does not void the link — only a complete download or TTL expiry does.

### 12.7 Compatibility policy

- Wire `v=1` unchanged: v2 host × v1 joiner = plaintext v1 (or explicit
  `enc_required` under encOnly); v1 host × v2 joiner = host ignores new fields
  (`enc`/`lastSeq`/…) and interoperates in plaintext, joiner UI labels it
  plaintext; v2 × v2 enables each capability by caps intersection.
- Future breaking changes still bump `v` with `bad_version` (§0); v2
  capabilities only grow, never change meaning; new suites negotiate via the
  `suites` list.
- Honest limits: `hello` is plaintext, `code/none` unverified encryption does
  not stop an active MITM, and DevPush remains a plaintext channel (resume
  fixes breakpoints, not confidentiality). Cross-device interop claims follow
  the release notes; untested means unclaimed.


### 12.8 Social caps: approve / roles (append-only)

**approve (nearby one-tap join)**: off by default; when the host enables
"allow nearby requests", a joiner may send `hello` with `approve:true`
without the pairing code. The host replies
`{"t":"pending","reason":"awaiting_approval"}` and prompts (display name /
role / device fingerprint, §12.9; fingerprints never enter mDNS TXT).
Approval proceeds through enc negotiation and `welcome`
(`trust:"approve"`, labelled host-approved, never conflated with
QR-verified); denial replies `reject approval_denied`, 30s undecided
`approval_timeout`, disabled `approve_disabled`, blocked `blocked`.
"Approve and trust" registers only a device-proof-proven device (TOFU,
`trust:"trusted"`, host-local, revocable/blockable); legacy peers are
admitted once and never registered. Rate limits: 5 requests/minute per
source, ≤8 pending. TXT may carry non-secret `approve=1` / `tpl=<id>`.

**roles**: `hello.role` ∈ `player|spectator|display|controller` (host
assigns; controller is never self-assigned, resumed seats keep their
role). Spectator/display are read-only enforced natively and may be
delayed by host/template (anti-peek). Room templates
`quiz/draw/board/vote/class/party` bundle LAN settings; invite links may
carry `role=` / `pkg=<id>` (see lan-social.md).

### 12.9 device-proof: device identity possession proof (unified)

One more cap, `device-proof` (wire `v=1` unchanged), with one semantics
across iOS/Android/desktop — no per-platform variants (the former
desktop trust-challenge and iOS hello deviceSig are removed; old peers
interoperate via the downgrade below).

- **Identity**: a persistent per-device P-256 keypair (private key never
  leaves the device); fingerprint = first 32 hex of SHA-256(65-byte
  uncompressed public key). A hello carrying
  `devicePub:"<base64 65B>"` with the `device-proof` cap is
  proofBound; a malformed/off-curve key is `reject bad_hello`, and a
  proofBound hello without enc is `reject enc_required` (the proof
  must ride the sealed channel).
- **Proof**: the host replies with plaintext `enc-hello` only (carrying
  the full `caps` set) and **withholds** `welcome`/roster/resumeToken/
  replay; the joiner immediately answers with a sealed
  `{"t":"enc-ack","deviceProof":"<base64 DER signature>"}` —
  ECDSA-P256-SHA256 over the UTF-8 transcript
  `stardock-lan-device-proof/v1|<peerId>|<clientNonceB64>|<hostNonceB64>`
  (standard-base64 16-byte handshake nonces). Admission and welcome
  follow only after verification; failure/timeout (10s) disconnects.
  QR/code/approve/trusted/resume all pass this gate; QR-secret and
  device possession are proven in the same enc-ack.
- **Trust and seats**: trusted auto-admit requires a registered
  fingerprint plus a verified proof this session; "approve and trust"
  persists only after the proof verifies. A resume seat bound to a
  proven fingerprint cannot be reclaimed by resumeToken alone. Blocks
  apply on every path (proven/legacy/public-key fingerprint, id, or
  temporary IP ban → `blocked`).
- **Legacy downgrade**: peers without the cap (even with devicePub) are
  unverified: pairing code / QR / manual host approval only, never
  auto-trusted, trust never registered, legacy welcome ordering kept.
  New joiners against old hosts downgrade the same way.

## 13. Interop conformance and certification (finalized)

### 13.1 Conformance levels

| Level | Meaning | Evidence |
|---|---|---|
| L1 vector conformance | fixed crypto vectors recompute identically (derivation/seal/fingerprint/verify) | `tools/lan-conformance.js` layer 2 |
| L2 semantic conformance | caps / wire error codes / transcript / key constants match this spec | same tool, layers 3–4 (desktop run + three-platform static check) |
| L3 interop tested | two platforms complete host→join→exchange→reconnect on real/simulated devices | recorded per cell in release notes (§10 matrix) |

Claiming "three-platform interop" MUST be backed by per-cell L3 evidence;
with only L1/L2 the claim is "vector/semantic conformance, cross-device
testing pending". Passing the static check is not device interop.

### 13.2 Negotiation requirements (summary)

1. Discovery: incompatible TXT `v` shows "needs upgrade", never silently
   filtered (§3); TXT never carries secrets.
2. Handshake: incompatible `hello.v` → `bad_version`; caps intersected,
   unknown caps/fields ignored; `suites` without `P256-AES256GCM` counts
   as no-enc, malformed enc fields → `bad_enc` with no silent plaintext
   downgrade; encOnly hosts reject plaintext joins with `enc_required`.
3. Identity: proofBound joins (cap+devicePub) require enc and the welcome
   is withheld until device-proof verifies (§12.9); no admission as
   verified before QR proof; approve rate limits and blocks apply on
   every path and no new cap may bypass them.
4. Legacy peers downgrade per §12.7/§12.9: never auto-trusted, trust
   never registered; downgraded connections must not be labelled verified.

### 13.3 Registered known differences (WARN, non-blocking)

| Difference | Impact | Ruling |
|---|---|---|
| Android/iOS do not advertise `clock` | none (optional) | §0; `ping ts` echo duty unchanged |
| Android has no `id_in_use` wire code yet | approve colliding with an online id returns a to-be-aligned code on Android | code finalized in §8; tool warns until aligned |
| Conflicting chunk duplicates: desktop ignores, Android drops the assembly | never triggered by a conforming sender | both conform (§12.5) |
| Block IP ban only on desktop | bypass-resistance difference | MAY (§2), 10 min recommended |
| Spectator-delay local caps differ per platform | template delays >30s may be clamped | templates SHOULD declare ≤30s (§12.8) |

### 13.4 Certification gate (per release)

1. `node tools/lan-conformance.js` all PASS (WARN only from §13.3).
2. Desktop LAN vector/social/v2 tests pass (`desktop/test/lan-*.js`).
3. Any semantic change MUST sync: this file + Chinese edition
   (parameters/error codes/§13) + vectors (append new ids only) + the
   tool's spec mirror.
4. L3 cross-device smoke recorded per §10 cell; untested cells stated.

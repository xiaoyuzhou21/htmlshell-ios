# StarDock Architecture

> Public technical documentation: kernel layering, the three
> performance modes and thermal state machine, the cross-platform
> consistency contract, and the toolchain. Versions live in the
> repo-root `version.json`; this document does not hard-code the
> current release. See [perf-modes.md](perf-modes.md) for
> performance numbers, [stardock-package.md](stardock-package.md)
> for the package format, [permission-audit.md](permission-audit.md)
> for permission semantics, and
> [capability-api.md](capability-api.md) for the capability API.
>
> StarDock is source-available under a noncommercial license; see
> `LICENSE` in the repo root.

StarDock is an HTML shell: imported HTML / ZIP / `.stardock`
packages run in the system WebView engine, while the shell owns
import, per-profile isolation, permission governance, LAN play,
and distribution. **The shell never throttles an imported page's
frame rate or scripts**; performance governance covers only the
shell's own overhead (glass, dock, snapshots, caches, background
work).

## 1. Kernel layering

All four platforms (iOS / Android / desktop Electron / PWA) share
one layering; each layer depends only on layers below it, and the
pure-logic layer touches no platform APIs so it is unit-testable
on a desktop.

```mermaid
flowchart TB
  subgraph L5["L5 Content (user-imported, untrusted)"]
    PAGE["Imported page HTML/JS<br/>window.StarDock / StarDockLAN"]
  end
  subgraph L4["L4 Bridge"]
    API["api/stardock-api.js (byte-identical everywhere)"]
    GUARD["Bridge guard: origin / argument limits / rate limits"]
  end
  subgraph L3["L3 Pure policy logic (no platform deps)"]
    PERM["permission-core<br/>declared ∩ granted = effective"]
    PERF["perf-core / HSPerformanceCore.h / PerfPolicy<br/>three modes + thermal governor"]
    BACKUP["backup-core / identity-core"]
  end
  subgraph L2["L2 Platform services"]
    RENDER["Rendering: WebView container / dock / glass"]
    STORE["Storage: profile isolation / local site / snapshots"]
    NET["Network: local-site protocol / LAN v2 / DevPush"]
    IMPORT["Import: streaming unzip / staging + rollback"]
  end
  subgraph L1["L1 Platform kernel"]
    KERNEL["WKWebView / Android WebView / Chromium / browser"]
    OS["Thermal / power-saver / memory-pressure signals"]
  end
  PAGE --> API --> GUARD --> PERM
  GUARD --> RENDER & STORE & NET
  PERF --> RENDER & STORE & NET
  OS --> PERF
  IMPORT --> STORE
  RENDER --> KERNEL
```

### 1.1 Rendering pipeline

| Platform | Container | Shell UI | Key code |
| --- | --- | --- | --- |
| iOS | `WKWebView`, shared `WKProcessPool` | Native dock + three-tier liquid glass | `ios/main.m` |
| Android | System WebView, `onPause` stops timers in background | Native dock, API 31+ `RenderEffect` backdrop blur | `MainActivity.java`, `Glass.java` |
| Desktop | Electron `WebContentsView` panes | Renderer UI, virtual list + `content-visibility` | `desktop/main.js`, `desktop/renderer/` |
| PWA | Browser iframe | Same policy table as desktop | `docs/pwa/` |

The rendering layer only reads the L3 policy table (blur radius,
animation switches, cache caps, freeze deadlines); numbers are
never hard-coded per subsystem.

### 1.2 Storage pipeline

- **Profile isolation**: each profile gets its own website-data
  store — a dedicated `WKWebsiteDataStore` on iOS 17+, an Electron
  session partition `persist:stardock-<id>` on desktop, and
  per-profile directories/namespaces on Android and PWA. New
  profiles start empty by default.
- **Local site**: imported packages are served over a local
  protocol (desktop `sdock://p-<profileId>/…`, a local-site
  service on mobile) with bounded path-resolution caches and
  traversal/symlink-escape defenses.
- **Atomic import**: streaming ZIP central-directory parse →
  staging directory → swap in only after validation; failures
  roll back without touching the existing site. Per-file, total,
  and entry-count caps are enforced on both declared and actual
  decompressed sizes (zip-bomb defense).
- **Snapshots**: suspended pages keep only bounded thumbnails
  (count and per-image byte caps, quality ladder). Memory
  pressure sheds decorative caches first, never site data.

### 1.3 Network pipeline

- **Page networking** goes through the permission pipeline
  (1.4); `network` can be narrowed by a domain allowlist. The
  access log records metadata only (time/type/domain/result) and
  page JS has no read interface to it.
- **LAN play**: the LAN v2 encrypted, tiered protocol;
  `docs/lan-test-vectors.json` is the cross-platform contract
  (see [lan-protocol.md](lan-protocol.md)). A pane hosting a LAN
  room is never auto-frozen.
- **DevPush**: a one-shot dev-machine-to-phone channel, separate
  from the LAN protocol with its own auth and limits (see
  [dev-to-phone.md](dev-to-phone.md)).
- **Catalog**: only the official signed catalog is trusted
  (`official:true` check, see
  [official-source.md](official-source.md)). There is no public
  upload/submission review channel; catalog content ships through
  official channels and third-party sources are labelled
  non-official.

### 1.4 Permission pipeline

Every sensitive capability call passes five gates in order; any
denial denies the call (fail-closed):

```mermaid
flowchart LR
  A["1 Declared<br/>manifest.permissions<br/>import-time snapshot"] -->
  B["2 Granted<br/>user switches<br/>+ tier"] -->
  C["3 Narrowed<br/>networkAllowlist"] -->
  D["4 Bridge guard<br/>origin / args / rate"] -->
  E["5 Execute + metadata log<br/>90-day rolling, capped"]
```

- Model: `effective = declared ∩ granted`; the tier
  (`always` / `session` / `once`) decides whether each call also
  needs host confirmation. Undeclared content (bare HTML / plain
  ZIP) gets only the baseline `network` + `storage`.
- The permission list (16 entries) and default tiers have one
  source of truth, `api/permission-core.js`; Android
  `PermissionCore.java` and the iOS `main.m` helpers are semantic
  ports (see §3).
- `tools/stardock-cli infer` statically infers used permissions
  with evidence (file:line). It produces a *suggested* declaration
  set and never replaces the runtime pipeline.

## 2. Three performance modes and the thermal state machine

User-facing modes: **Performance / Balanced (default) / Energy**,
plus a smart-thermal toggle (on by default). Invariants:

1. **The user mode is a ceiling**: thermal control only steps
   down (Performance → Balanced → Energy), never above the user's
   choice; the stored user mode is never rewritten, and turning
   smart thermal off returns to it immediately.
2. **Step down immediately, recover with hysteresis**: heating
   reacts fast; recovery is slow and one step at a time, so the
   shell does not flap around a threshold.
3. **Decorations first, features never**: buttons, back
   semantics, data safety, and profile isolation are identical in
   every mode. Freezing a background pane (losing in-page state)
   is destructive and happens only when the user chose Energy or
   thermal pressure is at the deepest level.
4. **Accessibility wins**: Reduce Transparency forces glass to
   Energy rendering; Reduce Motion disables animation regardless
   of mode.

Priority (high → low): accessibility > thermal critical/severe >
system power saver (at least Balanced) > user choice > device
baseline.

### 2.1 State machine

```mermaid
stateDiagram-v2
  [*] --> L0: thermal on / signals normal
  L0 --> L1: fair/light (observe) or sustained high CPU
  L1 --> L2: serious/severe or sustained extreme CPU
  L0 --> L2: critical (immediate, no dwell)
  L1 --> L0: sustained cooling + minimum dwell, one step
  L2 --> L1: sustained cooling + minimum dwell, one step
  L1 --> L0: smart thermal off (immediate)
  L2 --> L0: smart thermal off (immediate)
  note right of L0
    Effective mode = user mode stepped down by level
    (capped at Energy). L0 none / L1 one / L2 two.
  end note
```

Per-platform signals and thresholds (the numeric source of truth
is each platform's pure-logic core; changes must update this
section and [perf-modes.md](perf-modes.md)):

| Platform | Pure-logic core | Thermal signal | Recovery hysteresis |
| --- | --- | --- | --- |
| iOS | `ios/HSPerformanceCore.h` (pure C) | `thermalState`: fair → at least Balanced, serious/critical → Energy (critical also purges decorative caches and skips snapshots); Low Power → at least Balanced, listened live | 20 s dwell per step (`HS_PERF_RECOVERY_DWELL_SECONDS`) |
| Android | `PerfPolicy.java` | `PowerManager` thermal status (API 29+): moderate → at least Balanced, severe+ → Energy, critical+ skips snapshots; power-saver broadcasts listened live; API 28 degrades to power-saver only | Stepwise recovery with signal re-check |
| Desktop/PWA | `desktop/perf-core.js` = `docs/pwa/perf-core.js` (byte-identical) | macOS thermal state (desktop) / battery + long-task proxies (PWA) plus whole-app CPU sampling: ≥180% (≥140% on battery) for 3 samples steps down one, ≥280% for 2 samples steps down two | CPU <90% and not hot for 4 samples and ≥60 s since last change, one step back |

The per-mode policy table (blur, animation, background
throttling, freezing, caches, raster threads) lives in
`perf-core.js` `POLICIES` and perf-modes.md §2. Hosts only sample
and execute; the governor itself is a pure state machine
(`governorStep(state, sample, now)`) that can be replay-tested
offline.

Honest boundary: on-device frame-rate/heat/battery baselines and
acceptance thresholds are in perf-modes.md §4; unmeasured items
claim no specific improvement numbers.

## 3. Cross-platform consistency contract

Consistency comes in three strengths, each with its own change
process:

### 3.1 Byte-identical

`api/` is the single source of truth; `tools/sync-stardock-api.py`
syncs it into every platform's load location, desktop tests assert
no drift, and `--check` verifies independently.

| Source | Copies |
| --- | --- |
| `api/stardock-api.js` | `desktop/`, `docs/pwa/`, `android/app/src/main/assets/`, `ios/www/` |
| `api/permission-core.js` | same |
| `api/backup-core.js` | same |
| `desktop/perf-core.js` | `docs/pwa/perf-core.js` (asserted by perf-test) |

Change flow: edit the source only → run the sync tool → run the
desktop tests. Editing a copy directly fails tests.

### 3.2 Semantic ports

Pure logic that must mean the same thing in different platform
languages, each with its own unit tests:

| Semantics | JS | iOS | Android |
| --- | --- | --- | --- |
| Permission model | `api/permission-core.js` | `HS*` helpers in `ios/main.m` | `PermissionCore.java` |
| Modes/thermal | `desktop/perf-core.js` | `ios/HSPerformanceCore.h` (pure C) | `PerfPolicy.java` |
| Package encryption (optional) | `desktop/crypto-package.js` | `ios/HSPackageCrypto.m` + `HSGCMCore.h` | `PackageCrypto.java` |
| LAN protocol | `desktop/lan.js` | `ios/HSLAN.m` | `LanProtocol.java` |

Note: mode encodings differ per platform (iOS 0 = Performance,
Android 0 = Energy, desktop/PWA use string enums). **Semantics
align, encodings do not** — cross-platform values must convert via
semantic names, never raw numbers.

### 3.3 Byte-level formats

- `.stardock` package format and the
  `provenance.packageSha256` content hash:
  [stardock-package.md](stardock-package.md). The hash is
  independent of ZIP metadata (entry order/timestamps/compression),
  so re-sharing with a new `sharedBy` keeps it stable.
- Optional encrypted packages:
  [package-encryption.md](package-encryption.md), with shared
  vectors in `docs/crypto-test-vectors.json`. Plain packages are
  unencrypted and unrestricted by default; encryption is only for
  the official catalog / author-chosen encrypted distribution,
  and the `.key` file is delivered separately from the package.
- LAN protocol vectors: `docs/lan-test-vectors.json`.
- ZIP uses only store (0) / deflate (8), both supported by every
  platform unpacker. The tools store already-compressed media
  (images/audio/video/archives/woff2, large files) uncompressed
  instead of wasting deflate on incompressible data; the content
  hash is unaffected.

### 3.4 Version and documentation lockstep

- `version.json` is the version source of truth; READMEs, the
  install page, and the AltStore source (`apps.json`) sync per
  release via `tools/sync-versions.py`, and
  `tools/check-doc-consistency.py` gates version/license wording
  drift in CI (this document and its Chinese counterpart are on
  its checklist).
- Change the spec and vectors first, then platform implementations
  and tests. Changing one platform without the spec is unfinished.

### 3.5 Change checklist

| You changed | Must also update |
| --- | --- |
| `api/*.js` | `tools/sync-stardock-api.py` + desktop tests |
| Permission semantics | permission-core + Java/ObjC ports + all tests + permission-audit.md |
| Mode/thermal thresholds | perf-core + HSPerformanceCore.h + PerfPolicy + perf-modes.md + §2 above |
| Package format/hash | stardock-package.md + tools + platform importers + vectors |
| LAN protocol | lan-protocol.md + vectors + platform implementations |
| Toolchain performance | `tools/bench-core` before/after comparison (§4) |

## 4. Toolchain

Everything in `tools/` is zero-dependency Python 3 (standard
library only) and decoupled from platform sources:

| Tool | Role |
| --- | --- |
| `pack-stardock` | Folder → `.stardock` (provenance, optional encryption) / `--check` |
| `unpack-stardock` | Unpack (decrypts with a key when given) |
| `stardock-cli` | AI creation loop: infer / manifest / check / pack / preview / share / import / fork |
| `stardock_pkg.py` | Shared encryption implementation (AES-256-GCM: cryptography / OpenSSL / pure-Python fallback) |
| `bench-core` | Toolchain benchmark: deterministic corpus, median of runs, peak RSS, JSON comparison |
| `sync-stardock-api.py` / `sync-versions.py` | Cross-platform copies and version lockstep |
| `check-doc-consistency.py` | Documentation/version/license CI gate |

Packing a plain package is streaming end to end; memory use is
decoupled from package size:

```mermaid
flowchart LR
  A["Scan folder<br/>symlink/cap checks"] --> B["Streaming content hash<br/>chunked reads"]
  B --> C["Streaming ZIP write<br/>deflate text / store media"]
  C --> D["Post-pack self-check<br/>single-pass CRC + hash"]
```

`--check` is likewise single-pass: entries are decompressed once,
in content-hash order, verifying CRC, counting actual
decompressed bytes, and feeding the hash — no whole-package memory
load, no double decompression. Encrypted-package verification
needs ciphertext bytes for framing/decryption and keeps the
in-memory path (still bounded by the total-size cap).

Performance changes are quantified with bench-core, never claimed
by feel:

```sh
python3 tools/bench-core -o before.json   # before (same machine/corpus)
# ... change ...
python3 tools/bench-core -o after.json    # after
python3 tools/bench-core --compare before.json after.json
```

Corpus fingerprints (SHA-256) are embedded in the result JSON and
mismatched fingerprints refuse comparison; any item whose median
regresses past the threshold (default 10%) exits 1, suitable as a
CI gate. Absolute numbers are machine-local; compare relative
deltas across machines. `--quick` is a small-corpus smoke tier.
Peak disk use is roughly 3× the corpus; on machines where `/tmp`
is a small tmpfs, point `--workdir` at a real disk.

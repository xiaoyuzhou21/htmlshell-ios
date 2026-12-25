# StarDock HTML/CSS/JS Compatibility

> Read-only audit against the repository source (iOS `ios/main.m`, WKWebView, iOS 15+; Android `android/app/src/main/java/com/mystar/htmlshell/`, system WebView / Chromium, Android 9 / API 28+). Verdicts: ✅ supported / ⚠️ partial / ❌ not supported / 🔍 needs on-device verification. 🔍 marks items the code alone cannot settle (engine version or OS policy), not items already tested.
>
> Ready to drop into the repo `docs/`. Chinese version: `兼容性清单.md`.

## 0. Read this first: the two platforms host local sites differently

This asymmetry explains most compatibility differences:

| | iOS | Android |
| --- | --- | --- |
| Local site origin | `app://p-<profile>/` via a `WKURLSchemeHandler` custom scheme (`LocalSchemeHandler`, ~L889; registered ~L2533) | `https://app.htmlshell.local/` via `shouldInterceptRequest` on a virtual HTTPS origin (`LocalSite.java` L19–25, `MainActivity.java` ~L589) |
| Secure context | ⚠️ A custom scheme is generally **not treated as a secure context** by WebKit (the injected script assumes the same, ~L2446). Design `window.isSecureContext` and secure-context APIs (native Clipboard, Service Workers, parts of Web Crypto) as "possibly false"; 🔍 verify on device | ✅ An `https://` origin is a secure context; localStorage / fetch / ES modules / getUserMedia are allowed accordingly |
| Injected script | ✅ Yes: `injectedScript` (~L2425), a `WKUserScript` at documentEnd in main + sub frames — viewport fallback, safe-area CSS variables, `navigator.share`, text `navigator.clipboard`, `window.print`, geolocation gating, blob/data download interception, fullscreen/video/theme reporting. Sensitive actions are main-frame only on the native side (~L5588) | ❌ **No page injection at all** (no `addJavascriptInterface`; only a storage-flush probe via `evaluateJavascript`, ~L524). None of the iOS polyfills exist on Android |
| Per-profile data isolation | iOS 17+: separate `WKWebsiteDataStore` per profile (~L2553). iOS 15–16: default store, isolation only via per-profile host/origin partitioning | Separate WebView data directory per profile via `setDataDirectorySuffix` (`ShellApp.java`); switching profiles restarts the process |
| Engine version | Ships with iOS; the floor is iOS 15's WebKit — **new syntax/CSS must target iOS 15**, not the user's current OS | System WebView updates via the app store, usually near-latest Chromium, but some devices/ROMs stay on old versions |

## 1. Language & runtime

| Feature | iOS | Android | Basis & fallback |
| --- | --- | --- | --- |
| ES modules (`<script type="module">`, relative imports) | ✅ | ✅ | `.js`/`.mjs` served as `text/javascript` on both (iOS MIME table ~L831; Android `LocalSite.mimeOf`). On iOS, module CORS-mode requests pass via the scheme handler's `Access-Control-Allow-Origin: *` (~L1150) |
| Import maps | ⚠️ iOS 16.4+ only; ❌ on 15–16.3 | ✅ (recent Chromium WebView; old WebView 🔍) | Pre-resolve bare specifiers to relative paths at build time, or ship a bundled fallback |
| Dynamic `import()`, top-level await | ⚠️ Top-level await needs iOS 15+ (the floor itself) | ✅ | — |
| Web Workers (classic) | ✅🔍 | ✅ | Local worker scripts load through each hosting channel; cross-origin workers stay same-origin restricted. Worker origin behaviour under the iOS custom scheme should be device-verified |
| Module Workers / SharedWorker | ⚠️ Module Workers need newer WebKit (not guaranteed at the iOS 15 floor); SharedWorker ❌ (not implemented in WebKit) | ⚠️ Module Workers ✅ (recent Chromium); SharedWorker usually ❌ in Android WebView 🔍 | Fall back to classic Workers + postMessage dispatch |
| WebAssembly | ✅ | ✅ | `.wasm` served as `application/wasm` on both; `instantiateStreaming` works |
| WASM threads / SharedArrayBuffer / cross-origin isolation | ⚠️ Settings toggle "cross-origin isolation (WASM threads)" (off by default, `kCrossOriginIsolation` ~L1714/L1735) adds COOP/COEP/CORP headers to local responses (~L1155); may block external resources. Whether `crossOriginIsolated` becomes true under a custom scheme 🔍 | ❌ No COOP/COEP headers, no toggle; `crossOriginIsolated` is false, SharedArrayBuffer unavailable | Threaded WASM: on iOS ask users to enable the toggle and verify on device; on Android there is currently no path — fall back to single-thread |
| Web Crypto (`crypto.subtle`) | ⚠️🔍 Secure context in doubt (see §0); `getRandomValues` ✅ | ✅ Secure context holds | Feature-detect on iOS; fall back to a JS implementation |
| `structuredClone` and other modern syntax | ⚠️ Judge against iOS 15 WebKit item by item | ✅ Mostly | Target roughly Safari 15 / Chrome 90 at build time, with polyfills |

## 2. Storage

| Feature | iOS | Android | Basis & fallback |
| --- | --- | --- | --- |
| localStorage | ✅ Persistent, per profile (separate dataStore on iOS 17+; origin partitioning on 15–16). Flush probe + form snapshot on exit/switch/background (~L2689) | ✅ `setDomStorageEnabled(true)` (~L569), per-profile data directory, cookie flush + probe on exit | Quota/eviction is engine-defined 🔍; use IndexedDB for large data and offer export/backup |
| sessionStorage | ✅ | ✅ | Per page session; `window.open` inheritance differs per platform (see §6) |
| IndexedDB | ✅ (explicitly named in the clear-site-data copy, ~L6511) | ✅ `setDatabaseEnabled(true)` (~L570) + DomStorage | No quota UI on either side; `navigator.storage.estimate/persist` behaviour 🔍 — don't assume persistence is granted |
| Cookies | ✅ Persistent store; cookie store touched on flush | ✅ `setAcceptCookie(true)` + third-party cookies allowed (~L584–585) | iOS has no explicit third-party cookie config; cross-site iframe cookies follow WebKit defaults (strict), 🔍 |
| Cache API (`caches`) | ⚠️🔍 Tied to Service Workers/secure context; likely unavailable for local sites | ⚠️ Secure context holds, but no SW interception channel (see §4); standalone Cache API 🔍 | Don't bet offline caching on the Cache API — local files are already on-device |
| OPFS | ⚠️🔍 Implemented in WebKit, unknown under a custom scheme | ⚠️🔍 Depends on WebView version | Feature-detect, fall back to IndexedDB |

## 3. Networking

| Feature | iOS | Android | Basis & fallback |
| --- | --- | --- | --- |
| `fetch` / XHR for local files (relative paths) | ✅ Scheme-handler hosting with Range, ETag/304, SPA route fallback (on by default), directory 301 | ✅ Intercepted hosting with Range and SPA fallback (extensionless paths serve the entry page) | Android has no ETag/conditional requests; `Cache-Control: no-cache` on everything |
| `fetch` to local files with POST/custom headers (fake APIs) | ⚠️ Only OPTIONS preflight is handled (returns `Access-Control-Allow-*`, ~L956); other methods ignore the body and return the file | ⚠️ Interception likewise ignores method and body, returns the file | There is no local server: POST `/api/x` returns the same-named file, a 404, or the SPA fallback. Mock in-page instead |
| Cross-origin requests to remote APIs (CORS) | ✅ Standard engine behaviour; the remote server's CORS headers decide. ATS allows arbitrary loads + local networking (`Info.plist`), http links allowed by default (setting can block, `kAllowHTTP`) | ✅ Mixed content fully allowed `MIXED_CONTENT_ALWAYS_ALLOW` (~L575), `usesCleartextTraffic=true`, plain http works | Both are more permissive than a browser, but CORS itself is not bypassed — no `Access-Control-Allow-Origin` from the server still fails |
| Local resources read by cross-origin pages | ✅ Local responses carry `Access-Control-Allow-Origin: *` | ❌ Local responses carry **no CORS headers** (`LocalSite.fileResponse` sends only Accept-Ranges/Cache-Control/Content-Length) | On Android, remote pages / cross-origin iframes fetching local files, and cross-origin font loads of local fonts, are CORS-blocked. See §8 |
| WebSocket (remote `wss://`) | ✅ Standard engine | ✅ Standard engine | Plain `ws://`: iOS ATS is permissive but engine mixed-content policy 🔍; Android cleartext allowed. WS has no CORS, but servers may whitelist the Origin header (iOS `app://p-…`, Android `https://app.htmlshell.local`) |
| WebSocket to local | ❌ No local WS server | ❌ Same | LAN dev-server sockets (e.g. Vite HMR) are remote addresses and work; a pure local bundle has no such capability |
| Server-Sent Events / EventSource | ✅ Remote | ✅ Remote | Local files: same caveat as fetch |
| HTTP basic auth / certificate challenges | ✅ Auth-challenge handling (~L5011), including self-signed acceptance and credential prompt | ⚠️ No `onReceivedHttpAuthRequest`/`onReceivedSslError`; defaults apply (self-signed certs likely fail outright) 🔍 | Self-signed HTTPS / Basic-Auth sites may blank on Android; see §8 |
| GBK and other non-UTF-8 pages | ✅ Charset sniffing: BOM > meta declaration > UTF-8 sniff > gb18030 fallback (~L855) | ❌ Text types forced to UTF-8 (`LocalSite.fileResponse`); GBK pages garble | Convert to UTF-8 before importing on Android; align hosting sniffing with iOS |

## 4. PWA: manifest & Service Workers

| Feature | iOS | Android | Basis & fallback |
| --- | --- | --- | --- |
| Fetching `<link rel="manifest">` | ✅ `.webmanifest` served as `application/manifest+json` (~L850) | ⚠️ `mimeOf` has no webmanifest entry → `application/octet-stream`; whether manifest parsing tolerates it 🔍 | Add the MIME type on Android (§8) |
| What the manifest actually does | ⚠️ Only `theme-color` is read by the injected script for status bar/background (~L2473); `display`, icons, shortcuts, share_target and install prompts do nothing — StarDock is already the container | ⚠️ Manifest essentially ignored (no injection reads theme-color) | Don't rely on the manifest for fullscreen/orientation/theme; see §6. Theme colour works on iOS only |
| Service Worker (local site) | ❌ A custom scheme doesn't meet SW registration requirements (http/https secure context) and there is no SW channel code; registrations only appear as a clear-data type (`WKWebsiteDataTypeServiceWorkerRegistrations`, ~L2202) | ❌ `ServiceWorkerController.setServiceWorkerClient` is never set, so SW script requests bypass `shouldInterceptRequest` and try to resolve `app.htmlshell.local` on the real network, failing | Don't register a SW in local bundles, or feature-detect + catch and fail silently. Offline comes free: the files are already local |
| Service Worker (remote https site) | ⚠️🔍 WKWebView support for remote-site SWs varies by iOS version; no special handling in code | ⚠️🔍 Android WebView supports SWs, but the interception channel isn't wired; remote-site SW behaviour unverified | Assume remote PWAs may run without a SW inside StarDock |
| Web Push / notification subscription | ❌ No push channel, no notification permission declaration | ❌ No `POST_NOTIFICATIONS` permission, no push channel | See Notifications in §6 |

## 5. Graphics & media

| Feature | iOS | Android | Basis & fallback |
| --- | --- | --- | --- |
| Canvas 2D | ✅ | ✅ | — |
| WebGL 1 / 2 | ✅ (WebGL2 since iOS 15) | ✅ Chromium WebView | Performance/memory ceilings are device-defined; `powerPreference` effects 🔍 |
| WebGPU | ❌ (generally unavailable in WKWebView) 🔍 by OS version | ⚠️🔍 Usually not enabled by default in Chromium WebView | Feature-detect, fall back to WebGL2 |
| Video formats | ✅ MP4/H.264, MOV, HEVC (where hardware supports), native HLS (`.m3u8` MIME hosted); ⚠️ WebM/VP9 limited and version-dependent, AV1 needs newer hardware; ❌ MKV container effectively unplayable (MIME hosted, engine can't decode) | ✅ MP4/H.264, WebM/VP8/VP9; ⚠️ HEVC/AV1 depend on device decoders; ❌ no native HLS (needs hls.js + MSE); MKV ❌ | Cross-platform safe: MP4/H.264 + AAC. Streaming needs "native HLS on iOS / hls.js on Android", or plain MP4 files with Range (both hostings support Range seeking) |
| Audio formats | ✅ MP3, AAC/M4A, WAV, FLAC; ❌ Ogg/Opus (MIME hosted, engine can't decode) | ✅ MP3, AAC/M4A, WAV, Ogg/Opus, FLAC | Cross-platform safe: MP3 or M4A |
| Autoplay (video/audio) | ✅ `mediaTypesRequiringUserActionForPlayback = None` + inline playback + PiP allowed (~L2534–2538); background-audio mode declared in `Info.plist`, audio session activated on video play | ✅ `setMediaPlaybackRequiresUserGesture(false)` (~L573); ⚠️ no foreground service, backgrounding likely pauses 🔍 | Gesture-free autoplay (including sound) on both. Still handle `play()` promise rejection |
| Web Audio (AudioContext) | ⚠️ Engine policy: context usually starts suspended, needs a user gesture `resume()`; silent-switch interaction 🔍 | ⚠️ Same gesture requirement (media autoplay allowance ≠ AudioContext allowance) | Resume on first tap; don't assume sound at load |
| MSE (MediaSource Extensions) | ⚠️🔍 MSE/ManagedMediaSource in iPhone WKWebView varies by iOS version (improved 17+); may be absent on older | ✅ Supported in Chromium WebView | Prefer native HLS on iOS; feature-detect MSE players there |
| `@font-face` local fonts | ✅ woff/woff2/ttf/otf MIME complete (~L845) | ✅ Same | Same-origin, no CORS issue |
| `@font-face` remote fonts | ✅ Subject to the server's CORS headers | ✅ Same | Remote fonts need CORS from the server; keep a system-font fallback chain for offline |
| Image formats | ✅ PNG/JPG/GIF/WebP/SVG/ICO/BMP/HEIC/HEIF/AVIF (MIME complete; decoding per OS) | ⚠️ PNG/JPG/GIF/WebP/SVG/ICO/AVIF have MIME; BMP/HEIC/HEIF/TIFF fall to octet-stream — `<img>` sniffing may still display them 🔍; HEIC decoding is device-dependent | Cross-platform safe: PNG/JPG/WebP. HEIC is only reliable on iOS |

## 6. Device & system APIs

| Feature | iOS | Android | Basis & fallback |
| --- | --- | --- | --- |
| Clipboard write `navigator.clipboard.writeText` | ✅ Polyfill when native is missing (~L2447) via the bridge; ⚠️ text only, no `ClipboardItem` images; main frame only; promise resolves immediately (no native ack, failures invisible) | ⚠️🔍 No polyfill; native writeText in a secure context may work in Chromium WebView (needs a gesture), unverified | Keep an `execCommand('copy')` fallback on both; add a bridge on Android (§8) |
| Clipboard read `readText` | ✅ Polyfill: native confirmation prompt first (~L5630), fills in only on consent; 15s timeout rejects; main frame only | ❌🔍 No polyfill; native read normally needs a permission-prompt channel (not implemented), likely denied | Design Android reading as unavailable; offer a manual paste field |
| File upload `<input type="file">` | ✅ WKWebView default picker (no open-panel override in code); `accept`/multiple per system picker; `capture` camera 🔍; photo-library usage strings in `Info.plist` | ⚠️ `onShowFileChooser` exists (~L689) but **ignores `accept` types and `capture`**: always `*/*`, multiple supported (`MODE_OPEN_MULTIPLE`), no direct camera | Android: validate file types in-page; photo-upload flows need "take photo first, then pick". See §8 |
| File download (http/https links, `download` attribute, attachment responses) | ✅ Full `WKDownload` chain (~L4870/L4936/L5433): saved to Documents/Downloads, share sheet presented; unshowable MIME types and `Content-Disposition: attachment` auto-convert to downloads | ⚠️ `DownloadListener` (~L766) hands only http/https to the system DownloadManager (public Downloads); **cookies/headers are not forwarded**, so authenticated downloads fail; local-site files (virtual https) get treated as real network downloads and fail 🔍 | Treat authenticated and local-file downloads as unavailable on Android |
| blob:/data: downloads (export image, generated files) | ✅ Injected interception of `a[download]` blob/data links (~L2496), ≤50MB saved via bridge + share sheet; ⚠️ main frame only, click-path only (JS `location.href = blob:` not intercepted) | ❌ `startDownload` rejects non-http/https with a toast (~L804) — **export features are dead on Android** | One of the biggest platform gaps; top fix in §8 |
| Geolocation `navigator.geolocation` | ✅ Injected gating through native `CLLocationManager` authorization (~L2481/L5357), then engine positioning; ⚠️ `watchPosition` always returns 0 so `clearWatch` is broken; sub-frame calls wait out a 12s timeout before proceeding; location usage string in `Info.plist` | ⚠️ Prompt + runtime permission (~L711), but **the callback invokes `invoke(origin, true)` before the runtime permission is granted**, and the permission result shares a request code with camera/mic with nobody receiving the location outcome — first use likely fails, retry after granting works; grant not retained (retain=false), asked every time | Always provide a failure fallback (manual pin). On Android, hint "retry once if the first attempt fails" |
| Camera/mic `getUserMedia` | ⚠️ Media-capture permission delegate with per-origin remembered choice (~L5325), camera/mic usage strings in `Info.plist`; but whether the engine allows getUserMedia for a local site on a custom scheme 🔍 (remote https sites ✅) | ✅ `onPermissionRequest` maps to runtime permissions (~L728), CAMERA/RECORD_AUDIO in the manifest, local https origin is a secure context | Camera in a local iOS bundle (QR scanning etc.) must be device-verified first; otherwise fall back to photo upload |
| Motion/orientation sensors (DeviceOrientation/Motion) | ✅ Permission delegate (~L5344) + `NSMotionUsageDescription`; pages still call `requestPermission()` per iOS convention | ⚠️🔍 No special handling; Chromium WebView defaults, sensor permission varies by version | Feature-detect and gate behind a permission button |
| Notifications `Notification` | ❌ Not provided by WKWebView; no bridge, no permission declaration | ❌ Not provided by WebView; no `POST_NOTIFICATIONS` in the manifest, no bridge | Unavailable on both; fall back to in-page reminders. A bridge needs native notifications + permissions (§8) |
| Vibration `navigator.vibrate` | ❌ Not implemented in WebKit, no bridge | ❌ No `VIBRATE` permission in the manifest; calls have no effect | Unavailable on both; don't build game/feedback UX on it |
| Screen orientation `screen.orientation.lock` | ❌🔍 Generally unsupported in WKWebView; StarDock settings offer a native orientation lock (free/portrait/landscape, ~L1707/L1778) for users | ⚠️🔍 No `setRequestedOrientation` handling; the Activity declares `configChanges` and handles rotation itself; whether page lock works in fullscreen is unverified | Landscape games: point users at system/StarDock orientation settings; always catch the lock promise rejection |
| Fullscreen `requestFullscreen` (element) | ⚠️ Private `elementFullscreenEnabled` preference enabled (~L2545); injection reports fullscreenchange and hides the dock; video fullscreen detected natively | ⚠️ `onShowCustomView/onHideCustomView` implemented (~L746), mainly for video fullscreen; element fullscreen via the same channel 🔍; no immersive system-bar hiding, status/nav bars may remain | Provide a CSS-fill fallback on both; Android fullscreen is less immersive than iOS |
| `navigator.share` | ✅ Polyfill when native is missing (~L2440), system share sheet; ⚠️ title/text/url only, file sharing (`files`) ignored; main frame only; promise resolves immediately, cancellation invisible | ❌🔍 No polyfill; native Web Share usually unavailable in WebView | Android share buttons: fall back to copy-link |
| `window.print` | ✅ Bridged to system printing (~L2459/L5621) | ❌ Unhandled, likely a no-op 🔍 | Android print flows: fall back to generated PDF/image (subject to download limits above) |
| `window.open` / `target="_blank"` | ✅ Modal popup preserving opener (~L5095), closable back to the main page | ⚠️ `setSupportMultipleWindows(false)` (~L582) and no `onCreateWindow`: new windows likely load in the current view or get swallowed 🔍; `window.opener` messaging unreliable | Design payment/login popup flows as same-page redirects on Android |
| alert/confirm/prompt | ✅ Native dialogs (~L5170) | ✅ Native dialogs (~L650) | — |
| External app links (tel:/sms:/custom schemes) | ✅ Intercepted with confirmation showing the full target (~L4895) | ✅ `promptExternal` confirmation, then Intent (~L813) | — |
| Wake Lock | ⚠️🔍 Engine support varies by iOS version; StarDock has a native keep-awake setting (`kKeepAwake`) as a substitute | ❌🔍 Unhandled; usually unavailable in WebView | Long-reading/display pages: point users at StarDock's keep-awake setting |
| Bluetooth/USB/Serial/NFC, WebAuthn, Payment Request | ❌ Not provided by WKWebView (WebAuthn only under specific conditions 🔍); Bluetooth/NFC via StarDock API (NFC needs the signing entitlement) | ❌ Not provided by WebView; Bluetooth/NFC via StarDock API | Use `window.StarDock` for hardware (see capability-api.md); web-standard entry points are unavailable |

## 7. CSS

| Feature | iOS | Android | Notes |
| --- | --- | --- | --- |
| `backdrop-filter` | ⚠️ Needs the `-webkit-backdrop-filter` prefix (newer WebKit gradually drops it); unprefixed-only fails on older iOS | ✅ Unprefixed (Chromium) | Write both. Mind the GPU cost of large frosted areas |
| Safe area `env(safe-area-inset-*)` | ✅ Injection provides `--shell-safe-*` variables (~L2436), native env also works; viewport fallback includes `viewport-fit=cover` | ⚠️ No injection, no viewport fallback; with a page-supplied viewport meta, Chromium behaviour applies; `env()` safe-area in WebView 🔍 | Android pages must ship their own `<meta name="viewport">`; keep padding fallbacks for notch/cutout on both |
| Modern layout (flex/grid/gap, `:has()`, container queries, nesting, dvh/svh, color-mix, oklch) | ⚠️ iOS 15 floor: grid/flex ✅; dvh 15.4+; container queries 16+; `:has()` 16.4+; nesting 17.2+; color-mix/oklch ~16.2+ | ✅ Recent Chromium has nearly all; old WebView item-by-item 🔍 | Layer with `@supports`; don't build critical layout solely on `:has()`/container queries |
| Scroll snap, overscroll, sticky | ✅ | ✅ | iOS rubber-banding and dock edge gestures are isolated (back/forward edge swipes disabled, ~L2585) |
| Dark mode `prefers-color-scheme` | ✅ Follows system | ✅ Follows system (WebView dark strategy default) 🔍 | StarDock chrome has light/dark; pages adapt via the media query |
| Reduced motion `prefers-reduced-motion` | ✅ | ✅ | — |
| Desktop UA / desktop layout | ⚠️ Settings toggle "desktop site": desktop content mode + desktop Safari UA (~L2540/L2596) | ❌ No desktop-UA toggle; default WebView UA | UA-sniffing sites get the mobile layout on Android, period |

## 8. Suggested fixes (for the optimization line / coordinator to approve)

### 8.1 Small and safe (injected polyfills / hosting headers, low risk)

1. **Android local-response headers & MIME** (`LocalSite.java`): add `Access-Control-Allow-Origin: *`; add MIME entries `webmanifest→application/manifest+json`, `aac→audio/aac`, `opus→audio/opus`, `mkv→video/x-matroska`, `glb/gltf`, `bmp/heic/heif/tiff`, `xhtml/md/csv` to match the iOS table. Purely additive.
2. **Android injected script parity, phase 1 (pure JS)**: viewport fallback, safe-area variables, theme-colour reporting. Share/clipboard/print/blob-download need a native bridge (§8.2). Injection point: `onPageFinished`, or `WebViewCompat.addDocumentStartJavaScript` (needs the androidx.webkit dependency — evaluate how to bring it in under the current no-Gradle build).
3. **Shared feature-guard snippet** (injectable, or documented for page authors) so legacy pages degrade silently instead of throwing on missing SW/Notification/vibrate:

```js
// StarDock feature guards — safe no-ops where the shell has no channel.
(function () {
  try {
    if ('serviceWorker' in navigator) {
      var register = navigator.serviceWorker.register.bind(navigator.serviceWorker);
      navigator.serviceWorker.register = function () {
        return register.apply(null, arguments).catch(function () {
          return undefined; // local site: files are already on-device
        });
      };
    }
  } catch (e) {}
  try {
    if (!('Notification' in window)) {
      window.Notification = { permission: 'denied',
        requestPermission: function () { return Promise.resolve('denied'); } };
    }
  } catch (e) {}
  try {
    if (navigator.vibrate) {
      var vibrate = navigator.vibrate.bind(navigator);
      navigator.vibrate = function (p) { try { return vibrate(p); } catch (e) { return false; } };
    }
  } catch (e) {}
})();
```

4. **iOS `watchPosition` real IDs**: the injected script always returns 0 (~L2491), breaking `clearWatch`. Return a placeholder ID, map it to the real ID once the gate passes, forward `clearWatch`. Injection-only change.
5. **iOS clipboard-write acknowledgement**: the promise currently resolves immediately. Resolve/reject on the native reply (same pending pattern as readText) so pages can detect failure.

### 8.2 Native changes (by value)

1. **Android blob/data/local-file downloads** (highest value, §6): an `addJavascriptInterface` bridge + injected `a[download]` interception (reuse the iOS logic, ≤50MB base64 or write-then-share); local-file downloads read straight from the www directory into public Downloads. Sketch:

```java
// MainActivity.buildWebView() — sketch only, needs origin checks like iOS main-frame rule
w.addJavascriptInterface(new Object() {
    @android.webkit.JavascriptInterface
    public void saveBase64(String name, String mime, String base64) {
        // decode, write to MediaStore Downloads, toast; cap size; sanitize name
    }
}, "shellBridge");
```

2. **Android file chooser `accept`/`capture`**: `params.getAcceptTypes()` → `EXTRA_MIME_TYPES`; camera Intent when `params.isCaptureEnabled()`. A few dozen lines.
3. **Android geolocation permission ordering**: request the runtime permission first, `callback.invoke` only after the result, with a request code separate from camera/mic.
4. **Android `onReceivedSslError`/`onReceivedHttpAuthRequest`**: parity with iOS (self-signed certs need user confirmation, never silent acceptance).
5. **Notification/vibration bridges**: iOS `UNUserNotificationCenter`, Android `POST_NOTIFICATIONS`/`VIBRATE` + notification channel, injected `Notification`/`navigator.vibrate` polyfills. Permission copy and review posture need a coordinator decision.
6. **Service Worker channel**: Android `ServiceWorkerController.setServiceWorkerClient` routing SW requests to `LocalSite.serve`; iOS local SWs are fundamentally blocked by the custom scheme — supporting them means evaluating a local HTTP server (large change, origin migration + data migration). Suggest Android-only first, documented as asymmetric.
7. **Android desktop-UA toggle, immersive fullscreen (hide system bars), `window.open` popups**: iOS-parity items, lower priority than the above.

### 8.3 On-device verification checklist (all 🔍 items)

- iOS: actual `window.isSecureContext`; local-site getUserMedia, crypto.subtle, OPFS, Cache API, Module Workers, WASM threads (`crossOriginIsolated` with the toggle on); remote https-site SWs; `capture` uploads; WebM/VP9 and MSE playback.
- Android: native clipboard writeText/readText; actual `window.open` behaviour; element fullscreen and `screen.orientation.lock`; background audio; how local-file downloads fail through DownloadManager; self-signed HTTPS/Basic Auth; import maps/SharedWorker on old-WebView devices; `env(safe-area-inset-*)`.

## 9. One-paragraph version for page authors

Safe on both platforms: whole-site relative paths, ES modules (pre-bundle bare imports), localStorage/IndexedDB, fetch to remote APIs (with server CORS), Canvas/WebGL2, MP4 (H.264+AAC)/MP3, local woff2 fonts, flex/grid with `@supports`-layered modern CSS. Use with care / always degrade: Service Workers, notifications, vibration, WebGPU, SharedArrayBuffer, Ogg/Opus and WebM (iOS), HLS (Android), blob exports and clipboard reads (Android), camera in local bundles (verify on iOS first), `window.open` popup flows (Android).

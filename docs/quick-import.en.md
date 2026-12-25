# Quick import & connection methods

> Every way to get HTML / whole-site ZIP / `.stardock` packages into
> StarDock for on-device acceptance, and to connect devices for LAN
> multiplayer. 中文：[quick-import.md](quick-import.md) ·
> Package spec: [stardock-package.en.md](stardock-package.en.md) ·
> LAN protocol: [lan-protocol.en.md](lan-protocol.en.md) ·
> Mobile AI skill: [../skills/stardock-mobile/SKILL.md](../skills/stardock-mobile/SKILL.md)

## Zero-configuration principles

1. **Tap beats typing, share beats file-picking, auto-discovery beats
   typing addresses.** Methods are ordered by fewest user actions;
   recommend the first one by default.
2. **On failure, automatically recommend the next method** — one
   actionable step at a time, never bounce the choice back to the user
   (decision trees at the end). Today this principle is executed by
   this doc and the AI skill; an in-app auto-recommendation UI is not
   shipped yet.
3. **Nothing preinstalled, no account, no cloud server**: import and
   LAN play happen on-device / on the local network. Unshipped
   capabilities are marked 🚧, workarounds ⚠️ — never passed off as
   supported features.

Legend: ✅ shipped · ⚠️ workaround (OS capabilities, not a StarDock
feature) · 🚧 not shipped / reserved (do not rely on it).

## One-tap import (getting a file into StarDock)

### 1. Share sheet / Open with ✅

The smoothest path: open the file in a chat app, mail, browser
downloads or the Files app → Share, or long-press → "Open in
StarDock". StarDock imports and opens it; `.stardock` packages first
show icon/name/version/permissions for confirmation.

- **New profile by default (iOS 3.14.1 / Android 1.12.1+)**: files
  arriving from outside — share sheet, open-with, deep links — import
  into a **new profile** with the name prefilled and never overwrite
  the current profile unless you switch the target in the import
  confirmation. In-app import (next method) goes into the current
  profile.
- **WeChat import**: in WeChat, open the file → top-right `…` (or
  long-press) → "Open with another app" → StarDock. WeChat forwards
  often drop the extension or add temp suffixes (`file.html.1`,
  `mmexport` timestamp names, no extension); StarDock sniffs the
  content to recognise HTML / ZIP / `.stardock`, no manual renaming
  needed. Unrecognisable files fail with a clear error and leave the
  existing site untouched — check the original is a single `.html`
  page or re-send it as `.zip` / `.stardock`.
- **iOS**: document types registered for `.html`, `.zip`, folders and
  `.stardock`, so StarDock appears in share/open-with menus.
- **Android**: VIEW/SEND intents registered for `.html` / `.zip` /
  `.stardock`, including WeChat's `text/plain` and
  `application/x-zip` labels as fallbacks.

### 2. In-app import ✅

Open StarDock → Import: single `.html`/`.htm`, whole-site `.zip`,
`.stardock` package, folder (iOS), URL, clipboard, or paste code.
`index.html` is found automatically, Chinese (GBK) filenames and
relative-path sites work, and a failed import never breaks the
existing site (staging + rollback).

- Fresh single-file app from an AI: copy the code → "Paste code"
  import is usually fastest.
- Whole sites / packages with icon & permissions: pick the
  `.zip` / `.stardock` file.

### 3. URL import ✅

If the file has a direct link (`.html` or `.zip`), copy it and paste
it into StarDock's URL import. The link must download the file
itself, not a file-hosting landing page.

### 4. QR code ✅ in-app scanning / ⚠️ system-camera workaround

In-app QR scanning is shipped: scan the host QR to join a LAN room
(`stardock://join?…&s=`, verified encryption) or the desktop QR to
import (`stardock://import?url=`, one-time link). Workaround without
a QR code: encode the file's **direct download URL** as a QR code,
scan it with the **system camera**, download the file, then share it
into StarDock.

### 5. Deep link `stardock://` ✅ shipped (iOS 3.8 / Android 1.6.1 / Desktop 1.1)

All three platforms register the `stardock://` URL scheme (iOS URL
Types, Android intent-filter, desktop protocol registration), so
tapping a link or scanning a QR code opens StarDock. Implemented forms:

```
stardock://import?url=<URL-encoded http(s) direct link>&name=<name>  # confirm, then download & import .html/.zip/.stardock
stardock://import?text=<URL-encoded HTML code>&name=<name>            # confirm, then import code (html= equivalent)
stardock://join?host=<IP>&port=<port>&code=<4-digit code>&room=<room>&s=<QR secret>  # join a LAN room (s optional; QR = verified encryption)
stardock://skill/<id>                                                 # open that Skill Center entry
stardock://open?profile=<profile id>                                  # open that profile directly (home-screen shortcut, iOS 3.13 / Android 1.11)
```

Safety (implemented): import deep links always show a confirmation
with the source, permission confirmation cannot be bypassed, nothing
installs silently; `url=` accepts http/https direct links only and
never reads local file paths; pairing codes / QR secrets stay out of
logs. The share landing page (`docs/share/`) "Open in StarDock"
button uses the `import?url=` form; see [share-card.md](share-card.md).

### 6. Home-screen shortcut to a profile ✅ shipped (iOS 3.13 / Android 1.11)

Put an icon on the home screen that opens straight into one
profile's HTML (cold-start direct, data isolation kept), via the
`stardock://open?profile=<profile id>` deep link:

- **Android**: profile menu → "Add to home screen" pins a shortcut
  (package icon + profile name); launchers without pin support fall
  back to a dynamic shortcut you drag out from the StarDock icon.
  Deleting the profile disables its icon with an explanation.
- **iOS**: iOS does not let apps place home-screen icons. Long-press
  a profile → "Add to home screen", copy the direct link, create an
  "Open URLs" shortcut in the Shortcuts app, paste the link, then
  add it to the home screen with a name and icon. StarDock has no
  Swift/App Intents build chain yet; official actions come later.

If the profile was deleted, tapping the icon says the shortcut is
dead instead of silently landing somewhere else.

### 7. USB file fallback ⚠️

Last resort with no network and no working share channel: connect
the phone to a computer over USB, copy the file into Files/Downloads
(Finder file sharing on iOS, MTP file transfer on Android), then
import it in-app. Pure OS capability, independent of StarDock version.

## Connection methods (LAN multiplayer, experimental)

LAN multiplayer is **experimental**: same local network, LAN v2 tiered encryption (QR verified / manual-code unverified / old-peer labelled plaintext)
transport, no cloud server — trusted home Wi-Fi only, no sensitive
data. Hosting/joining happens in the native UI; pages exchange
messages via `window.StarDockLAN` (see
[lan-protocol.en.md](lan-protocol.en.md), sample
[../examples/lan-party.html](../examples/lan-party.html)).

### 1. mDNS auto-discovery + pairing code ✅ (default, zero-config)

On the same Wi-Fi, the host creates a room and the app shows a
**4-digit pairing code**; joiners open LAN multiplayer, see the room
via mDNS (`_stardock._tcp`, Bonjour/NSD), tap it and enter the code.
The code only proves physical presence and is never broadcast; the
room dissolves when the host leaves and a new code is generated next
time. iOS / Android / desktop interoperate.

### 2. QR-code join 🚧 not shipped (reserved for v2)

Encoding room id + pairing code in a QR code to replace typing is
reserved for protocol v2 and not in the current build. Type the
4-digit code for now, or use the QR workaround above to move files.

### 3. Manual IP:port + pairing code ✅ Android/desktop · 🚧 iOS

When discovery fails (AP isolation, guest network, blocked multicast,
emulators), the host screen shows a manual join address; joiners
enter the host `IP:port` plus the 4-digit code — same handshake.
**Shipped on Android and desktop; manual IP is not shipped on iOS**
— on iOS, work through the network checks in the decision tree below.

### 4. Hotspot direct ⚠️ workaround

No usable router: one phone hosts a personal hotspot, the other
joins it, and both are on one local network — then host/join via
methods 1/3. Some hotspots block multicast discovery (room not
found); fall back to manual IP (Android/desktop). Same tiered-encryption labelling
boundary: only give the pairing code to people present.

### 5. USB fallback ⚠️ (files only, not a LAN channel)

USB cannot replace the LAN channel; it gets the same HTML /
`.stardock` file onto every device for in-app import (method 7
above), then you connect via methods 1/3/4. Every device must import
the same app, same version, or multiplayer state will not line up.

## On failure, recommend the next method (decision trees)

Import failures degrade in order, one action per step:

```
Share / open-with does not offer StarDock, or opening fails
  → in-app file import
  → single-file .html import / paste code (verify the content itself)
  → URL import (a link that reaches the file directly)
  → USB-copy the file to the phone, then in-app import
Still failing → report via repo Issues with device/OS/StarDock
version/file layout
```

LAN connection failures, in order:

```
Room not found
  → same Wi-Fi name? VPN off, no guest network; host stays on the
    room screen (backgrounding unregisters the announcement);
    on iOS check the Local Network permission
  → manual IP:port + pairing code (Android/desktop)
  → hotspot direct, then retry discovery / manual IP
  → still stuck: accept content single-player first, retry LAN on
    another network (AP isolation needs a router setting change)
Wrong pairing code → re-read the code currently on the host screen;
repeated failures cool down / refresh — do not hammer retries
```

## Safety notes

- `.stardock` permission confirmation cannot be bypassed by any entry
  point (deep link, QR, share); undeclared permissions are denied by
  default. Check the permission list before confirming unknown packages.
- LAN v2 encryption is tiered (old peers plaintext): do not play with sensitive content on
  public Wi-Fi, and only share pairing codes with people present.
- Get StarDock itself only from official Releases / the install page;
  never send anyone your certificate, passwords or verification codes.

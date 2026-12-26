# StarDock Desktop User Guide

> [简体中文（默认）](desktop-guide.zh-CN.md) · **English**
>
> ⚠️ **The desktop builds are unsigned** (both the macOS DMG and the
> Windows EXE): this project holds no Apple Developer ID and no Windows
> code-signing certificate, so your OS will warn on first launch
> ("developer cannot be verified" / "Windows protected your PC").
> That is normal for unsigned software and does not by itself mean the
> file is malicious — but only download from the official
> [Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases)
> page, and follow the steps below before letting it through. Never
> wave through a file from an unknown source this way.

<!-- Integration TODO: once desktop/ lands, verify the actual app name
     (.app / .exe), minimum OS versions, and the phone-preview device
     list / entry point, then remove this comment. -->

> Current release anchor: `v3.24.3` (desktop 1.16.3); `version.json`
> at the repo root is the version source of truth. StarDock is
> source-available (not OSI open source) under a noncommercial
> license: personal use free, commercial use needs the author's
> written authorization. Public upload/review is closed; curated
> listing is official-channel only. Normal package import/sharing
> is unrestricted.

## Download

Get the latest desktop build from
[Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases):

| Platform | File | Notes |
| --- | --- | --- |
| macOS | `StarDock-<version>-mac.dmg` (exact name per the Release page) | Unsigned, not notarized; see first-launch steps below |
| Windows | `StarDock-<version>-win-setup.exe` (NSIS installer) | Unsigned; see SmartScreen steps below |
| Windows | `StarDock-<version>-win-portable.exe` (portable, no install) | Unsigned; runs directly, still goes through SmartScreen |
| Linux | `StarDock-<version>-linux-x86_64.AppImage` | **Experimental dev edition, not verified on real hardware**; no install, see below |
| Linux | `StarDock-<version>-linux-amd64.deb` | **Experimental dev edition, not verified on real hardware**; Debian/Ubuntu family, see below |

Download only from that official repository's Releases page — not from
file-sharing links, chat attachments, email, or third-party download
sites. Unsigned software cannot prove its origin by signature, so the
download source is your only basis for trust. If the Release lists a
SHA-256 checksum, verify your download matches before opening it.

## macOS: opening the unsigned app

1. Open the downloaded `.dmg`, drag StarDock into **Applications**,
   then eject the disk image. Do not run it from inside the DMG.
2. Double-click StarDock in Applications. macOS blocks it, saying the
   developer cannot be verified / Apple could not check it for
   malicious software. Click **Done** — **not** "Move to Trash".
3. Open **System Settings → Privacy & Security**, scroll down to the
   **Security** section, and click **Open Anyway** next to the note
   about StarDock being blocked. (That button appears only after a
   blocked launch attempt and disappears after about an hour; if you
   don't see it, repeat step 2 first.)
4. Authenticate with your login password or Touch ID, then confirm
   **Open Anyway** in the dialog. After that, it launches with a
   normal double-click.

> **About right-click → Open**: on macOS 14 Sonoma and earlier you can
> Control-click (or right-click) the app → **Open** → **Open** again
> to confirm. **macOS 15 Sequoia and later removed that shortcut** —
> right-click → Open is blocked just like a double-click, and the
> Privacy & Security route above is the way.

### "The app is damaged and can't be opened" (the `xattr` command — use with care)

Occasionally macOS claims the app "is damaged" and offers no
**Open Anyway** button. Usually the file is not actually damaged;
the quarantine flag macOS puts on downloads is responsible. In order:

1. Re-download once to rule out an incomplete download, and compare
   the checksum if the Release provides one.
2. Only after confirming the file came from the official Releases
   page, clear the quarantine flag from **this one app** in Terminal
   (adjust the path to the actual app name on your machine):

   ```bash
   xattr -dr com.apple.quarantine "/Applications/StarDock.app"
   ```

   Then double-click the app again (on macOS 15+ you may still need
   the **Open Anyway** step above).

**Risk**: this bypasses Gatekeeper's first-launch check for that one
app. It affects only the app you name, not the rest of your system,
but that app will no longer pass through the "is this source
trusted?" gate. So: use it only for files from the official source
that you are sure about, never for software of unknown origin, and
never run the `sudo spctl --master-disable` style commands floating
around the internet to switch Gatekeeper off globally — that strips
the protection from the whole machine, and this project will never
ask you to do it.

## Windows: getting past SmartScreen

1. Double-click the downloaded `.exe` (installer or portable). If the
   blue **"Windows protected your PC"** window appears ("Microsoft
   Defender SmartScreen prevented an unrecognized app from
   starting"), pause and confirm this is the file you just downloaded
   from the official Releases page.
2. Click **More info**.
3. Check what it shows: the app name should match the file you
   downloaded; **"Unknown publisher"** is the expected result for an
   unsigned build (an unfamiliar company name, by contrast, is a
   reason to stop and re-check the source).
4. Click **Run anyway**. The installer (or the portable app itself)
   starts; follow the prompts to finish.

Notes: SmartScreen judges by signature and download reputation, and
an unsigned new version starts from zero every time, so **each new
release may warn again on first run** — just repeat the steps. Some
Windows 11 machines run the stricter **Smart App Control**, which can
block the app with no **Run anyway** button at all, and
work/school-managed PCs may forbid unsigned software by policy. In
either case, talk to whoever manages the device rather than turning
off system security features to install one app.

## Linux: dev edition (experimental, unverified on real hardware)

> ⚠️ The Linux build is an **experimental developer edition**: built by
> CI (ubuntu runner) and **not yet verified on a real Linux desktop**.
> It is developer-focused — HTML preview/debug, the MCP/CLI toolchain,
> and push-to-phone iteration — not a daily-driver build polished to
> the same level as Mac/Windows. It shares the desktop version number;
> `<version>` in file names follows the official Release page, and
> until a release ships Linux packages this section is an advance
> entry point only. Developer feedback via Issues (distro / desktop
> environment / error output) is welcome.

Install (pick one; both x86_64):

```bash
# AppImage (no install; needs FUSE, some distros need libfuse2 first)
chmod +x StarDock-<version>-linux-x86_64.AppImage
./StarDock-<version>-linux-x86_64.AppImage

# deb (Debian/Ubuntu family; apt resolves dependencies)
sudo apt install ./StarDock-<version>-linux-amd64.deb
```

Developer workflow (the point of the Linux edition):

- **Preview/debug**: run local `.html` / `.zip` / folders directly,
  auto-refresh on file changes, isolated multi-profile storage,
  phone-interface simulation, console and DevTools (F12).
- **MCP / CLI toolchain**: `tools/stardock-mcp` (MCP server for AI
  coding assistants: check/pack/preview/share) and
  `tools/stardock-cli` run natively on Linux; see [mcp.md](mcp.md).
- **Push to phone**: on the same Wi-Fi, DevPush sends packages to
  StarDock on your phone for confirmation; see the LAN section below.
- **From source**: `cd desktop && npm ci && npm start`;
  package it yourself with `npm run dist:linux`.

Known trade-offs and unverified areas (stated honestly):

- Launch-at-login is not set on Linux (the background-sync autostart
  toggle has no effect there, and the UI reflects that).
- The tray icon depends on the desktop environment (some GNOME setups
  need a tray extension); background residency without a tray is
  unverified.
- Encrypted-package keys use the system keyring (libsecret / kwallet);
  with no keyring or only a plaintext backend, the app refuses to
  store keys rather than writing them in plaintext.
- x86_64 only; arm64, native Wayland sessions, and AppImage sandbox
  compatibility across distros are unverified. If the AppImage fails
  to start over sandboxing, report your distro and error via Issues
  instead of living with `--no-sandbox` (it disables the renderer
  sandbox).
- `.stardock` / `.html` file associations and the `stardock://`
  protocol are registered by the deb package; the portable AppImage
  does not register system associations.

## Features

The desktop edition follows the same idea as the phone apps: StarDock
starts empty, ships with no bundled web pages, and runs your HTML
after you import it inside the app.

- **Import and run**: a single `.html` / `.htm`, or a whole site as
  `.zip` (css / js / images included). `index.html` is found
  automatically; relative paths, localStorage, cookies, fetch, and
  media playback run as-is.
- **Multiple profiles**: create / switch / rename / delete profiles
  inside one app; each profile's files and web data are fully
  isolated from the others.
- **Phone-interface preview**: preview your pages at phone size on
  the desktop for development — switch common phone sizes and
  portrait/landscape, and check safe-area (Dynamic Island / notch /
  punch-hole) avoidance and layout before verifying on a real phone.
  The exact device list and entry point are whatever the app shows.
  A preview is only a preview: performance, real-browser differences,
  and touch feel still need on-device testing.
- **LAN multiplayer (experimental)**: interoperates with the phone
  apps; see the next section.
- **Send to phone (experimental)**: push/QR-import a desktop project
  to the phone with hot-sync refresh; see
  [dev-to-phone.en.md](dev-to-phone.en.md).
- **Performance modes + smart thermal throttling**: Settings offers
  Performance / Balanced (default) / Energy saver plus the thermal
  toggle; see "Performance and thermals" below.
- **Full backup/restore**: export from the profile menu, restore from
  the home screen; migrates across iOS/Android/desktop/PWA. See
  "Full backup" below.
- **StarDock API v2**: imported pages call host capabilities via
  `window.StarDock` (notifications/files/widget mini-window/
  background sync, …); see [capability-api.md](capability-api.md).
- **Skill Center**: in Settings, copy the desktop/mobile Skill
  install instruction for an AI assistant, or import a
  `.stardock-skill` file to view (never installs silently, never runs
  package code). MCP setup: [mcp.md](mcp.md).
- **Command palette**: Cmd+K / Ctrl+K searches profiles or runs an
  action (import / send / package / handoff…); arrow keys + Enter,
  Esc closes; unavailable actions are greyed out with a reason.
- **Recent project re-push**: the Recent project strip re-pushes to
  your phone, reopens, or packages & shares in one click.
- **Unified handoff**: copy an agent handoff instruction, export a
  state handoff package (JSON), or import one from phone / PWA /
  CLI / MCP / another agent to continue; handoff packages carry
  name-level state only — no file paths, network addresses, stored
  data or credentials. Dragging a `.stardock-handoff` file works too.
- **Bilingual UI**: Simplified Chinese by default + English, following
  the system language, falling back to Chinese for other languages.

The kernel is the v3.19 modular five pipelines (render / storage /
network / permission / toolchain); see
[architecture.en.md](architecture.en.md). For troubleshooting:
display → render, data mix-ups → storage, LAN/push → network,
denied capabilities → permission, pack/check → toolchain.

## LAN multiplayer (experimental)

The desktop edition can host or join rooms with the iPhone / Android
apps on the same local network, speaking
[LAN protocol v1](lan-protocol.en.md): synced state across devices
and a message channel for multiplayer mini-games, exposed to pages
as the `window.StarDockLAN` API.

> ⚠️ **Experimental, LAN v2 tiered encryption** (QR verified /
> manual-code unverified / old peers labelled plaintext; the host can
> require encryption only). Use it only on a home/personal Wi-Fi you
> trust, and **never send sensitive data over public Wi-Fi** (cafés,
> hotels, airports). No cloud server is involved; when the host
> leaves, the room ends. DevPush ("send to phone") is a separate
> channel and is still LAN plaintext (DevPush) — trusted Wi-Fi only.

Steps (desktop hosts, phone joins — the reverse works too):

1. **Same Wi-Fi**: put the computer and the phone on the same router
   network (same Wi-Fi name; not one on the guest network and the
   other on the main one, and turn VPNs off — a VPN takes the device
   "off" this LAN).
2. In the desktop app, open the LAN entry → **Create room**. The
   screen shows the room name and a **4-digit pairing code**; keep
   that screen open.
3. In the phone app, open the LAN entry → tap the computer's room in
   the list → enter the 4-digit code shown on the computer. The code
   only proves "you can see the host's screen" — don't send it to
   anyone who isn't there.
4. Once joined, both sides see each other in the member list; open a
   LAN-aware page (e.g. the bundled `lan-party.html` example) to
   sync or play.
5. When the host closes the room or quits the app, the room ends and
   other members get a disconnect notice. A new room gets a new code.

The first time you host, the OS may ask about the firewall (see FAQ):
allow it, and only on private/home networks, not public ones.


## Performance and thermals

Settings → Performance mode (since v3.18): **Performance** (full
speed, background panes unthrottled) / **Balanced** (default,
recommended; keeps the glass look, drops the priciest layers) /
**Energy saver** (idle background panes auto-suspend after ~5
minutes, shell animation/blur off, lower running limits; a pane
hosting a LAN room is never auto-frozen).

Smart thermal throttling is on by default: under sustained load or
high system temperature it steps down one or two modes to stay cool,
then recovers gradually with hysteresis. It **never goes above your
chosen mode** and never rewrites your choice; turning it off returns
to your mode immediately. Settings shows the currently active mode.
Kernel switches such as GPU rasterization are injected at launch per
mode — restart to apply them fully; everything else applies
immediately. The shell never throttles the imported page itself;
modes govern shell overhead only. See [perf-modes.md](perf-modes.md).

Pick Balanced day to day, Energy saver on battery/older machines,
Performance only plugged in with heavy pages. A slow page is usually
page code — check the console first.

## Full backup and restore

Before switching machines or reinstalling, use full backup (format
`stardock-full-backup` v1, see [full-backup.md](full-backup.md)):

1. Profile menu → **Full backup** exports `<name>.sdbackup.zip`
   (site files + localStorage + IndexedDB + cookies).
2. On the new device, home screen → **Restore full backup**, check
   the source platform and item counts in the confirmation, confirm.
   Restore creates a **new profile**; it never overwrites existing
   ones.
3. Cross-platform gaps are labelled honestly (e.g. a PWA backup
   cannot read HttpOnly cookies), so you may need to sign in again.

> ⚠️ A backup contains login data — treat it like a credential.
> Store it safely, never share it casually, only restore backups you
> trust, and note the confirmation cannot be bypassed.

Version snapshots are different: local site-file rollback (last 5
kept). Full backup is cross-device migration including web storage.

## For AI assistants: Skill and MCP

- **Skill**: Settings → Skill Center copies the install instruction
  for Skill-capable assistants; chat AIs use the universal prompt
  pack (see [ai-compat.md](ai-compat.md)).
- **MCP**: MCP-capable desktop AI clients can connect to the local
  `tools/stardock-mcp` (20 tools: scaffold/one-shot dev/handoff/check/pack/QR preview/share, …).
  Setup, the path allowlist and troubleshooting: [mcp.md](mcp.md).
  StarDock ships no built-in AI, and phone import confirmation is
  always tapped by you.

## FAQ

**No rooms found / the room list is empty**

Work through these in order:

1. Are both devices really on the same Wi-Fi? Compare the Wi-Fi
   name; make sure the phone isn't on a carrier hotspot or a
   neighbour's network, and the computer isn't on a different wired
   network. Turn off VPNs/proxies and retry.
2. Is the host still on the room screen? Backgrounding, locking, or
   quitting withdraws the room announcement. Bring the host back to
   the room screen, then reopen/refresh the room list on the joiner.
3. Does the router have **AP/client isolation** on, or are you on a
   guest network? Those forbid device-to-device traffic and block
   the mDNS multicast used for discovery — move to the main network
   or turn isolation off in the router settings (if unsure, test on
   another home Wi-Fi first).
4. Is the firewall blocking StarDock? See the next item.
5. A wrong pairing code says so explicitly; after several failures
   the host cools down or refreshes the code — re-enter whatever the
   host screen currently shows.

**Letting it through the firewall**

- **Windows**: if "Windows Defender Firewall has blocked some
  features of this app" appears on first host/join, tick **Private
  networks** (home/work), **not Public**, and click **Allow access**.
  If you already clicked Cancel: **Windows Security → Firewall &
  network protection → Allow an app through firewall**, find
  StarDock, and tick only the **Private** column.
- **macOS**: if asked whether to allow incoming network connections
  for StarDock, click **Allow**. If you refused earlier: **System
  Settings → Network → Firewall → Options**, set StarDock to
  **Allow incoming connections**. No prompt at all just means the
  macOS firewall is off — that's normal.
- Private/home network access is all it needs; never switch the
  firewall off entirely just for LAN play.

**Blank page / import fails**

Make sure the `.zip` contains an `index.html` (or import a single
`.html` file). Chinese filenames are generally handled fine. A failed
import does not damage existing profiles; retry with a fixed package,
and if it still fails, report it via
[Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues)
(OS version / desktop version / file layout / error screenshot).

**The unsigned warning came back after updating**

Expected: every new version is a new file, and unsigned software has
no reputation to inherit, so macOS and Windows may each block it once
again. Repeat the matching steps above. Installing over the old
version keeps existing profiles and data (per the Release notes).


**Hot / loud fan / auto-throttled**

Check "currently active" in Settings: thermal step-down is cooling
protection and recovers automatically — not a fault. On battery or
older hardware pick Energy saver; restart once after switching modes
so kernel switches apply fully. In Energy saver, frozen background
pages losing in-page state is expected (LAN room panes excepted);
durable state belongs in localStorage/IndexedDB.

**Full-backup restore fails / asks to sign in again**

Make sure the file is a complete `.sdbackup.zip` (verify with
`python3 tools/full-backup.py verify <file>`); restore creates a new
profile, so look for it in the profile list. Labelled cross-platform
gaps (e.g. PWA backups missing HttpOnly cookies) mean signing in
again, not data loss. Oversized or symlink-containing packages are
rejected — do not edit a package to bypass that.

**StarDock API returns false**

Check in order: `window.StarDock.version === 2`, `capabilities()`
for that capability, the package manifest declaring the permission,
and the grant toggle/tier not revoked. Desktop specifics: vibration
is always unsupported, share falls back to clipboard. See
[capability-api.md](capability-api.md).

**MCP tools missing / path rejected**

Check the client config JSON, the absolute `tools/stardock-mcp`
path, local `python3` (on Windows try `python`/`py`), and restart
the client after editing config. "Path outside allowed roots" is the
`STARDOCK_MCP_ROOTS` allowlist working — move the project under an
allowed root instead of widening it to the whole disk. See
[mcp.md](mcp.md).

**Why unsigned?**

An Apple Developer ID and a Windows code-signing certificate both
require paid developer accounts/certificates, which this project
does not currently have. So, like the unsigned iOS IPA, the desktop
builds are labelled unsigned as-is and the decision to let them run
is yours. If certificates are obtained later, the Release notes will
say so explicitly and the steps above will no longer be needed.

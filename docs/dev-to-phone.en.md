# Develop on desktop → import straight to your phone

[简体中文](dev-to-phone.md) · [English](dev-to-phone.en.md)

> ⚠️ **Experimental**: available since iOS 3.7 / Android 1.6 / Desktop 1.1.0
> (Release v3.8.0) and still in the current release (Current version: iOS 3.24.3 / Android 1.22.3 / Desktop 1.16.3 (Release `v3.24.3`)).
> Note DevPush is a separate channel from LAN multiplayer: multiplayer
> is LAN v2 tiered encryption, while DevPush transfer is still
> **plaintext on the local network** — use it
> only on trusted home/office Wi-Fi, and never push sensitive files on
> public Wi-Fi.

Write HTML on your computer and skip the file-shuffling: the desktop app
packages it in one step and pushes it to your phone over the LAN, or shows
a QR code to scan. Tap confirm on the phone and it imports and opens
immediately. After that, file changes can hot-sync and refresh the page —
a tight "develop → push → verify on device → iterate" loop.

```
Desktop: pick HTML / folder / ZIP / .stardock → auto-package as .stardock
        ├─ Channel A LAN push: discover phone → send ─┐
        └─ Channel B QR import: show QR → scan ───────┤
Phone: confirm dialog (name / sender / size / permissions) → confirm
       → SHA-256 check → import and open
Later: file changes hot-sync (opt in per sender+project) → update + refresh
```

## Requirements

- Computer and phone on the **same Wi-Fi** (not one on a guest network;
  turn VPN off).
- StarDock installed on the phone and **in the foreground** (the receiver
  only runs in the foreground), with "receive pushes" not disabled in settings.
- Minimum versions: iOS 3.7+ / Android 1.6+, Desktop 1.1.0+ (Mac / Windows); current version at the top.

## Channel A: LAN push

1. In the desktop app, select an HTML file, a site folder, a ZIP, or an
   existing `.stardock` package. The first three are auto-packaged as
   `.stardock` (see "Packaging" below); an existing `.stardock` is sent as-is.
2. The desktop app discovers phones on the LAN (mDNS); pick your phone to send.
3. The phone shows a confirm dialog: **project name, sending computer,
   file size, permission list**.
   - **Confirm**: transfer starts; after receiving, the phone verifies the
     SHA-256, then imports and opens the project.
   - **Reject**: disconnects immediately. **No file content is transferred
     before you confirm.**
   - No response within 60 seconds counts as a timeout; send again from desktop.
4. Pushing the same project again is an **update**: it overwrites the import
   while keeping the profile's existing data directory (localStorage etc.
   is preserved).

### Hot sync (edit → auto-refresh)

On the first confirm, you can opt in to **auto-sync** for that
"computer + project" pair. Later file changes on the desktop are pushed as
hot syncs: no confirm dialog, the phone receives, imports, and **refreshes
the current page** — handy for checking changes on a real device as you edit.

- Auto-sync only applies to the opted-in sender + project; everything else
  still asks every time.
- You can turn auto-sync off, or disable the receiver entirely, in phone settings.
- **Pairing proof (pair-auth-v2)**: after the first opted-in import the
  phone issues a pairing token (90-day expiry; the phone stores only
  its hash). The token is **never sent again**: hot sync uses mutual
  HMAC challenge-response, and the body is received only after both
  sides prove token possession; every success rotates the token. An
  expired or legacy grant fails hot sync closed — push manually once
  and re-opt-in to re-pair. An old desktop (no pair-auth-v2) hot push
  downgrades to manual phone confirmation; a new desktop pushing to
  an old phone fails hot sync (manual push unaffected) until the
  phone is updated and auto-sync re-opted-in.

## Channel B: QR import

Use this when discovery can't find the phone:

1. Select the file in the desktop app and generate a QR code
   (packaging is automatic, same as above).
2. Scan it with the phone's **system camera**; StarDock opens and shows a
   confirm dialog (with the source IP).
3. Confirm to download from the computer, verify SHA-256, import, and open.

QR links are **single-use**: they expire after 10 minutes and die after one
download. Regenerate if expired/used, and don't share QR screenshots.

## Packaging (.stardock)

- `.stardock` = ZIP + `manifest.json` at the root. Desktop packaging
  auto-generates the manifest: name from the folder name / page title,
  entry file, `permissions` defaulting to `[]`, automatic detection of
  `StarDockLAN` multiplayer usage, `formatVersion` 1.
- On import, the phone shows the manifest's permissions for confirmation;
  plain ZIPs still work with the legacy import flow.
- Single-push size limit: **200 MB**. Trim large assets if you hit it.

## AI writes the HTML → package → push → verify

With the [StarDock desktop Skill](../skills/stardock-desktop/SKILL.md),
an AI assistant can run the whole chain; you only confirm on the phone and
judge the result:

1. **Write**: tell the AI what page you want (e.g. "a Pomodoro timer,
   liquid-glass style, Dynamic Island safe-area aware"). The AI generates
   HTML (single file or site folder), relative paths, `index.html` entry.
2. **Self-check**: the AI previews layout and safe areas in the desktop
   phone simulation and checks the console before packaging.
3. **Package & push**: the AI packages the project as `.stardock` with the
   desktop app and pushes it to your phone over LAN (or shows a QR code).
4. **Confirm on phone**: you check name / sender / size / permissions and
   tap confirm — this step is always yours; the AI cannot and must not
   confirm for you.
5. **Verify & iterate**: check the real device, report issues (or a
   screenshot) to the AI. With auto-sync on, each save hot-syncs to the
   phone until you're happy.

Suggested checks: first-screen layout and Dynamic Island / notch avoidance,
touch feel, portrait/landscape, localStorage surviving an update push, and
two-device connectivity if the page uses LAN multiplayer.

## Security

- **LAN only**: direct computer↔phone, no cloud server involved.
- **Confirm before receiving**: no file body is transferred before you
  confirm on the phone; no silent installs or imports. Hot sync skipping
  the dialog requires your explicit per-sender+project opt-in.
- **Integrity**: every package carries a SHA-256; failed checks don't import.
- **Single-use QR links**: random token, 10-minute expiry, one download.
- **Limits & guards**: ≤200 MB per package; path-traversal protection keeps
  package files inside the profile directory.
- ⚠️ **Plaintext**: experimental, unencrypted on the LAN. Trusted Wi-Fi
  only; disable the receiver in phone settings when you don't need it.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| Desktop can't find the phone | ① Same Wi-Fi name, not a guest network, VPN off; ② StarDock in the foreground on the phone, receiver enabled; ③ Router **AP/client isolation** blocks mDNS discovery — use the main network or disable isolation; ④ Allow StarDock through the desktop firewall (Windows: "Private network" only; macOS: allow incoming connections — don't disable the firewall wholesale); ⑤ Fall back to **QR import** (channel B doesn't need discovery) |
| No confirm dialog / confirm timeout | Phone locked or app backgrounded (receiver is foreground-only); no confirm within 60s times out — resend from desktop |
| Checksum failure | Transfer interrupted, or the file changed mid-send; wait for saves to finish and push again |
| QR scan does nothing / link dead | Links expire in 10 minutes and work once — regenerate; scan with the system camera and make sure StarDock is installed (it handles `stardock://` links); phone and computer still need the same Wi-Fi |
| Push rejected / too large | 200 MB limit — trim assets; if you tapped reject on the phone, resend and confirm |
| Hot sync doesn't auto-refresh | Was auto-sync opted in for this sender + project? Is auto-sync / the receiver disabled in phone settings? A renamed project or a different sending computer counts as new and asks again |
| Blank page after import | Entry must be `index.html` with correct relative paths; open it in the desktop phone simulation first, then push |

Still stuck? Open an [Issue](https://github.com/xiaoyuzhou21/htmlshell-ios/issues)
with: OS versions (computer + phone), StarDock versions, whether AP
isolation is on, which channel you used, and the exact error or a screenshot.

## Protocol summary

DevPush protocol v1 (experimental):

- **Discovery**: while in the foreground, the phone advertises
  `_stardock-dev._tcp` via mDNS/Bonjour/NSD; TXT carries device name,
  platform (ios/android), `app=StarDock`, protocol `v=1`; the TCP port is
  system-assigned. This is a different service from the multiplayer room's
  `_stardock._tcp` — see [lan-protocol.en.md](lan-protocol.en.md).
- **Push**: the desktop connects and sends one JSON header line (project ID,
  name, file name, size, SHA-256, manifest, sender name, hot flag, `caps`
  including `chunk-resume`/`pair-auth-v2`); the phone replies `accept`,
  or `reject` and disconnects; after accept the desktop streams the file
  body and the phone replies `done` after verification. Confirm timeout
  60s, size cap 200 MB; same project ID = update.
- **pair-auth-v2 hot sync**: the hot header carries
  `pairAuth:{v:2,clientNonce}` (never the token); the phone replies
  `auth-challenge{serverNonce,proof}`, the desktop answers
  `auth-proof{proof}` — HMAC-SHA256 keyed by SHA-256(pairToken) over
  `stardock-pair-auth-v2\n<role>\n<clientNonce>\n<serverNonce>\n<sender>
  \n<projectId>\n<sha256>\n<size>` (role server/client). Only after
  mutual verification does the phone reply `accept`; no/expired grant
  or grown permissions reply `reject pairing_required`, a bad proof
  `reject auth_failed`, with no body received. A successful `done` may
  carry a rotated `pairToken` + `pairTokenExpiresAt` (90 days); the
  desktop persists it only for an authenticated rotation, a first
  manual pairing, or an explicit manual re-pair — a forged `done`
  cannot overwrite a stored token. Push targets must be LAN addresses.
  TXT gains `pairAuth=2`.
- **QR**: the desktop runs a temporary HTTP server (random port + random
  token, 10-minute expiry, single download); the QR encodes
  `stardock://import?url=<url-encoded LAN download URL>`; the phone opens
  StarDock via the `stardock` URL scheme, confirms the source IP, then
  downloads, verifies, and imports.

The user-facing flow is above; implementation details follow the repo source.

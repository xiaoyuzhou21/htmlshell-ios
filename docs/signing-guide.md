<img src="../assets/hero.png" alt="StarDock 星坞" width="100%">

# StarDock 星坞 — Unsigned IPA Self-Signing Guide

[简体中文](signing-guide.zh-CN.md) · [English](signing-guide.md) · [Project home](https://github.com/xiaoyuzhou21/htmlshell-ios)

## Why is the IPA unsigned?

iOS only installs apps with a valid signature, and a signature is bound to the **signer's own certificate/account** — it cannot be shipped with a source-available project. Bundling a developer's certificate would be unsafe and against Apple's rules. So this project (like most source-available iOS projects) publishes an **unsigned IPA** that you sign with your own certificate or Apple ID before installing. This is called self-signing / sideloading.

> This project does not provide or sell certificates and has no partnership with any certificate seller. Certificate sourcing and revocation risk are your own responsibility.

## Pick your route

| Your situation | Recommended route | Validity |
| --- | --- | --- |
| You have a `.p12` + `.mobileprovision` certificate | Route A: on-device signer (Feather / KSign) | Follows the certificate, typically up to 1 year |
| You only have a free Apple ID | Route B: SideStore / AltStore / LiveContainer | 7 days, needs periodic refresh |
| You already use a signer (e.g. 全能签) | Route C: import the certificate and sign this IPA | Follows the certificate |
| Device on iOS 14.0–16.6.1 / 16.7 RC / 17.0 | TrollStore may apply (see below) | Permanent, no refresh |

---

## Route A: You have a p12 certificate — sign on-device (recommended)

### 1. Feather (open source, first choice)

- Open source: **Yes, GPL-3.0**
- Official repo: https://github.com/claration/Feather (download the IPA from Releases)
- Signing: import `.p12` + `.mobileprovision` + certificate password; signs and installs on-device
- Computer needed: No, once Feather is installed — but Feather itself is an IPA, so the **first** install needs another method (Route B tools, or a one-time web signing with your certificate)
- Requirements: iOS 16.0+
- Pros: auditable public code, clean UI, multi-certificate management, can change bundle ID/name
- Cons: does not provide a certificate; chicken-and-egg first install
- Best for: people with a developer certificate who want long-term stability

Steps: Open Feather → Settings → Signing → add certificate (pick `.p12` and `.mobileprovision`, enter password) → import the StarDock IPA → sign & install → if prompted, trust the developer in Settings → General → VPN & Device Management; on iOS 16+ also enable Developer Mode (Settings → Privacy & Security → Developer Mode) and restart.

### 2. KSign (open source)

- Open source: **Yes, GPL-3.0** (built on Feather's codebase, UI closer to ESign)
- Official repo: https://github.com/Nyasami/Ksign (GitHub only, no website; do not download KSign from other sites)
- Signing: import `.p12` + `.mobileprovision`; on-device signing
- Computer needed: No once installed; first install same caveat as Feather
- Requirements: iOS 16.0+
- Pros: open source, low migration cost for ESign users
- Cons: newer project, slightly less mature than Feather
- Best for: ESign users who want an open-source tool

Steps mirror Feather: import certificate pair → import IPA → sign & install → trust developer / enable Developer Mode.

---

## Route B: Free Apple ID only

Free Apple ID signing limits (imposed by Apple, tool-independent): **7-day expiry**, max **3** sideloaded apps at once, max 10 App IDs registered per week. These tools auto-refresh so apps don't expire.

### 3. SideStore (open source, first choice for free IDs)

- Open source: **Yes, AGPL-3.0**
- Official repo: https://github.com/SideStore/SideStore · Website: https://sidestore.io/
- Signing: personal development certificate generated from your Apple ID
- Computer needed: **Yes for first install** (official iloader tool + USB cable + pairing file); afterwards it refreshes on-device via a local VPN, no computer needed
- Requirements: iOS 14+ (exact ranges per the official install guide)
- Pros: fully untethered after setup, auto-refresh, open source
- Cons: multi-step first setup (pairing file, LocalDevVPN, Wi-Fi requirement)
- Best for: people without a certificate who'll spend one setup session for long-term convenience

Outline: follow the official guide to install SideStore from a computer and place the pairing file → trust developer, enable Developer Mode → sign in with your Apple ID in SideStore → import and install the StarDock IPA → keep Wi-Fi and LocalDevVPN available so it refreshes within 7 days. Follow the official guide for current details.

### 4. AltStore Classic (open source)

- Open source: **Yes, AGPL-3.0**
- Official repo: https://github.com/altstoreio/AltStore · Website: https://altstore.io/
- Signing: Apple ID personal development certificate
- Computer needed: **Yes** — AltServer runs on your computer (macOS 11+ / Windows 10+); apps refresh when phone and computer share Wi-Fi
- Requirements: iOS 14+ (newer versions may require more; see official site)
- Pros: oldest, best documented, stable
- Cons: refresh depends on a powered-on computer on the same network
- Best for: people with an always-on computer at home

Note: **AltStore PAL** is the official alternative marketplace for the EU and similar regions; it only installs marketplace-listed apps and **cannot import arbitrary IPAs**, so it doesn't apply here.

### 5. LiveContainer (open source, advanced)

- Open source: **Yes, AGPL-3.0**
- Official repo: https://github.com/LiveContainer/LiveContainer · Docs: https://livecontainer.github.io/
- How it works: not a signer but a container — IPAs run inside LiveContainer while iOS sees a single app, bypassing the free-ID 3-app limit
- Computer needed: LiveContainer itself is installed via SideStore/AltStore (a combined LiveContainer+SideStore build exists); then import IPAs inside it
- Requirements: iOS 15+ (multitasking needs iOS 16+)
- Pros: many apps under one slot
- Cons: guest apps get no separate entitlements/push, data containers are not isolated, compatibility below real installs; only use official builds — closed-source third-party builds can read all guest app data
- Best for: advanced free-ID users running several sideloaded apps

---

## Route C: You already have a signer / certificate import

If you already use a signer with an imported certificate, just import the StarDock IPA into it and sign as usual. The two common tools below are **not open source** — labeled explicitly:

### 全能签 / QuanNengQian (closed-source freeware, common in China)

- Open source: **No** — no public source or license
- Official link: no single verifiable official source found (multiple self-proclaimed "official" domains that change often). Only use the channel you originally got your certificate from; distrust "official sites" from search results
- Signing: import `.p12` + `.mobileprovision` (or a redemption code); on-device. The tool is free but **requires a certificate**, usually purchased
- Computer needed: No
- Requirements: iOS 12+ (Developer Mode on iOS 16+)
- Pros: Chinese UI, fits the domestic certificate ecosystem, simple
- Cons: closed source — you can't audit how it handles your certificate; purchased shared certificates can be revoked by Apple
- Best for: existing users with a certificate; new users should prefer open-source Feather/KSign

### ESign (closed-source freeware)

- Open source: **No** — no public source or license; original project maintenance is unclear and fake sites are rampant
- Official link: no verifiable single official source; do not download from "ESign official site" search results
- Signing: import `.p12` + `.mobileprovision`; on-device
- Computer needed: No
- Pros: feature-rich, large legacy user base
- Cons: closed source, high fake/malware risk, uncertain maintenance
- Best for: existing users with a trusted source; new users should use KSign (open-source ESign-style alternative)

### Scarlet (closed-source freeware, not recommended as a main route)

- Open source: **No** for Scarlet itself (its desktop companion DebProvision is on GitHub: https://github.com/DebianArch64/DebProvision)
- Website: https://usescarlet.com/ (many fakes; only trust this one)
- Signing: mainly direct install via shared enterprise certificates, can also import IPAs; when Apple revokes the enterprise certificate, every app installed through it stops working at once
- Computer needed: No for direct install; DebProvision on a computer can install it with your own Apple ID when revoked
- Pros: no certificate of your own needed, quick start
- Cons: shared certificate can die anytime, closed source, many fake sites
- Best for: temporary trials, not long-term use

### TrollStore (open source, old iOS only)

- Open source: **Yes** (LICENSE file is mostly MIT, with some BSD-4-Clause files)
- Official repo: https://github.com/opa334/TrollStore
- How it works: exploits a CoreTrust signature-verification bug to install IPAs permanently — no certificate, no refresh
- Hard system limit: only iOS/iPadOS **14.0 beta 2–16.6.1, 16.7 RC (20H18), and 17.0**; 17.0.1 and later will **never** be supported unless another such bug is found. Anything claiming TrollStore for newer iOS is fake
- Computer needed: depends on version/installer; some methods need one
- Best for: devices still on those old versions; new devices should use Route A/B

---

## Universal checklist

1. Download the unsigned IPA from this project's GitHub Releases into the Files app.
2. Pick a tool above; import your certificate (Route A/C) or sign in with your Apple ID (Route B).
3. Import the IPA in the tool → sign → install.
4. Before first launch: Settings → General → VPN & Device Management → trust the developer; on iOS 16+ enable Developer Mode (Settings → Privacy & Security → Developer Mode, restart to apply).
5. Open StarDock and import your HTML/ZIP.

## Common errors

| Symptom | Cause & fix |
| --- | --- |
| Certificate expired / app suddenly won't open | Certificate expired or revoked. Re-sign with a new certificate; overwriting usually keeps data, but changing the bundle ID creates a separate app with separate data |
| Provisioning profile mismatch / signing fails | `.p12` and `.mobileprovision` aren't a pair, or the profile doesn't include this device's UDID. Confirm all three (p12 + password + profile) come from the same source with the correct UDID |
| Won't open after 7 days | Free Apple ID signature expired. Refresh in SideStore/AltStore; if long expired you may need to reinstall (data usually survives) |
| Unable to verify integrity / cannot install | Revoked certificate, corrupted IPA, or iOS below the app's minimum. Re-download the IPA, use a valid certificate, check iOS version |
| Untrusted developer | Trust it in Settings → General → VPN & Device Management |
| Developer Mode required | iOS 16+: Settings → Privacy & Security → Developer Mode, enable and restart |
| Can't install a 4th app on free ID | Apple caps free signing at 3 active apps. Remove unused ones, use LiveContainer, or switch to a certificate route |

## Security warnings

- **Never send your `.p12` file and password to anyone**, and don't upload them to unknown "online signing" websites — p12 + password equals your signing identity.
- Beware free/shared certificates of unknown origin: they can be revoked anytime. Your own Apple ID or developer account certificate is the safest.
- Download tools only from their **official repos/websites** (all links here were verified); fake signer sites with malware are common.
- No legitimate install flow asks for your Apple ID password **on a web page**; only sign in inside the official tool itself.
- Don't install unknown "anti-revoke DNS" configuration profiles — they can hijack your network requests.
- Sideloaded apps aren't reviewed by Apple; only sign IPAs from sources you trust.

---

*Links verified: 2026-12-25. Tool versions and requirements change; official project pages prevail.*

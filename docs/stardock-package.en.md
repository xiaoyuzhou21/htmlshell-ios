# .stardock Package Format (finalized v1 / encrypted v2)

> Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock. Free to implement;
> please credit ".stardock format by StarDock (xiaoyuzhou21)".
> 中文：[stardock-package.md](stardock-package.md)（规范性文本以中文定版为准）
>
> **Status: finalized.** Conformance: test vectors in
> [stardock-format-test-vectors.json](stardock-format-test-vectors.json),
> checked by `tools/check-stardock-conformance.py`
> (`vectors` runs the suite, `check <pkg>` strictly validates one
> package with `SD-FMT-*` error codes). Host import validation stays
> forward-compatible (unknown fields/permissions ignored and noted);
> conformance validation is stricter (warnings for the same).

A `.stardock` package is a ZIP archive with `manifest.json` at the
root plus a static HTML site. StarDock shows the icon, name, version
and permission list before import; import proceeds only on confirm.

It is essentially the same as bare HTML — the same static site, plus
manifest metadata. Bare HTML and plain ZIPs still import and run,
but as **undeclared-permission content**: an undeclared-permission
confirmation is shown before import, and at runtime only the
`network` + `storage` baseline is allowed while sensitive
permissions are denied by default (see "Permission model" below).
`.stardock` adds icon, name, version, permission
confirmation, LAN marking and the `provenance` traceability below,
so in-app sharing packages as `.stardock` by default and the AI
Skills deliver `.stardock` by default. Listing in the future
official curated collection will require the `.stardock` format;
everyday use and sharing do not.

## Layout

```
my-app.stardock (ZIP)
├── manifest.json   # required, at root
├── index.html      # entry (manifest.entry)
├── icon.png        # icon (manifest.icon, 512×512 PNG recommended)
└── ...             # site files
```

## manifest.json fields

| Field | Type | Required | Notes |
|---|---|---|---|
| `formatVersion` | int | yes | `1` for normal packages; `2` for encrypted curated packages (see [package-encryption.md](package-encryption.md)) |
| `id` | string | no | reverse-domain id |
| `name` | string | yes | app name (≤ 60 chars) |
| `version` | string | no | app version |
| `author` | string | recommended | authorship / anti-impersonation |
| `description` | string | no | one-liner |
| `icon` | string | no | in-package path, PNG/SVG recommended, ≤ 1 MB |
| `entry` | string | no | entry HTML, default `index.html` |
| `permissions` | string[] | no | see below; undeclared = denied |
| `lan` | object | no | `{supported, required, protocol}`; canonical protocol is the string `"stardock-lan/1"` (legacy integer `1` must also be accepted) |
| `minAppVersion` | string | no | minimum StarDock version |
| `themeColor` | string | no | `#RRGGBB` |
| `homepage` / `license` | string | no | |
| `sha256` | string | no | content hash, same algorithm as `provenance.packageSha256` |
| `signature` | string | no | author signature (reserved in v1, anti-impersonation) |
| `provenance` | object | no (recommended) | origin traceability, see below |
| `encryption` | object | no | encryption fields; curated packages only, normal packages stay unencrypted (see [package-encryption.md](package-encryption.md)) |

Permissions enum (16, finalized): `network`, `lan`, `storage`, `camera`,
`microphone`, `location`, `clipboard`, `downloads`, `notifications`,
`sensors`, `bluetooth`, `nfc`, `secureStore`, `backgroundSync`,
`files`, `photos`.
**Undeclared permissions are denied at runtime** with a notice.

### Permission model (declared vs undeclared defaults)

The same model applies on iOS / Android / desktop:

| Permission | Declared in `.stardock` | Not declared in `.stardock` | Undeclared content (plain ZIP/bare HTML/folder/paste/share) |
|---|---|---|---|
| `network` | allowed | denied | **allowed (baseline, disclosed on confirm)** |
| `storage` | allowed | denied* | **allowed (baseline, profile-isolated)** |
| `lan` | allowed | denied | denied |
| `camera` | allowed† | denied | denied |
| `microphone` | allowed† | denied | denied |
| `location` | allowed† | denied | denied |
| `clipboard` (bridge) | allowed | denied | denied |
| `downloads` | allowed | denied | denied |
| `notifications` | desktop allowed; no native capability on mobile | denied | denied |

Undeclared content requires explicit user confirmation before
import (stating that nothing is declared, the default limits, and
the limits below); it is never imported silently, and having no
manifest never grants more than declaring. Legacy profiles
imported before this model are gated by the same defaults.
Content that needs sensitive capabilities should be packaged as
`.stardock` with declared permissions, confirmed item by item.

**Permission confirmation is not a complete sandbox**: the
`network`/`storage` baseline can still make network requests,
store data, consume resources and render arbitrary UI; declared
permissions are capabilities, not intentions. Enforcement follows
each platform's web-engine surface (*`storage` denial cannot fully
disable web storage on iOS/desktop; †still subject to system
permission and user consent; `network` denial covers navigation,
plus subresources on Android/desktop and WebSocket on desktop
only). See "Permission model and its limits" in the repository
root `SECURITY.md`.

## provenance (optional, recommended)

Records who made the package, where it came from, when it was packed,
who last shared it, and whether the content changed — so shared
packages stay traceable. The object and every subfield are optional,
but anything present must be truthful; never fabricate a hash.
Packages listed in the official curated collection should carry
`author`, `source` and `packageSha256`.

```json
"provenance": {
  "author": "Xiaoming",
  "source": "ai-skill",
  "createdAt": "2026-12-25T06:48:00Z",
  "sharedBy": "Axing",
  "sharedAt": "2026-12-25T08:00:00Z",
  "packageSha256": "<64 lowercase hex, computed by the packer>",
  "parentSha256": "<previous packageSha256, optional>"
}
```

| Subfield | Type | Notes |
|---|---|---|
| `author` | string ≤60 | original author's display name (self-claimed, unverified) |
| `source` | string | `app` (or specific `stardock-desktop` / `stardock-ios` / `stardock-android`) / `ai-skill` / `website` / `cli` / `manual` / `unknown`; unknown values shown as-is |
| `createdAt` | string | when this content was packed, ISO 8601 with timezone (UTC `Z` recommended) |
| `sharedBy` / `sharedAt` | string | last sharer's display name / share time (updated on re-share) |
| `packageSha256` | string | content hash, 64 lowercase hex, algorithm below |
| `parentSha256` | string | `packageSha256` of the parent/previous version, optional lineage |
| `distributionId` | string | per-copy distribution fingerprint, 32 lowercase hex, generated by `--encrypt`; must equal `encryption.watermark.distributionId` |

### packageSha256: canonical content hash

It hashes the **canonical content excluding provenance**, not the
`.stardock` file itself — a file hash cannot be embedded in itself,
and ZIP timestamps/compression/entry order would make it
non-reproducible. Fixed algorithm, identical across implementations:

1. All file entries (no directory entries), POSIX relative paths,
   no leading `./`; duplicate entries make the package invalid.
2. `manifest.json` content is replaced by canonical JSON bytes:
   parse, drop top-level `provenance` / `sha256` / `signature`,
   serialize with object keys recursively sorted, `separators=(",", ":")`, UTF-8,
   non-ASCII unescaped. Other files contribute raw bytes.
3. Sort by path UTF-8 bytes; feed SHA-256 per entry:
   `path bytes + 0x00 + decimal byte length (ASCII) + 0x00 + content + 0x00`.
4. 64 lowercase hex digits. Top-level `sha256`, if present, uses the
   same algorithm and must equal `provenance.packageSha256`.

So re-sharing (changing only `sharedBy` / `sharedAt`) keeps the hash,
while any content or core-manifest change breaks it. On a content
revision, recompute the hash, update `createdAt`, and set
`parentSha256` to the previous hash. On an unchanged re-share, keep
`author` / `source` / `createdAt` / `packageSha256` and update only
`sharedBy` / `sharedAt`, with the sharer's consent.

Tooling: `tools/pack-stardock <folder> --provenance author=Xiaoming
--provenance source=ai-skill` computes and writes the hash (bare
`--provenance` fills `source=cli` and current UTC time; comma
`key=value` and JSON forms also accepted). `--check` recomputes and
fails on mismatch.

### Receiver display & warnings

- Import confirmation shows, besides name/icon/version/permissions:
  author (labelled self-claimed), source label, pack time, sharer
  and share time if present, hash fingerprint (first 8–12 hex chars,
  for out-of-band comparison), and a "derived from a previous
  version" note when `parentSha256` is present.
- No `provenance`: show "origin unknown", import normally, no warning.
- Hash match may only be worded as "content unchanged since packing",
  never "trusted origin" or "verified author".
- **Hash mismatch**: prominent warning ("content does not match its
  provenance hash; it may have been tampered with or repacked without
  updating the hash"), default focus on cancel, import only after an
  explicit second confirmation — never silently. `--check` errors out.
- Malformed provenance (wrong types, non-hex hash, non-ISO time):
  ignore the bad fields, note "malformed provenance", do not reject
  the package for provenance alone; unknown subfields are ignored.

### Anti-impersonation: a hash is not identity

Anyone can write any `author`, and anyone who edits content can
recompute a matching hash. The hash only detects tampering when
compared against a hash obtained through a trusted channel (author's
page, curated listing, spoken fingerprint). Identity needs a
signature: top-level `signature` is reserved in v1 with no algorithm
defined yet; a "verified author" badge is allowed only after
verifying with the author's public key from a trusted channel.
Tools and AIs must not auto-fill real names, emails or device IDs as
`author` / `sharedBy` — only display names the user provided or
agreed to; sharers should know `sharedBy` travels with the package.

## Validation & compatibility

- Higher `formatVersion` than supported: refuse, prompt to upgrade.
- Missing `name`, invalid JSON, missing entry: refuse with reason.
- Unknown fields are ignored (forward compatible).
- **Plain ZIPs / bare HTML / folders / paste / share without a
  manifest** show the undeclared-permission confirmation (default
  limits above) and import only after the user confirms, running
  with the `network` + `storage` baseline only. `.stardock` is the
  default delivery and curated-listing format, and the only way to
  declare sensitive permissions.
- Missing `provenance` shows "origin unknown" and imports normally;
  hash mismatch warns prominently with cancel as default; malformed
  provenance fields are ignored, not fatal.

## Security

Path traversal (`../`, absolute paths, symlinks) is rejected; host
ZIP size/count limits apply; the permission confirmation cannot be
bypassed — repacking as a plain ZIP/bare HTML does not help, since
sensitive permissions are denied by default exactly as when
undeclared, after an undeclared-permission confirmation; packages
run in an isolated profile with separate storage. Permission
confirmation is not a complete sandbox (see above and
`SECURITY.md`).
The provenance hash prevents undetected tampering, not impersonation;
unverified author names are always shown as self-claimed, with no
"trusted origin" badge.

Example: [examples/stardock-hello](../examples/stardock-hello) ·
Packing tool: [tools/pack-stardock](../tools/pack-stardock)

# .stardock Package Format v1

> Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock. Free to implement;
> please credit ".stardock format by StarDock (xiaoyuzhou21)".
> 中文：[stardock-package.md](stardock-package.md)

A `.stardock` package is a ZIP archive with `manifest.json` at the
root plus a static HTML site. StarDock shows the icon, name, version
and permission list before import; import proceeds only on confirm.

It is essentially the same as bare HTML — the same static site, plus
manifest metadata. Bare HTML and plain ZIPs still import and run
without restriction; `.stardock` adds icon, name, version, permission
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
| `formatVersion` | int | yes | currently `1` |
| `id` | string | no | reverse-domain id |
| `name` | string | yes | app name (≤ 60 chars) |
| `version` | string | no | app version |
| `author` | string | recommended | authorship / anti-impersonation |
| `description` | string | no | one-liner |
| `icon` | string | no | in-package path, PNG ≤ 1 MB |
| `entry` | string | no | entry HTML, default `index.html` |
| `permissions` | string[] | no | see below; undeclared = denied |
| `lan` | object | no | `{supported, required, protocol}` |
| `minAppVersion` | string | no | minimum StarDock version |
| `themeColor` | string | no | `#RRGGBB` |
| `homepage` / `license` | string | no | |
| `sha256` | string | no | content hash, same algorithm as `provenance.packageSha256` |
| `signature` | string | no | author signature (reserved in v1, anti-impersonation) |
| `provenance` | object | no (recommended) | origin traceability, see below |

Permissions enum: `network`, `lan`, `storage`, `camera`,
`microphone`, `location`, `clipboard`, `downloads`, `notifications`.
**Undeclared permissions are denied at runtime** with a notice.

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
- **Plain ZIPs without a manifest import as before**, no prompt;
  bare HTML likewise — `.stardock` is the default delivery and
  curated-listing format, not a restriction on HTML.
- Missing `provenance` shows "origin unknown" and imports normally;
  hash mismatch warns prominently with cancel as default; malformed
  provenance fields are ignored, not fatal.

## Security

Path traversal (`../`, absolute paths, symlinks) is rejected; host
ZIP size/count limits apply; the permission confirmation cannot be
bypassed; packages run in an isolated profile with separate storage.
The provenance hash prevents undetected tampering, not impersonation;
unverified author names are always shown as self-claimed, with no
"trusted origin" badge.

Example: [examples/stardock-hello](../examples/stardock-hello) ·
Packing tool: [tools/pack-stardock](../tools/pack-stardock)

# .stardock Package Format v1

> Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock. Free to implement;
> please credit ".stardock format by StarDock (xiaoyuzhou21)".
> 中文：[stardock-package.md](stardock-package.md)

A `.stardock` package is a ZIP archive with `manifest.json` at the
root plus a static HTML site. StarDock shows the icon, name, version
and permission list before import; import proceeds only on confirm.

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
| `sha256` / `signature` | string | no | integrity / anti-impersonation |

Permissions enum: `network`, `lan`, `storage`, `camera`,
`microphone`, `location`, `clipboard`, `downloads`, `notifications`.
**Undeclared permissions are denied at runtime** with a notice.

## Validation & compatibility

- Higher `formatVersion` than supported: refuse, prompt to upgrade.
- Missing `name`, invalid JSON, missing entry: refuse with reason.
- Unknown fields are ignored (forward compatible).
- **Plain ZIPs without a manifest import as before**, no prompt.

## Security

Path traversal (`../`, absolute paths, symlinks) is rejected; host
ZIP size/count limits apply; the permission confirmation cannot be
bypassed; packages run in an isolated profile with separate storage.

Example: [examples/stardock-hello](../examples/stardock-hello) ·
Packing tool: [tools/pack-stardock](../tools/pack-stardock)

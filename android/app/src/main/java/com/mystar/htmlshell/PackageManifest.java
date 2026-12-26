/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The {@code .stardock} package format (1.6): a ZIP whose root holds
 * {@code manifest.json}. Fields:
 *
 * <pre>
 * {
 *   "formatVersion": 1,
 *   "name": "My App",            // required, shown on import/list
 *   "version": "1.2.0",
 *   "author": "someone",
 *   "description": "...",
 *   "icon": "icon.png",          // path inside the package
 *   "entry": "index.html",       // path inside the package
 *   "permissions": ["network", "lan", "storage", "camera",
 *                   "microphone", "location", "clipboard",
 *                   "downloads", "notifications"],
 *   "lan": {"supported": true, "required": false,
 *           "protocol": "stardock-lan/1"},
 *   "minAppVersion": "1.6",
 *   "themeColor": "#1b2a4a",
 *   "encryption": {"algorithm": "AES-256-GCM", "version": 1,
 *                  "keyId": "..."}   // official curated only
 * }
 * </pre>
 *
 * Permissions are default-deny: anything not declared is refused at
 * runtime (see MainActivity's pkgAllows gates). Unknown permission
 * names grant nothing and are kept in {@link #unknownPermissions} so
 * the import dialog can show them instead of silently dropping them.
 *
 * Content WITHOUT a manifest (plain ZIP / bare HTML / paste / share)
 * is not unrestricted either: it gets {@link #UNDECLARED_DEFAULTS}
 * (network + storage baseline only; lan/camera/microphone/location/
 * clipboard/downloads/notifications denied, same as undeclared in a
 * package) after an explicit import confirmation. This is not a
 * complete sandbox — network/storage remain usable by page code.
 *
 * Pure Java on purpose (own tiny JSON reader, no org.json / Android
 * types) so the desktop-JVM tests can pin parsing and validation;
 * MainActivity/Importer do the file IO and dialogs.
 */
final class PackageManifest {

    static final String MANIFEST_NAME = "manifest.json";
    static final int SUPPORTED_FORMAT_VERSION = 1;

    static final String PERM_NETWORK = "network";
    static final String PERM_LAN = "lan";
    static final String PERM_STORAGE = "storage";
    static final String PERM_CAMERA = "camera";
    static final String PERM_MICROPHONE = "microphone";
    static final String PERM_LOCATION = "location";
    static final String PERM_CLIPBOARD = "clipboard";
    static final String PERM_DOWNLOADS = "downloads";
    static final String PERM_NOTIFICATIONS = "notifications";
    static final String PERM_SENSORS = "sensors";
    static final String PERM_BLUETOOTH = "bluetooth";
    static final String PERM_NFC = "nfc";
    static final String PERM_SECURE_STORE = "secureStore";
    static final String PERM_BACKGROUND_SYNC = "backgroundSync";
    static final String PERM_FILES = "files";
    static final String PERM_PHOTOS = "photos";

    /** Every known permission, in dialog display order
     *  (PermissionCore.PERMISSIONS is the canonical list). */
    static final String[] ALL_PERMISSIONS = PermissionCore.PERMISSIONS;

    /** Baseline for content with no manifest declaration (three
     *  platforms agree): network + profile-isolated storage only.
     *  Every sensitive permission is denied by default, exactly as
     *  when a .stardock package does not declare it — having no
     *  manifest never grants more than declaring. */
    static final String[] UNDECLARED_DEFAULTS = {
            PERM_NETWORK, PERM_STORAGE,
    };

    static boolean undeclaredAllows(String perm) {
        if (perm == null) return false;
        for (String p : UNDECLARED_DEFAULTS) {
            if (p.equals(perm)) return true;
        }
        return false;
    }

    /** Synthetic manifest recorded for plain (undeclared) imports,
     *  so the profile carries its effective permission set instead
     *  of null-as-unrestricted. {@link #undeclared} distinguishes it
     *  from a real package declaration in UI and storage. */
    static PackageManifest undeclaredDefaults() {
        PackageManifest m = new PackageManifest();
        m.undeclared = true;
        for (String p : UNDECLARED_DEFAULTS) m.permissions.add(p);
        return m;
    }

    /** Parse failure codes, mapped to strings by MainActivity. */
    static final String ERR_INVALID = "PKG_MANIFEST_INVALID";
    static final String ERR_FORMAT = "PKG_FORMAT_UNSUPPORTED";

    /** Unknown-permission caps: a 256KB manifest must not be
     *  able to force tens of thousands of confirm-dialog rows
     *  or bloat profiles.json (audit 5.6 / fuzz F7). */
    static final int MAX_UNKNOWN_PERMISSIONS = 32;
    static final int MAX_UNKNOWN_PERMISSION_CHARS = 48;

    int formatVersion = SUPPORTED_FORMAT_VERSION;
    /** True for the synthetic undeclared-defaults record (plain
     *  ZIP/HTML/paste/share); never set by a real manifest.json —
     *  parse() only honours it in stored profiles.json records
     *  written by {@link #toJson()} for such imports. */
    boolean undeclared;
    String name;
    String version;
    String author;
    String description;
    /** Package-relative icon path, or null. */
    String icon;
    /** Package-relative entry html path, or null (auto-detect). */
    String entry;
    final Set<String> permissions = new LinkedHashSet<>();
    final List<String> unknownPermissions = new ArrayList<>();
    /** Unknown permissions dropped by the cap above (shown as
     *  "and N more" instead of silently vanishing). */
    int unknownPermissionsOverflow = 0;
    boolean lanSupported;
    boolean lanRequired;
    String lanProtocol;
    String minAppVersion;
    /** Normalized "#rrggbb", or null. */
    String themeColor;
    /** Package id (reverse-domain), optional; bound into the
     *  chunked format's key-wrap AAD. */
    String pkgId;
    // Official-curated encryption (1.8.2). Absent = plain package:
    // ordinary self-made/shared packages are never encrypted or
    // gated. Two wire formats are accepted (see PackageCrypto):
    //  "enc"     content files are "<name>.enc"
    //            (nonce12 || AES-256-GCM ciphertext+tag);
    //  "chunked" tools/pack-stardock format (formatVersion 2):
    //            per-file chunk records, CEK wrapped in manifest.
    // manifest.json itself stays plaintext for the confirm dialog.
    boolean encrypted;
    String encFormat;
    String encKeyId;
    String encAad;
    String encKdf;
    String encSalt;
    int encIterations;
    // chunked-format fields
    String encWrappedKey;
    String encBaseNonce;
    int encChunkSize;
    String encBindingType;
    String encFingerprintHash;
    String encDistributionId;
    final List<String> encEncryptedFiles = new ArrayList<>();
    final List<String> encPlainFiles = new ArrayList<>();
    // provenance (share traceability, optional)
    String provAuthor, provSource, provSharedBy, provSharedAt, provSha256;
    String provDistributionId;
    // Fine-grained permissions (docs/permission-audit.md):
    // networkAllowlist/permissionReasons come from the manifest;
    // granted/tiers/userAllowlist/accessLog are user state written
    // only into the stored record (parseStored), never honoured
    // from a package manifest.
    java.util.List<String> networkAllowlist;
    final java.util.Map<String, String> permissionReasons =
            new java.util.LinkedHashMap<>();
    java.util.Map<String, Boolean> granted;
    java.util.Map<String, String> tiers;
    java.util.List<String> userAllowlist = new java.util.ArrayList<>();
    java.util.List<String> accessLog = new java.util.ArrayList<>();

    private PackageManifest() {
    }

    static boolean isKnownPermission(String perm) {
        if (perm == null) return false;
        for (String known : ALL_PERMISSIONS) {
            if (known.equals(perm)) return true;
        }
        return false;
    }

    // ---- decision caches (permission pipeline) ----
    // declaredPermissions() used to copy the declared set on every
    // call, and hasPermission copied it again whenever the lan
    // block declared LAN; both sit on per-request/per-bridge-call
    // paths. The caches below are validated by exact content
    // equality against a snapshot copy, so any mutation of the
    // source collections (import construction, grant/revoke,
    // allowlist edits) is seen on the very next call — a cached
    // decision can never outlive the state it was computed from.
    // Callers must treat the returned declared set as read-only
    // (all current callers only read / diff it).
    private transient java.util.Set<String> declaredCache;
    private transient java.util.Set<String> declaredCacheSource;
    private transient boolean declaredCacheLan;
    private transient PermissionCore.HostMatcher allowMatcher;
    private transient java.util.List<String> allowMatcherSource;
    private transient PermissionCore.HostMatcher userMatcher;
    private transient java.util.List<String> userMatcherSource;

    /** Declared permissions only; undeclared is denied by default.
     *  "lan" also counts as declared when lan.supported is true —
     *  the lan block is itself a declaration of LAN capability. */
    boolean hasPermission(String perm) {
        if (perm == null) return false;
        if (!PermissionCore.isKnown(perm)) return false;
        boolean declared = permissions.contains(perm)
                || (lanSupported && PERM_LAN.equals(perm));
        if (!declared) return false;
        return granted == null
                || !Boolean.FALSE.equals(granted.get(perm));
    }

    /** Declared set including the lan-block declaration.
     *  Cached; treat as read-only. */
    java.util.Set<String> declaredPermissions() {
        java.util.Set<String> cached = declaredCache;
        if (cached != null && declaredCacheLan == lanSupported
                && permissions.equals(declaredCacheSource)) {
            return cached;
        }
        java.util.Set<String> declared =
                new java.util.LinkedHashSet<>(permissions);
        if (lanSupported) declared.add(PERM_LAN);
        declaredCache = declared;
        declaredCacheSource =
                new java.util.LinkedHashSet<>(permissions);
        declaredCacheLan = lanSupported;
        return declared;
    }

    private PermissionCore.HostMatcher matcherFor(
            java.util.List<String> allowlist, boolean user) {
        PermissionCore.HostMatcher cached =
                user ? userMatcher : allowMatcher;
        java.util.List<String> source =
                user ? userMatcherSource : allowMatcherSource;
        boolean same = allowlist == null ? source == null
                : allowlist.equals(source);
        if (cached != null && same) return cached;
        PermissionCore.HostMatcher compiled =
                PermissionCore.HostMatcher.compile(allowlist);
        java.util.List<String> snapshot = allowlist == null ? null
                : new java.util.ArrayList<>(allowlist);
        if (user) {
            userMatcher = compiled;
            userMatcherSource = snapshot;
        } else {
            allowMatcher = compiled;
            allowMatcherSource = snapshot;
        }
        return compiled;
    }

    /**
     * Network gate for one remote host: effective network
     * permission plus the declared/user allowlists, via the
     * compiled matchers. Same decision as
     * PermissionCore.networkAllowed(declaredPermissions(), granted,
     * networkAllowlist, userAllowlist, host) — pinned by tests —
     * without rebuilding sets or re-scanning rules per subresource.
     */
    boolean networkHostAllowed(String host) {
        if (!hasPermission(PERM_NETWORK)) return false;
        if (networkAllowlist == null) return true;
        if (matcherFor(networkAllowlist, false).matches(host)) {
            return true;
        }
        return userAllowlist != null && !userAllowlist.isEmpty()
                && matcherFor(userAllowlist, true).matches(host);
    }

    void logAccess(String type, String perm, String host,
                   String result, String detail) {
        long now = System.currentTimeMillis();
        accessLog = PermissionCore.appendLog(accessLog,
                PermissionCore.encodeLog(now, type, perm, host,
                        result, detail), now);
    }

    /** 联机标记： the package can use LAN multiplayer. */
    boolean isLan() {
        return lanSupported || permissions.contains(PERM_LAN);
    }

    /** True when minAppVersion is set, parseable and newer than the
     *  running app version (import must then be refused). */
    boolean requiresNewerApp(String appVersion) {
        return minAppVersion != null
                && UpdateCheck.parseVersion(minAppVersion) != null
                && UpdateCheck.parseVersion(appVersion) != null
                && UpdateCheck.compareVersions(
                        minAppVersion, appVersion) > 0;
    }

    static boolean isPackageFileName(String name) {
        return name != null && name.toLowerCase(Locale.ROOT)
                .endsWith(".stardock");
    }

    static boolean isArchiveFileName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".zip") || lower.endsWith(".stardock");
    }

    /**
     * Parse + validate manifest.json text. Throws
     * IllegalArgumentException with ERR_INVALID / ERR_FORMAT as the
     * message; never returns a half-valid manifest.
     */
    static PackageManifest parse(String json) {
        return parse(json, false);
    }

    /** Stored profiles.json record: additionally accepts the
     *  synthetic undeclared-defaults record. A real package
     *  manifest claiming "undeclared" is refused by parse(). */
    static PackageManifest parseStored(String json) {
        return parse(json, true);
    }

    private static PackageManifest parse(String json, boolean stored) {
        Object root;
        try {
            root = new JsonReader(json).readValue();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(ERR_INVALID);
        }
        if (!(root instanceof java.util.Map)) {
            throw new IllegalArgumentException(ERR_INVALID);
        }
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> map =
                (java.util.Map<String, Object>) root;
        PackageManifest m = new PackageManifest();

        Object fv = map.get("formatVersion");
        if (fv instanceof Number) {
            double fvValue = ((Number) fv).doubleValue();
            if (fvValue != Math.floor(fvValue)
                    || Double.isInfinite(fvValue)) {
                // 1.9 is not format 1; never truncate into trust.
                throw new IllegalArgumentException(ERR_INVALID);
            }
            m.formatVersion = (int) fvValue;
            // 1 = plain / .enc packages, 2 = chunked encrypted
            // packages (docs/package-encryption.md). Anything
            // else is a future format: refuse, never guess.
            if (m.formatVersion != SUPPORTED_FORMAT_VERSION
                    && m.formatVersion != 2) {
                throw new IllegalArgumentException(ERR_FORMAT);
            }
        } else {
            throw new IllegalArgumentException(ERR_INVALID);
        }

        m.undeclared = Boolean.TRUE.equals(map.get("undeclared"));
        if (m.undeclared && !stored) {
            // Only our own stored record may claim undeclared; a
            // package manifest must declare properly or be refused.
            throw new IllegalArgumentException(ERR_INVALID);
        }
        m.pkgId = cleanText(map.get("id"), 128);
        m.name = cleanText(map.get("name"), 80);
        if (m.name == null && !m.undeclared) {
            throw new IllegalArgumentException(ERR_INVALID);
        }
        m.version = cleanText(map.get("version"), 40);
        m.author = cleanText(map.get("author"), 80);
        m.description = cleanText(map.get("description"), 500, true);
        m.icon = cleanPath(map.get("icon"));
        m.entry = cleanPath(map.get("entry"));
        m.minAppVersion = cleanText(map.get("minAppVersion"), 40);
        if (m.minAppVersion != null
                && UpdateCheck.parseVersion(m.minAppVersion) == null) {
            m.minAppVersion = null; // unparseable: ignore, never guess
        }
        m.themeColor = normalizeThemeColor(
                cleanText(map.get("themeColor"), 16));

        Object perms = map.get("permissions");
        if (perms != null) {
            if (!(perms instanceof List)) {
                throw new IllegalArgumentException(ERR_INVALID);
            }
            Set<String> seenUnknown = new java.util.HashSet<>();
            for (Object item : (List<?>) perms) {
                if (!(item instanceof String)) continue;
                String rawPerm = ((String) item).trim();
                if (rawPerm.isEmpty()) continue;
                String canonical = PermissionCore.canonical(rawPerm);
                String perm = canonical != null ? canonical
                        : rawPerm.toLowerCase(Locale.ROOT);
                if (canonical != null) {
                    m.permissions.add(perm);
                } else if (seenUnknown.add(perm)) {
                    if (perm.length()
                            > MAX_UNKNOWN_PERMISSION_CHARS) {
                        perm = perm.substring(0,
                                MAX_UNKNOWN_PERMISSION_CHARS);
                    }
                    if (m.unknownPermissions.size()
                            < MAX_UNKNOWN_PERMISSIONS) {
                        if (!m.unknownPermissions.contains(perm)) {
                            m.unknownPermissions.add(perm);
                        }
                    } else {
                        m.unknownPermissionsOverflow++;
                    }
                }
            }
        }

        if (m.undeclared) {
            // Invariant: an undeclared record can never carry more
            // than the baseline, whatever the stored JSON says.
            m.permissions.clear();
            for (String p : UNDECLARED_DEFAULTS) m.permissions.add(p);
            m.unknownPermissions.clear();
            m.unknownPermissionsOverflow = 0;
        }
        Object lan = map.get("lan");
        if (lan instanceof java.util.Map) {
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> lanMap =
                    (java.util.Map<String, Object>) lan;
            m.lanSupported = Boolean.TRUE.equals(
                    lanMap.get("supported"));
            m.lanRequired = Boolean.TRUE.equals(
                    lanMap.get("required"));
            m.lanProtocol = cleanText(lanMap.get("protocol"), 80);
            if (m.lanRequired) m.lanSupported = true;
        }
        if (m.undeclared) {
            m.lanSupported = false;
            m.lanRequired = false;
            m.lanProtocol = null;
        }
        Object allowlist = map.get("networkAllowlist");
        if (allowlist instanceof List) {
            m.networkAllowlist = PermissionCore.normalizeAllowlist(
                    (List<?>) allowlist);
        }
        Object reasons = map.get("permissionReasons");
        if (reasons instanceof java.util.Map) {
            for (java.util.Map.Entry<?, ?> e
                    : ((java.util.Map<?, ?>) reasons).entrySet()) {
                String perm = PermissionCore.canonical(
                        String.valueOf(e.getKey()));
                String reason = cleanText(e.getValue(), 200);
                if (perm != null && reason != null) {
                    m.permissionReasons.put(perm, reason);
                }
            }
        }
        if (stored) {
            // User state: only our own profiles.json record may
            // carry it; a package manifest claiming granted/tiers
            // is ignored (never self-granting).
            Object g = map.get("granted");
            if (g instanceof java.util.Map) {
                m.granted = new java.util.LinkedHashMap<>();
                for (java.util.Map.Entry<?, ?> e
                        : ((java.util.Map<?, ?>) g).entrySet()) {
                    String perm = PermissionCore.canonical(
                            String.valueOf(e.getKey()));
                    if (perm != null && e.getValue() instanceof Boolean) {
                        m.granted.put(perm, (Boolean) e.getValue());
                    }
                }
            }
            Object t = map.get("tiers");
            if (t instanceof java.util.Map) {
                m.tiers = new java.util.LinkedHashMap<>();
                for (java.util.Map.Entry<?, ?> e
                        : ((java.util.Map<?, ?>) t).entrySet()) {
                    String perm = PermissionCore.canonical(
                            String.valueOf(e.getKey()));
                    Object v = e.getValue();
                    if (perm != null && ("always".equals(v)
                            || "session".equals(v)
                            || "once".equals(v))) {
                        m.tiers.put(perm, (String) v);
                    }
                }
            }
            Object ua = map.get("userAllowlist");
            if (ua instanceof List) {
                java.util.List<String> cleaned =
                        PermissionCore.normalizeAllowlist((List<?>) ua);
                if (cleaned != null) m.userAllowlist = cleaned;
            }
            Object log = map.get("accessLog");
            if (log instanceof List) {
                java.util.List<String> entries =
                        new java.util.ArrayList<>();
                for (Object item : (List<?>) log) {
                    if (item instanceof String
                            && ((String) item).length() <= 300) {
                        entries.add((String) item);
                    }
                }
                m.accessLog = PermissionCore.pruneLog(entries,
                        System.currentTimeMillis());
            }
        }
        if (m.undeclared) {
            m.networkAllowlist = null;
            m.permissionReasons.clear();
        }
        Object encryption = map.get("encryption");
        if (encryption != null) {
            parseEncryption(m, encryption);
        }
        Object prov = map.get("provenance");
        if (prov instanceof java.util.Map) {
            java.util.Map<?,?> pm=(java.util.Map<?,?>)prov;
            m.provAuthor=cleanText(pm.get("author"),80);
            m.provSource=cleanText(pm.get("source"),80);
            m.provSharedBy=cleanText(pm.get("sharedBy"),80);
            m.provSharedAt=cleanText(pm.get("sharedAt"),40);
            m.provSha256=cleanText(pm.get("packageSha256"),64);
            m.provDistributionId=cleanText(
                    pm.get("distributionId"),32);
        }
        // formatVersion discipline (docs/package-encryption.md):
        // 2 is exactly the chunked encrypted format, so a plain
        // or .enc package claiming 2 (or a chunked package
        // claiming 1) is a format this host does not understand.
        if ((m.formatVersion == 2) != m.isChunkedEncrypted()) {
            throw new IllegalArgumentException(ERR_FORMAT);
        }
        if (m.isChunkedEncrypted()
                && m.provDistributionId != null
                && !m.provDistributionId.equals(
                        m.encDistributionId)) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_INVALID);
        }
        return m;
    }

    boolean isEncrypted() {
        return encrypted;
    }

    /**
     * Validate the encryption block. Anything present but not
     * exactly the supported scheme is refused (never guessed at,
     * never silently treated as a plain package — that would
     * install .enc ciphertext as site files).
     */
    private static void parseEncryption(PackageManifest m,
                                        Object value) {
        if (!(value instanceof java.util.Map)) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_INVALID);
        }
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> enc =
                (java.util.Map<String, Object>) value;
        Object algorithm = enc.get("algorithm");
        if (!(algorithm instanceof String)
                || !PackageCrypto.ALGORITHM.equalsIgnoreCase(
                        ((String) algorithm).trim())) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_UNSUPPORTED);
        }
        Object version = enc.get("version");
        if (!(version instanceof Number)
                || ((Number) version).doubleValue()
                        != PackageCrypto.ENCRYPTION_VERSION) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_UNSUPPORTED);
        }
        m.encrypted = true;
        boolean chunked = enc.get("wrappedKey") != null
                || enc.get("encryptedFiles") != null
                || enc.get("kdf") instanceof java.util.Map;
        if (!chunked) {
            m.encFormat = "enc";
            Object nonceBytes = enc.get("nonceBytes");
            if (nonceBytes instanceof Number
                    && ((Number) nonceBytes).intValue()
                            != PackageCrypto.NONCE_BYTES) {
                throw new IllegalArgumentException(
                        PackageCrypto.ERR_ENC_INVALID);
            }
            Object tagBytes = enc.get("tagBytes");
            if (tagBytes instanceof Number
                    && ((Number) tagBytes).intValue()
                            != PackageCrypto.TAG_BYTES) {
                throw new IllegalArgumentException(
                        PackageCrypto.ERR_ENC_INVALID);
            }
            m.encKeyId = cleanText(enc.get("keyId"), 128);
            m.encAad = cleanText(enc.get("aad"), 256);
            m.encKdf = cleanText(enc.get("kdf"), 64);
            m.encSalt = cleanText(enc.get("salt"), 256);
            Object iterations = enc.get("iterations");
            if (iterations instanceof Number) {
                double v = ((Number) iterations).doubleValue();
                if (v != Math.floor(v) || v < 1
                        || v > 2_000_000) {
                    throw new IllegalArgumentException(
                            PackageCrypto.ERR_ENC_INVALID);
                }
                m.encIterations = (int) v;
            }
            if (m.encKdf != null) {
                if (!"PBKDF2-HMAC-SHA256".equalsIgnoreCase(m.encKdf)
                        && !"PBKDF2WithHmacSHA256"
                                .equalsIgnoreCase(m.encKdf)) {
                    throw new IllegalArgumentException(
                            PackageCrypto.ERR_ENC_UNSUPPORTED);
                }
                byte[] salt = PackageCrypto.decodeSalt(m.encSalt);
                if (salt == null || salt.length < 8) {
                    throw new IllegalArgumentException(
                            PackageCrypto.ERR_ENC_INVALID);
                }
            }
            return;
        }
        // Chunked tools format (docs/package-encryption.md).
        m.encFormat = "chunked";
        Object kdfObj = enc.get("kdf");
        if (!(kdfObj instanceof java.util.Map)) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_INVALID);
        }
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> kdf =
                (java.util.Map<String, Object>) kdfObj;
        if (!"HKDF-SHA256".equals(cleanText(kdf.get("name"), 64))) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_UNSUPPORTED);
        }
        m.encKdf = "HKDF-SHA256";
        m.encSalt = b64Field(kdf.get("salt"), 16);
        m.encWrappedKey = b64Field(enc.get("wrappedKey"),
                PackageCrypto.NONCE_BYTES + PackageCrypto.KEY_BYTES
                        + PackageCrypto.TAG_BYTES);
        m.encBaseNonce = b64Field(enc.get("baseNonce"),
                PackageCrypto.NONCE_BYTES);
        Object chunkSize = enc.get("chunkSize");
        m.encChunkSize = chunkSize instanceof Number
                ? ((Number) chunkSize).intValue() : 256 * 1024;
        if (m.encChunkSize < 16 * 1024
                || m.encChunkSize > 4 * 1024 * 1024) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_INVALID);
        }
        m.encBindingType = "key-file";
        Object bindingObj = enc.get("binding");
        if (bindingObj instanceof java.util.Map) {
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> binding =
                    (java.util.Map<String, Object>) bindingObj;
            String type = cleanText(binding.get("type"), 32);
            if (type != null) m.encBindingType = type;
            m.encFingerprintHash = cleanText(
                    binding.get("fingerprintHash"), 64);
        }
        if (!"key-file".equals(m.encBindingType)
                && !"device".equals(m.encBindingType)) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_INVALID);
        }
        if ("device".equals(m.encBindingType)
                && !isHexOfLength(m.encFingerprintHash, 64)) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_INVALID);
        }
        Object watermarkObj = enc.get("watermark");
        if (watermarkObj instanceof java.util.Map) {
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> watermark =
                    (java.util.Map<String, Object>) watermarkObj;
            m.encDistributionId = cleanText(
                    watermark.get("distributionId"), 32);
        }
        if (!isHexOfLength(m.encDistributionId, 32)) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_INVALID);
        }
        parseFileList(enc.get("encryptedFiles"), true,
                m.encEncryptedFiles);
        parseFileList(enc.get("plainFiles"), false,
                m.encPlainFiles);
        for (String f : m.encEncryptedFiles) {
            if (m.encPlainFiles.contains(f)) {
                throw new IllegalArgumentException(
                        PackageCrypto.ERR_ENC_INVALID);
            }
        }
    }

    private static boolean isHexOfLength(String s, int length) {
        if (s == null || s.length() != length) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    /** Strict base64 field of an exact decoded length. */
    private static String b64Field(Object value, int expectedLen) {
        String s = cleanText(value, 512);
        byte[] decoded = s == null ? null
                : PackageCrypto.tryBase64(s);
        if (decoded == null || decoded.length != expectedLen) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_INVALID);
        }
        return s;
    }

    /** Sorted, duplicate-free, safe relative paths (fileIndex in
     *  the chunk nonce/AAD is the position in encryptedFiles, so
     *  order is part of the format, not a nicety). */
    private static void parseFileList(Object value, boolean required,
                                      List<String> out) {
        if (value == null && !required) return;
        if (!(value instanceof List)
                || ((List<?>) value).size() > 10000) {
            throw new IllegalArgumentException(
                    PackageCrypto.ERR_ENC_INVALID);
        }
        String previous = null;
        for (Object item : (List<?>) value) {
            if (!(item instanceof String)) {
                throw new IllegalArgumentException(
                        PackageCrypto.ERR_ENC_INVALID);
            }
            String path = (String) item;
            if (!path.equals(cleanPath(path))
                    || MANIFEST_NAME.equals(path)
                    || (previous != null
                            && path.compareTo(previous) <= 0)) {
                throw new IllegalArgumentException(
                        PackageCrypto.ERR_ENC_INVALID);
            }
            out.add(path);
            previous = path;
        }
    }

    boolean isChunkedEncrypted() {
        return encrypted && "chunked".equals(encFormat);
    }

    /** Normalized JSON for profiles.json storage; parse(toJson())
     *  round-trips every field above. */
    String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        sb.append("\"formatVersion\":").append(formatVersion);
        if (undeclared) sb.append(",\"undeclared\":true");
        appendField(sb, "id", pkgId);
        appendField(sb, "name", name);
        appendField(sb, "version", version);
        appendField(sb, "author", author);
        appendField(sb, "description", description);
        appendField(sb, "icon", icon);
        appendField(sb, "entry", entry);
        sb.append(",\"permissions\":[");
        boolean first = true;
        for (String perm : ALL_PERMISSIONS) {
            if (!permissions.contains(perm)) continue;
            if (!first) sb.append(',');
            sb.append(quote(perm));
            first = false;
        }
        for (String perm : unknownPermissions) {
            if (!first) sb.append(',');
            sb.append(quote(perm));
            first = false;
        }
        sb.append(']');
        sb.append(",\"lan\":{\"supported\":").append(lanSupported)
                .append(",\"required\":").append(lanRequired);
        if (lanProtocol != null) {
            sb.append(",\"protocol\":").append(quote(lanProtocol));
        }
        sb.append('}');
        appendField(sb, "minAppVersion", minAppVersion);
        appendField(sb, "themeColor", themeColor);
        if (encrypted && isChunkedEncrypted()) {
            sb.append(",\"encryption\":{\"algorithm\":")
                    .append(quote(PackageCrypto.ALGORITHM))
                    .append(",\"version\":")
                    .append(PackageCrypto.ENCRYPTION_VERSION)
                    .append(",\"kdf\":{\"name\":\"HKDF-SHA256\"");
            appendField(sb, "salt", encSalt);
            sb.append('}');
            appendField(sb, "wrappedKey", encWrappedKey);
            appendField(sb, "baseNonce", encBaseNonce);
            sb.append(",\"chunkSize\":").append(encChunkSize);
            sb.append(",\"binding\":{\"type\":")
                    .append(quote(encBindingType));
            appendField(sb, "fingerprintHash", encFingerprintHash);
            sb.append('}');
            sb.append(",\"watermark\":{\"distributionId\":")
                    .append(quote(encDistributionId)).append('}');
            appendFileList(sb, "encryptedFiles", encEncryptedFiles);
            appendFileList(sb, "plainFiles", encPlainFiles);
            sb.append('}');
        } else if (encrypted) {
            // The key itself is never stored here (KeyVault holds
            // it device-bound); this block only records that the
            // installed package was an encrypted official one, so
            // the confirm-vs-content binding covers it too.
            sb.append(",\"encryption\":{\"algorithm\":")
                    .append(quote(PackageCrypto.ALGORITHM))
                    .append(",\"version\":")
                    .append(PackageCrypto.ENCRYPTION_VERSION);
            appendField(sb, "keyId", encKeyId);
            appendField(sb, "aad", encAad);
            appendField(sb, "kdf", encKdf);
            appendField(sb, "salt", encSalt);
            if (encIterations > 0) {
                sb.append(",\"iterations\":").append(encIterations);
            }
            sb.append('}');
        }
        if (networkAllowlist != null) {
            appendFileList(sb, "networkAllowlist", networkAllowlist);
        }
        if (!permissionReasons.isEmpty()) {
            sb.append(",\"permissionReasons\":{");
            boolean firstReason = true;
            for (java.util.Map.Entry<String, String> e
                    : permissionReasons.entrySet()) {
                if (!firstReason) sb.append(',');
                sb.append(quote(e.getKey())).append(':')
                        .append(quote(e.getValue()));
                firstReason = false;
            }
            sb.append('}');
        }
        if (granted != null) {
            sb.append(",\"granted\":{");
            boolean firstGranted = true;
            for (java.util.Map.Entry<String, Boolean> e
                    : granted.entrySet()) {
                if (!firstGranted) sb.append(',');
                sb.append(quote(e.getKey())).append(':')
                        .append(e.getValue());
                firstGranted = false;
            }
            sb.append('}');
        }
        if (tiers != null) {
            sb.append(",\"tiers\":{");
            boolean firstTier = true;
            for (java.util.Map.Entry<String, String> e
                    : tiers.entrySet()) {
                if (!firstTier) sb.append(',');
                sb.append(quote(e.getKey())).append(':')
                        .append(quote(e.getValue()));
                firstTier = false;
            }
            sb.append('}');
        }
        if (userAllowlist != null && !userAllowlist.isEmpty()) {
            appendFileList(sb, "userAllowlist", userAllowlist);
        }
        if (accessLog != null && !accessLog.isEmpty()) {
            appendFileList(sb, "accessLog", accessLog);
        }
        sb.append('}');
        return sb.toString();
    }

    private static void appendFileList(StringBuilder sb, String key,
                                       List<String> files) {
        sb.append(',').append(quote(key)).append(":[");
        for (int i = 0; i < files.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(quote(files.get(i)));
        }
        sb.append(']');
    }

    private static void appendField(StringBuilder sb, String key,
                                    String value) {
        if (value == null) return;
        sb.append(',').append(quote(key)).append(':')
                .append(quote(value));
    }

    static String quote(String s) {
        StringBuilder sb = new StringBuilder();
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(
                                Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    /** Trimmed, length-capped string field; null when absent/blank.
     *  Control / bidi-override characters are stripped so a package
     *  name cannot spoof the confirmation dialog, and truncation
     *  never splits a surrogate pair. */
    private static String cleanText(Object value, int maxLength) {
        return cleanText(value, maxLength, false);
    }

    private static String cleanText(Object value, int maxLength,
                                    boolean allowNewline) {
        if (!(value instanceof String)) return null;
        String raw = (String) value;
        StringBuilder sb = new StringBuilder(
                Math.min(raw.length(), maxLength + 16));
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (allowNewline && c == '\n') {
                sb.append(c);
                continue;
            }
            if (c < 0x20 || c == 0x7F
                    || (c >= 0x202A && c <= 0x202E)
                    || (c >= 0x2066 && c <= 0x2069)
                    || c == 0xFEFF) {
                continue;
            }
            sb.append(c);
            if (sb.length() > maxLength + 1) break;
        }
        String s = sb.toString().trim();
        if (s.isEmpty()) return null;
        if (s.length() > maxLength) {
            s = s.substring(0, maxLength);
            if (Character.isHighSurrogate(s.charAt(s.length() - 1))) {
                s = s.substring(0, s.length() - 1);
            }
            s = s.trim();
        }
        return s.isEmpty() ? null : s;
    }

    /** Package-relative path or null: absolute paths, drive letters,
     *  NUL and ".." segments are rejected (same rule as Importer). */
    private static String cleanPath(Object value) {
        String s = cleanText(value, 300);
        if (s == null) return null;
        s = s.replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        if (s.isEmpty() || s.startsWith("/") || s.indexOf('\0') >= 0) {
            return null;
        }
        if (s.length() >= 2 && s.charAt(1) == ':'
                && Character.isLetter(s.charAt(0))) {
            return null;
        }
        for (String seg : s.split("/")) {
            if (seg.equals("..")) return null;
        }
        return s;
    }

    /** "#rgb" / "#rrggbb" -> "#rrggbb" lowercase, else null. */
    static String normalizeThemeColor(String color) {
        if (color == null) return null;
        String s = color.trim().toLowerCase(Locale.ROOT);
        if (!s.startsWith("#")) return null;
        String hex = s.substring(1);
        if (hex.length() == 3) {
            StringBuilder sb = new StringBuilder("#");
            for (int i = 0; i < 3; i++) {
                char c = hex.charAt(i);
                if (!isHex(c)) return null;
                sb.append(c).append(c);
            }
            return sb.toString();
        }
        if (hex.length() == 6) {
            for (int i = 0; i < 6; i++) {
                if (!isHex(hex.charAt(i))) return null;
            }
            return s;
        }
        return null;
    }

    private static boolean isHex(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
    }

    /**
     * Minimal JSON reader (objects, arrays, strings with escapes,
     * numbers, booleans, null) — just enough for manifest.json,
     * with depth/size sanity so a hostile manifest cannot blow the
     * stack. Values map to Map/List/String/Double/Boolean/null.
     */
    private static final class JsonReader {
        private final String text;
        private int pos;

        JsonReader(String text) {
            if (text == null || text.length() > 1024 * 1024) {
                throw new IllegalArgumentException("size");
            }
            this.text = text;
        }

        Object readValue() {
            Object value = readValue(0);
            skipWhitespace();
            if (pos != text.length()) {
                throw new IllegalArgumentException("trailing");
            }
            return value;
        }

        private Object readValue(int depth) {
            if (depth > 32) {
                throw new IllegalArgumentException("depth");
            }
            skipWhitespace();
            if (pos >= text.length()) {
                throw new IllegalArgumentException("eof");
            }
            char c = text.charAt(pos);
            switch (c) {
                case '{': return readObject(depth);
                case '[': return readArray(depth);
                case '"': return readString();
                case 't': expect("true"); return Boolean.TRUE;
                case 'f': expect("false"); return Boolean.FALSE;
                case 'n': expect("null"); return null;
                default: return readNumber();
            }
        }

        private java.util.Map<String, Object> readObject(int depth) {
            java.util.Map<String, Object> map =
                    new java.util.LinkedHashMap<>();
            pos++; // {
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                String key = readString();
                skipWhitespace();
                if (!peek(':')) {
                    throw new IllegalArgumentException("colon");
                }
                pos++;
                map.put(key, readValue(depth + 1));
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                    continue;
                }
                if (peek('}')) {
                    pos++;
                    return map;
                }
                throw new IllegalArgumentException("object");
            }
        }

        private List<Object> readArray(int depth) {
            List<Object> list = new ArrayList<>();
            pos++; // [
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (true) {
                list.add(readValue(depth + 1));
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                    continue;
                }
                if (peek(']')) {
                    pos++;
                    return list;
                }
                throw new IllegalArgumentException("array");
            }
        }

        private String readString() {
            if (!peek('"')) {
                throw new IllegalArgumentException("string");
            }
            pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < text.length()) {
                char c = text.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (pos >= text.length()) break;
                    char esc = text.charAt(pos++);
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 > text.length()) {
                                throw new IllegalArgumentException(
                                        "unicode");
                            }
                            sb.append((char) Integer.parseInt(
                                    text.substring(pos, pos + 4), 16));
                            pos += 4;
                            break;
                        default:
                            throw new IllegalArgumentException(
                                    "escape");
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("unterminated");
        }

        private Double readNumber() {
            int start = pos;
            while (pos < text.length()
                    && "-+0123456789.eE".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
            if (start == pos) {
                throw new IllegalArgumentException("value");
            }
            try {
                return Double.valueOf(text.substring(start, pos));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("number");
            }
        }

        private void expect(String literal) {
            if (!text.startsWith(literal, pos)) {
                throw new IllegalArgumentException("literal");
            }
            pos += literal.length();
        }

        private boolean peek(char c) {
            return pos < text.length() && text.charAt(pos) == c;
        }

        private void skipWhitespace() {
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }
    }
}

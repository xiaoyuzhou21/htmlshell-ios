// 星坞 StarDock — package permission core.
//
// Pure C (no Foundation/UIKit) so the canonical permission table,
// sensitive/default sets, tier defaults and the effective-mask
// algebra are host-testable (tests/test_permissions_core.c) and
// shared verbatim by main.m. This is the single source of truth
// for the permission enum on iOS; keep the name order in sync with
// api/permission-core.js PERMISSIONS (bit positions are internal
// only and never persisted — profiles store permission names).
//
// Model (unchanged from the array-based implementation):
//   effective = declared ∩ granted, where a missing granted entry
//   means granted (legacy migration) and an explicit NO revokes.
//   Content with no manifest declaration runs with the undeclared
//   defaults (network + storage) only; undeclared = denied, and
//   having no manifest never grants more than declaring.
// The mask form exists so the runtime gate is an O(1) bit test
// instead of rebuilding the effective array on every check; the
// caller caches one mask per (profile, generation) and bumps the
// generation on every profile mutation (see saveProfiles), so a
// revocation can never be served from a stale mask.
#ifndef HS_PERMISSION_CORE_H
#define HS_PERMISSION_CORE_H

#include <stdint.h>
#include <string.h>

#ifdef __cplusplus
extern "C" {
#endif

#define HS_PERM_COUNT 16

// Canonical order == api/permission-core.js PERMISSIONS.
static const char *const hs_perm_names[HS_PERM_COUNT] = {
    "network", "lan", "storage", "camera", "microphone",
    "location", "clipboard", "downloads", "notifications",
    "sensors", "bluetooth", "nfc", "secureStore",
    "backgroundSync", "files", "photos",
};

enum {
    HS_PERM_NETWORK = 0,
    HS_PERM_LAN = 1,
    HS_PERM_STORAGE = 2,
    HS_PERM_CAMERA = 3,
    HS_PERM_MICROPHONE = 4,
    HS_PERM_LOCATION = 5,
    HS_PERM_CLIPBOARD = 6,
    HS_PERM_DOWNLOADS = 7,
    HS_PERM_NOTIFICATIONS = 8,
    HS_PERM_SENSORS = 9,
    HS_PERM_BLUETOOTH = 10,
    HS_PERM_NFC = 11,
    HS_PERM_SECURE_STORE = 12,
    HS_PERM_BACKGROUND_SYNC = 13,
    HS_PERM_FILES = 14,
    HS_PERM_PHOTOS = 15,
};

typedef uint32_t HSPermMask;

static inline HSPermMask hs_perm_bit(int index) {
    if (index < 0 || index >= HS_PERM_COUNT) return 0;
    return (HSPermMask)1u << index;
}

// Exact canonical name -> index, or -1. Case folding / trimming of
// manifest input stays with the caller (HSCanonicalPermission).
static inline int hs_perm_index(const char *name) {
    if (!name) return -1;
    for (int i = 0; i < HS_PERM_COUNT; i++)
        if (strcmp(name, hs_perm_names[i]) == 0) return i;
    return -1;
}

static inline int hs_perm_mask_allows(HSPermMask mask, int index) {
    HSPermMask bit = hs_perm_bit(index);
    return bit != 0 && (mask & bit) != 0;
}

// Baseline for content with no manifest declaration: network +
// profile-isolated storage only (three platforms agree).
static inline HSPermMask hs_perm_undeclared_default_mask(void) {
    return hs_perm_bit(HS_PERM_NETWORK) | hs_perm_bit(HS_PERM_STORAGE);
}

// Sensitive = canonical and not in the undeclared baseline; these
// are the permissions the import confirmation calls out.
static inline HSPermMask hs_perm_all_mask(void) {
    return ((HSPermMask)1u << HS_PERM_COUNT) - 1u;
}

static inline HSPermMask hs_perm_sensitive_mask(void) {
    return hs_perm_all_mask() & ~hs_perm_undeclared_default_mask();
}

static inline int hs_perm_is_sensitive(int index) {
    return hs_perm_mask_allows(hs_perm_sensitive_mask(), index);
}

// effective = declared minus explicitly revoked. Bits outside the
// canonical range are dropped so a corrupt stored set can never
// widen access.
static inline HSPermMask hs_perm_effective_mask(HSPermMask declared,
                                                HSPermMask revoked) {
    return (declared & ~revoked) & hs_perm_all_mask();
}

// Default confirmation tier per permission:
//   0 always  — declared is enough (network/lan/storage/downloads/
//               backgroundSync)
//   1 session — ask once per page session
//   2 once    — ask for every use (hardware / precise location)
enum {
    HS_PERM_TIER_ALWAYS = 0,
    HS_PERM_TIER_SESSION = 1,
    HS_PERM_TIER_ONCE = 2,
};

static inline int hs_perm_default_tier(int index) {
    switch (index) {
        case HS_PERM_CAMERA:
        case HS_PERM_MICROPHONE:
        case HS_PERM_LOCATION:
        case HS_PERM_BLUETOOTH:
        case HS_PERM_NFC:
            return HS_PERM_TIER_ONCE;
        case HS_PERM_CLIPBOARD:
        case HS_PERM_NOTIFICATIONS:
        case HS_PERM_SENSORS:
        case HS_PERM_FILES:
        case HS_PERM_PHOTOS:
        case HS_PERM_SECURE_STORE:
            return HS_PERM_TIER_SESSION;
        default:
            return HS_PERM_TIER_ALWAYS;
    }
}

#ifdef __cplusplus
}
#endif

#endif // HS_PERMISSION_CORE_H

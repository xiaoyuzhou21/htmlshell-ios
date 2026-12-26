// Host-side unit tests for HSPermissionCore.h (canonical table,
// undeclared defaults, sensitive set, effective-mask algebra,
// tier defaults). Equivalence target: the previous array-based
// HSProfileEffectivePermissions semantics.
#include <stdio.h>
#include "../HSPermissionCore.h"

static int failures = 0;
#define CHECK(cond, msg) do { \
    if (!(cond)) { printf("FAIL %s\n", msg); failures++; } \
    else printf("OK   %s\n", msg); \
} while (0)

int main(void) {
    // Canonical table: 16 unique names, index round-trips.
    int unique = 1;
    for (int i = 0; i < HS_PERM_COUNT; i++) {
        if (hs_perm_index(hs_perm_names[i]) != i) unique = 0;
        for (int j = i + 1; j < HS_PERM_COUNT; j++)
            if (strcmp(hs_perm_names[i], hs_perm_names[j]) == 0)
                unique = 0;
    }
    CHECK(unique, "16 canonical names unique + index round-trip");
    CHECK(hs_perm_index("Network") == -1, "index is exact-case");
    CHECK(hs_perm_index("root") == -1, "unknown permission rejected");
    CHECK(hs_perm_index(NULL) == -1, "NULL rejected");

    // Undeclared defaults are exactly network+storage.
    HSPermMask dflt = hs_perm_undeclared_default_mask();
    CHECK(hs_perm_mask_allows(dflt, HS_PERM_NETWORK) &&
          hs_perm_mask_allows(dflt, HS_PERM_STORAGE),
          "undeclared defaults include network+storage");
    int only_two = 1;
    for (int i = 0; i < HS_PERM_COUNT; i++)
        if (i != HS_PERM_NETWORK && i != HS_PERM_STORAGE &&
            hs_perm_mask_allows(dflt, i)) only_two = 0;
    CHECK(only_two, "undeclared defaults grant nothing else");

    // Sensitive = canonical minus baseline.
    CHECK(!hs_perm_is_sensitive(HS_PERM_NETWORK) &&
          !hs_perm_is_sensitive(HS_PERM_STORAGE) &&
          hs_perm_is_sensitive(HS_PERM_CAMERA) &&
          hs_perm_is_sensitive(HS_PERM_LAN),
          "sensitive set excludes baseline only");
    CHECK(!hs_perm_is_sensitive(-1) && !hs_perm_is_sensitive(99),
          "out-of-range index is not sensitive");

    // Effective = declared minus revoked; stray bits dropped.
    HSPermMask declared = hs_perm_bit(HS_PERM_NETWORK) |
                          hs_perm_bit(HS_PERM_CAMERA) |
                          hs_perm_bit(HS_PERM_LAN);
    HSPermMask eff = hs_perm_effective_mask(
        declared, hs_perm_bit(HS_PERM_CAMERA));
    CHECK(hs_perm_mask_allows(eff, HS_PERM_NETWORK) &&
          hs_perm_mask_allows(eff, HS_PERM_LAN) &&
          !hs_perm_mask_allows(eff, HS_PERM_CAMERA),
          "revoked permission removed, others kept");
    CHECK(hs_perm_effective_mask(0xFFFFFFFFu, 0) ==
              hs_perm_all_mask(),
          "stray bits outside canonical range dropped");
    CHECK(hs_perm_effective_mask(0, 0) == 0,
          "nothing declared = nothing effective");
    CHECK(!hs_perm_mask_allows(eff, -1) &&
          !hs_perm_mask_allows(0xFFFFFFFFu, 99),
          "out-of-range check never allows");

    // Tier defaults match the previous HSDefaultTier table.
    CHECK(hs_perm_default_tier(HS_PERM_CAMERA) == HS_PERM_TIER_ONCE &&
          hs_perm_default_tier(HS_PERM_LOCATION) == HS_PERM_TIER_ONCE &&
          hs_perm_default_tier(HS_PERM_NFC) == HS_PERM_TIER_ONCE,
          "hardware/location default to once");
    CHECK(hs_perm_default_tier(HS_PERM_CLIPBOARD) ==
              HS_PERM_TIER_SESSION &&
          hs_perm_default_tier(HS_PERM_SECURE_STORE) ==
              HS_PERM_TIER_SESSION,
          "clipboard/secureStore default to session");
    CHECK(hs_perm_default_tier(HS_PERM_NETWORK) ==
              HS_PERM_TIER_ALWAYS &&
          hs_perm_default_tier(HS_PERM_LAN) == HS_PERM_TIER_ALWAYS &&
          hs_perm_default_tier(HS_PERM_DOWNLOADS) ==
              HS_PERM_TIER_ALWAYS,
          "network/lan/downloads default to always");

    if (failures) { printf("%d FAILURE(S)\n", failures); return 1; }
    printf("ALL PERMISSION CORE CHECKS OK\n");
    return 0;
}

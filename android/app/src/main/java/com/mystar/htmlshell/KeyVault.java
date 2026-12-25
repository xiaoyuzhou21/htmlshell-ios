/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Device-bound storage for official-package licence keys (1.8.2).
 *
 * A resolved 32-byte package key is never stored in plaintext: it is
 * wrapped (AES-256-GCM) under a key that lives only inside the
 * Android Keystore of THIS device, and the wrapped blob
 * (base64(iv || ciphertext+tag)) is kept in a private
 * SharedPreferences file that is excluded from backup / device
 * transfer (res/xml/backup_rules.xml, data_extraction_rules.xml).
 *
 * Consequences, by design:
 *  - Copying the encrypted package to another device: no stored
 *    key there, so import asks for the .key file / key code again
 *    and explains the licence is not on that device.
 *  - Copying app data (or a wrapped blob) to another device: the
 *    Keystore wrapping key does not travel, unwrapping fails, the
 *    entry is dropped and the user gets the same re-enter prompt
 *    (reported as INVALIDATED, not silently ignored).
 *  - Uninstall / clear-data destroys the Keystore key, so stored
 *    licences are gone with it.
 *
 * Ordinary (unencrypted) packages never touch this class.
 */
final class KeyVault {

    private static final String PREFS = "stardock_pkg_keys";
    private static final String WRAP_ALIAS = "stardock-pkg-wrap-v1";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    enum State {
        /** A usable key was unwrapped. */
        FOUND,
        /** Nothing stored for this package on this device. */
        NONE,
        /** A blob exists but cannot be unwrapped here (copied from
         *  another device, Keystore key lost/rotated, corrupt).
         *  The entry has been dropped; ask the user to re-enter. */
        INVALIDATED
    }

    static final class Result {
        final State state;
        /** Non-null only when state == FOUND. Caller wipes it. */
        final byte[] key;

        Result(State state, byte[] key) {
            this.state = state;
            this.key = key;
        }
    }

    private final SharedPreferences prefs;

    KeyVault(Context context) {
        prefs = context.getSharedPreferences(PREFS,
                Context.MODE_PRIVATE);
    }

    /** Store (or replace) the resolved key for a storage id. */
    synchronized boolean put(String storageId, byte[] key) {
        if (storageId == null || key == null
                || key.length != PackageCrypto.KEY_BYTES) {
            return false;
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, wrapKey());
            byte[] iv = cipher.getIV();
            byte[] sealed = cipher.doFinal(key);
            byte[] blob = new byte[iv.length + sealed.length];
            System.arraycopy(iv, 0, blob, 0, iv.length);
            System.arraycopy(sealed, 0, blob, iv.length,
                    sealed.length);
            return prefs.edit().putString(storageId,
                    Base64.encodeToString(blob, Base64.NO_WRAP))
                    .commit();
        } catch (Throwable e) {
            return false;
        }
    }

    /** Unwrap the stored key for a storage id, if any. */
    synchronized Result get(String storageId) {
        if (storageId == null) return new Result(State.NONE, null);
        String stored;
        try {
            stored = prefs.getString(storageId, null);
        } catch (Throwable e) {
            stored = null;
        }
        if (stored == null) return new Result(State.NONE, null);
        try {
            byte[] blob = Base64.decode(stored, Base64.NO_WRAP);
            if (blob.length <= IV_BYTES) {
                throw new IllegalArgumentException("short blob");
            }
            byte[] iv = Arrays.copyOfRange(blob, 0, IV_BYTES);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, wrapKey(),
                    new GCMParameterSpec(TAG_BITS, iv));
            byte[] key = cipher.doFinal(blob, IV_BYTES,
                    blob.length - IV_BYTES);
            if (key.length != PackageCrypto.KEY_BYTES) {
                PackageCrypto.wipe(key);
                throw new IllegalArgumentException("bad key size");
            }
            return new Result(State.FOUND, key);
        } catch (Throwable e) {
            // Bound to another device / Keystore key gone: the
            // blob can never become usable here. Drop it so the
            // next import takes the clean "enter key" path, and
            // tell the caller so it can show the invalidated hint.
            try {
                prefs.edit().remove(storageId).apply();
            } catch (Throwable ignored) {
            }
            return new Result(State.INVALIDATED, null);
        }
    }

    synchronized void remove(String storageId) {
        if (storageId == null) return;
        try {
            prefs.edit().remove(storageId).apply();
        } catch (Throwable ignored) {
        }
    }

    /** The Keystore wrapping key, created on first use. It never
     *  leaves the Keystore (no export, no backup). */
    private SecretKey wrapKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key existing = store.getKey(WRAP_ALIAS, null);
        if (existing instanceof SecretKey) {
            return (SecretKey) existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(WRAP_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT
                        | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(
                        KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }

}

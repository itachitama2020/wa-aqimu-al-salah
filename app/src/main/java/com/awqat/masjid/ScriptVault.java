package com.awqat.masjid;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Only the sealed pairing is persisted, outside all exported preference stores. */
final class ScriptVault {
    private static final String ALIAS = "awqat.script.pairing.v1";
    private static final String PROVIDER = "AndroidKeyStore";
    private static final int IV_BYTES = 12;
    private static final int KEY_BYTES = 32;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private final KeySource source;

    interface KeySource {
        SecretKey load(boolean create) throws GeneralSecurityException, IOException;
    }

    ScriptVault() { this(ScriptVault::androidKey); }
    ScriptVault(KeySource source) { this.source = source; }

    static String newKey() {
        byte[] bytes = new byte[KEY_BYTES];
        new SecureRandom().nextBytes(bytes);
        return ENCODER.encodeToString(bytes);
    }

    static String authKey(String recovery) {
        if (!validKey(recovery)) return "";
        return ScriptDriveStorage.authKeyHex(Base64.getUrlDecoder().decode(recovery));
    }

    static boolean validKey(String key) {
        if (key == null || !key.matches("[a-zA-Z0-9_-]{43}")) return false;
        return ENCODER.encodeToString(Base64.getUrlDecoder().decode(key)).equals(key);
    }

    static final class Pair {
        final String url;
        final String key;
        Pair(String url, String key) {
            if (url == null || !ScriptDriveStorage.validEndpoint(url) || !validKey(key)) {
                throw new IllegalArgumentException("Invalid pairing");
            }
            this.url = url;
            this.key = key;
        }

        DriveCloudStorage storage() {
            return new ScriptDriveStorage(url, Base64.getUrlDecoder().decode(key));
        }
    }

    String seal(Pair pair) throws GeneralSecurityException, IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, source.load(true));
        byte[] iv = cipher.getIV();
        if (iv.length != IV_BYTES) throw new GeneralSecurityException("Unexpected IV size");
        byte[] encrypted = cipher.doFinal((pair.url + "\n" + pair.key).getBytes(StandardCharsets.UTF_8));
        byte[] combined = Arrays.copyOf(iv, iv.length + encrypted.length);
        System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
        return ENCODER.encodeToString(combined);
    }

    Pair open(String sealed) throws GeneralSecurityException, IOException {
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(sealed);
            if (bytes.length <= IV_BYTES + 16) throw new GeneralSecurityException("Missing pairing");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, source.load(false), new GCMParameterSpec(128, bytes, 0, IV_BYTES));
            byte[] clear = cipher.doFinal(bytes, IV_BYTES, bytes.length - IV_BYTES);
            String[] parts = new String(clear, StandardCharsets.UTF_8).split("\n", 2);
            if (parts.length != 2) throw new GeneralSecurityException("Invalid pairing");
            return new Pair(parts[0], parts[1]);
        } catch (IllegalArgumentException rejected) {
            throw new GeneralSecurityException("Invalid pairing", rejected);
        }
    }

    private static synchronized SecretKey androidKey(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        if (store.getKey(ALIAS, null) instanceof SecretKey existing) return existing;
        if (!create) throw new GeneralSecurityException("Missing pairing key");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
}

package com.marketscout.alert;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

@Service
public class CryptoService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH = 12; // 96-bit recommended nonce
    private static final int GCM_TAG_LENGTH = 128; // 128-bit authentication tag

    private final String currentKeyId;
    private final SecretKey currentKey;
    private final Map<String, SecretKey> keysById = new HashMap<>();
    private final SecureRandom secureRandom = new SecureRandom();

    public CryptoService(
            @Value("${app.encryption.key:}") String currentKeyBase64,
            @Value("${app.encryption.key-id:k1}") String currentKeyId,
            @Value("${app.encryption.previous-keys:}") String previousKeysConfig
    ) {
        this.currentKeyId = (currentKeyId != null && !currentKeyId.isBlank()) ? currentKeyId.trim() : "k1";

        if (currentKeyBase64 != null && !currentKeyBase64.isBlank()) {
            this.currentKey = parseKey(currentKeyBase64.trim());
            this.keysById.put(this.currentKeyId, this.currentKey);
        } else {
            this.currentKey = null;
        }

        if (previousKeysConfig != null && !previousKeysConfig.isBlank()) {
            String[] pairs = previousKeysConfig.split(",");
            for (String pair : pairs) {
                if (pair.contains(":")) {
                    String[] parts = pair.trim().split(":", 2);
                    if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
                        this.keysById.put(parts[0].trim(), parseKey(parts[1].trim()));
                    }
                }
            }
        }
    }

    public byte[] encrypt(String plaintext) {
        if (currentKey == null) {
            throw new CryptoException("Encryption key is not configured");
        }
        if (plaintext == null) {
            throw new IllegalArgumentException("Plaintext cannot be null");
        }

        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, currentKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] keyIdBytes = currentKeyId.getBytes(StandardCharsets.UTF_8);
            if (keyIdBytes.length > 255) {
                throw new IllegalStateException("Key ID too long");
            }

            byte[] result = new byte[1 + keyIdBytes.length + iv.length + ciphertext.length];
            result[0] = (byte) keyIdBytes.length;
            System.arraycopy(keyIdBytes, 0, result, 1, keyIdBytes.length);
            System.arraycopy(iv, 0, result, 1 + keyIdBytes.length, iv.length);
            System.arraycopy(ciphertext, 0, result, 1 + keyIdBytes.length + iv.length, ciphertext.length);

            return result;
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Failed to encrypt data: " + e.getMessage(), e);
        }
    }

    public String decrypt(byte[] encryptedBytes) {
        if (encryptedBytes == null || encryptedBytes.length < 1 + GCM_IV_LENGTH + 16) {
            throw new CryptoException("Invalid encrypted payload: data too short");
        }

        int keyIdLen = encryptedBytes[0] & 0xFF;
        if (encryptedBytes.length < 1 + keyIdLen + GCM_IV_LENGTH + 16) {
            throw new CryptoException("Invalid encrypted payload: format mismatch");
        }

        String keyId = new String(encryptedBytes, 1, keyIdLen, StandardCharsets.UTF_8);
        SecretKey key = keysById.get(keyId);
        if (key == null) {
            throw new CryptoException("Unknown key ID: " + keyId);
        }

        int ivOffset = 1 + keyIdLen;
        byte[] iv = new byte[GCM_IV_LENGTH];
        System.arraycopy(encryptedBytes, ivOffset, iv, 0, GCM_IV_LENGTH);

        int ciphertextOffset = ivOffset + GCM_IV_LENGTH;
        int ciphertextLen = encryptedBytes.length - ciphertextOffset;

        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            byte[] decrypted = cipher.doFinal(encryptedBytes, ciphertextOffset, ciphertextLen);
            return new String(decrypted, StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw new CryptoException("Decryption failed: bad authentication tag (tampered or wrong key)", e);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("Decryption error: " + e.getMessage(), e);
        }
    }

    private SecretKey parseKey(String base64) {
        try {
            byte[] bytes = Base64.getDecoder().decode(base64);
            if (bytes.length != 32) {
                throw new IllegalArgumentException("Encryption key must be 256 bits (32 bytes), found " + bytes.length);
            }
            return new SecretKeySpec(bytes, "AES");
        } catch (IllegalArgumentException e) {
            throw new CryptoException("Invalid base64 encryption key: " + e.getMessage(), e);
        }
    }
}

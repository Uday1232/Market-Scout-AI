package com.marketscout.alert;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CryptoServiceTest {

    private static final String KEY_K1 = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="; // 32 bytes
    private static final String KEY_K0 = "ZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXowMTIzNDU2Nzg="; // 32 bytes
    private static final String KEY_WRONG = "YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXowMTIzNDU="; // 32 bytes

    private CryptoService cryptoService;

    @BeforeEach
    void setUp() {
        cryptoService = new CryptoService(KEY_K1, "k1", "k0:" + KEY_K0);
    }

    @Test
    @DisplayName("Should successfully encrypt and decrypt with current key")
    void encryptDecryptSuccess() {
        String secret = "https://hooks.slack.com/services/T123/B456/7890abcdef";
        byte[] encrypted = cryptoService.encrypt(secret);

        assertThat(encrypted).isNotNull();
        assertThat(encrypted.length).isGreaterThan(16);

        String decrypted = cryptoService.decrypt(encrypted);
        assertThat(decrypted).isEqualTo(secret);
    }

    @Test
    @DisplayName("Encrypting the same plaintext twice must use random 12-byte nonces producing different ciphertexts")
    void nonceUniqueness() {
        String secret = "https://hooks.slack.com/services/T123/B456/7890abcdef";
        byte[] enc1 = cryptoService.encrypt(secret);
        byte[] enc2 = cryptoService.encrypt(secret);

        assertThat(enc1).isNotEqualTo(enc2);
        assertThat(cryptoService.decrypt(enc1)).isEqualTo(secret);
        assertThat(cryptoService.decrypt(enc2)).isEqualTo(secret);
    }

    @Test
    @DisplayName("Tampered ciphertext or auth tag must throw CryptoException")
    void tamperedCiphertextFails() {
        String secret = "https://hooks.slack.com/services/T123/B456/7890abcdef";
        byte[] encrypted = cryptoService.encrypt(secret);

        // Tamper with the last byte (part of GCM tag)
        encrypted[encrypted.length - 1] ^= 0x01;

        assertThatThrownBy(() -> cryptoService.decrypt(encrypted))
                .isInstanceOf(CryptoException.class)
                .hasMessageContaining("tag");
    }

    @Test
    @DisplayName("Decrypting with an unknown key id must throw CryptoException")
    void unknownKeyIdFails() {
        CryptoService otherService = new CryptoService(KEY_WRONG, "k_unknown", "");
        byte[] encrypted = otherService.encrypt("https://hooks.slack.com/services/T1/B2/secret");

        assertThatThrownBy(() -> cryptoService.decrypt(encrypted))
                .isInstanceOf(CryptoException.class)
                .hasMessageContaining("Unknown key ID");
    }

    @Test
    @DisplayName("Decrypting payload encrypted with rotated older key k0 must succeed")
    void keyRotationSupported() {
        CryptoService olderService = new CryptoService(KEY_K0, "k0", "");
        byte[] encryptedWithK0 = olderService.encrypt("https://hooks.slack.com/services/T00/B00/olderSecret");

        // cryptoService has k1 as current, and k0 as previous
        String decrypted = cryptoService.decrypt(encryptedWithK0);
        assertThat(decrypted).isEqualTo("https://hooks.slack.com/services/T00/B00/olderSecret");
    }

    @Test
    @DisplayName("Edge cases: unconfigured key, null plaintext, and invalid payload formats")
    void cryptoEdgeCases() {
        CryptoService noKeyService = new CryptoService(null, "k1", null);
        assertThatThrownBy(() -> noKeyService.encrypt("secret"))
                .isInstanceOf(CryptoException.class)
                .hasMessageContaining("Encryption key is not configured");

        assertThatThrownBy(() -> cryptoService.encrypt(null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> cryptoService.decrypt(null))
                .isInstanceOf(CryptoException.class);

        assertThatThrownBy(() -> cryptoService.decrypt(new byte[]{1, 2, 3}))
                .isInstanceOf(CryptoException.class);

        byte[] invalidHeader = new byte[35];
        invalidHeader[0] = 50; // keyIdLen 50, but total length is only 35
        assertThatThrownBy(() -> cryptoService.decrypt(invalidHeader))
                .isInstanceOf(CryptoException.class);

        assertThatThrownBy(() -> new CryptoService("invalid-base64!@#", "k1", null))
                .isInstanceOf(CryptoException.class);

        // 16 bytes instead of 32
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> new CryptoService(shortKey, "k1", null))
                .isInstanceOf(CryptoException.class);
    }
}

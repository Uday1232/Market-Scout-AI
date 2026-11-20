package com.marketscout.content;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HasherTest {

    @Test
    @DisplayName("Produces a deterministic 64-character lowercase hex SHA-256 digest")
    void producesDeterministicSha256() {
        String text = "# Pricing\n| Tier | Price |\n| Pro | $49 |";
        String hash1 = Hasher.hash(text);
        String hash2 = Hasher.hash(text);

        assertThat(hash1).isEqualTo(hash2);
        assertThat(hash1).hasSize(64);
        assertThat(hash1).matches("^[a-f0-9]{64}$");
    }

    @Test
    @DisplayName("Different content produces a different hash")
    void differentContentProducesDifferentHash() {
        String hashA = Hasher.hash("Pro: $49");
        String hashB = Hasher.hash("Pro: $39");

        assertThat(hashA).isNotEqualTo(hashB);
    }

    @Test
    @DisplayName("Empty or null text produces known SHA-256 hash of empty string")
    void emptyOrNullProducesHash() {
        // e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855 is SHA-256 of empty string
        String expectedEmptySha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
        assertThat(Hasher.hash("")).isEqualTo(expectedEmptySha256);
        assertThat(Hasher.hash(null)).isEqualTo(expectedEmptySha256);
    }
}

package com.marketscout.diff;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class JaroWinklerTest {

    @Test
    @DisplayName("Identical strings have similarity 1.0")
    void identicalStrings() {
        assertEquals(1.0, JaroWinkler.similarity("pro", "pro"), 0.0001);
        assertEquals(1.0, JaroWinkler.similarity("", ""), 0.0001);
    }

    @Test
    @DisplayName("Null or empty strings produce 0.0")
    void nullOrEmptyStrings() {
        assertEquals(0.0, JaroWinkler.similarity(null, "abc"), 0.0001);
        assertEquals(0.0, JaroWinkler.similarity("abc", null), 0.0001);
        assertEquals(0.0, JaroWinkler.similarity("", "abc"), 0.0001);
        assertEquals(0.0, JaroWinkler.similarity("abc", ""), 0.0001);
    }

    @Test
    @DisplayName("Completely different strings have similarity 0.0")
    void completelyDifferentStrings() {
        assertEquals(0.0, JaroWinkler.similarity("abc", "xyz"), 0.0001);
    }

    @ParameterizedTest
    @CsvSource({
        "martha, marhta, 0.9611",
        "dwayne, duane, 0.8400",
        "dixon, dicksonx, 0.8133",
        "Unlimited API Access, Unlimited API Calls, 0.9000"
    })
    @DisplayName("Standard Jaro-Winkler benchmark scores match expectation within tolerance")
    void benchmarkScores(String s1, String s2, double expected) {
        double sim = JaroWinkler.similarity(s1, s2);
        assertEquals(expected, sim, 0.05);
    }

    @Test
    @DisplayName("Very close feature strings achieve >= 0.93 similarity")
    void highSimilarityFeatures() {
        String f1 = "Priority email support";
        String f2 = "Priority email & support";
        double sim = JaroWinkler.similarity(f1, f2);
        assertTrue(sim >= 0.93, "Expected similarity >= 0.93 but was " + sim);
    }
}

package com.marketscout.diff;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FeatureMatcherTest {

    private FeatureMatcher featureMatcher;

    @BeforeEach
    void setUp() {
        featureMatcher = new FeatureMatcher();
    }

    @Test
    @DisplayName("Identical normalized features match with zero changes")
    void identicalFeaturesMatch() {
        List<String> oldFeatures = List.of("10 Trackers", "Slack alerts");
        List<String> newFeatures = List.of("10 Trackers", "Slack alerts");

        FeatureMatcher.FeatureMatchResult result = featureMatcher.matchFeatures("pro", "Pro", oldFeatures, newFeatures);
        assertTrue(result.addedFeatures().isEmpty());
        assertTrue(result.removedFeatures().isEmpty());
    }

    @Test
    @DisplayName("Reworded features with token set containment match with zero changes")
    void tokenSetContainmentMatches() {
        List<String> oldFeatures = List.of("Unlimited API Access");
        List<String> newFeatures = List.of("API access: unlimited");

        FeatureMatcher.FeatureMatchResult result = featureMatcher.matchFeatures("pro", "Pro", oldFeatures, newFeatures);
        assertTrue(result.addedFeatures().isEmpty(), "Expected no added features for reworded token set");
        assertTrue(result.removedFeatures().isEmpty(), "Expected no removed features for reworded token set");
    }

    @Test
    @DisplayName("Features with Jaro-Winkler >= 0.93 match with zero changes")
    void jaroWinklerHighSimilarityMatches() {
        List<String> oldFeatures = List.of("Priority email support");
        List<String> newFeatures = List.of("Priority email & support");

        FeatureMatcher.FeatureMatchResult result = featureMatcher.matchFeatures("pro", "Pro", oldFeatures, newFeatures);
        assertTrue(result.addedFeatures().isEmpty());
        assertTrue(result.removedFeatures().isEmpty());
    }

    @Test
    @DisplayName("Genuinely added and removed features are accurately detected")
    void addedAndRemovedFeaturesDetected() {
        List<String> oldFeatures = List.of("10 Trackers", "Phone support");
        List<String> newFeatures = List.of("10 Trackers", "AI Assistant");

        FeatureMatcher.FeatureMatchResult result = featureMatcher.matchFeatures("pro", "Pro", oldFeatures, newFeatures);
        assertEquals(1, result.addedFeatures().size());
        assertEquals("AI Assistant", result.addedFeatures().get(0).feature());
        assertEquals(1, result.removedFeatures().size());
        assertEquals("Phone support", result.removedFeatures().get(0).feature());
    }
}

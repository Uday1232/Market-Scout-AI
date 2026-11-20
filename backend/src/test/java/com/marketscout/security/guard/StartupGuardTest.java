package com.marketscout.security.guard;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StartupGuardTest {

    @Test
    void devProfile_allowsPrivateHostsAndInsecureCookie() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("dev");

        StartupGuard guard = new StartupGuard(env);
        ReflectionTestUtils.setField(guard, "allowedPrivateHosts", "localhost:4000");
        ReflectionTestUtils.setField(guard, "sessionCookieSecure", false);
        ReflectionTestUtils.setField(guard, "encryptionKey", "");

        assertThatCode(guard::validateProductionSettings).doesNotThrowAnyException();
    }

    @Test
    void prodProfile_throwsIfAllowedPrivateHostsIsNonEmpty() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");

        StartupGuard guard = new StartupGuard(env);
        ReflectionTestUtils.setField(guard, "allowedPrivateHosts", "localhost:4000");
        ReflectionTestUtils.setField(guard, "sessionCookieSecure", true);
        ReflectionTestUtils.setField(guard, "encryptionKey", "valid-key");

        assertThatThrownBy(guard::validateProductionSettings)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SSRF_ALLOWED_PRIVATE_HOSTS must be empty in production");
    }

    @Test
    void prodProfile_throwsIfSessionCookieSecureIsFalse() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");

        StartupGuard guard = new StartupGuard(env);
        ReflectionTestUtils.setField(guard, "allowedPrivateHosts", "");
        ReflectionTestUtils.setField(guard, "sessionCookieSecure", false);
        ReflectionTestUtils.setField(guard, "encryptionKey", "valid-key");

        assertThatThrownBy(guard::validateProductionSettings)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SESSION_COOKIE_SECURE must be true in production");
    }

    @Test
    void prodProfile_throwsIfEncryptionKeyIsMissing() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");

        StartupGuard guard = new StartupGuard(env);
        ReflectionTestUtils.setField(guard, "allowedPrivateHosts", "");
        ReflectionTestUtils.setField(guard, "sessionCookieSecure", true);
        ReflectionTestUtils.setField(guard, "encryptionKey", "   ");

        assertThatThrownBy(guard::validateProductionSettings)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ENCRYPTION_KEY must be configured in production");
    }

    @Test
    void prodProfile_throwsIfExtractionConsensusRunsIsLessThanTwo() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");

        StartupGuard guard = new StartupGuard(env);
        ReflectionTestUtils.setField(guard, "allowedPrivateHosts", "");
        ReflectionTestUtils.setField(guard, "sessionCookieSecure", true);
        ReflectionTestUtils.setField(guard, "encryptionKey", "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        ReflectionTestUtils.setField(guard, "extractionConsensusRuns", 1);

        assertThatThrownBy(guard::validateProductionSettings)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EXTRACTION_CONSENSUS_RUNS must be >= 2 in production");
    }

    @Test
    void prodProfile_passesWhenAllInvariantsAreSatisfied() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");

        StartupGuard guard = new StartupGuard(env);
        ReflectionTestUtils.setField(guard, "allowedPrivateHosts", "");
        ReflectionTestUtils.setField(guard, "sessionCookieSecure", true);
        ReflectionTestUtils.setField(guard, "encryptionKey", "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        ReflectionTestUtils.setField(guard, "extractionConsensusRuns", 2);

        assertThatCode(guard::validateProductionSettings).doesNotThrowAnyException();
    }
}

package com.marketscout.security.guard;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;

@Component
public class StartupGuard {

    private final Environment environment;

    @Value("${app.ssrf.allowed-private-hosts:}")
    private String allowedPrivateHosts;

    @Value("${app.session.cookie-secure:false}")
    private boolean sessionCookieSecure;

    @Value("${app.encryption.key:}")
    private String encryptionKey;

    @Value("${app.extraction.consensus-runs:2}")
    private int extractionConsensusRuns;

    public StartupGuard(Environment environment) {
        this.environment = environment;
    }

    /**
     * Fails fast before the embedded server begins accepting requests if production
     * security invariants are violated.
     */
    @PostConstruct
    public void validateProductionSettings() {
        boolean isProd = Arrays.asList(environment.getActiveProfiles()).contains("prod");
        if (!isProd) {
            return;
        }

        if (allowedPrivateHosts != null && !allowedPrivateHosts.trim().isEmpty()) {
            throw new IllegalStateException(
                "FATAL [StartupGuard]: SSRF_ALLOWED_PRIVATE_HOSTS must be empty in production! Found: " + allowedPrivateHosts
            );
        }

        if (!sessionCookieSecure) {
            throw new IllegalStateException(
                "FATAL [StartupGuard]: SESSION_COOKIE_SECURE must be true in production!"
            );
        }

        if (encryptionKey == null || encryptionKey.trim().isEmpty()) {
            throw new IllegalStateException(
                "FATAL [StartupGuard]: ENCRYPTION_KEY must be configured in production!"
            );
        }

        if (extractionConsensusRuns < 2) {
            throw new IllegalStateException(
                "FATAL [StartupGuard]: EXTRACTION_CONSENSUS_RUNS must be >= 2 in production! Found: " + extractionConsensusRuns
            );
        }
    }
}

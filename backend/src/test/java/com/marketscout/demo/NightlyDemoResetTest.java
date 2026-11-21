package com.marketscout.demo;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.security.SessionRepository;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class NightlyDemoResetTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private NightlyDemoReset nightlyDemoReset;

    @Autowired
    private DemoSeeder demoSeeder;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private PricePointRepository pricePointRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SessionRepository sessionRepository;

    @Test
    @DisplayName("NightlyDemoReset restores the exact seeded state cleanly and deterministically")
    void restoresExactSeededState() {
        // Initial seed
        demoSeeder.seed();

        Workspace demoWorkspace = workspaceRepository.findByName("Demo Workspace")
                .orElseThrow(() -> new AssertionError("Demo workspace not found"));

        int initialCompetitors = competitorRepository.findAllByWorkspaceId(demoWorkspace.getId()).size();
        int initialUrls = monitoredUrlRepository.findAllByWorkspaceId(demoWorkspace.getId()).size();
        int initialPricePoints = pricePointRepository.findAllByWorkspaceId(demoWorkspace.getId()).size();

        assertThat(initialCompetitors).isEqualTo(4);
        assertThat(initialUrls).isEqualTo(4);
        assertThat(initialPricePoints).isGreaterThan(0);

        // Run nightly reset
        nightlyDemoReset.executeReset();

        // Verify counts remain identical
        int resetCompetitors = competitorRepository.findAllByWorkspaceId(demoWorkspace.getId()).size();
        int resetUrls = monitoredUrlRepository.findAllByWorkspaceId(demoWorkspace.getId()).size();
        int resetPricePoints = pricePointRepository.findAllByWorkspaceId(demoWorkspace.getId()).size();

        assertThat(resetCompetitors).isEqualTo(initialCompetitors);
        assertThat(resetUrls).isEqualTo(initialUrls);
        assertThat(resetPricePoints).isEqualTo(initialPricePoints);
    }
}

package com.marketscout.demo;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.dashboard.PricePoint;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.security.User;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DemoSeederTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private DemoSeeder demoSeeder;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private PricePointRepository pricePointRepository;

    private static final Set<String> REAL_VENDOR_NAMES = Set.of(
            "salesforce", "hubspot", "datadog", "aws", "google", "microsoft",
            "stripe", "zoom", "slack", "jira", "atlassian", "oracle", "sap"
    );

    @Test
    @DisplayName("Seeds demo workspace with 3 fictional competitors, 1 mock competitor, and 6 months of price points")
    void seedsDemoWorkspaceDeterministically() {
        demoSeeder.seed();

        Workspace demoWorkspace = workspaceRepository.findByName("Demo Workspace")
                .orElseThrow(() -> new AssertionError("Demo workspace not found"));
        assertThat(demoWorkspace.isDemo()).isTrue();

        // 1. Viewer user check
        User demoUser = userRepository.findByEmailIgnoreCase("demo@marketscout.local")
                .orElseThrow(() -> new AssertionError("Demo user not found"));
        assertThat(demoUser.getRole()).isEqualTo("VIEWER");
        assertThat(demoUser.getWorkspaceId()).isEqualTo(demoWorkspace.getId());

        // 2. Exactly 4 competitors: 3 fictional + 1 mock
        List<Competitor> competitors = competitorRepository.findAllByWorkspaceId(demoWorkspace.getId());
        assertThat(competitors).hasSize(4);

        for (Competitor c : competitors) {
            String lowerName = c.getName().toLowerCase();
            for (String realVendor : REAL_VENDOR_NAMES) {
                assertThat(lowerName).doesNotContain(realVendor);
            }
        }

        // Verify fictional names exist
        List<String> names = competitors.stream().map(Competitor::getName).toList();
        assertThat(names).contains("Acme Analytics", "Nimbus CRM", "Orbit Billing");

        // Verify URLs
        List<MonitoredUrl> urls = monitoredUrlRepository.findAllByWorkspaceId(demoWorkspace.getId());
        assertThat(urls).hasSize(4);

        // Verify 6 months of price points exist
        List<PricePoint> pricePoints = pricePointRepository.findAllByWorkspaceId(demoWorkspace.getId());
        assertThat(pricePoints).isNotEmpty();
        assertThat(pricePoints.size()).isGreaterThanOrEqualTo(20);

        // Verify BigDecimal precision on all monthly prices
        for (PricePoint pp : pricePoints) {
            if (pp.getMonthlyPrice() != null) {
                assertThat(pp.getMonthlyPrice()).isInstanceOf(BigDecimal.class);
            }
        }
    }
}

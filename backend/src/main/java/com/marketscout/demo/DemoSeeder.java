package com.marketscout.demo;

import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.CrawlSnapshot;
import com.marketscout.crawl.CrawlSnapshotRepository;
import com.marketscout.dashboard.PricePoint;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.extract.PlanTier;
import com.marketscout.extract.PricingModel;
import com.marketscout.extract.PricingSnapshot;
import com.marketscout.security.User;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class DemoSeeder {

    public static final String DEMO_WORKSPACE_NAME = "Demo Workspace";
    public static final String DEMO_USER_EMAIL = "demo@marketscout.local";

    private final WorkspaceRepository workspaceRepository;
    private final UserRepository userRepository;
    private final CompetitorRepository competitorRepository;
    private final MonitoredUrlRepository monitoredUrlRepository;
    private final CrawlSnapshotRepository crawlSnapshotRepository;
    private final PricePointRepository pricePointRepository;
    private final ChangeEventRepository changeEventRepository;
    private final PasswordEncoder passwordEncoder;
    private final String mockBaseUrl;
    private final ObjectMapper objectMapper;

    public DemoSeeder(
            WorkspaceRepository workspaceRepository,
            UserRepository userRepository,
            CompetitorRepository competitorRepository,
            MonitoredUrlRepository monitoredUrlRepository,
            CrawlSnapshotRepository crawlSnapshotRepository,
            PricePointRepository pricePointRepository,
            ChangeEventRepository changeEventRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.mock.base-url:http://localhost:4000}") String mockBaseUrl,
            Optional<ObjectMapper> objectMapper
    ) {
        this.workspaceRepository = workspaceRepository;
        this.userRepository = userRepository;
        this.competitorRepository = competitorRepository;
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.crawlSnapshotRepository = crawlSnapshotRepository;
        this.pricePointRepository = pricePointRepository;
        this.changeEventRepository = changeEventRepository;
        this.passwordEncoder = passwordEncoder;
        this.mockBaseUrl = mockBaseUrl;
        this.objectMapper = objectMapper.orElseGet(() -> JsonMapper.builder().build());
    }

    @Transactional
    public Workspace seed() {
        Workspace ws = workspaceRepository.findByName(DEMO_WORKSPACE_NAME)
                .orElseGet(() -> workspaceRepository.save(new Workspace(DEMO_WORKSPACE_NAME, true)));
        ws.setDemo(true);
        ws.setDailyScanLimit(50);
        ws.setDailyLlmCallLimit(100);
        ws = workspaceRepository.save(ws);

        // Demo Viewer user
        if (userRepository.findByEmailIgnoreCase(DEMO_USER_EMAIL).isEmpty()) {
            User demoUser = new User();
            demoUser.setWorkspaceId(ws.getId());
            demoUser.setEmail(DEMO_USER_EMAIL);
            demoUser.setFullName("Demo Viewer");
            demoUser.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
            demoUser.setRole("VIEWER");
            userRepository.save(demoUser);
        }

        // Check if already seeded
        List<Competitor> existing = competitorRepository.findAllByWorkspaceId(ws.getId());
        if (existing.size() >= 4) {
            return ws;
        }

        Instant now = Instant.now();

        // 1. Acme Analytics
        seedAcmeAnalytics(ws.getId(), now);

        // 2. Nimbus CRM
        seedNimbusCrm(ws.getId(), now);

        // 3. Orbit Billing
        seedOrbitBilling(ws.getId(), now);

        // 4. Mock SaaS
        seedMockSaas(ws.getId(), now);

        return ws;
    }

    @Transactional
    public void resetAndSeed() {
        Workspace ws = workspaceRepository.findByName(DEMO_WORKSPACE_NAME)
                .orElseGet(() -> workspaceRepository.save(new Workspace(DEMO_WORKSPACE_NAME, true)));

        // Remove existing competitors in demo workspace (cascades URLs, snapshots, price points, change events)
        List<Competitor> existing = competitorRepository.findAllByWorkspaceId(ws.getId());
        if (!existing.isEmpty()) {
            competitorRepository.deleteAll(existing);
            competitorRepository.flush();
        }

        Instant now = Instant.now();
        seedAcmeAnalytics(ws.getId(), now);
        seedNimbusCrm(ws.getId(), now);
        seedOrbitBilling(ws.getId(), now);
        seedMockSaas(ws.getId(), now);
    }

    private void seedAcmeAnalytics(UUID wsId, Instant now) {
        Competitor comp = competitorRepository.save(new Competitor(wsId, "Acme Analytics", "acme-analytics.internal"));
        MonitoredUrl url = new MonitoredUrl();
        url.setCompetitorId(comp.getId());
        url.setWorkspaceId(wsId);
        url.setUrl("https://acme-analytics.internal/pricing");
        url.setScanFrequency("DAILY");
        url.setStatus("SUCCESS");
        url = monitoredUrlRepository.save(url);

        CrawlSnapshot firstSnapshot = null;
        CrawlSnapshot latestSnapshot = null;

        for (int m = 6; m >= 0; m--) {
            Instant time = now.minus(m * 30L, ChronoUnit.DAYS);
            BigDecimal growthPrice = m >= 3 ? new BigDecimal("25.0000") : new BigDecimal("29.0000");

            List<PlanTier> tiers = List.of(
                    new PlanTier("Starter", BigDecimal.ZERO, null, PricingModel.FREE, "Free", List.of("1 user", "Basic dashboards")),
                    new PlanTier("Growth", growthPrice, null, PricingModel.FLAT, "$" + growthPrice.intValue() + "/mo", List.of("Up to 10 users", "Custom metrics", "Standard support")),
                    new PlanTier("Scale", new BigDecimal("79.0000"), null, PricingModel.FLAT, "$79/mo", List.of("Unlimited users", "Audit logs", "Priority support")),
                    new PlanTier("Enterprise", null, null, PricingModel.CUSTOM, "Contact Sales", List.of("Dedicated account manager", "Custom SLA"))
            );

            CrawlSnapshot snap = createSnapshot(wsId, url.getId(), tiers, "acme_hash_m" + m, time);
            snap = crawlSnapshotRepository.save(snap);
            if (firstSnapshot == null) firstSnapshot = snap;
            latestSnapshot = snap;

            for (int i = 0; i < tiers.size(); i++) {
                PlanTier t = tiers.get(i);
                PricePoint pp = new PricePoint();
                pp.setWorkspaceId(wsId);
                pp.setMonitoredUrlId(url.getId());
                pp.setSnapshotId(snap.getId());
                pp.setTierKey(t.name().toLowerCase(Locale.ROOT));
                pp.setTierName(t.name());
                pp.setTierRank((short) (t.monthlyPrice() != null && t.monthlyPrice().compareTo(BigDecimal.ZERO) > 0 ? i : 0));
                pp.setMonthlyPrice(t.monthlyPrice());
                pp.setCurrency("USD");
                pp.setPricingModel(t.pricingModel().name());
                pp.setPriceText(t.priceText());
                pp.setRecordedAt(time);
                pricePointRepository.save(pp);
            }
        }

        // Change event for Growth price change
        ChangeEvent event = new ChangeEvent();
        event.setWorkspaceId(wsId);
        event.setMonitoredUrlId(url.getId());
        event.setPreviousSnapshotId(firstSnapshot.getId());
        event.setCurrentSnapshotId(latestSnapshot.getId());
        event.setSeverity("HIGH");
        event.setState("CONFIRMED");
        event.setAnomalyReasons("[]");
        event.setSummaryText("Growth tier increased from $25.00 to $29.00/mo (+16.00%)");
        event.setDiffPayload("{\"tierChanges\":[{\"tierKey\":\"growth\",\"tierName\":\"Growth\",\"oldMonthlyPrice\":25.00,\"newMonthlyPrice\":29.00,\"percentageDelta\":16.00}]}");
        event.setRead(true);
        event.setDetectedAt(now.minus(60, ChronoUnit.DAYS));
        event.setConfirmedAt(now.minus(60, ChronoUnit.DAYS));
        changeEventRepository.save(event);

        url.setBaselineSnapshotId(latestSnapshot.getId());
        url.setLatestSnapshotId(latestSnapshot.getId());
        url.setLastContentHash("acme_hash_m0");
        url.setLastCrawledAt(now);
        monitoredUrlRepository.save(url);
    }

    private void seedNimbusCrm(UUID wsId, Instant now) {
        Competitor comp = competitorRepository.save(new Competitor(wsId, "Nimbus CRM", "nimbus-crm.internal"));
        MonitoredUrl url = new MonitoredUrl();
        url.setCompetitorId(comp.getId());
        url.setWorkspaceId(wsId);
        url.setUrl("https://nimbus-crm.internal/pricing");
        url.setScanFrequency("DAILY");
        url.setStatus("SUCCESS");
        url = monitoredUrlRepository.save(url);

        CrawlSnapshot latestSnapshot = null;

        for (int m = 6; m >= 0; m--) {
            Instant time = now.minus(m * 30L, ChronoUnit.DAYS);
            List<PlanTier> tiers = List.of(
                    new PlanTier("Starter", new BigDecimal("19.0000"), null, PricingModel.FLAT, "$19/mo", List.of("3 seats", "Pipeline tracking")),
                    new PlanTier("Professional", new BigDecimal("49.0000"), null, PricingModel.FLAT, "$49/mo", List.of("10 seats", "Email sync", "Workflows")),
                    new PlanTier("Enterprise", new BigDecimal("99.0000"), null, PricingModel.FLAT, "$99/mo", List.of("Unlimited seats", "Custom objects", "API access"))
            );

            CrawlSnapshot snap = createSnapshot(wsId, url.getId(), tiers, "nimbus_hash_m" + m, time);
            snap = crawlSnapshotRepository.save(snap);
            latestSnapshot = snap;

            for (int i = 0; i < tiers.size(); i++) {
                PlanTier t = tiers.get(i);
                PricePoint pp = new PricePoint();
                pp.setWorkspaceId(wsId);
                pp.setMonitoredUrlId(url.getId());
                pp.setSnapshotId(snap.getId());
                pp.setTierKey(t.name().toLowerCase(Locale.ROOT));
                pp.setTierName(t.name());
                pp.setTierRank((short) (i + 1));
                pp.setMonthlyPrice(t.monthlyPrice());
                pp.setCurrency("USD");
                pp.setPricingModel(t.pricingModel().name());
                pp.setPriceText(t.priceText());
                pp.setRecordedAt(time);
                pricePointRepository.save(pp);
            }
        }

        url.setBaselineSnapshotId(latestSnapshot.getId());
        url.setLatestSnapshotId(latestSnapshot.getId());
        url.setLastContentHash("nimbus_hash_m0");
        url.setLastCrawledAt(now);
        monitoredUrlRepository.save(url);
    }

    private void seedOrbitBilling(UUID wsId, Instant now) {
        Competitor comp = competitorRepository.save(new Competitor(wsId, "Orbit Billing", "orbit-billing.internal"));
        MonitoredUrl url = new MonitoredUrl();
        url.setCompetitorId(comp.getId());
        url.setWorkspaceId(wsId);
        url.setUrl("https://orbit-billing.internal/pricing");
        url.setScanFrequency("DAILY");
        url.setStatus("SUCCESS");
        url = monitoredUrlRepository.save(url);

        CrawlSnapshot firstSnapshot = null;
        CrawlSnapshot latestSnapshot = null;

        for (int m = 6; m >= 0; m--) {
            Instant time = now.minus(m * 30L, ChronoUnit.DAYS);
            BigDecimal standardPrice = m >= 4 ? new BigDecimal("39.0000") : new BigDecimal("45.0000");

            List<PlanTier> tiers = List.of(
                    new PlanTier("Basic", new BigDecimal("15.0000"), null, PricingModel.FLAT, "$15/mo", List.of("100 invoices/mo")),
                    new PlanTier("Standard", standardPrice, null, PricingModel.FLAT, "$" + standardPrice.intValue() + "/mo", List.of("500 invoices/mo", "Automated dunning")),
                    new PlanTier("Premium", new BigDecimal("89.0000"), null, PricingModel.FLAT, "$89/mo", List.of("Unlimited invoices", "Custom gateway integration"))
            );

            CrawlSnapshot snap = createSnapshot(wsId, url.getId(), tiers, "orbit_hash_m" + m, time);
            snap = crawlSnapshotRepository.save(snap);
            if (firstSnapshot == null) firstSnapshot = snap;
            latestSnapshot = snap;

            for (int i = 0; i < tiers.size(); i++) {
                PlanTier t = tiers.get(i);
                PricePoint pp = new PricePoint();
                pp.setWorkspaceId(wsId);
                pp.setMonitoredUrlId(url.getId());
                pp.setSnapshotId(snap.getId());
                pp.setTierKey(t.name().toLowerCase(Locale.ROOT));
                pp.setTierName(t.name());
                pp.setTierRank((short) (i + 1));
                pp.setMonthlyPrice(t.monthlyPrice());
                pp.setCurrency("USD");
                pp.setPricingModel(t.pricingModel().name());
                pp.setPriceText(t.priceText());
                pp.setRecordedAt(time);
                pricePointRepository.save(pp);
            }
        }

        // Change event for Standard tier
        ChangeEvent event = new ChangeEvent();
        event.setWorkspaceId(wsId);
        event.setMonitoredUrlId(url.getId());
        event.setPreviousSnapshotId(firstSnapshot.getId());
        event.setCurrentSnapshotId(latestSnapshot.getId());
        event.setSeverity("MEDIUM");
        event.setState("CONFIRMED");
        event.setAnomalyReasons("[]");
        event.setSummaryText("Standard tier increased from $39.00 to $45.00/mo (+15.38%)");
        event.setDiffPayload("{\"tierChanges\":[{\"tierKey\":\"standard\",\"tierName\":\"Standard\",\"oldMonthlyPrice\":39.00,\"newMonthlyPrice\":45.00,\"percentageDelta\":15.38}]}");
        event.setRead(true);
        event.setDetectedAt(now.minus(120, ChronoUnit.DAYS));
        event.setConfirmedAt(now.minus(120, ChronoUnit.DAYS));
        changeEventRepository.save(event);

        url.setBaselineSnapshotId(latestSnapshot.getId());
        url.setLatestSnapshotId(latestSnapshot.getId());
        url.setLastContentHash("orbit_hash_m0");
        url.setLastCrawledAt(now);
        monitoredUrlRepository.save(url);
    }

    private void seedMockSaas(UUID wsId, Instant now) {
        String domain = "localhost:4000";
        try {
            URI u = URI.create(mockBaseUrl);
            domain = u.getHost() + (u.getPort() > 0 && u.getPort() != 80 && u.getPort() != 443 ? ":" + u.getPort() : "");
        } catch (Exception ignored) {}

        Competitor comp = competitorRepository.save(new Competitor(wsId, "Mock Competitor SaaS", domain));
        MonitoredUrl url = new MonitoredUrl();
        url.setCompetitorId(comp.getId());
        url.setWorkspaceId(wsId);
        url.setUrl(mockBaseUrl.replaceAll("/$", "") + "/pricing");
        url.setScanFrequency("ON_DEMAND");
        url.setStatus("SUCCESS");
        url = monitoredUrlRepository.save(url);

        List<PlanTier> mockTiers = List.of(
                new PlanTier("Starter", BigDecimal.ZERO, null, PricingModel.FREE, "Free", List.of("1 Tracker", "Community Support")),
                new PlanTier("Pro", new BigDecimal("49.0000"), null, PricingModel.PER_USER, "$49/mo per user", List.of(
                        "Up to 5 Competitor Trackers",
                        "Daily Automated Scans",
                        "Priority Support",
                        "Email & Webhook Alerts",
                        "Standard API Access"
                )),
                new PlanTier("Business", new BigDecimal("99.0000"), null, PricingModel.FLAT, "$99/mo", List.of("Up to 20 Trackers", "Hourly Scans", "Dedicated Support")),
                new PlanTier("Enterprise", null, null, PricingModel.CUSTOM, "Contact Sales", List.of("Unlimited Trackers", "Custom Integrations", "SLA"))
        );

        CrawlSnapshot snap = createSnapshot(wsId, url.getId(), mockTiers, "mock_baseline_initial_hash", now);
        snap = crawlSnapshotRepository.save(snap);

        for (int i = 0; i < mockTiers.size(); i++) {
            PlanTier t = mockTiers.get(i);
            PricePoint pp = new PricePoint();
            pp.setWorkspaceId(wsId);
            pp.setMonitoredUrlId(url.getId());
            pp.setSnapshotId(snap.getId());
            pp.setTierKey(t.name().toLowerCase(Locale.ROOT));
            pp.setTierName(t.name());
            pp.setTierRank((short) (t.monthlyPrice() != null && t.monthlyPrice().compareTo(BigDecimal.ZERO) > 0 ? i : 0));
            pp.setMonthlyPrice(t.monthlyPrice());
            pp.setCurrency("USD");
            pp.setPricingModel(t.pricingModel().name());
            pp.setPriceText(t.priceText());
            pp.setRecordedAt(now);
            pricePointRepository.save(pp);
        }

        url.setBaselineSnapshotId(snap.getId());
        url.setLatestSnapshotId(snap.getId());
        url.setLastContentHash("mock_baseline_initial_hash");
        url.setLastCrawledAt(now);
        monitoredUrlRepository.save(url);
    }

    private CrawlSnapshot createSnapshot(UUID wsId, UUID urlId, List<PlanTier> tiers, String hash, Instant crawledAt) {
        CrawlSnapshot snap = new CrawlSnapshot();
        snap.setWorkspaceId(wsId);
        snap.setMonitoredUrlId(urlId);
        snap.setContentHash(hash);
        snap.setExtractionMethod("LLM_CONSENSUS");
        snap.setModelName("fake-llm");
        snap.setPromptTokens(250);
        snap.setCompletionTokens(100);
        snap.setSourceTruncated(false);
        snap.setInjectionSuspected(false);
        snap.setCrawledAt(crawledAt);

        try {
            PricingSnapshot pricing = new PricingSnapshot("USD", "Billed monthly", tiers);
            snap.setExtractedData(objectMapper.writeValueAsString(pricing));
        } catch (Exception e) {
            snap.setExtractedData("{\"currency\":\"USD\",\"tiers\":[]}");
        }
        return snap;
    }
}

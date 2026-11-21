package com.marketscout.alert;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.CrawlSnapshot;
import com.marketscout.crawl.CrawlSnapshotRepository;
import com.marketscout.tenancy.TenantIsolationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class AlertOutboxIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private AlertOutbox alertOutbox;

    @Autowired
    private AlertChannelRepository channelRepository;

    @Autowired
    private AlertDeliveryRepository deliveryRepository;

    @Autowired
    private ChangeEventRepository changeEventRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private CrawlSnapshotRepository crawlSnapshotRepository;

    @Autowired
    private TenantIsolationTestSupport tenantSupport;

    private TenantIsolationTestSupport.TenantContext context;
    private MonitoredUrl urlA;
    private CrawlSnapshot snapA;

    @BeforeEach
    void setUp() {
        deliveryRepository.deleteAll();
        channelRepository.deleteAll();
        changeEventRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();

        context = tenantSupport.setupTwoWorkspaces();

        Competitor comp = competitorRepository.save(new Competitor(context.workspaceA().getId(), "Acme", "acme.com"));
        urlA = new MonitoredUrl();
        urlA.setCompetitorId(comp.getId());
        urlA.setWorkspaceId(context.workspaceA().getId());
        urlA.setUrl("https://acme.com/pricing");
        urlA.setPageType("PRICING");
        urlA.setScanFrequency("DAILY");
        urlA.setStatus("SUCCESS");
        urlA.setActive(true);
        urlA = monitoredUrlRepository.save(urlA);

        snapA = new CrawlSnapshot();
        snapA.setMonitoredUrlId(urlA.getId());
        snapA.setWorkspaceId(context.workspaceA().getId());
        snapA.setContentHash("1111111111111111111111111111111111111111111111111111111111111111");
        snapA.setExtractedData("{}");
        snapA.setExtractionMethod("LLM_CONSENSUS");
        snapA.setCrawledAt(Instant.now());
        snapA = crawlSnapshotRepository.save(snapA);
    }

    @Test
    @DisplayName("Enqueue on CONFIRMED event inserts alert_deliveries for matching enabled channels")
    void enqueueDeliveriesMatchingSeverity() {
        // Channel 1: min_severity HIGH, enabled
        AlertChannel chHigh = new AlertChannel();
        chHigh.setWorkspaceId(context.workspaceA().getId());
        chHigh.setType("SLACK");
        chHigh.setLabel("Slack High");
        chHigh.setWebhookUrlEnc(new byte[]{1, 2, 3});
        chHigh.setWebhookHost("hooks.slack.com");
        chHigh.setMinSeverity("HIGH");
        chHigh.setEnabled(true);
        chHigh = channelRepository.save(chHigh);

        // Channel 2: min_severity LOW, enabled
        AlertChannel chLow = new AlertChannel();
        chLow.setWorkspaceId(context.workspaceA().getId());
        chLow.setType("DISCORD");
        chLow.setLabel("Discord All");
        chLow.setWebhookUrlEnc(new byte[]{4, 5, 6});
        chLow.setWebhookHost("discord.com");
        chLow.setMinSeverity("LOW");
        chLow.setEnabled(true);
        chLow = channelRepository.save(chLow);

        // Channel 3: min_severity HIGH, disabled
        AlertChannel chDisabled = new AlertChannel();
        chDisabled.setWorkspaceId(context.workspaceA().getId());
        chDisabled.setType("SLACK");
        chDisabled.setLabel("Slack Disabled");
        chDisabled.setWebhookUrlEnc(new byte[]{7, 8, 9});
        chDisabled.setWebhookHost("hooks.slack.com");
        chDisabled.setMinSeverity("HIGH");
        chDisabled.setEnabled(false);
        channelRepository.save(chDisabled);

        // High event
        ChangeEvent eventHigh = new ChangeEvent();
        eventHigh.setWorkspaceId(context.workspaceA().getId());
        eventHigh.setMonitoredUrlId(urlA.getId());
        eventHigh.setCurrentSnapshotId(snapA.getId());
        eventHigh.setSeverity("HIGH");
        eventHigh.setState("CONFIRMED");
        eventHigh.setSummaryText("Price change");
        eventHigh.setDiffPayload("{}");
        eventHigh = changeEventRepository.save(eventHigh);

        alertOutbox.enqueue(eventHigh);

        List<AlertDelivery> deliveries = deliveryRepository.findAllByChangeEventId(eventHigh.getId());
        assertThat(deliveries).hasSize(2);
        assertThat(deliveries).extracting(AlertDelivery::getChannelId)
                .containsExactlyInAnyOrder(chHigh.getId(), chLow.getId());
    }

    @Test
    @DisplayName("Deduplication: re-running enqueue for the same event produces exactly one delivery per channel")
    void deduplicationOnConflictDoNothing() {
        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Slack High");
        ch.setWebhookUrlEnc(new byte[]{1, 2, 3});
        ch.setWebhookHost("hooks.slack.com");
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        ChangeEvent event = new ChangeEvent();
        event.setWorkspaceId(context.workspaceA().getId());
        event.setMonitoredUrlId(urlA.getId());
        event.setCurrentSnapshotId(snapA.getId());
        event.setSeverity("HIGH");
        event.setState("CONFIRMED");
        event.setSummaryText("Price change");
        event.setDiffPayload("{}");
        event = changeEventRepository.save(event);

        // First enqueue
        alertOutbox.enqueue(event);
        assertThat(deliveryRepository.findAllByChangeEventId(event.getId())).hasSize(1);

        // Second enqueue (re-run simulation)
        alertOutbox.enqueue(event);
        assertThat(deliveryRepository.findAllByChangeEventId(event.getId())).hasSize(1);
    }
}

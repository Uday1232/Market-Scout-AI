package com.marketscout.alert;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.CrawlSnapshot;
import com.marketscout.crawl.CrawlSnapshotRepository;
import com.marketscout.fetch.SafeHttpClient;
import com.marketscout.fetch.WebhookUrlPolicy;
import com.marketscout.tenancy.TenantIsolationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class AlertDispatcherIntegrationTest extends AbstractPostgresIntegrationTest {

    @RegisterExtension
    static WireMockExtension wiremock = WireMockExtension.newInstance()
            .options(WireMockConfiguration.wireMockConfig().dynamicPort().dynamicHttpsPort())
            .build();

    @Autowired
    private AlertDispatcher alertDispatcher;

    @Autowired
    private CryptoService cryptoService;

    @Autowired
    private AlertDeliveryRepository deliveryRepository;

    @Autowired
    private AlertChannelRepository channelRepository;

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
    private ChangeEvent eventA;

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

        eventA = new ChangeEvent();
        eventA.setWorkspaceId(context.workspaceA().getId());
        eventA.setMonitoredUrlId(urlA.getId());
        eventA.setCurrentSnapshotId(snapA.getId());
        eventA.setSeverity("HIGH");
        eventA.setState("CONFIRMED");
        eventA.setSummaryText("Price changed from $10 to $20 (+100.00%)");
        eventA.setDiffPayload("{}");
        eventA = changeEventRepository.save(eventA);
    }

    @Test
    @DisplayName("2xx response marks delivery SENT with sent_at")
    void deliverySuccessMarksSent() {
        wiremock.stubFor(post(urlEqualTo("/services/T123/B456/webhook"))
                .willReturn(aResponse().withStatus(200)));

        String webhookUrl = "https://localhost:" + wiremock.getHttpsPort() + "/services/T123/B456/webhook";
        byte[] enc = cryptoService.encrypt(webhookUrl);

        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Slack Test");
        ch.setWebhookUrlEnc(enc);
        ch.setWebhookHost("localhost:" + wiremock.getHttpsPort());
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        AlertDelivery delivery = new AlertDelivery();
        delivery.setChangeEventId(eventA.getId());
        delivery.setChannelId(ch.getId());
        delivery.setStatus("PENDING");
        delivery.setNextAttemptAt(Instant.now().minusSeconds(10));
        delivery = deliveryRepository.save(delivery);

        alertDispatcher.dispatchDueDeliveries();

        AlertDelivery reloaded = deliveryRepository.findById(delivery.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("SENT");
        assertThat(reloaded.getSentAt()).isNotNull();
        assertThat(reloaded.getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("4xx response (e.g. 404) marks delivery FAILED permanently without retry")
    void deliveryPermanentFailureMarksFailed() {
        wiremock.stubFor(post(urlEqualTo("/services/T123/B456/webhook-404"))
                .willReturn(aResponse().withStatus(404)));

        String webhookUrl = "https://localhost:" + wiremock.getHttpsPort() + "/services/T123/B456/webhook-404";
        byte[] enc = cryptoService.encrypt(webhookUrl);

        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Slack 404");
        ch.setWebhookUrlEnc(enc);
        ch.setWebhookHost("localhost:" + wiremock.getHttpsPort());
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        AlertDelivery delivery = new AlertDelivery();
        delivery.setChangeEventId(eventA.getId());
        delivery.setChannelId(ch.getId());
        delivery.setStatus("PENDING");
        delivery.setNextAttemptAt(Instant.now().minusSeconds(10));
        delivery = deliveryRepository.save(delivery);

        alertDispatcher.dispatchDueDeliveries();

        AlertDelivery reloaded = deliveryRepository.findById(delivery.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("FAILED");
        assertThat(reloaded.getLastErrorCode()).isEqualTo("HTTP_404");
    }

    @Test
    @DisplayName("429 and 5xx responses schedule retry with exponential backoff")
    void deliveryTransientFailureRetries() {
        wiremock.stubFor(post(urlEqualTo("/services/T123/B456/webhook-500"))
                .willReturn(aResponse().withStatus(500)));

        String webhookUrl = "https://localhost:" + wiremock.getHttpsPort() + "/services/T123/B456/webhook-500";
        byte[] enc = cryptoService.encrypt(webhookUrl);

        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Slack 500");
        ch.setWebhookUrlEnc(enc);
        ch.setWebhookHost("localhost:" + wiremock.getHttpsPort());
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        AlertDelivery delivery = new AlertDelivery();
        delivery.setChangeEventId(eventA.getId());
        delivery.setChannelId(ch.getId());
        delivery.setStatus("PENDING");
        delivery.setAttempts(0);
        delivery.setNextAttemptAt(Instant.now().minusSeconds(10));
        delivery = deliveryRepository.save(delivery);

        alertDispatcher.dispatchDueDeliveries();

        AlertDelivery reloaded = deliveryRepository.findById(delivery.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("PENDING");
        assertThat(reloaded.getAttempts()).isEqualTo(1);
        // Next attempt should be roughly 30 seconds in the future
        assertThat(reloaded.getNextAttemptAt()).isAfter(Instant.now().plusSeconds(20));
    }

    @Test
    @DisplayName("302 redirect response is NOT followed and marks delivery FAILED permanently")
    void deliveryRedirectFailsPermanently() {
        wiremock.stubFor(post(urlEqualTo("/services/T123/B456/webhook-302"))
                .willReturn(aResponse()
                        .withStatus(302)
                        .withHeader("Location", "https://localhost:" + wiremock.getHttpsPort() + "/services/T123/B456/redirected")));

        String webhookUrl = "https://localhost:" + wiremock.getHttpsPort() + "/services/T123/B456/webhook-302";
        byte[] enc = cryptoService.encrypt(webhookUrl);

        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Slack 302");
        ch.setWebhookUrlEnc(enc);
        ch.setWebhookHost("localhost:" + wiremock.getHttpsPort());
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        AlertDelivery delivery = new AlertDelivery();
        delivery.setChangeEventId(eventA.getId());
        delivery.setChannelId(ch.getId());
        delivery.setStatus("PENDING");
        delivery.setNextAttemptAt(Instant.now().minusSeconds(10));
        delivery = deliveryRepository.save(delivery);

        alertDispatcher.dispatchDueDeliveries();

        AlertDelivery reloaded = deliveryRepository.findById(delivery.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("FAILED");
        assertThat(reloaded.getLastErrorCode()).isEqualTo("HTTP_302");
    }

    @Test
    @DisplayName("Look-alike webhook host rejected at send time marks delivery FAILED with URL_BLOCKED")
    void deliveryLookAlikeHostRejectedAtSendTime() {
        String webhookUrl = "https://hooks.slack.com.evil.io/services/T123/B456/token";
        byte[] enc = cryptoService.encrypt(webhookUrl);

        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Evil Slack");
        ch.setWebhookUrlEnc(enc);
        ch.setWebhookHost("hooks.slack.com.evil.io");
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        AlertDelivery delivery = new AlertDelivery();
        delivery.setChangeEventId(eventA.getId());
        delivery.setChannelId(ch.getId());
        delivery.setStatus("PENDING");
        delivery.setNextAttemptAt(Instant.now().minusSeconds(10));
        delivery = deliveryRepository.save(delivery);

        alertDispatcher.dispatchDueDeliveries();

        AlertDelivery reloaded = deliveryRepository.findById(delivery.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("FAILED");
        assertThat(reloaded.getLastErrorCode()).isEqualTo("URL_BLOCKED");
    }

    @Test
    @DisplayName("5th consecutive failed attempt marks delivery FAILED permanently")
    void deliveryMaxAttemptsExceededMarksFailed() {
        wiremock.stubFor(post(urlEqualTo("/services/T123/B456/webhook-max-retries"))
                .willReturn(aResponse().withStatus(500)));

        String webhookUrl = "https://localhost:" + wiremock.getHttpsPort() + "/services/T123/B456/webhook-max-retries";
        byte[] enc = cryptoService.encrypt(webhookUrl);

        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Slack Max Retries");
        ch.setWebhookUrlEnc(enc);
        ch.setWebhookHost("localhost:" + wiremock.getHttpsPort());
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        AlertDelivery delivery = new AlertDelivery();
        delivery.setChangeEventId(eventA.getId());
        delivery.setChannelId(ch.getId());
        delivery.setStatus("PENDING");
        delivery.setAttempts(4); // 4 attempts already made
        delivery.setNextAttemptAt(Instant.now().minusSeconds(10));
        delivery = deliveryRepository.save(delivery);

        alertDispatcher.dispatchDueDeliveries();

        AlertDelivery reloaded = deliveryRepository.findById(delivery.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("FAILED");
        assertThat(reloaded.getAttempts()).isEqualTo(5);
        assertThat(reloaded.getLastErrorCode()).isEqualTo("HTTP_500");
    }

    @Test
    @DisplayName("Disabled alert channel causes delivery to fail with CHANNEL_INACTIVE")
    void deliveryDisabledChannelMarksFailed() {
        String webhookUrl = "https://localhost:" + wiremock.getHttpsPort() + "/services/T123/B456/disabled";
        byte[] enc = cryptoService.encrypt(webhookUrl);

        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Disabled Slack");
        ch.setWebhookUrlEnc(enc);
        ch.setWebhookHost("localhost:" + wiremock.getHttpsPort());
        ch.setMinSeverity("HIGH");
        ch.setEnabled(false); // DISABLED
        ch = channelRepository.save(ch);

        AlertDelivery delivery = new AlertDelivery();
        delivery.setChangeEventId(eventA.getId());
        delivery.setChannelId(ch.getId());
        delivery.setStatus("PENDING");
        delivery.setNextAttemptAt(Instant.now().minusSeconds(10));
        delivery = deliveryRepository.save(delivery);

        alertDispatcher.dispatchDueDeliveries();

        AlertDelivery reloaded = deliveryRepository.findById(delivery.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("FAILED");
        assertThat(reloaded.getLastErrorCode()).isEqualTo("CHANNEL_INACTIVE");
    }
}

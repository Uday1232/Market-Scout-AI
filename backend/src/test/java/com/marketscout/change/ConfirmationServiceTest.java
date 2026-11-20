package com.marketscout.change;

import com.marketscout.alert.AlertOutbox;
import com.marketscout.content.ContentPipeline;
import com.marketscout.content.ProcessedContent;
import com.marketscout.crawl.CrawlJob;
import com.marketscout.crawl.CrawlMetrics;
import com.marketscout.crawl.CrawlSnapshot;
import com.marketscout.crawl.CrawlSnapshotRepository;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.extract.TierNormalizer;
import com.marketscout.fetch.FetchResult;
import com.marketscout.fetch.SafeHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ConfirmationServiceTest {

    @Mock
    private SafeHttpClient safeHttpClient;

    @Mock
    private ContentPipeline contentPipeline;

    @Mock
    private ChangeEventRepository changeEventRepository;

    @Mock
    private CrawlSnapshotRepository crawlSnapshotRepository;

    @Mock
    private PricePointRepository pricePointRepository;

    @Mock
    private AlertOutbox alertOutbox;

    @Mock
    private CrawlMetrics crawlMetrics;

    private TierNormalizer tierNormalizer = new TierNormalizer();
    private ObjectMapper objectMapper = JsonMapper.builder().build();

    private ConfirmationService confirmationService;

    @BeforeEach
    void setUp() {
        confirmationService = new ConfirmationService(
            safeHttpClient,
            contentPipeline,
            changeEventRepository,
            crawlSnapshotRepository,
            pricePointRepository,
            alertOutbox,
            crawlMetrics,
            tierNormalizer,
            objectMapper
        );
    }

    @Test
    @DisplayName("Confirmation refetch matching pending snapshot hash confirms event with zero LLM calls")
    void confirmationMatchingPendingSnapshotConfirmsEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID pendingSnapshotId = UUID.randomUUID();
        UUID baselineSnapshotId = UUID.randomUUID();
        UUID urlId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();

        CrawlJob job = new CrawlJob();
        job.setId(UUID.randomUUID());
        job.setKind("CONFIRMATION");
        job.setRelatedChangeEventId(eventId);
        job.setMonitoredUrlId(urlId);
        job.setWorkspaceId(workspaceId);

        ChangeEvent event = new ChangeEvent();
        event.setId(eventId);
        event.setState("PENDING_CONFIRMATION");
        event.setCurrentSnapshotId(pendingSnapshotId);
        event.setPreviousSnapshotId(baselineSnapshotId);
        event.setMonitoredUrlId(urlId);
        event.setWorkspaceId(workspaceId);

        when(changeEventRepository.findById(eventId)).thenReturn(Optional.of(event));

        CrawlSnapshot pendingSnapshot = new CrawlSnapshot();
        pendingSnapshot.setId(pendingSnapshotId);
        pendingSnapshot.setContentHash("hash-drop-39");
        pendingSnapshot.setExtractedData("""
            {"currency":"USD","billingNote":null,"tiers":[{"name":"Pro","monthlyPrice":39.00,"annualMonthlyPrice":null,"pricingModel":"FLAT","priceText":"$39","features":["10 Trackers"]}]}
            """);

        when(crawlSnapshotRepository.findById(pendingSnapshotId)).thenReturn(Optional.of(pendingSnapshot));

        FetchResult fetchResult = new FetchResult("https://example.com/pricing", 200, "text/html", "<html>...</html>", java.util.Map.of());
        when(safeHttpClient.fetch(anyString())).thenReturn(fetchResult);

        ProcessedContent processed = new ProcessedContent("markdown", "hash-drop-39", false, false);
        when(contentPipeline.process(anyString())).thenReturn(processed);

        confirmationService.processConfirmation(job);

        assertThat(event.getState()).isEqualTo("CONFIRMED");
        assertThat(event.getConfirmedAt()).isNotNull();
        verify(alertOutbox).enqueue(event);
        verify(crawlMetrics).incrementSuccess();
        verify(pricePointRepository).saveAll(any());
    }

    @Test
    @DisplayName("Confirmation refetch matching baseline hash marks event DISCARDED (reverted price change)")
    void confirmationMatchingBaselineDiscardsEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID pendingSnapshotId = UUID.randomUUID();
        UUID baselineSnapshotId = UUID.randomUUID();
        UUID urlId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();

        CrawlJob job = new CrawlJob();
        job.setId(UUID.randomUUID());
        job.setKind("CONFIRMATION");
        job.setRelatedChangeEventId(eventId);
        job.setMonitoredUrlId(urlId);
        job.setWorkspaceId(workspaceId);

        ChangeEvent event = new ChangeEvent();
        event.setId(eventId);
        event.setState("PENDING_CONFIRMATION");
        event.setCurrentSnapshotId(pendingSnapshotId);
        event.setPreviousSnapshotId(baselineSnapshotId);

        when(changeEventRepository.findById(eventId)).thenReturn(Optional.of(event));

        CrawlSnapshot pendingSnapshot = new CrawlSnapshot();
        pendingSnapshot.setId(pendingSnapshotId);
        pendingSnapshot.setContentHash("hash-drop-39");

        CrawlSnapshot baselineSnapshot = new CrawlSnapshot();
        baselineSnapshot.setId(baselineSnapshotId);
        baselineSnapshot.setContentHash("hash-baseline-49");

        when(crawlSnapshotRepository.findById(pendingSnapshotId)).thenReturn(Optional.of(pendingSnapshot));
        when(crawlSnapshotRepository.findById(baselineSnapshotId)).thenReturn(Optional.of(baselineSnapshot));

        FetchResult fetchResult = new FetchResult("https://example.com/pricing", 200, "text/html", "<html>...</html>", java.util.Map.of());
        when(safeHttpClient.fetch(anyString())).thenReturn(fetchResult);

        // Page has reverted to baseline!
        ProcessedContent processed = new ProcessedContent("markdown", "hash-baseline-49", false, false);
        when(contentPipeline.process(anyString())).thenReturn(processed);

        confirmationService.processConfirmation(job);

        assertThat(event.getState()).isEqualTo("DISCARDED");
        verifyNoInteractions(alertOutbox);
        verify(crawlMetrics).incrementUnchanged();
    }

    @Test
    @DisplayName("Confirmation refetch with third hash (neither pending nor baseline) discards event")
    void confirmationThirdHashDiscardsEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID pendingSnapshotId = UUID.randomUUID();
        UUID baselineSnapshotId = UUID.randomUUID();

        CrawlJob job = new CrawlJob();
        job.setId(UUID.randomUUID());
        job.setKind("CONFIRMATION");
        job.setRelatedChangeEventId(eventId);
        job.setMonitoredUrlId(UUID.randomUUID());

        ChangeEvent event = new ChangeEvent();
        event.setId(eventId);
        event.setState("PENDING_CONFIRMATION");
        event.setCurrentSnapshotId(pendingSnapshotId);
        event.setPreviousSnapshotId(baselineSnapshotId);

        when(changeEventRepository.findById(eventId)).thenReturn(Optional.of(event));

        CrawlSnapshot pendingSnapshot = new CrawlSnapshot();
        pendingSnapshot.setId(pendingSnapshotId);
        pendingSnapshot.setContentHash("hash-drop-39");

        CrawlSnapshot baselineSnapshot = new CrawlSnapshot();
        baselineSnapshot.setId(baselineSnapshotId);
        baselineSnapshot.setContentHash("hash-baseline-49");

        when(crawlSnapshotRepository.findById(pendingSnapshotId)).thenReturn(Optional.of(pendingSnapshot));
        when(crawlSnapshotRepository.findById(baselineSnapshotId)).thenReturn(Optional.of(baselineSnapshot));

        FetchResult fetchResult = new FetchResult("https://example.com/pricing", 200, "text/html", "<html>...</html>", java.util.Map.of());
        when(safeHttpClient.fetch(anyString())).thenReturn(fetchResult);

        // Third hash!
        ProcessedContent processed = new ProcessedContent("markdown", "hash-third-unknown", false, false);
        when(contentPipeline.process(anyString())).thenReturn(processed);

        confirmationService.processConfirmation(job);

        assertThat(event.getState()).isEqualTo("DISCARDED");
        verifyNoInteractions(alertOutbox);
        verify(crawlMetrics).incrementUnchanged();
    }

    @Test
    @DisplayName("Confirmation job with null or missing change event exits early")
    void confirmationNullOrMissingEventDoesNothing() throws Exception {
        confirmationService.processConfirmation(null);
        CrawlJob jobNoEvent = new CrawlJob();
        confirmationService.processConfirmation(jobNoEvent);

        CrawlJob jobWithEvent = new CrawlJob();
        UUID missingId = UUID.randomUUID();
        jobWithEvent.setRelatedChangeEventId(missingId);
        when(changeEventRepository.findById(missingId)).thenReturn(Optional.empty());

        confirmationService.processConfirmation(jobWithEvent);

        verifyNoInteractions(safeHttpClient, crawlMetrics);
    }
}

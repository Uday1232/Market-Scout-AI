package com.marketscout.crawl;

import com.marketscout.change.ChangeEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CrawlEntityTest {

    @Test
    @DisplayName("CrawlJob getters and setters")
    void testCrawlJob() {
        CrawlJob job = new CrawlJob();
        UUID id = UUID.randomUUID();
        UUID wsId = UUID.randomUUID();
        UUID urlId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();

        job.setId(id);
        job.setWorkspaceId(wsId);
        job.setMonitoredUrlId(urlId);
        job.setKind("MANUAL");
        job.setStatus("RUNNING");
        job.setRunAt(now);
        job.setAttempts(2);
        job.setMaxAttempts(5);
        job.setLockedBy("worker-1");
        job.setLockedAt(now);
        job.setLastErrorCode("FETCH_FAILED");
        job.setFinishedAt(now);
        job.setRelatedChangeEventId(eventId);
        job.setRequestedBy(userId);
        job.setCreatedAt(now);

        assertThat(job.getId()).isEqualTo(id);
        assertThat(job.getWorkspaceId()).isEqualTo(wsId);
        assertThat(job.getMonitoredUrlId()).isEqualTo(urlId);
        assertThat(job.getKind()).isEqualTo("MANUAL");
        assertThat(job.getStatus()).isEqualTo("RUNNING");
        assertThat(job.getRunAt()).isEqualTo(now);
        assertThat(job.getAttempts()).isEqualTo(2);
        assertThat(job.getMaxAttempts()).isEqualTo(5);
        assertThat(job.getLockedBy()).isEqualTo("worker-1");
        assertThat(job.getLockedAt()).isEqualTo(now);
        assertThat(job.getLastErrorCode()).isEqualTo("FETCH_FAILED");
        assertThat(job.getFinishedAt()).isEqualTo(now);
        assertThat(job.getRelatedChangeEventId()).isEqualTo(eventId);
        assertThat(job.getRequestedBy()).isEqualTo(userId);
        assertThat(job.getCreatedAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("CrawlSnapshot getters and setters")
    void testCrawlSnapshot() {
        CrawlSnapshot snapshot = new CrawlSnapshot();
        UUID id = UUID.randomUUID();
        UUID wsId = UUID.randomUUID();
        UUID urlId = UUID.randomUUID();
        Instant now = Instant.now();

        snapshot.setId(id);
        snapshot.setWorkspaceId(wsId);
        snapshot.setMonitoredUrlId(urlId);
        snapshot.setContentHash("hash123");
        snapshot.setExtractedData("{}");
        snapshot.setExtractionMethod("LLM");
        snapshot.setModelName("gemini");
        snapshot.setPromptTokens(100);
        snapshot.setCompletionTokens(50);
        snapshot.setSourceTruncated(true);
        snapshot.setInjectionSuspected(true);
        snapshot.setCrawledAt(now);

        assertThat(snapshot.getId()).isEqualTo(id);
        assertThat(snapshot.getWorkspaceId()).isEqualTo(wsId);
        assertThat(snapshot.getMonitoredUrlId()).isEqualTo(urlId);
        assertThat(snapshot.getContentHash()).isEqualTo("hash123");
        assertThat(snapshot.getExtractedData()).isEqualTo("{}");
        assertThat(snapshot.getExtractionMethod()).isEqualTo("LLM");
        assertThat(snapshot.getModelName()).isEqualTo("gemini");
        assertThat(snapshot.getPromptTokens()).isEqualTo(100);
        assertThat(snapshot.getCompletionTokens()).isEqualTo(50);
        assertThat(snapshot.isSourceTruncated()).isTrue();
        assertThat(snapshot.isInjectionSuspected()).isTrue();
        assertThat(snapshot.getCrawledAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("UsageDaily and UsageDailyId")
    void testUsageDaily() {
        UUID wsId = UUID.randomUUID();
        LocalDate today = LocalDate.now();

        UsageDailyId id1 = new UsageDailyId(wsId, today);
        UsageDailyId id2 = new UsageDailyId(wsId, today);
        UsageDailyId id3 = new UsageDailyId(UUID.randomUUID(), today);
        UsageDailyId idDefault = new UsageDailyId();

        assertThat(id1).isEqualTo(id2);
        assertThat(id1).isNotEqualTo(id3);
        assertThat(id1.hashCode()).isEqualTo(id2.hashCode());
        assertThat(idDefault.getWorkspaceId()).isNull();

        idDefault.setWorkspaceId(wsId);
        idDefault.setDay(today);
        assertThat(idDefault.getWorkspaceId()).isEqualTo(wsId);
        assertThat(idDefault.getDay()).isEqualTo(today);

        UsageDaily ud = new UsageDaily(id1);
        ud.setId(id1);
        ud.setScans(10);
        ud.setLlmCalls(5);
        ud.setPromptTokens(500);
        ud.setCompletionTokens(200);

        assertThat(ud.getId()).isEqualTo(id1);
        assertThat(ud.getScans()).isEqualTo(10);
        assertThat(ud.getLlmCalls()).isEqualTo(5);
        assertThat(ud.getPromptTokens()).isEqualTo(500);
        assertThat(ud.getCompletionTokens()).isEqualTo(200);
    }

    @Test
    @DisplayName("ChangeEvent getters and setters")
    void testChangeEvent() {
        ChangeEvent event = new ChangeEvent();
        UUID id = UUID.randomUUID();
        UUID wsId = UUID.randomUUID();
        UUID urlId = UUID.randomUUID();
        UUID prevId = UUID.randomUUID();
        UUID currId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();

        event.setId(id);
        event.setWorkspaceId(wsId);
        event.setMonitoredUrlId(urlId);
        event.setPreviousSnapshotId(prevId);
        event.setCurrentSnapshotId(currId);
        event.setSeverity("HIGH");
        event.setState("CONFIRMED");
        event.setAnomalyReasons("[]");
        event.setSummaryText("Summary");
        event.setDiffPayload("{}");
        event.setRead(true);
        event.setDetectedAt(now);
        event.setConfirmedAt(now);
        event.setReviewedBy(userId);
        event.setReviewedAt(now);

        assertThat(event.getId()).isEqualTo(id);
        assertThat(event.getWorkspaceId()).isEqualTo(wsId);
        assertThat(event.getMonitoredUrlId()).isEqualTo(urlId);
        assertThat(event.getPreviousSnapshotId()).isEqualTo(prevId);
        assertThat(event.getCurrentSnapshotId()).isEqualTo(currId);
        assertThat(event.getSeverity()).isEqualTo("HIGH");
        assertThat(event.getState()).isEqualTo("CONFIRMED");
        assertThat(event.getAnomalyReasons()).isEqualTo("[]");
        assertThat(event.getSummaryText()).isEqualTo("Summary");
        assertThat(event.getDiffPayload()).isEqualTo("{}");
        assertThat(event.isRead()).isTrue();
        assertThat(event.getDetectedAt()).isEqualTo(now);
        assertThat(event.getConfirmedAt()).isEqualTo(now);
        assertThat(event.getReviewedBy()).isEqualTo(userId);
        assertThat(event.getReviewedAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("CrawlException error code and cause")
    void testCrawlException() {
        CrawlException ce1 = new CrawlException("CODE_A", "Message A");
        assertThat(ce1.getErrorCode()).isEqualTo("CODE_A");
        assertThat(ce1.getMessage()).isEqualTo("Message A");

        Throwable cause = new RuntimeException("root");
        CrawlException ce2 = new CrawlException("CODE_B", "Message B", cause);
        assertThat(ce2.getErrorCode()).isEqualTo("CODE_B");
        assertThat(ce2.getCause()).isEqualTo(cause);
    }
}

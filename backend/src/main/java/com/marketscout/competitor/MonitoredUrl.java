package com.marketscout.competitor;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "monitored_urls", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"competitor_id", "url"})
})
public class MonitoredUrl {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "competitor_id", nullable = false)
    private UUID competitorId;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(nullable = false, length = 2048)
    private String url;

    @Column(name = "page_type", nullable = false, length = 20)
    private String pageType = "PRICING";

    @Column(name = "scan_frequency", nullable = false, length = 20)
    private String scanFrequency;

    @Column(name = "is_active", nullable = false)
    private boolean isActive = true;

    @Column(nullable = false, length = 30)
    private String status = "PENDING";

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "last_content_hash", length = 64, columnDefinition = "char(64)")
    private String lastContentHash;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "dismissed_content_hash", length = 64, columnDefinition = "char(64)")
    private String dismissedContentHash;

    @Column(name = "last_cleaned_markdown", columnDefinition = "TEXT")
    private String lastCleanedMarkdown;

    @Column(name = "baseline_snapshot_id")
    private UUID baselineSnapshotId;

    @Column(name = "latest_snapshot_id")
    private UUID latestSnapshotId;

    @Column(name = "last_error_code", length = 40)
    private String lastErrorCode;

    @Column(name = "consecutive_failures", nullable = false)
    private int consecutiveFailures = 0;

    @Column(name = "last_crawled_at")
    private Instant lastCrawledAt;

    @Column(name = "next_scan_at")
    private Instant nextScanAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public MonitoredUrl() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getCompetitorId() { return competitorId; }
    public void setCompetitorId(UUID competitorId) { this.competitorId = competitorId; }

    public UUID getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(UUID workspaceId) { this.workspaceId = workspaceId; }

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }

    public String getPageType() { return pageType; }
    public void setPageType(String pageType) { this.pageType = pageType; }

    public String getScanFrequency() { return scanFrequency; }
    public void setScanFrequency(String scanFrequency) { this.scanFrequency = scanFrequency; }

    public boolean isActive() { return isActive; }
    public void setActive(boolean active) { isActive = active; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getLastContentHash() { return lastContentHash; }
    public void setLastContentHash(String lastContentHash) { this.lastContentHash = lastContentHash; }

    public String getDismissedContentHash() { return dismissedContentHash; }
    public void setDismissedContentHash(String dismissedContentHash) { this.dismissedContentHash = dismissedContentHash; }

    public String getLastCleanedMarkdown() { return lastCleanedMarkdown; }
    public void setLastCleanedMarkdown(String lastCleanedMarkdown) { this.lastCleanedMarkdown = lastCleanedMarkdown; }

    public UUID getBaselineSnapshotId() { return baselineSnapshotId; }
    public void setBaselineSnapshotId(UUID baselineSnapshotId) { this.baselineSnapshotId = baselineSnapshotId; }

    public UUID getLatestSnapshotId() { return latestSnapshotId; }
    public void setLatestSnapshotId(UUID latestSnapshotId) { this.latestSnapshotId = latestSnapshotId; }

    public String getLastErrorCode() { return lastErrorCode; }
    public void setLastErrorCode(String lastErrorCode) { this.lastErrorCode = lastErrorCode; }

    public int getConsecutiveFailures() { return consecutiveFailures; }
    public void setConsecutiveFailures(int consecutiveFailures) { this.consecutiveFailures = consecutiveFailures; }

    public Instant getLastCrawledAt() { return lastCrawledAt; }
    public void setLastCrawledAt(Instant lastCrawledAt) { this.lastCrawledAt = lastCrawledAt; }

    public Instant getNextScanAt() { return nextScanAt; }
    public void setNextScanAt(Instant nextScanAt) { this.nextScanAt = nextScanAt; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

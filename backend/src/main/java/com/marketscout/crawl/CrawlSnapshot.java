package com.marketscout.crawl;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "crawl_snapshots")
public class CrawlSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "monitored_url_id", nullable = false)
    private UUID monitoredUrlId;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "content_hash", nullable = false, length = 64, columnDefinition = "char(64)")
    private String contentHash;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "extracted_data", nullable = false, columnDefinition = "jsonb")
    private String extractedData;

    @Column(name = "extraction_method", nullable = false, length = 30)
    private String extractionMethod;

    @Column(name = "model_name", length = 60)
    private String modelName;

    @Column(name = "prompt_tokens", nullable = false)
    private int promptTokens = 0;

    @Column(name = "completion_tokens", nullable = false)
    private int completionTokens = 0;

    @Column(name = "source_truncated", nullable = false)
    private boolean sourceTruncated = false;

    @Column(name = "injection_suspected", nullable = false)
    private boolean injectionSuspected = false;

    @Column(name = "crawled_at", nullable = false, updatable = false)
    private Instant crawledAt = Instant.now();

    public CrawlSnapshot() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getMonitoredUrlId() { return monitoredUrlId; }
    public void setMonitoredUrlId(UUID monitoredUrlId) { this.monitoredUrlId = monitoredUrlId; }

    public UUID getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(UUID workspaceId) { this.workspaceId = workspaceId; }

    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }

    public String getExtractedData() { return extractedData; }
    public void setExtractedData(String extractedData) { this.extractedData = extractedData; }

    public String getExtractionMethod() { return extractionMethod; }
    public void setExtractionMethod(String extractionMethod) { this.extractionMethod = extractionMethod; }

    public String getModelName() { return modelName; }
    public void setModelName(String modelName) { this.modelName = modelName; }

    public int getPromptTokens() { return promptTokens; }
    public void setPromptTokens(int promptTokens) { this.promptTokens = promptTokens; }

    public int getCompletionTokens() { return completionTokens; }
    public void setCompletionTokens(int completionTokens) { this.completionTokens = completionTokens; }

    public boolean isSourceTruncated() { return sourceTruncated; }
    public void setSourceTruncated(boolean sourceTruncated) { this.sourceTruncated = sourceTruncated; }

    public boolean isInjectionSuspected() { return injectionSuspected; }
    public void setInjectionSuspected(boolean injectionSuspected) { this.injectionSuspected = injectionSuspected; }

    public Instant getCrawledAt() { return crawledAt; }
    public void setCrawledAt(Instant crawledAt) { this.crawledAt = crawledAt; }
}

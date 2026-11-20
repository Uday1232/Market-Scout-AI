package com.marketscout.change;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "change_events")
public class ChangeEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "monitored_url_id", nullable = false)
    private UUID monitoredUrlId;

    @Column(name = "previous_snapshot_id")
    private UUID previousSnapshotId;

    @Column(name = "current_snapshot_id", nullable = false)
    private UUID currentSnapshotId;

    @Column(nullable = false, length = 10)
    private String severity;

    @Column(nullable = false, length = 25)
    private String state;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "anomaly_reasons", nullable = false, columnDefinition = "jsonb")
    private String anomalyReasons = "[]";

    @Column(name = "summary_text", nullable = false, columnDefinition = "TEXT")
    private String summaryText;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "diff_payload", nullable = false, columnDefinition = "jsonb")
    private String diffPayload;

    @Column(name = "is_read", nullable = false)
    private boolean isRead = false;

    @Column(name = "detected_at", nullable = false, updatable = false)
    private Instant detectedAt = Instant.now();

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    public ChangeEvent() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(UUID workspaceId) { this.workspaceId = workspaceId; }

    public UUID getMonitoredUrlId() { return monitoredUrlId; }
    public void setMonitoredUrlId(UUID monitoredUrlId) { this.monitoredUrlId = monitoredUrlId; }

    public UUID getPreviousSnapshotId() { return previousSnapshotId; }
    public void setPreviousSnapshotId(UUID previousSnapshotId) { this.previousSnapshotId = previousSnapshotId; }

    public UUID getCurrentSnapshotId() { return currentSnapshotId; }
    public void setCurrentSnapshotId(UUID currentSnapshotId) { this.currentSnapshotId = currentSnapshotId; }

    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }

    public String getAnomalyReasons() { return anomalyReasons; }
    public void setAnomalyReasons(String anomalyReasons) { this.anomalyReasons = anomalyReasons; }

    public String getSummaryText() { return summaryText; }
    public void setSummaryText(String summaryText) { this.summaryText = summaryText; }

    public String getDiffPayload() { return diffPayload; }
    public void setDiffPayload(String diffPayload) { this.diffPayload = diffPayload; }

    public boolean isRead() { return isRead; }
    public void setRead(boolean read) { isRead = read; }

    public Instant getDetectedAt() { return detectedAt; }
    public void setDetectedAt(Instant detectedAt) { this.detectedAt = detectedAt; }

    public Instant getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(Instant confirmedAt) { this.confirmedAt = confirmedAt; }

    public UUID getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(UUID reviewedBy) { this.reviewedBy = reviewedBy; }

    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
}

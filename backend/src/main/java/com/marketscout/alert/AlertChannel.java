package com.marketscout.alert;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "alert_channels")
public class AlertChannel {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(nullable = false, length = 10)
    private String type;

    @Column(nullable = false, length = 80)
    private String label;

    @Column(name = "webhook_url_enc", nullable = false)
    private byte[] webhookUrlEnc;

    @Column(name = "webhook_host", nullable = false, length = 100)
    private String webhookHost;

    @Column(name = "min_severity", nullable = false, length = 10)
    private String minSeverity = "HIGH";

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public AlertChannel() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(UUID workspaceId) { this.workspaceId = workspaceId; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public byte[] getWebhookUrlEnc() { return webhookUrlEnc; }
    public void setWebhookUrlEnc(byte[] webhookUrlEnc) { this.webhookUrlEnc = webhookUrlEnc; }

    public String getWebhookHost() { return webhookHost; }
    public void setWebhookHost(String webhookHost) { this.webhookHost = webhookHost; }

    public String getMinSeverity() { return minSeverity; }
    public void setMinSeverity(String minSeverity) { this.minSeverity = minSeverity; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}

package com.marketscout.dashboard;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "price_points")
public class PricePoint {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "snapshot_id", nullable = false)
    private UUID snapshotId;

    @Column(name = "monitored_url_id", nullable = false)
    private UUID monitoredUrlId;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "tier_key", nullable = false, length = 120)
    private String tierKey;

    @Column(name = "tier_name", nullable = false, length = 150)
    private String tierName;

    @Column(name = "tier_rank", nullable = false)
    private short tierRank;

    @Column(name = "monthly_price", precision = 14, scale = 4)
    private BigDecimal monthlyPrice;

    @Column(name = "annual_monthly_price", precision = 14, scale = 4)
    private BigDecimal annualMonthlyPrice;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 3, columnDefinition = "char(3)")
    private String currency;

    @Column(name = "pricing_model", nullable = false, length = 20)
    private String pricingModel;

    @Column(name = "price_text", length = 100)
    private String priceText;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt = Instant.now();

    public PricePoint() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public UUID getSnapshotId() { return snapshotId; }
    public void setSnapshotId(UUID snapshotId) { this.snapshotId = snapshotId; }

    public UUID getMonitoredUrlId() { return monitoredUrlId; }
    public void setMonitoredUrlId(UUID monitoredUrlId) { this.monitoredUrlId = monitoredUrlId; }

    public UUID getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(UUID workspaceId) { this.workspaceId = workspaceId; }

    public String getTierKey() { return tierKey; }
    public void setTierKey(String tierKey) { this.tierKey = tierKey; }

    public String getTierName() { return tierName; }
    public void setTierName(String tierName) { this.tierName = tierName; }

    public short getTierRank() { return tierRank; }
    public void setTierRank(short tierRank) { this.tierRank = tierRank; }

    public BigDecimal getMonthlyPrice() { return monthlyPrice; }
    public void setMonthlyPrice(BigDecimal monthlyPrice) { this.monthlyPrice = monthlyPrice; }

    public BigDecimal getAnnualMonthlyPrice() { return annualMonthlyPrice; }
    public void setAnnualMonthlyPrice(BigDecimal annualMonthlyPrice) { this.annualMonthlyPrice = annualMonthlyPrice; }

    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }

    public String getPricingModel() { return pricingModel; }
    public void setPricingModel(String pricingModel) { this.pricingModel = pricingModel; }

    public String getPriceText() { return priceText; }
    public void setPriceText(String priceText) { this.priceText = priceText; }

    public Instant getRecordedAt() { return recordedAt; }
    public void setRecordedAt(Instant recordedAt) { this.recordedAt = recordedAt; }
}

package com.marketscout.tenancy;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workspaces")
public class Workspace {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "is_demo", nullable = false)
    private boolean isDemo = false;

    @Column(name = "daily_scan_limit", nullable = false)
    private int dailyScanLimit = 50;

    @Column(name = "daily_llm_call_limit", nullable = false)
    private int dailyLlmCallLimit = 100;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Workspace() {}

    public Workspace(String name, boolean isDemo) {
        this.name = name;
        this.isDemo = isDemo;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public boolean isDemo() { return isDemo; }
    public void setDemo(boolean demo) { isDemo = demo; }

    public int getDailyScanLimit() { return dailyScanLimit; }
    public void setDailyScanLimit(int dailyScanLimit) { this.dailyScanLimit = dailyScanLimit; }

    public int getDailyLlmCallLimit() { return dailyLlmCallLimit; }
    public void setDailyLlmCallLimit(int dailyLlmCallLimit) { this.dailyLlmCallLimit = dailyLlmCallLimit; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

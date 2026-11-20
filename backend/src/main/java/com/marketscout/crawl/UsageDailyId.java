package com.marketscout.crawl;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class UsageDailyId implements Serializable {

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "day", nullable = false)
    private LocalDate day;

    public UsageDailyId() {}

    public UsageDailyId(UUID workspaceId, LocalDate day) {
        this.workspaceId = workspaceId;
        this.day = day;
    }

    public UUID getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(UUID workspaceId) { this.workspaceId = workspaceId; }

    public LocalDate getDay() { return day; }
    public void setDay(LocalDate day) { this.day = day; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        UsageDailyId that = (UsageDailyId) o;
        return Objects.equals(workspaceId, that.workspaceId) && Objects.equals(day, that.day);
    }

    @Override
    public int hashCode() {
        return Objects.hash(workspaceId, day);
    }
}

package com.marketscout.crawl;

import jakarta.persistence.*;

@Entity
@Table(name = "usage_daily")
public class UsageDaily {

    @EmbeddedId
    private UsageDailyId id;

    @Column(nullable = false)
    private int scans = 0;

    @Column(name = "llm_calls", nullable = false)
    private int llmCalls = 0;

    @Column(name = "prompt_tokens", nullable = false)
    private long promptTokens = 0;

    @Column(name = "completion_tokens", nullable = false)
    private long completionTokens = 0;

    public UsageDaily() {}

    public UsageDaily(UsageDailyId id) {
        this.id = id;
    }

    public UsageDailyId getId() { return id; }
    public void setId(UsageDailyId id) { this.id = id; }

    public int getScans() { return scans; }
    public void setScans(int scans) { this.scans = scans; }

    public int getLlmCalls() { return llmCalls; }
    public void setLlmCalls(int llmCalls) { this.llmCalls = llmCalls; }

    public long getPromptTokens() { return promptTokens; }
    public void setPromptTokens(long promptTokens) { this.promptTokens = promptTokens; }

    public long getCompletionTokens() { return completionTokens; }
    public void setCompletionTokens(long completionTokens) { this.completionTokens = completionTokens; }
}

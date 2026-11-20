package com.marketscout.crawl;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class CrawlMetrics {

    private final Counter successCounter;
    private final Counter unchangedCounter;
    private final Counter failedCounter;
    private final Counter blockedCounter;
    private final Counter llmCallsCounter;
    private final Counter llmCallsAvoidedCounter;

    public CrawlMetrics(MeterRegistry registry) {
        this.successCounter = registry.counter("marketscout.crawl.success");
        this.unchangedCounter = registry.counter("marketscout.crawl.unchanged");
        this.failedCounter = registry.counter("marketscout.crawl.failed");
        this.blockedCounter = registry.counter("marketscout.crawl.blocked");
        this.llmCallsCounter = registry.counter("marketscout.crawl.llm_calls");
        this.llmCallsAvoidedCounter = registry.counter("marketscout.crawl.llm_calls_avoided");
    }

    public void incrementSuccess() { successCounter.increment(); }
    public void incrementUnchanged() { unchangedCounter.increment(); }
    public void incrementFailed() { failedCounter.increment(); }
    public void incrementBlocked() { blockedCounter.increment(); }
    public void incrementLlmCalls(double count) { llmCallsCounter.increment(count); }
    public void incrementLlmCallsAvoided(double count) { llmCallsAvoidedCounter.increment(count); }
}

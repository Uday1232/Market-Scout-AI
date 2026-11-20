package com.marketscout.crawl;

@FunctionalInterface
public interface JobExecutor {
    void execute(CrawlJob job) throws Exception;
}

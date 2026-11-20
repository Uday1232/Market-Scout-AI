package com.marketscout.crawl.cli;

import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.CrawlJob;
import com.marketscout.crawl.CrawlOrchestrator;
import com.marketscout.crawl.JobRepository;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;

@Component
@Profile("dev")
public class CrawlCliRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(CrawlCliRunner.class);

    private final JobRepository jobRepository;
    private final CrawlOrchestrator orchestrator;
    private final WorkspaceRepository workspaceRepository;
    private final CompetitorRepository competitorRepository;
    private final MonitoredUrlRepository monitoredUrlRepository;

    @Value("${app.cli.scan-url:}")
    private String scanUrl;

    public CrawlCliRunner(
        JobRepository jobRepository,
        CrawlOrchestrator orchestrator,
        WorkspaceRepository workspaceRepository,
        CompetitorRepository competitorRepository,
        MonitoredUrlRepository monitoredUrlRepository
    ) {
        this.jobRepository = jobRepository;
        this.orchestrator = orchestrator;
        this.workspaceRepository = workspaceRepository;
        this.competitorRepository = competitorRepository;
        this.monitoredUrlRepository = monitoredUrlRepository;
    }

    @Override
    public void run(String... args) {
        String targetUrl = scanUrl;
        if (targetUrl == null || targetUrl.isBlank()) {
            for (String arg : args) {
                if (arg.startsWith("--scan-url=")) {
                    targetUrl = arg.substring("--scan-url=".length());
                    break;
                }
            }
        }

        if (targetUrl == null || targetUrl.isBlank()) {
            return;
        }

        final String finalTargetUrl = targetUrl;
        log.info("[CrawlCliRunner] Running end-to-end crawl scan for: {}", finalTargetUrl);
        try {
            Workspace ws = workspaceRepository.findAll().stream().findFirst().orElseGet(() ->
                workspaceRepository.save(new Workspace("Dev Workspace", false))
            );

            String host = URI.create(finalTargetUrl).getHost();
            Competitor comp = competitorRepository.findByWorkspaceIdAndDomain(ws.getId(), host)
                .orElseGet(() -> competitorRepository.save(new Competitor(ws.getId(), host, host)));

            MonitoredUrl url = monitoredUrlRepository.findByCompetitorIdAndUrl(comp.getId(), finalTargetUrl)
                .orElseGet(() -> {
                    MonitoredUrl u = new MonitoredUrl();
                    u.setWorkspaceId(ws.getId());
                    u.setCompetitorId(comp.getId());
                    u.setUrl(finalTargetUrl);
                    u.setPageType("PRICING");
                    u.setScanFrequency("ON_DEMAND");
                    return monitoredUrlRepository.save(u);
                });

            CrawlJob job = new CrawlJob();
            job.setMonitoredUrlId(url.getId());
            job.setWorkspaceId(ws.getId());
            job.setKind("MANUAL");
            job.setStatus("QUEUED");
            job.setRunAt(Instant.now());
            job = jobRepository.save(job);

            Optional<CrawlJob> claimed = jobRepository.claimNextJob("cli-runner", Instant.now());
            if (claimed.isPresent()) {
                orchestrator.execute(claimed.get());
                log.info("[CrawlCliRunner] Crawl job completed successfully (ID: {})", claimed.get().getId());
            }
        } catch (Exception e) {
            log.error("[CrawlCliRunner] Crawl execution failed: {}", e.getMessage(), e);
        }
    }
}

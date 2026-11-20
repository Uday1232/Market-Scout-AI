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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CrawlCliRunnerTest {

    @Mock
    private JobRepository jobRepository;

    @Mock
    private CrawlOrchestrator orchestrator;

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private CompetitorRepository competitorRepository;

    @Mock
    private MonitoredUrlRepository monitoredUrlRepository;

    @Test
    @DisplayName("Run with no arguments exits gracefully")
    void runWithNoArgsDoesNothing() {
        CrawlCliRunner runner = new CrawlCliRunner(
            jobRepository,
            orchestrator,
            workspaceRepository,
            competitorRepository,
            monitoredUrlRepository
        );

        assertDoesNotThrow(() -> runner.run());
        verifyNoInteractions(orchestrator, jobRepository);
    }

    @Test
    @DisplayName("Run with --scan-url executes end-to-end crawl scan")
    void runWithScanUrlExecutesScan() throws Exception {
        CrawlCliRunner runner = new CrawlCliRunner(
            jobRepository,
            orchestrator,
            workspaceRepository,
            competitorRepository,
            monitoredUrlRepository
        );

        Workspace ws = new Workspace("Test WS", false);
        ws.setId(UUID.randomUUID());
        when(workspaceRepository.findAll()).thenReturn(List.of(ws));

        Competitor comp = new Competitor(ws.getId(), "example.com", "example.com");
        comp.setId(UUID.randomUUID());
        when(competitorRepository.findByWorkspaceIdAndDomain(eq(ws.getId()), eq("example.com")))
            .thenReturn(Optional.of(comp));

        MonitoredUrl url = new MonitoredUrl();
        url.setId(UUID.randomUUID());
        url.setWorkspaceId(ws.getId());
        url.setCompetitorId(comp.getId());
        url.setUrl("https://example.com/pricing");
        when(monitoredUrlRepository.findByCompetitorIdAndUrl(eq(comp.getId()), eq("https://example.com/pricing")))
            .thenReturn(Optional.of(url));

        CrawlJob job = new CrawlJob();
        job.setId(UUID.randomUUID());
        when(jobRepository.save(any(CrawlJob.class))).thenReturn(job);
        when(jobRepository.claimNextJob(eq("cli-runner"), any())).thenReturn(Optional.of(job));

        assertDoesNotThrow(() -> runner.run("--scan-url=https://example.com/pricing"));

        verify(orchestrator).execute(job);
    }

    @Test
    @DisplayName("Run handles exceptions gracefully without crashing")
    void runHandlesExceptionGracefully() {
        CrawlCliRunner runner = new CrawlCliRunner(
            jobRepository,
            orchestrator,
            workspaceRepository,
            competitorRepository,
            monitoredUrlRepository
        );

        when(workspaceRepository.findAll()).thenThrow(new RuntimeException("Database down"));

        assertDoesNotThrow(() -> runner.run("--scan-url=https://example.com/pricing"));
        verifyNoInteractions(orchestrator);
    }
}

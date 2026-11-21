package com.marketscout.crawl;

import com.marketscout.common.audit.AuditLogger;
import com.marketscout.common.audit.ClientIpResolver;
import com.marketscout.common.error.ResourceNotFoundException;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.dto.JobResponse;
import com.marketscout.crawl.dto.JobStatusResponse;
import com.marketscout.security.AuthenticatedUser;
import com.marketscout.security.WorkspaceWriteGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ScanController {

    private final ManualScanService manualScanService;
    private final CrawlJobRepository crawlJobRepository;
    private final MonitoredUrlRepository monitoredUrlRepository;
    private final WorkspaceWriteGuard writeGuard;
    private final AuditLogger auditLogger;
    private final ClientIpResolver clientIpResolver;

    public ScanController(
            ManualScanService manualScanService,
            CrawlJobRepository crawlJobRepository,
            MonitoredUrlRepository monitoredUrlRepository,
            WorkspaceWriteGuard writeGuard,
            AuditLogger auditLogger,
            ClientIpResolver clientIpResolver
    ) {
        this.manualScanService = manualScanService;
        this.crawlJobRepository = crawlJobRepository;
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.writeGuard = writeGuard;
        this.auditLogger = auditLogger;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/urls/{id}/scan")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<JobResponse> triggerScan(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);

        // Verify URL belongs to tenant before triggering
        if (!monitoredUrlRepository.existsByIdAndWorkspaceId(id, user.workspaceId())) {
            throw new ResourceNotFoundException("Monitored URL not found");
        }

        String ip = clientIpResolver.resolveClientIp(httpRequest);
        CrawlJob job = manualScanService.triggerScan(id, user.workspaceId(), user.userId());

        auditLogger.log(user.workspaceId(), user.userId(), "SCAN_TRIGGER", "CRAWL_JOB", job.getId().toString(), ip,
                Map.of("urlId", id.toString(), "status", job.getStatus()));

        JobResponse response = new JobResponse(
                job.getId(),
                job.getMonitoredUrlId(),
                job.getStatus(),
                job.getKind(),
                job.getRunAt(),
                job.getCreatedAt()
        );

        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    @GetMapping("/jobs/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<JobStatusResponse> getJob(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id
    ) {
        CrawlJob job = crawlJobRepository.findByIdAndWorkspaceId(id, user.workspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));

        String urlStatus = monitoredUrlRepository.findByIdAndWorkspaceId(job.getMonitoredUrlId(), user.workspaceId())
                .map(MonitoredUrl::getStatus)
                .orElse("UNKNOWN");

        JobStatusResponse response = new JobStatusResponse(
                job.getId(),
                job.getMonitoredUrlId(),
                job.getStatus(),
                job.getKind(),
                job.getAttempts(),
                job.getMaxAttempts(),
                job.getLastErrorCode(),
                job.getRunAt(),
                job.getCreatedAt(),
                job.getFinishedAt(),
                urlStatus
        );

        return ResponseEntity.ok(response);
    }
}

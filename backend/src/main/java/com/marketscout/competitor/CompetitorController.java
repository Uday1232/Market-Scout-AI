package com.marketscout.competitor;

import com.marketscout.common.audit.ClientIpResolver;
import com.marketscout.competitor.dto.*;
import com.marketscout.security.AuthenticatedUser;
import com.marketscout.security.WorkspaceWriteGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class CompetitorController {

    private final CompetitorService competitorService;
    private final WorkspaceWriteGuard writeGuard;
    private final ClientIpResolver clientIpResolver;

    public CompetitorController(
            CompetitorService competitorService,
            WorkspaceWriteGuard writeGuard,
            ClientIpResolver clientIpResolver
    ) {
        this.competitorService = competitorService;
        this.writeGuard = writeGuard;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/competitors")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<CompetitorResponse> createCompetitor(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody CreateCompetitorRequest request,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        CompetitorResponse response = competitorService.createCompetitor(user.workspaceId(), request, user.userId(), ip);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @DeleteMapping("/competitors/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteCompetitor(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        competitorService.deleteCompetitor(user.workspaceId(), id, user.userId(), ip);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/competitors/{id}/urls")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MonitoredUrlResponse> createUrl(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id,
            @RequestBody CreateMonitoredUrlRequest request,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        MonitoredUrlResponse response = competitorService.createUrl(user.workspaceId(), id, request, user.userId(), ip);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PatchMapping("/urls/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<MonitoredUrlResponse> updateUrl(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id,
            @RequestBody UpdateMonitoredUrlRequest request,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        MonitoredUrlResponse response = competitorService.updateUrl(user.workspaceId(), id, request, user.userId(), ip);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/urls/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteUrl(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        competitorService.deleteUrl(user.workspaceId(), id, user.userId(), ip);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/competitors")
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<List<CompetitorWithUrlsResponse>> getCompetitors(
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        List<CompetitorWithUrlsResponse> competitors = competitorService.getCompetitorsWithUrls(user.workspaceId());
        return ResponseEntity.ok(competitors);
    }
}

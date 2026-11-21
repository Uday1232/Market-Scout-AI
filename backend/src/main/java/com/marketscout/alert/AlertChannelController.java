package com.marketscout.alert;

import com.marketscout.alert.dto.*;
import com.marketscout.common.audit.ClientIpResolver;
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
@RequestMapping("/api/v1/alert-channels")
public class AlertChannelController {

    private final AlertChannelService alertChannelService;
    private final WorkspaceWriteGuard writeGuard;
    private final ClientIpResolver clientIpResolver;

    public AlertChannelController(
            AlertChannelService alertChannelService,
            WorkspaceWriteGuard writeGuard,
            ClientIpResolver clientIpResolver
    ) {
        this.alertChannelService = alertChannelService;
        this.writeGuard = writeGuard;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<List<AlertChannelResponse>> getChannels(
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        return ResponseEntity.ok(alertChannelService.getChannels(user.workspaceId()));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AlertChannelResponse> createChannel(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody CreateAlertChannelRequest request,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        return ResponseEntity.status(HttpStatus.CREATED).body(
                alertChannelService.createChannel(user.workspaceId(), request, user.userId(), ip)
        );
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AlertChannelResponse> updateChannel(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id,
            @RequestBody UpdateAlertChannelRequest request,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        return ResponseEntity.ok(
                alertChannelService.updateChannel(user.workspaceId(), id, request, user.userId(), ip)
        );
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteChannel(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        alertChannelService.deleteChannel(user.workspaceId(), id, user.userId(), ip);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/test")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<TestAlertChannelResponse> testChannel(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        return ResponseEntity.ok(
                alertChannelService.testChannel(user.workspaceId(), id, user.userId(), ip)
        );
    }
}

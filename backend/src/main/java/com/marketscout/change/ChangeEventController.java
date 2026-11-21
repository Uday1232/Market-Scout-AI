package com.marketscout.change;

import com.marketscout.change.dto.ChangeEventDetailResponse;
import com.marketscout.change.dto.PagedChangeEventsResponse;
import com.marketscout.change.dto.ReviewDecisionRequest;
import com.marketscout.common.audit.ClientIpResolver;
import com.marketscout.security.AuthenticatedUser;
import com.marketscout.security.WorkspaceWriteGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/change-events")
public class ChangeEventController {

    private final ChangeEventService changeEventService;
    private final WorkspaceWriteGuard writeGuard;
    private final ClientIpResolver clientIpResolver;

    public ChangeEventController(
            ChangeEventService changeEventService,
            WorkspaceWriteGuard writeGuard,
            ClientIpResolver clientIpResolver
    ) {
        this.changeEventService = changeEventService;
        this.writeGuard = writeGuard;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<PagedChangeEventsResponse> getChangeEvents(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) List<String> state,
            @RequestParam(required = false, defaultValue = "false") Boolean unreadOnly,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false, defaultValue = "20") int limit
    ) {
        PagedChangeEventsResponse response = changeEventService.getFeed(
                user.workspaceId(), severity, state, unreadOnly, cursor, limit
        );
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<ChangeEventDetailResponse> getChangeEvent(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id
    ) {
        ChangeEventDetailResponse response = changeEventService.getDetail(user.workspaceId(), id);
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/{id}/read")
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<Void> markAsRead(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id
    ) {
        changeEventService.markAsRead(user.workspaceId(), id, user.demoWorkspace());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/review")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ChangeEventDetailResponse> reviewEvent(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID id,
            @RequestBody ReviewDecisionRequest request,
            HttpServletRequest httpRequest
    ) {
        writeGuard.assertCanWrite(user);
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        ChangeEventDetailResponse response = changeEventService.reviewEvent(
                user.workspaceId(), id, request, user, ip
        );
        return ResponseEntity.ok(response);
    }
}

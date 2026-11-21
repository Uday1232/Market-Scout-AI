package com.marketscout.dashboard;

import com.marketscout.dashboard.dto.DashboardSummaryResponse;
import com.marketscout.dashboard.dto.PriceTrendsResponse;
import com.marketscout.dashboard.dto.PricingMatrixResponse;
import com.marketscout.security.AuthenticatedUser;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<DashboardSummaryResponse> getSummary(
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        DashboardSummaryResponse response = dashboardService.getSummary(user.workspaceId());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/pricing-matrix")
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<PricingMatrixResponse> getPricingMatrix(
            @AuthenticationPrincipal AuthenticatedUser user
    ) {
        PricingMatrixResponse response = dashboardService.getPricingMatrix(user.workspaceId());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/price-trends")
    @PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<PriceTrendsResponse> getPriceTrends(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false, defaultValue = "ENTRY") String rank,
            @RequestParam(required = false, defaultValue = "6") int months
    ) {
        PriceTrendsResponse response = dashboardService.getPriceTrends(user.workspaceId(), rank, months);
        return ResponseEntity.ok(response);
    }
}

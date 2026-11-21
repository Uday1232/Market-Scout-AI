package com.marketscout.demo;

import com.marketscout.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/demo")
public class DemoController {

    private final DemoService demoService;

    public DemoController(DemoService demoService) {
        this.demoService = demoService;
    }

    @PostMapping("/scenario/{step}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<DemoScenarioResponse> triggerScenario(
            @PathVariable String step,
            HttpServletRequest request
    ) {
        AuthenticatedUser user = (AuthenticatedUser) SecurityContextHolder.getContext()
                .getAuthentication()
                .getPrincipal();

        if (!user.demoWorkspace()) {
            throw new AccessDeniedException("Demo scenario is only available in demo workspace");
        }

        String ip = request.getRemoteAddr();
        DemoScenarioResponse response = demoService.triggerScenario(user.workspaceId(), step, user.userId(), ip);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }
}

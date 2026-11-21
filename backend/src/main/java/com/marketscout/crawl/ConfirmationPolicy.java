package com.marketscout.crawl;

import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class ConfirmationPolicy {

    private final int defaultDelayMinutes;
    private final WorkspaceRepository workspaceRepository;

    public ConfirmationPolicy(
            @Value("${app.crawl.confirm-delay-minutes:15}") int defaultDelayMinutes,
            WorkspaceRepository workspaceRepository
    ) {
        this.defaultDelayMinutes = defaultDelayMinutes;
        this.workspaceRepository = workspaceRepository;
    }

    public int getDelayMinutes(UUID workspaceId) {
        if (workspaceId == null) {
            return defaultDelayMinutes;
        }
        boolean isDemo = workspaceRepository.findById(workspaceId)
                .map(Workspace::isDemo)
                .orElse(false);
        if (isDemo) {
            return 0;
        }
        return defaultDelayMinutes;
    }
}

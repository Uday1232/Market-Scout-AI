package com.marketscout.crawl;

import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConfirmationPolicyTest {

    private final WorkspaceRepository workspaceRepository = mock(WorkspaceRepository.class);
    private final ConfirmationPolicy confirmationPolicy = new ConfirmationPolicy(15, workspaceRepository);

    @Test
    @DisplayName("Returns 0 minutes confirmation delay for demo workspaces so demo feels instant")
    void demoWorkspaceHasZeroDelay() {
        UUID demoWorkspaceId = UUID.randomUUID();
        Workspace demoWorkspace = new Workspace("Demo Workspace", true);
        when(workspaceRepository.findById(demoWorkspaceId)).thenReturn(Optional.of(demoWorkspace));

        int delay = confirmationPolicy.getDelayMinutes(demoWorkspaceId);
        assertThat(delay).isEqualTo(0);
    }

    @Test
    @DisplayName("Returns default 15 minutes confirmation delay for non-demo workspaces")
    void regularWorkspaceUsesDefaultDelay() {
        UUID regularWorkspaceId = UUID.randomUUID();
        Workspace regularWorkspace = new Workspace("Regular Workspace", false);
        when(workspaceRepository.findById(regularWorkspaceId)).thenReturn(Optional.of(regularWorkspace));

        int delay = confirmationPolicy.getDelayMinutes(regularWorkspaceId);
        assertThat(delay).isEqualTo(15);
    }

    @Test
    @DisplayName("Returns default delay when workspaceId is null or not found")
    void fallbackDelayWhenNotFound() {
        UUID unknownId = UUID.randomUUID();
        when(workspaceRepository.findById(unknownId)).thenReturn(Optional.empty());

        assertThat(confirmationPolicy.getDelayMinutes(unknownId)).isEqualTo(15);
        assertThat(confirmationPolicy.getDelayMinutes(null)).isEqualTo(15);
    }
}

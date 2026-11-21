package com.marketscout.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceWriteGuardTest {

    private final WorkspaceWriteGuard guard = new WorkspaceWriteGuard();

    @Test
    @DisplayName("Allows writes for normal workspaces")
    void allowsWritesForNormalWorkspace() {
        AuthenticatedUser user = new AuthenticatedUser(UUID.randomUUID(), UUID.randomUUID(), "ADMIN", false);
        assertThatCode(() -> guard.assertCanWrite(user)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Rejects writes with DemoWorkspaceReadOnlyException for demo workspaces")
    void rejectsWritesForDemoWorkspace() {
        AuthenticatedUser demoUser = new AuthenticatedUser(UUID.randomUUID(), UUID.randomUUID(), "ADMIN", true);
        assertThatThrownBy(() -> guard.assertCanWrite(demoUser))
                .isInstanceOf(DemoWorkspaceReadOnlyException.class)
                .hasMessageContaining("read-only");
    }
}

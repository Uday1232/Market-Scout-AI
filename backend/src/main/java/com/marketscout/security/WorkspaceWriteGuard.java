package com.marketscout.security;

import org.springframework.stereotype.Component;

@Component
public class WorkspaceWriteGuard {

    public void assertCanWrite(AuthenticatedUser user) {
        if (user != null && user.demoWorkspace()) {
            throw new DemoWorkspaceReadOnlyException("Demo workspace is read-only.");
        }
    }
}

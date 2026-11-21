package com.marketscout.tenancy;

import com.marketscout.security.AuthenticatedUser;
import com.marketscout.security.User;
import com.marketscout.security.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Reusable test harness for multi-tenant isolation tests.
 * Sets up Workspace A and Workspace B and provides identity context for isolation checks.
 */
@Component
public class TenantIsolationTestSupport {

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private UserRepository userRepository;

    public record TenantContext(
            Workspace workspaceA,
            User adminA,
            User viewerA,
            Workspace workspaceB,
            User adminB,
            User viewerB
    ) {
        public AuthenticatedUser asAdminA() {
            return new AuthenticatedUser(adminA.getId(), workspaceA.getId(), "ADMIN", false);
        }

        public AuthenticatedUser asViewerA() {
            return new AuthenticatedUser(viewerA.getId(), workspaceA.getId(), "VIEWER", false);
        }

        public AuthenticatedUser asAdminB() {
            return new AuthenticatedUser(adminB.getId(), workspaceB.getId(), "ADMIN", false);
        }

        public AuthenticatedUser asViewerB() {
            return new AuthenticatedUser(viewerB.getId(), workspaceB.getId(), "VIEWER", false);
        }
    }

    public TenantContext setupTwoWorkspaces() {
        Workspace wsA = workspaceRepository.save(new Workspace("Workspace A - " + UUID.randomUUID(), false));
        Workspace wsB = workspaceRepository.save(new Workspace("Workspace B - " + UUID.randomUUID(), false));

        User adminA = new User();
        adminA.setWorkspaceId(wsA.getId());
        adminA.setEmail("adminA_" + UUID.randomUUID() + "@example.com");
        adminA.setFullName("Admin A");
        adminA.setPasswordHash("$argon2id$mock");
        adminA.setRole("ADMIN");
        adminA = userRepository.save(adminA);

        User viewerA = new User();
        viewerA.setWorkspaceId(wsA.getId());
        viewerA.setEmail("viewerA_" + UUID.randomUUID() + "@example.com");
        viewerA.setFullName("Viewer A");
        viewerA.setPasswordHash("$argon2id$mock");
        viewerA.setRole("VIEWER");
        viewerA = userRepository.save(viewerA);

        User adminB = new User();
        adminB.setWorkspaceId(wsB.getId());
        adminB.setEmail("adminB_" + UUID.randomUUID() + "@example.com");
        adminB.setFullName("Admin B");
        adminB.setPasswordHash("$argon2id$mock");
        adminB.setRole("ADMIN");
        adminB = userRepository.save(adminB);

        User viewerB = new User();
        viewerB.setWorkspaceId(wsB.getId());
        viewerB.setEmail("viewerB_" + UUID.randomUUID() + "@example.com");
        viewerB.setFullName("Viewer B");
        viewerB.setPasswordHash("$argon2id$mock");
        viewerB.setRole("VIEWER");
        viewerB = userRepository.save(viewerB);

        return new TenantContext(wsA, adminA, viewerA, wsB, adminB, viewerB);
    }
}

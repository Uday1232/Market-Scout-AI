package com.marketscout.security;

import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class BootstrapAdmin implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdmin.class);

    private final UserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminEmail;
    private final String adminPassword;

    public BootstrapAdmin(UserRepository userRepository,
                          WorkspaceRepository workspaceRepository,
                          PasswordEncoder passwordEncoder,
                          @Value("${app.auth.bootstrap-admin-email:}") String adminEmail,
                          @Value("${app.auth.bootstrap-admin-password:}") String adminPassword) {
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userRepository == null || workspaceRepository == null || passwordEncoder == null) {
            return;
        }

        if (userRepository.count() > 0) {
            log.info("Users table is not empty; skipping admin bootstrap.");
            return;
        }

        if (adminEmail == null || adminEmail.isBlank() || adminPassword == null || adminPassword.isBlank()) {
            log.info("Users table is empty, but BOOTSTRAP_ADMIN credentials are not configured; skipping admin bootstrap.");
            return;
        }

        Workspace workspace = new Workspace("Default Workspace", false);
        workspace = workspaceRepository.save(workspace);

        User adminUser = new User();
        adminUser.setWorkspaceId(workspace.getId());
        adminUser.setEmail(adminEmail.trim());
        adminUser.setFullName("System Administrator");
        adminUser.setPasswordHash(passwordEncoder.encode(adminPassword));
        adminUser.setRole("ADMIN");

        userRepository.save(adminUser);

        // Rule S4: NEVER log the password!
        log.info("Bootstrap admin account successfully created for email: {}", adminEmail.trim());
    }
}

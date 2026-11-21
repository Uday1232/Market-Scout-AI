package com.marketscout.demo;

import com.marketscout.fetch.SafeHttpClient;
import com.marketscout.security.SessionRepository;
import com.marketscout.security.User;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class NightlyDemoReset {

    private static final Logger log = LoggerFactory.getLogger(NightlyDemoReset.class);

    private final DemoSeeder demoSeeder;
    private final SafeHttpClient safeHttpClient;
    private final SessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final Clock clock;
    private final String mockBaseUrl;
    private final String mockToggleToken;

    public NightlyDemoReset(
            DemoSeeder demoSeeder,
            SafeHttpClient safeHttpClient,
            SessionRepository sessionRepository,
            UserRepository userRepository,
            WorkspaceRepository workspaceRepository,
            Clock clock,
            @Value("${app.mock.base-url:http://localhost:4000}") String mockBaseUrl,
            @Value("${app.mock.toggle-token:change-me}") String mockToggleToken
    ) {
        this.demoSeeder = demoSeeder;
        this.safeHttpClient = safeHttpClient;
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.clock = clock;
        this.mockBaseUrl = mockBaseUrl;
        this.mockToggleToken = mockToggleToken;
    }

    @Scheduled(cron = "${app.demo.reset-cron:0 0 2 * * *}")
    @Transactional
    public void executeReset() {
        log.info("[NightlyDemoReset] Starting nightly demo workspace reset...");

        // 1. Reset mock competitor site to initial state
        try {
            String controlUrl = mockBaseUrl.replaceAll("/$", "") + "/__control/scenario";
            safeHttpClient.postControlJson(controlUrl, "{\"step\":\"reset\"}", Map.of("X-Mock-Token", mockToggleToken));
            log.info("[NightlyDemoReset] Mock competitor reset to default state");
        } catch (Exception e) {
            log.warn("[NightlyDemoReset] Could not notify mock competitor control endpoint: {}", e.getMessage());
        }

        // 2. Clean expired demo user sessions
        Optional<Workspace> demoWs = workspaceRepository.findByName(DemoSeeder.DEMO_WORKSPACE_NAME);
        if (demoWs.isPresent()) {
            List<User> demoUsers = userRepository.findAllByWorkspaceId(demoWs.get().getId());
            for (User u : demoUsers) {
                sessionRepository.deleteAllByUserId(u.getId());
            }
        }

        // 3. Reset and re-seed the demo workspace data
        demoSeeder.resetAndSeed();
        log.info("[NightlyDemoReset] Demo workspace successfully restored to clean seeded state");
    }
}

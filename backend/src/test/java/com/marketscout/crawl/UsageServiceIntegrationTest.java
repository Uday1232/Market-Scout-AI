package com.marketscout.crawl;

import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
@ActiveProfiles("testcontainers")
class UsageServiceIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("marketscout_test")
        .withUsername("marketscout")
        .withPassword("marketscout");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private UsageService usageService;

    @Autowired
    private UsageDailyRepository usageDailyRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    private Workspace workspace;

    @BeforeEach
    void setUp() {
        usageDailyRepository.deleteAll();
        workspaceRepository.deleteAll();

        workspace = new Workspace("Usage Workspace", false);
        workspace.setDailyScanLimit(3);
        workspace.setDailyLlmCallLimit(5);
        workspace = workspaceRepository.save(workspace);
    }

    @Test
    @DisplayName("tryConsumeScan atomically consumes scans until workspace daily limit is reached")
    void tryConsumeScanEnforcesLimit() {
        assertThat(usageService.tryConsumeScan(workspace.getId())).isTrue(); // 1
        assertThat(usageService.tryConsumeScan(workspace.getId())).isTrue(); // 2
        assertThat(usageService.tryConsumeScan(workspace.getId())).isTrue(); // 3
        assertThat(usageService.tryConsumeScan(workspace.getId())).isFalse(); // 4 -> over limit 3
    }

    @Test
    @DisplayName("tryConsumeLlmCall atomically consumes calls until workspace daily limit is reached")
    void tryConsumeLlmCallEnforcesLimit() {
        for (int i = 0; i < 5; i++) {
            assertThat(usageService.tryConsumeLlmCall(workspace.getId())).isTrue();
        }
        assertThat(usageService.tryConsumeLlmCall(workspace.getId())).isFalse(); // 6 -> over limit 5
    }

    @Test
    @DisplayName("Token recording atomically accumulates prompt and completion tokens")
    void recordTokensAccumulatesCorrectly() {
        usageService.tryConsumeLlmCall(workspace.getId());
        usageService.recordTokens(workspace.getId(), 500, 150);
        usageService.recordTokens(workspace.getId(), 300, 50);

        UsageDaily usage = usageDailyRepository.findAllByIdWorkspaceId(workspace.getId()).get(0);
        assertThat(usage.getPromptTokens()).isEqualTo(800);
        assertThat(usage.getCompletionTokens()).isEqualTo(200);
    }
}

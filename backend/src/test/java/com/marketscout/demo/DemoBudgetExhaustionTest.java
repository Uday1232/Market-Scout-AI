package com.marketscout.demo;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.security.SessionService;
import com.marketscout.security.User;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class DemoBudgetExhaustionTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DemoScenarioRateLimiter rateLimiter;

    private String demoSessionToken;
    private Workspace demoWorkspace;

    @BeforeEach
    void setUp() {
        rateLimiter.reset();

        demoWorkspace = workspaceRepository.save(new Workspace("Demo Workspace - " + UUID.randomUUID(), true));

        User demoViewer = new User();
        demoViewer.setWorkspaceId(demoWorkspace.getId());
        demoViewer.setEmail("demo_" + UUID.randomUUID() + "@marketscout.local");
        demoViewer.setFullName("Demo Viewer");
        demoViewer.setPasswordHash("$argon2id$mock");
        demoViewer.setRole("VIEWER");
        demoViewer = userRepository.save(demoViewer);

        demoSessionToken = sessionService.createSession(demoViewer.getId(), "127.0.0.1", "TestAgent");

        Competitor comp = competitorRepository.save(new Competitor(demoWorkspace.getId(), "Mock SaaS", "localhost:4000"));
        MonitoredUrl url = new MonitoredUrl();
        url.setCompetitorId(comp.getId());
        url.setWorkspaceId(demoWorkspace.getId());
        url.setUrl("http://localhost:4000/pricing");
        url.setScanFrequency("ON_DEMAND");
        url.setStatus("SUCCESS");
        monitoredUrlRepository.save(url);
    }

    @Test
    @DisplayName("Demo workspace LLM budget exhaustion returns friendly 429 problem detail")
    void demoBudgetExhaustionReturns429() throws Exception {
        // Artificially exhaust demo workspace daily LLM limit
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        jdbcTemplate.update("""
            INSERT INTO usage_daily (workspace_id, day, scans, llm_calls, prompt_tokens, completion_tokens)
            VALUES (?, ?, 0, ?, 0, 0)
            ON CONFLICT (workspace_id, day) DO UPDATE SET llm_calls = ?
            """, demoWorkspace.getId(), Date.valueOf(today), demoWorkspace.getDailyLlmCallLimit(), demoWorkspace.getDailyLlmCallLimit());

        mockMvc.perform(post("/api/v1/demo/scenario/price-drop")
                        .cookie(new Cookie("ms_session", demoSessionToken))
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Demo workspace daily AI extraction limit has been reached")));
    }
}

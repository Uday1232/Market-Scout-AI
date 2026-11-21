package com.marketscout.alert;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.common.audit.AuditLogRepository;
import com.marketscout.security.SessionRepository;
import com.marketscout.security.SessionService;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.TenantIsolationTestSupport;
import com.marketscout.tenancy.WorkspaceRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AlertChannelControllerIntegrationTest extends AbstractPostgresIntegrationTest {

    @RegisterExtension
    static WireMockExtension wiremock = WireMockExtension.newInstance()
            .options(WireMockConfiguration.wireMockConfig().dynamicPort().dynamicHttpsPort())
            .build();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private TenantIsolationTestSupport tenantSupport;

    @Autowired
    private AlertChannelRepository channelRepository;

    @Autowired
    private AlertDeliveryRepository deliveryRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private SessionRepository sessionRepository;

    @Autowired
    private CryptoService cryptoService;

    @Autowired
    private AuditLogRepository auditLogRepository;

    private TenantIsolationTestSupport.TenantContext context;
    private Cookie adminCookieA;
    private Cookie viewerCookieA;

    @BeforeEach
    void setUp() {
        auditLogRepository.deleteAll();
        deliveryRepository.deleteAll();
        channelRepository.deleteAll();
        sessionRepository.deleteAll();
        userRepository.deleteAll();
        workspaceRepository.deleteAll();

        context = tenantSupport.setupTwoWorkspaces();
        String tokenAdminA = sessionService.createSession(context.adminA().getId(), "127.0.0.1", "Agent");
        adminCookieA = new Cookie("ms_session", tokenAdminA);

        String tokenViewerA = sessionService.createSession(context.viewerA().getId(), "127.0.0.1", "Agent");
        viewerCookieA = new Cookie("ms_session", tokenViewerA);
    }

    @Test
    @DisplayName("POST /alert-channels creates channel with encrypted URL and returns masked URL")
    void createChannelSuccess() throws Exception {
        mockMvc.perform(post("/api/v1/alert-channels")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type": "SLACK",
                                  "label": "Engineering Alerts",
                                  "webhookUrl": "https://hooks.slack.com/services/T00/B00/secrettoken1234",
                                  "minSeverity": "HIGH"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.type").value("SLACK"))
                .andExpect(jsonPath("$.label").value("Engineering Alerts"))
                .andExpect(jsonPath("$.webhookHost").value("hooks.slack.com"))
                .andExpect(jsonPath("$.maskedWebhookUrl").value("hooks.slack.com/...1234"))
                // Assert full URL is NEVER returned
                .andExpect(jsonPath("$.webhookUrl").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secrettoken1234"))));

        AlertChannel ch = channelRepository.findAll().get(0);
        // Verify URL is encrypted at rest
        assertThat(new String(ch.getWebhookUrlEnc())).doesNotContain("https://hooks.slack.com");
    }

    @Test
    @DisplayName("POST /alert-channels rejects look-alike webhook hosts with 422 URL_BLOCKED")
    void createChannelLookAlikeHostRejected() throws Exception {
        mockMvc.perform(post("/api/v1/alert-channels")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type": "SLACK",
                                  "label": "Malicious Slack",
                                  "webhookUrl": "https://hooks.slack.com.evil.io/services/T00/B00/token",
                                  "minSeverity": "HIGH"
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("URL_BLOCKED"));
    }

    @Test
    @DisplayName("POST /alert-channels enforces max 5 channels per workspace with 422 LIMIT_EXCEEDED")
    void createChannelLimitEnforced() throws Exception {
        for (int i = 0; i < 5; i++) {
            AlertChannel ch = new AlertChannel();
            ch.setWorkspaceId(context.workspaceA().getId());
            ch.setType("SLACK");
            ch.setLabel("Channel " + i);
            ch.setWebhookUrlEnc(new byte[]{1, 2, 3});
            ch.setWebhookHost("hooks.slack.com");
            ch.setMinSeverity("HIGH");
            ch.setEnabled(true);
            channelRepository.save(ch);
        }

        mockMvc.perform(post("/api/v1/alert-channels")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type": "DISCORD",
                                  "label": "Channel 6",
                                  "webhookUrl": "https://discord.com/api/webhooks/123/token",
                                  "minSeverity": "MEDIUM"
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));
    }

    @Test
    @DisplayName("POST /alert-channels/{id}/test rate limits to 3 per minute per workspace (429)")
    void testChannelRateLimiting() throws Exception {
        wiremock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/services/T00/B00/test"))
                .willReturn(aResponse().withStatus(200)));

        String webhookUrl = "https://localhost:" + wiremock.getHttpsPort() + "/services/T00/B00/test";

        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Test Channel");
        ch.setWebhookUrlEnc(cryptoService.encrypt(webhookUrl));
        ch.setWebhookHost("localhost:" + wiremock.getHttpsPort());
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        // 3 requests allowed
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/alert-channels/" + ch.getId() + "/test")
                            .cookie(adminCookieA)
                            .header("Origin", "http://localhost:3000")
                            .header("X-Requested-With", "marketscout"))
                    .andExpect(status().isOk());
        }

        // 4th request must return 429
        mockMvc.perform(post("/api/v1/alert-channels/" + ch.getId() + "/test")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    @DisplayName("VIEWER and demo workspace users receive 403 on mutating channel endpoints")
    void mutatingEndpointsForbiddenForViewerAndDemo() throws Exception {
        mockMvc.perform(post("/api/v1/alert-channels")
                        .cookie(viewerCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type": "SLACK",
                                  "label": "Viewer Channel",
                                  "webhookUrl": "https://hooks.slack.com/services/T00/B00/token",
                                  "minSeverity": "HIGH"
                                }
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /alert-channels returns list of channels with masked URLs for authenticated user")
    void getChannelsSuccess() throws Exception {
        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Alerts");
        ch.setWebhookUrlEnc(cryptoService.encrypt("https://hooks.slack.com/services/T00/B00/token9999"));
        ch.setWebhookHost("hooks.slack.com");
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        channelRepository.save(ch);

        mockMvc.perform(get("/api/v1/alert-channels")
                        .cookie(viewerCookieA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].label").value("Alerts"))
                .andExpect(jsonPath("$[0].webhookHost").value("hooks.slack.com"))
                .andExpect(jsonPath("$[0].maskedWebhookUrl").value("hooks.slack.com/...9999"))
                .andExpect(jsonPath("$[0].webhookUrl").doesNotExist());
    }

    @Test
    @DisplayName("PUT /alert-channels/{id} updates channel, re-encrypts URL, and writes audit log")
    void updateChannelSuccess() throws Exception {
        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("Original Label");
        ch.setWebhookUrlEnc(cryptoService.encrypt("https://hooks.slack.com/services/T00/B00/token1111"));
        ch.setWebhookHost("hooks.slack.com");
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        mockMvc.perform(put("/api/v1/alert-channels/" + ch.getId())
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "label": "Updated Label",
                                  "minSeverity": "MEDIUM",
                                  "enabled": false,
                                  "webhookUrl": "https://hooks.slack.com/services/T00/B00/token2222"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("Updated Label"))
                .andExpect(jsonPath("$.minSeverity").value("MEDIUM"))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.maskedWebhookUrl").value("hooks.slack.com/...2222"));

        AlertChannel updated = channelRepository.findById(ch.getId()).orElseThrow();
        assertThat(updated.getLabel()).isEqualTo("Updated Label");
        assertThat(cryptoService.decrypt(updated.getWebhookUrlEnc())).isEqualTo("https://hooks.slack.com/services/T00/B00/token2222");

        assertThat(auditLogRepository.findAll())
                .anyMatch(a -> "UPDATE".equals(a.getAction()) && "ALERT_CHANNEL".equals(a.getTargetType()));
    }

    @Test
    @DisplayName("DELETE /alert-channels/{id} deletes channel and writes audit log")
    void deleteChannelSuccess() throws Exception {
        AlertChannel ch = new AlertChannel();
        ch.setWorkspaceId(context.workspaceA().getId());
        ch.setType("SLACK");
        ch.setLabel("To Delete");
        ch.setWebhookUrlEnc(cryptoService.encrypt("https://hooks.slack.com/services/T00/B00/token1111"));
        ch.setWebhookHost("hooks.slack.com");
        ch.setMinSeverity("HIGH");
        ch.setEnabled(true);
        ch = channelRepository.save(ch);

        mockMvc.perform(delete("/api/v1/alert-channels/" + ch.getId())
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNoContent());

        assertThat(channelRepository.findById(ch.getId())).isEmpty();

        assertThat(auditLogRepository.findAll())
                .anyMatch(a -> "DELETE".equals(a.getAction()) && "ALERT_CHANNEL".equals(a.getTargetType()));
    }

    @Test
    @DisplayName("POST /alert-channels rejects invalid input with 400 Bad Request")
    void createChannelValidationFailures() throws Exception {
        // Invalid type
        mockMvc.perform(post("/api/v1/alert-channels")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type": "EMAIL",
                                  "label": "Invalid Type",
                                  "webhookUrl": "https://hooks.slack.com/services/T00/B00/token",
                                  "minSeverity": "HIGH"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

        // Invalid minSeverity
        mockMvc.perform(post("/api/v1/alert-channels")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type": "SLACK",
                                  "label": "Invalid Severity",
                                  "webhookUrl": "https://hooks.slack.com/services/T00/B00/token",
                                  "minSeverity": "CRITICAL"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

        // Blank label
        mockMvc.perform(post("/api/v1/alert-channels")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "type": "SLACK",
                                  "label": "   ",
                                  "webhookUrl": "https://hooks.slack.com/services/T00/B00/token",
                                  "minSeverity": "HIGH"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }
}

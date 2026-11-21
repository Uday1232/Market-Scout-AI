package com.marketscout.tenancy;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.alert.AlertChannel;
import com.marketscout.alert.AlertChannelRepository;
import com.marketscout.alert.AlertDeliveryRepository;
import com.marketscout.security.SessionRepository;
import com.marketscout.security.SessionService;
import com.marketscout.security.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class Phase9TenantIsolationIntegrationTest extends AbstractPostgresIntegrationTest {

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

    private TenantIsolationTestSupport.TenantContext context;
    private Cookie adminCookieA;
    private Cookie viewerCookieA;
    private AlertChannel channelB;

    @BeforeEach
    void setUp() {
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

        // Channel belonging to Workspace B
        channelB = new AlertChannel();
        channelB.setWorkspaceId(context.workspaceB().getId());
        channelB.setType("SLACK");
        channelB.setLabel("Channel B");
        channelB.setWebhookUrlEnc(new byte[]{1, 2, 3});
        channelB.setWebhookHost("hooks.slack.com");
        channelB.setMinSeverity("HIGH");
        channelB.setEnabled(true);
        channelB = channelRepository.save(channelB);
    }

    @Test
    @DisplayName("Workspace A attempting PUT on Workspace B's alert channel returns 404")
    void updateChannelCrossTenantReturns404() throws Exception {
        mockMvc.perform(put("/api/v1/alert-channels/" + channelB.getId())
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "label": "Hijacked Label"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("Workspace A attempting DELETE on Workspace B's alert channel returns 404")
    void deleteChannelCrossTenantReturns404() throws Exception {
        mockMvc.perform(delete("/api/v1/alert-channels/" + channelB.getId())
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("Workspace A attempting POST /test on Workspace B's alert channel returns 404")
    void testChannelCrossTenantReturns404() throws Exception {
        mockMvc.perform(post("/api/v1/alert-channels/" + channelB.getId() + "/test")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}

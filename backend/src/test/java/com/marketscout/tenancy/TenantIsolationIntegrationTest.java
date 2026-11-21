package com.marketscout.tenancy;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.security.AuthenticatedUser;
import com.marketscout.security.SessionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import jakarta.servlet.http.Cookie;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class TenantIsolationIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TenantIsolationTestSupport tenantIsolationTestSupport;

    @Autowired
    private SessionService sessionService;

    @Test
    @DisplayName("Cross-tenant access: Admin A attempting to delete Workspace B member returns 404 (Rule S3)")
    void crossTenantDeleteReturns404() throws Exception {
        TenantIsolationTestSupport.TenantContext context = tenantIsolationTestSupport.setupTwoWorkspaces();

        // Create session for Admin A
        String tokenAdminA = sessionService.createSession(context.adminA().getId(), "127.0.0.1", "Test-Agent");

        // Admin A attempts to delete Viewer B
        mockMvc.perform(delete("/api/v1/members/" + context.viewerB().getId())
                        .cookie(new Cookie("ms_session", tokenAdminA))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}

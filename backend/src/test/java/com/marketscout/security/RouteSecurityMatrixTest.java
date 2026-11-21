package com.marketscout.security;

import com.marketscout.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.annotation.Secured;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class RouteSecurityMatrixTest extends AbstractPostgresIntegrationTest {

    @Autowired(required = false)
    @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private static final Set<String> PUBLIC_WHITELIST = Set.of(
            "POST /api/v1/auth/login",
            "POST /api/v1/auth/register",
            "POST /api/v1/auth/demo",
            "GET /actuator/health",
            "GET /error",
            "POST /error"
    );

    @Test
    @DisplayName("Every request mapping is either in explicit public allowlist or has explicit role authorization")
    void verifyRouteSecurityMatrix() {
        assertThat(handlerMapping).isNotNull();

        Map<RequestMappingInfo, HandlerMethod> handlerMethods = handlerMapping.getHandlerMethods();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMethods.entrySet()) {
            RequestMappingInfo mapping = entry.getKey();
            HandlerMethod method = entry.getValue();

            // Skip Spring internal error controllers
            if (method.getBeanType().getName().contains("BasicErrorController")) {
                continue;
            }

            boolean hasRoleAnnotation = method.hasMethodAnnotation(PreAuthorize.class)
                    || method.hasMethodAnnotation(Secured.class)
                    || method.getBeanType().isAnnotationPresent(PreAuthorize.class)
                    || method.getBeanType().isAnnotationPresent(Secured.class);

            // If not annotated with role check, it MUST be in the public allowlist
            if (!hasRoleAnnotation) {
                // At least one pattern should match public whitelist
                Set<String> patterns = mapping.getPatternValues();
                Set<org.springframework.web.bind.annotation.RequestMethod> methods = mapping.getMethodsCondition().getMethods();

                boolean isPublic = false;
                for (String pattern : patterns) {
                    for (org.springframework.web.bind.annotation.RequestMethod reqMethod : methods) {
                        String key = reqMethod.name() + " " + pattern;
                        if (PUBLIC_WHITELIST.contains(key)) {
                            isPublic = true;
                            break;
                        }
                    }
                }
                assertThat(isPublic)
                        .as("Handler %s on %s is neither public nor role-annotated!", method.getMethod().getName(), mapping)
                        .isTrue();
            }
        }
    }
}

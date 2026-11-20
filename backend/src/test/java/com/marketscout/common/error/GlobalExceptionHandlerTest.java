package com.marketscout.common.error;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void genericExceptionReturnsRfc7807ProblemWithStableCode() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/test");
        Exception ex = new RuntimeException("Sensitive database credentials or internal stack trace");

        ResponseEntity<ProblemDetail> response = handler.handleGenericException(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("Internal Server Error");
        assertThat(problem.getDetail()).isEqualTo("An unexpected internal error occurred.");
        assertThat(problem.getDetail()).doesNotContain("credentials");
        assertThat(problem.getProperties()).containsEntry("code", ErrorCode.INTERNAL_ERROR.getCode());
    }
}

package com.marketscout.security;

import com.marketscout.common.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;

@Component
public class OriginCheckFilter extends OncePerRequestFilter {

    private final String appOrigin;
    private final ObjectMapper objectMapper;

    public OriginCheckFilter(@Value("${app.origin:http://localhost:3000}") String appOrigin,
                             ObjectMapper objectMapper) {
        this.appOrigin = appOrigin;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String method = request.getMethod();
        if ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method) || "OPTIONS".equalsIgnoreCase(method)) {
            filterChain.doFilter(request, response);
            return;
        }

        String origin = request.getHeader("Origin");
        String requestedWith = request.getHeader("X-Requested-With");

        boolean originMatches = (origin != null && !origin.isBlank() && origin.trim().equalsIgnoreCase(appOrigin.trim()));
        boolean requestedWithMatches = (requestedWith != null && "marketscout".equalsIgnoreCase(requestedWith.trim()));

        if (!originMatches || !requestedWithMatches) {
            response.setStatus(HttpStatus.FORBIDDEN.value());
            response.setContentType("application/problem+json");

            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.FORBIDDEN,
                    "Cross-site request validation failed: missing or invalid Origin or X-Requested-With header."
            );
            problem.setTitle("Forbidden");
            problem.setType(URI.create("urn:problem-type:forbidden"));
            problem.setProperty("code", ErrorCode.FORBIDDEN.getCode());

            response.getWriter().write(objectMapper.writeValueAsString(problem));
            return;
        }

        filterChain.doFilter(request, response);
    }
}

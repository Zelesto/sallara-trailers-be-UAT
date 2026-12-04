package com.pgsa.trailers.service.diagnostics;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

public class DiagnosticRequestFilter extends OncePerRequestFilter {
    private static final String REQUEST_HEADER = "X-Request-ID";
    private final DiagnosticLogBuffer logBuffer;

    public DiagnosticRequestFilter(DiagnosticLogBuffer logBuffer) {
        this.logBuffer = logBuffer;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return !path.startsWith("/api/") || path.startsWith("/api/issue-reports");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = request.getHeader(REQUEST_HEADER);
        if (requestId == null || !requestId.matches("[A-Za-z0-9._-]{8,80}")) {
            requestId = UUID.randomUUID().toString();
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String username = authentication != null && authentication.isAuthenticated()
                ? authentication.getName() : null;
        long start = System.nanoTime();
        response.setHeader(REQUEST_HEADER, requestId);
        MDC.put("requestId", requestId);
        if (username != null) {
            MDC.put("requestUser", username);
        }
        try {
            chain.doFilter(request, response);
        } finally {
            if (username != null) {
                long durationMs = (System.nanoTime() - start) / 1_000_000;
                logBuffer.recordRequest(requestId, username, request.getMethod() + " "
                        + request.getServletPath() + " -> " + response.getStatus() + " (" + durationMs + " ms)");
            }
            MDC.remove("requestId");
            MDC.remove("requestUser");
        }
    }
}

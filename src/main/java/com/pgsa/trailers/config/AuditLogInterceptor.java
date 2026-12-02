package com.pgsa.trailers.config;

import com.pgsa.trailers.entity.finance.AuditLog;
import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.service.finance.AuditLogService;
import com.pgsa.trailers.service.util.SecurityUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
@Slf4j
public class AuditLogInterceptor implements HandlerInterceptor {

    private static final String START_TIME_ATTRIBUTE = AuditLogInterceptor.class.getName() + ".startTime";
    private static final Pattern NUMERIC_ID = Pattern.compile("\\d+");

    private final AuditLogService auditLogService;
    private final SecurityUtil securityUtil;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(START_TIME_ATTRIBUTE, System.nanoTime());
        return true;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception exception
    ) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isAuthenticated(authentication) || request.getRequestURI().startsWith("/api/audit-logs")) {
            return;
        }

        try {
            AppUser user = securityUtil.getAuthenticatedUser();
            AuditLog auditLog = new AuditLog();
            auditLog.setUserId(user.getId());
            auditLog.setUsername(user.getEmail());
            auditLog.setActorName(buildActorName(user));
            auditLog.setUserRole(authentication.getAuthorities().stream()
                    .map(authority -> authority.getAuthority().replaceFirst("^ROLE_", ""))
                    .collect(Collectors.joining(",")));
            auditLog.setIpAddress(request.getRemoteAddr());
            auditLog.setUserAgent(request.getHeader("User-Agent"));
            auditLog.setSessionId(request.getSession(false) == null ? null : request.getSession(false).getId());
            auditLog.setActionType(request.getMethod());
            auditLog.setModule(resolveModule(request));
            auditLog.setEntityType(auditLog.getModule());
            auditLog.setEntityId(resolveEntityId(request));
            auditLog.setHttpMethod(request.getMethod());
            auditLog.setEndpoint(resolveEndpoint(request));
            auditLog.setResponseStatus(response.getStatus());
            auditLog.setResponseMessage(HttpStatus.resolve(response.getStatus()) == null
                    ? "HTTP " + response.getStatus()
                    : HttpStatus.resolve(response.getStatus()).getReasonPhrase());
            if (response.getStatus() >= 400) {
                auditLog.setErrorCode(response.getStatus());
                auditLog.setErrorMessage("HTTP request failed");
            }

            Object startedAt = request.getAttribute(START_TIME_ATTRIBUTE);
            if (startedAt instanceof Long startTime) {
                long elapsedMillis = Math.max(0, (System.nanoTime() - startTime) / 1_000_000);
                auditLog.setDurationMs((int) Math.min(elapsedMillis, Integer.MAX_VALUE));
            }

            auditLogService.logAction(auditLog);
        } catch (RuntimeException auditFailure) {
            log.error("Failed to persist audit event for {} {}", request.getMethod(), request.getRequestURI(), auditFailure);
        }
    }

    private boolean isAuthenticated(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() != null
                && !"anonymousUser".equals(authentication.getPrincipal());
    }

    private String buildActorName(AppUser user) {
        String name = ((user.getFirstName() == null ? "" : user.getFirstName().trim()) + " "
                + (user.getLastName() == null ? "" : user.getLastName().trim())).trim();
        return name.isEmpty() ? user.getEmail() : name;
    }

    private String resolveEndpoint(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        return pattern instanceof String endpoint ? endpoint : "/api/unmatched";
    }

    private String resolveModule(HttpServletRequest request) {
        String[] segments = resolveEndpoint(request).split("/");
        for (int i = 0; i < segments.length; i++) {
            if ("api".equals(segments[i]) && i + 1 < segments.length) {
                return segments[i + 1].replaceAll("[^A-Za-z0-9_-]", "");
            }
        }
        return "api";
    }

    private Long resolveEntityId(HttpServletRequest request) {
        for (String segment : request.getRequestURI().split("/")) {
            if (NUMERIC_ID.matcher(segment).matches()) {
                try {
                    return Long.valueOf(segment);
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }
}

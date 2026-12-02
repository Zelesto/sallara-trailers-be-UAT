package com.pgsa.trailers.config;

import com.pgsa.trailers.entity.finance.AuditLog;
import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.service.finance.AuditLogService;
import com.pgsa.trailers.service.util.SecurityUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuditLogInterceptorTest {

    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final SecurityUtil securityUtil = mock(SecurityUtil.class);
    private final AuditLogInterceptor interceptor = new AuditLogInterceptor(auditLogService, securityUtil);

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void recordsActorNameAndRouteTemplateForAuthenticatedRequests() throws Exception {
        AppUser user = new AppUser();
        user.setId(5L);
        user.setEmail("ada@example.com");
        user.setFirstName("Ada");
        user.setLastName("Driver");
        when(securityUtil.getAuthenticatedUser()).thenReturn(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "ada@example.com",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_DRIVER"))));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/drivers/23");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/drivers/{id}");
        MockHttpServletResponse response = new MockHttpServletResponse();
        interceptor.preHandle(request, response, new Object());

        interceptor.afterCompletion(request, response, new Object(), null);

        ArgumentCaptor<AuditLog> auditCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogService).logAction(auditCaptor.capture());
        assertEquals("Ada Driver", auditCaptor.getValue().getActorName());
        assertEquals("/api/drivers/{id}", auditCaptor.getValue().getEndpoint());
    }

    @Test
    void skipsRequestsWithoutAuthenticatedUsers() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/drivers");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.afterCompletion(request, response, new Object(), null);

        verifyNoInteractions(auditLogService, securityUtil);
    }
}

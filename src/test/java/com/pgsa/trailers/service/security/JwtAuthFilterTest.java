package com.pgsa.trailers.service.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class JwtAuthFilterTest {

    private final JwtAuthFilter filter = new JwtAuthFilter(
            mock(JwtService.class),
            mock(CustomUserDetailsService.class));

    @Test
    void skipsLoginButAuthenticatesCurrentUserEndpoint() throws Exception {
        MockHttpServletRequest login = request("/api/auth/login");
        MockHttpServletRequest currentUser = request("/api/auth/me");

        assertTrue(filter.shouldNotFilter(login));
        assertFalse(filter.shouldNotFilter(currentUser));
    }

    @Test
    void requiresAuthenticationForPasswordAndDatabaseEndpoints() throws Exception {
        assertFalse(filter.shouldNotFilter(request("/api/auth/password")));
        assertFalse(filter.shouldNotFilter(request("/api/auth/db-info")));
    }

    private MockHttpServletRequest request(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(path);
        return request;
    }
}

package com.pgsa.trailers.service.util;

import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.repository.AppUserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SecurityUtilTest {

    private final AppUserRepository userRepository = mock(AppUserRepository.class);
    private final SecurityUtil securityUtil = new SecurityUtil(userRepository);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void resolvesSpringUserDetailsPrincipalToApplicationUser() {
        AppUser appUser = new AppUser();
        appUser.setId(42L);
        appUser.setEmail("driver@example.com");

        UserDetails principal = User.withUsername(appUser.getEmail())
                .password("encoded-password")
                .authorities("ROLE_DRIVER")
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        when(userRepository.findByEmailIgnoreCase(appUser.getEmail())).thenReturn(Optional.of(appUser));

        assertSame(appUser, securityUtil.getAuthenticatedUser());
        assertEquals(42L, securityUtil.getCurrentUserId());
    }
}

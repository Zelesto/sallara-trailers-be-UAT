package com.pgsa.trailers.controller;

import com.pgsa.trailers.dto.AppUserDTO;
import com.pgsa.trailers.entity.finance.AuditLog;
import com.pgsa.trailers.service.finance.AuditLogService;
import com.pgsa.trailers.service.security.CustomUserDetailsService;
import com.pgsa.trailers.service.security.JwtService;
import com.pgsa.trailers.service.security.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.mockito.ArgumentCaptor;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthControllerTest {

    private final AuthenticationManager authenticationManager = mock(AuthenticationManager.class);
    private final JwtService jwtService = mock(JwtService.class);
    private final UserService userService = mock(UserService.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final AuthController controller = new AuthController(
            authenticationManager,
            jwtService,
            userService,
            mock(PasswordEncoder.class),
            mock(CustomUserDetailsService.class),
            auditLogService,
            mock(DataSource.class));

    @Test
    void usernameLoginUsesCanonicalEmailWhenLoadingAccountAndCreatingToken() {
        String email = "driver@example.com";
        UserDetails userDetails = User.withUsername(email)
                .password("encoded-password")
                .authorities("ROLE_DRIVER")
                .build();
        Authentication authenticated = new UsernamePasswordAuthenticationToken(
                userDetails, null, userDetails.getAuthorities());
        when(authenticationManager.authenticate(any(Authentication.class))).thenReturn(authenticated);

        AppUserDTO user = new AppUserDTO();
        user.setId(42L);
        user.setEmail(email);
        user.setFirstName("Ada");
        user.setLastName("Driver");
        when(userService.getUserByEmail(email)).thenReturn(user);
        when(jwtService.generateToken(userDetails, 42L, email)).thenReturn("test-token");

        AuthController.LoginRequest request = new AuthController.LoginRequest();
        request.setEmail("driver-one");
        request.setPassword("not-logged");

        assertEquals(HttpStatus.OK, controller.login(request, mock(HttpServletRequest.class)).getStatusCode());
        verify(userService).getUserByEmail(email);
        verify(jwtService).generateToken(eq(userDetails), eq(42L), eq(email));

        ArgumentCaptor<AuditLog> auditCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogService).logAction(auditCaptor.capture());
        assertNotNull(auditCaptor.getValue());
        assertEquals("Ada Driver", auditCaptor.getValue().getActorName());
    }

    @Test
    void invalidCredentialsReturnUnauthorized() {
        when(authenticationManager.authenticate(any(Authentication.class)))
                .thenThrow(new BadCredentialsException("Invalid credentials"));

        AuthController.LoginRequest request = new AuthController.LoginRequest();
        request.setEmail("missing-account");
        request.setPassword("not-logged");

        assertEquals(HttpStatus.UNAUTHORIZED, controller.login(request, mock(HttpServletRequest.class)).getStatusCode());
    }
}

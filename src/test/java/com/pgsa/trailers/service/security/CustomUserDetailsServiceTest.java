package com.pgsa.trailers.service.security;

import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.entity.security.Role;
import com.pgsa.trailers.repository.AppUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomUserDetailsServiceTest {

    private final AppUserRepository userRepository = mock(AppUserRepository.class);
    private final CustomUserDetailsService userDetailsService =
            new CustomUserDetailsService(userRepository);

    @Test
    void loadsAccountByUsernameAndUsesEmailAsCanonicalPrincipal() {
        AppUser appUser = new AppUser();
        appUser.setEmail("driver@example.com");
        appUser.setUsername("driver-one");
        appUser.setPasswordHash("encoded-password");

        Role driverRole = new Role();
        driverRole.setName("DRIVER");
        appUser.setRoles(Set.of(driverRole));

        when(userRepository.findByEmailIgnoreCase("driver-one")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameIgnoreCase("driver-one")).thenReturn(Optional.of(appUser));

        UserDetails userDetails = userDetailsService.loadUserByUsername(" driver-one ");

        assertEquals("driver@example.com", userDetails.getUsername());
        assertEquals("encoded-password", userDetails.getPassword());
        assertEquals(Set.of("ROLE_DRIVER"), userDetails.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .collect(java.util.stream.Collectors.toSet()));
        verify(userRepository).findByUsernameIgnoreCase("driver-one");
    }
}

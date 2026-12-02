package com.pgsa.trailers.service.security;

import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.entity.security.Role;
import com.pgsa.trailers.repository.AppUserRepository;
import com.pgsa.trailers.repository.DriverRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Optional;
import java.util.Set;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CustomUserDetailsServiceTest {

    private final AppUserRepository userRepository = mock(AppUserRepository.class);
    private final DriverRepository driverRepository = mock(DriverRepository.class);
    private final CustomUserDetailsService userDetailsService =
            new CustomUserDetailsService(userRepository, driverRepository);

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

    @Test
    void loadsDriverByNationalIdWithoutExposingTheIdentifierAsThePrincipal() {
        AppUser appUser = driverAccount();
        Driver driver = new Driver();
        driver.setAppUser(appUser);
        driver.setNationalIdNumber("AB1234");

        when(userRepository.findByEmailIgnoreCase("ab-1234")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameIgnoreCase("ab-1234")).thenReturn(Optional.empty());
        when(driverRepository.findByNationalIdNumberIgnoreCase("AB1234")).thenReturn(Optional.of(driver));

        UserDetails userDetails = userDetailsService.loadUserByUsername("ab-1234");

        assertEquals("driver@example.com", userDetails.getUsername());
    }

    @Test
    void loadsDriverByPhoneNumberRegardlessOfSeparatorsAndSouthAfricanPrefix() {
        AppUser appUser = driverAccount();
        Driver driver = new Driver();
        driver.setAppUser(appUser);

        when(userRepository.findByEmailIgnoreCase("+27 82 123 4567")).thenReturn(Optional.empty());
        when(userRepository.findByUsernameIgnoreCase("+27 82 123 4567")).thenReturn(Optional.empty());
        when(driverRepository.findByPhoneNumberDigitsIn(List.of("27821234567", "0821234567")))
                .thenReturn(List.of(driver));

        UserDetails userDetails = userDetailsService.loadUserByUsername("+27 82 123 4567");

        assertEquals("driver@example.com", userDetails.getUsername());
    }

    private AppUser driverAccount() {
        AppUser appUser = new AppUser();
        appUser.setId(42L);
        appUser.setEmail("driver@example.com");
        appUser.setPasswordHash("encoded-password");
        Role driverRole = new Role();
        driverRole.setName("DRIVER");
        appUser.setRoles(Set.of(driverRole));
        return appUser;
    }
}

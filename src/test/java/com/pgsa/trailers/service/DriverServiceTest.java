package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.DriverDTO;
import com.pgsa.trailers.dto.DriverRequest;
import com.pgsa.trailers.dto.UserRequest;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.security.AppUser;
import com.pgsa.trailers.entity.security.Role;
import com.pgsa.trailers.repository.AppUserRepository;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.repository.RoleRepository;
import com.pgsa.trailers.service.security.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DriverServiceTest {

    @Mock
    private DriverRepository driverRepository;
    @Mock
    private AppUserRepository appUserRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private UserService userService;
    @InjectMocks
    private DriverService driverService;

    @Test
    void createDriverCreatesLinkedAccountWithDriverRoleAndPersistsExtendedFields() {
        Role driverRole = new Role();
        driverRole.setId(47L);
        driverRole.setName("DRIVER");
        AppUser appUser = new AppUser();
        appUser.setId(9L);
        appUser.setEmail("driver@example.com");
        appUser.setUsername("driver@example.com");
        appUser.setRoles(Set.of(driverRole));

        when(driverRepository.findByLicenseNumberIgnoreCase("DL-1")).thenReturn(Optional.empty());
        when(roleRepository.findByName("DRIVER")).thenReturn(Optional.of(driverRole));
        when(userService.createUserEntity(any(UserRequest.class))).thenReturn(appUser);
        when(driverRepository.save(any(Driver.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(appUserRepository.save(any(AppUser.class))).thenAnswer(invocation -> invocation.getArgument(0));

        DriverRequest request = new DriverRequest();
        request.setFirstName("Ada");
        request.setLastName("Driver");
        request.setLicenseNumber("DL-1");
        request.setEmail(" Driver@Example.com ");
        request.setPassword("temporary-password");
        request.setDateOfBirth(LocalDate.of(1990, 1, 2));
        request.setAddress("Depot Road");

        DriverDTO result = driverService.createDriver(request);

        ArgumentCaptor<UserRequest> userRequest = ArgumentCaptor.forClass(UserRequest.class);
        verify(userService).createUserEntity(userRequest.capture());
        assertEquals(Set.of(47L), userRequest.getValue().getRoleIds());
        assertEquals("driver@example.com", userRequest.getValue().getEmail());
        assertTrue(userRequest.getValue().isEnabled());
        assertEquals(9L, result.getAppUserId());
        assertEquals(LocalDate.of(1990, 1, 2), result.getDateOfBirth());
        assertEquals("Depot Road", result.getAddress());
    }

    @Test
    void createDriverRequiresEmailForAppAccess() {
        DriverRequest request = new DriverRequest();
        request.setFirstName("Ada");
        request.setLastName("Driver");
        request.setLicenseNumber("DL-1");
        request.setPassword("temporary-password");

        assertThrows(IllegalArgumentException.class, () -> driverService.createDriver(request));
        verify(userService, never()).createUserEntity(any(UserRequest.class));
    }
}

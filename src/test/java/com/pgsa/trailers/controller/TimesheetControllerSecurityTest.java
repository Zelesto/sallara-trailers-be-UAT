package com.pgsa.trailers.controller;

import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.service.DriverMobileActionService;
import com.pgsa.trailers.service.TimesheetService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TimesheetControllerSecurityTest {

    @Test
    void driverCannotReadAnotherDriversTimesheet() {
        DriverRepository driverRepository = mock(DriverRepository.class);
        TimesheetService timesheetService = mock(TimesheetService.class);
        DriverMobileActionService actionService = mock(DriverMobileActionService.class);
        Driver ownDriver = new Driver();
        ownDriver.setId(42L);
        when(driverRepository.findByEmail("driver@example.com")).thenReturn(Optional.of(ownDriver));

        TimesheetController controller = new TimesheetController(timesheetService, driverRepository, actionService);
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                "driver@example.com", "n/a", List.of(new SimpleGrantedAuthority("ROLE_DRIVER")));

        assertThrows(AccessDeniedException.class, () -> controller.getEntriesByDriver(
                84L,
                LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 10, 31),
                authentication));
    }
}

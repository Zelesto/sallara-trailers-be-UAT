package com.pgsa.trailers.controller;

import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.dto.PunchRequestDTO;
import com.pgsa.trailers.entity.attendance.TimesheetEntry;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.service.DriverMobileActionService;
import com.pgsa.trailers.service.TimesheetService;
import com.pgsa.trailers.service.util.SecurityUtil;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TimesheetControllerSecurityTest {

    @Test
    void driverCannotReadAnotherDriversTimesheet() {
        DriverRepository driverRepository = mock(DriverRepository.class);
        TimesheetService timesheetService = mock(TimesheetService.class);
        DriverMobileActionService actionService = mock(DriverMobileActionService.class);
        SecurityUtil security = mock(SecurityUtil.class);
        Driver ownDriver = new Driver();
        ownDriver.setId(42L);
        when(security.getCurrentUserId()).thenReturn(7L);
        when(driverRepository.findByAppUserId(7L)).thenReturn(Optional.of(ownDriver));

        TimesheetController controller = new TimesheetController(timesheetService, driverRepository, actionService, security);
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                "driver@example.com", "n/a", List.of(new SimpleGrantedAuthority("ROLE_DRIVER")));

        assertThrows(AccessDeniedException.class, () -> controller.getEntriesByDriver(
                84L,
                LocalDate.of(2026, 10, 1),
                LocalDate.of(2026, 10, 31),
                authentication));
    }

    @Test
    void linkedDriverCanPunchEvenWhenDriverEmailDiffersFromAccountEmail() {
        DriverRepository drivers = mock(DriverRepository.class);
        TimesheetService timesheets = mock(TimesheetService.class);
        SecurityUtil security = mock(SecurityUtil.class);
        Driver driver = new Driver();
        driver.setId(42L);
        driver.setEmail("different@example.com");
        when(security.getCurrentUserId()).thenReturn(7L);
        when(drivers.findByAppUserId(7L)).thenReturn(Optional.of(driver));
        PunchRequestDTO request = new PunchRequestDTO();
        request.setDriverId(42L);
        request.setPunchType("CLOCK_OUT");
        TimesheetEntry saved = new TimesheetEntry();
        when(timesheets.punch(request)).thenReturn(saved);
        TimesheetController controller = new TimesheetController(
                timesheets, drivers, mock(DriverMobileActionService.class), security);
        var auth = new UsernamePasswordAuthenticationToken(
                "account@example.com", "n/a", List.of(new SimpleGrantedAuthority("ROLE_DRIVER")));

        assertEquals(saved, controller.punch(request, null, auth).getBody());
        verify(timesheets).punch(request);
    }

    @Test
    void unlinkedDriverCannotPunch() {
        DriverRepository drivers = mock(DriverRepository.class);
        SecurityUtil security = mock(SecurityUtil.class);
        when(security.getCurrentUserId()).thenReturn(7L);
        when(drivers.findByAppUserId(7L)).thenReturn(Optional.empty());
        TimesheetController controller = new TimesheetController(
                mock(TimesheetService.class), drivers, mock(DriverMobileActionService.class), security);
        var auth = new UsernamePasswordAuthenticationToken(
                "account@example.com", "n/a", List.of(new SimpleGrantedAuthority("ROLE_DRIVER")));
        PunchRequestDTO request = new PunchRequestDTO();
        request.setDriverId(42L);
        request.setPunchType("CLOCK_OUT");

        assertThrows(AccessDeniedException.class, () -> controller.punch(request, null, auth));
    }

    @Test
    void managerCanPunchForAnotherDriver() {
        DriverRepository drivers = mock(DriverRepository.class);
        TimesheetService timesheets = mock(TimesheetService.class);
        Driver driver = new Driver();
        driver.setId(42L);
        when(drivers.findById(42L)).thenReturn(Optional.of(driver));
        TimesheetController controller = new TimesheetController(
                timesheets, drivers, mock(DriverMobileActionService.class), mock(SecurityUtil.class));
        var auth = new UsernamePasswordAuthenticationToken(
                "manager@example.com", "n/a", List.of(new SimpleGrantedAuthority("ROLE_MANAGER")));
        PunchRequestDTO request = new PunchRequestDTO();
        request.setDriverId(42L);
        request.setPunchType("CLOCK_OUT");
        when(timesheets.punch(request)).thenReturn(new TimesheetEntry());

        assertEquals(200, controller.punch(request, null, auth).getStatusCode().value());
    }
}

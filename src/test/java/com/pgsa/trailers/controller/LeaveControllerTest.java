package com.pgsa.trailers.controller;

import com.pgsa.trailers.dto.LeaveRequestDTO;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.attendance.LeaveRequest;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.repository.LeaveRequestRepository;
import com.pgsa.trailers.service.DriverMobileActionService;
import com.pgsa.trailers.service.LeaveService;
import com.pgsa.trailers.service.util.SecurityUtil;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.http.HttpStatus;

import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LeaveControllerTest {

    private final LeaveService leaveService = mock(LeaveService.class);
    private final DriverRepository driverRepository = mock(DriverRepository.class);
    private final LeaveRequestRepository leaveRequestRepository = mock(LeaveRequestRepository.class);
    private final DriverMobileActionService actionService = mock(DriverMobileActionService.class);
    private final SecurityUtil securityUtil = mock(SecurityUtil.class);
    private final LeaveController controller = new LeaveController(
            leaveService, driverRepository, leaveRequestRepository, actionService, securityUtil);

    @Test
    void acceptsOfflineDriverLeaveThroughSharedWebEndpointIdempotently() {
        String clientActionId = "4c39fbc1-6331-4c36-a84f-b60d204b19e8";
        Driver driver = new Driver();
        driver.setId(11L);
        LeaveRequestDTO request = new LeaveRequestDTO();
        request.setDriverId(driver.getId());
        LeaveRequest saved = new LeaveRequest();
        saved.setId(52L);

        when(securityUtil.hasRole("SUPER_ADMIN")).thenReturn(false);
        when(securityUtil.hasRole("MANAGER")).thenReturn(false);
        when(securityUtil.hasRole("DRIVER")).thenReturn(true);
        when(securityUtil.getCurrentUserId()).thenReturn(7L);
        when(driverRepository.findByAppUserId(7L)).thenReturn(Optional.of(driver));
        when(driverRepository.findById(driver.getId())).thenReturn(Optional.of(driver));
        when(leaveService.requestLeave(request)).thenReturn(saved);
        when(actionService.execute(eq(driver), eq(clientActionId), eq("LEAVE_REQUEST"),
                eq(Long.class), ArgumentMatchers.<Supplier<Long>>any())).thenAnswer(invocation ->
                invocation.<Supplier<Long>>getArgument(4).get());
        when(leaveRequestRepository.findById(saved.getId())).thenReturn(Optional.of(saved));

        var response = controller.requestLeave(clientActionId, request);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertSame(saved, response.getBody());
        verify(leaveService).requestLeave(request);
        verify(leaveRequestRepository).findById(saved.getId());
    }
}

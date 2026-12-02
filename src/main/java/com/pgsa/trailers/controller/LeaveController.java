package com.pgsa.trailers.controller;

import com.pgsa.trailers.dto.LeaveApprovalDTO;
import com.pgsa.trailers.dto.LeaveRequestDTO;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.attendance.LeaveBalance;
import com.pgsa.trailers.entity.attendance.LeaveRequest;
import com.pgsa.trailers.repository.LeaveRequestRepository;
import com.pgsa.trailers.service.DriverMobileActionService;
import com.pgsa.trailers.service.LeaveService;
import com.pgsa.trailers.service.util.SecurityUtil;
import com.pgsa.trailers.repository.DriverRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/leave")
@RequiredArgsConstructor
public class LeaveController {

    private final LeaveService leaveService;
    private final DriverRepository driverRepository;
    private final LeaveRequestRepository leaveRequestRepository;
    private final DriverMobileActionService actionService;
    private final SecurityUtil securityUtil;

    @PostMapping("/request")
    @PreAuthorize("hasAnyRole('DRIVER', 'SUPER_ADMIN', 'MANAGER')")
    public ResponseEntity<?> requestLeave(
            @RequestHeader(name = "X-Client-Action-Id", required = false) String clientActionId,
            @RequestBody LeaveRequestDTO request) {
        ensureCanAccessDriver(request.getDriverId());
        try {
            LeaveRequest leaveRequest;
            if (clientActionId == null) {
                leaveRequest = leaveService.requestLeave(request);
            } else {
                Driver driver = driverRepository.findById(request.getDriverId())
                        .orElseThrow(() -> new IllegalArgumentException("Driver not found"));
                Long leaveRequestId = actionService.execute(driver, clientActionId, "LEAVE_REQUEST",
                        Long.class, () -> leaveService.requestLeave(request).getId());
                leaveRequest = leaveRequestRepository.findById(leaveRequestId)
                        .orElseThrow(() -> new IllegalStateException("Leave request was not persisted"));
            }
            return ResponseEntity.ok(leaveRequest);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/pending")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'MANAGER')")
    public List<LeaveApprovalDTO> getPendingApprovals() {
        return leaveService.getPendingLeaveApprovals();
    }

    @PutMapping("/{id}/approve")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'MANAGER')")
    public ResponseEntity<?> approveLeave(@PathVariable Long id) {
        try {
            LeaveApprovalDTO leaveRequest =
                    leaveService.approveLeaveForApprover(id, securityUtil.getCurrentUserId());
            return ResponseEntity.ok(leaveRequest);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'MANAGER')")
    public ResponseEntity<?> rejectLeave(@PathVariable Long id, @RequestParam String reason) {
        try {
            LeaveApprovalDTO leaveRequest = leaveService.rejectLeaveForApprover(id, reason);
            return ResponseEntity.ok(leaveRequest);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/driver/{driverId}")
    @PreAuthorize("hasAnyRole('DRIVER', 'SUPER_ADMIN', 'MANAGER')")
    public ResponseEntity<List<LeaveRequest>> getLeaveRequests(@PathVariable Long driverId) {
        ensureCanAccessDriver(driverId);
        return ResponseEntity.ok(leaveService.getLeaveRequestsByDriver(driverId));
    }

    @GetMapping("/driver/{driverId}/balances")
    @PreAuthorize("hasAnyRole('DRIVER', 'SUPER_ADMIN', 'MANAGER')")
    public ResponseEntity<List<LeaveBalance>> getLeaveBalances(@PathVariable Long driverId) {
        ensureCanAccessDriver(driverId);
        return ResponseEntity.ok(leaveService.getLeaveBalances(driverId));
    }

    private void ensureCanAccessDriver(Long driverId) {
        if (securityUtil.hasRole("SUPER_ADMIN") || securityUtil.hasRole("MANAGER")) {
            return;
        }
        if (!securityUtil.hasRole("DRIVER") || driverId == null) {
            throw new AccessDeniedException("Not authorized to access this driver's leave data");
        }
        Long currentDriverId = driverRepository.findByAppUserId(securityUtil.getCurrentUserId())
                .map(Driver::getId)
                .orElseThrow(() -> new AccessDeniedException("Driver account is not linked to a driver record"));
        if (!currentDriverId.equals(driverId)) {
            throw new AccessDeniedException("Drivers can only access their own leave data");
        }
    }
}

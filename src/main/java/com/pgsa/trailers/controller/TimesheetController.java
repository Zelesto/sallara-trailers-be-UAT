// src/main/java/com/pgsa/trailers/controller/TimesheetController.java
package com.pgsa.trailers.controller;

import com.pgsa.trailers.dto.PunchRequestDTO;
import com.pgsa.trailers.dto.TimesheetEntryDTO;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.attendance.TimesheetEntry;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.service.DriverMobileActionService;
import com.pgsa.trailers.service.TimesheetService;
import com.pgsa.trailers.service.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/timesheet")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'MANAGER', 'DISPATCHER', 'DRIVER')")
public class TimesheetController {

    private final TimesheetService timesheetService;
    private final DriverRepository driverRepository;
    private final DriverMobileActionService actionService;
    private final SecurityUtil securityUtil;

    @PostMapping("/punch")
    public ResponseEntity<?> punch(
            @RequestBody PunchRequestDTO request,
            @RequestHeader(name = "X-Client-Action-Id", required = false) String clientActionId,
            Authentication authentication) {
        if (request == null) {
            return ResponseEntity.badRequest().body("Punch request is required");
        }

        log.info("POST /api/timesheet/punch - Driver: {}, Type: {}",
                request.getDriverId(), request.getPunchType());

        if (request.getDriverId() == null) {
            return ResponseEntity.badRequest().body("Driver ID is required");
        }
        Driver driver = ensureDriverAccess(request.getDriverId(), authentication);
        if (DriverMobileController.isEventTimeTooFarAhead(request.getOccurredAt())) {
            return ResponseEntity.badRequest().body("Event time cannot be in the future");
        }

        try {
            if (clientActionId != null) {
                request.setDriverId(driver.getId());
                TimesheetEntryDTO entry = actionService.execute(driver, clientActionId, "PUNCH",
                        TimesheetEntryDTO.class, () -> timesheetService.toDto(timesheetService.punch(request)));
                return ResponseEntity.ok(entry);
            }
            TimesheetEntry entry = timesheetService.punch(request);
            return ResponseEntity.ok(entry);
        } catch (DataAccessException e) {
            log.error("Database error processing punch", e);
            return ResponseEntity.internalServerError().body("Failed to save punch");
        } catch (RuntimeException e) {
            log.error("Error processing punch: {}", e.getMessage());
            return ResponseEntity.badRequest().body(e.getMessage());
        } catch (Exception e) {
            log.error("Error processing punch: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError().body("Failed to process punch");
        }
    }

    @GetMapping("/driver/{driverId}")
    public ResponseEntity<List<TimesheetEntry>> getEntriesByDriver(
            @PathVariable Long driverId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            Authentication authentication) {
        ensureDriverAccess(driverId, authentication);
        log.info("GET /api/timesheet/driver/{}", driverId);
        try {
            List<TimesheetEntry> entries = timesheetService.getEntriesByDriver(driverId, startDate, endDate);
            return ResponseEntity.ok(entries);
        } catch (Exception e) {
            log.error("Error fetching timesheet entries: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/driver/{driverId}/hours")
    public ResponseEntity<BigDecimal> getTotalHours(
            @PathVariable Long driverId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            Authentication authentication) {
        ensureDriverAccess(driverId, authentication);
        log.info("GET /api/timesheet/driver/{}/hours", driverId);
        try {
            BigDecimal hours = timesheetService.getTotalHours(driverId, startDate, endDate);
            return ResponseEntity.ok(hours);
        } catch (Exception e) {
            log.error("Error fetching total hours: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/driver/{driverId}/active")
    public ResponseEntity<TimesheetEntry> getActiveEntry(
            @PathVariable Long driverId, Authentication authentication) {
        ensureDriverAccess(driverId, authentication);
        log.info("GET /api/timesheet/driver/{}/active", driverId);
        try {
            TimesheetEntry entry = timesheetService.findActiveEntry(driverId);
            return ResponseEntity.ok(entry);
        } catch (Exception e) {
            log.error("Error fetching active entry: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError().build();
        }
    }

    private Driver ensureDriverAccess(Long requestedDriverId, Authentication authentication) {
        boolean canViewAllDrivers = authentication.getAuthorities().stream()
                .anyMatch(authority -> List.of(
                                "ROLE_SUPER_ADMIN", "ROLE_MANAGER", "ROLE_DISPATCHER")
                        .contains(authority.getAuthority()));
        if (canViewAllDrivers) {
            return driverRepository.findById(requestedDriverId)
                    .orElseThrow(() -> new AccessDeniedException("Driver record was not found"));
        }

        Driver driver = driverRepository.findByAppUserId(securityUtil.getCurrentUserId())
                .orElseThrow(() -> new AccessDeniedException("Driver account is not linked to a driver record"));
        if (!driver.getId().equals(requestedDriverId)) {
            throw new AccessDeniedException("Drivers can only access their own timesheet");
        }
        return driver;
    }
}

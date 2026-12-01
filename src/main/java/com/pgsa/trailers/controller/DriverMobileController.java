package com.pgsa.trailers.controller;

import com.pgsa.trailers.dto.LeaveRequestDTO;
import com.pgsa.trailers.dto.CreateIncidentRequest;
import com.pgsa.trailers.dto.FuelSlipDTO;
import com.pgsa.trailers.dto.FuelSlipRequest;
import com.pgsa.trailers.dto.IncidentDTO;
import com.pgsa.trailers.dto.PunchRequestDTO;
import com.pgsa.trailers.dto.TimesheetEntryDTO;
import com.pgsa.trailers.dto.TripResponse;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.assets.Vehicle;
import com.pgsa.trailers.entity.attendance.LeaveBalance;
import com.pgsa.trailers.entity.attendance.LeaveRequest;
import com.pgsa.trailers.entity.attendance.DriverMoneyRequest;
import com.pgsa.trailers.entity.attendance.DriverTripUpdate;
import com.pgsa.trailers.entity.attendance.TimesheetEntry;
import com.pgsa.trailers.entity.ops.Trip;
import com.pgsa.trailers.entity.ops.TripResponseMapper;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.repository.DriverMoneyRequestRepository;
import com.pgsa.trailers.repository.DriverTripUpdateRepository;
import com.pgsa.trailers.repository.LeaveTypeRepository;
import com.pgsa.trailers.repository.TripRepository;
import com.pgsa.trailers.repository.VehicleRepository;
import com.pgsa.trailers.service.FuelSlipService;
import com.pgsa.trailers.service.IncidentService;
import com.pgsa.trailers.service.DriverMobileActionService;
import com.pgsa.trailers.service.LeaveService;
import com.pgsa.trailers.service.TimesheetService;
import com.pgsa.trailers.service.TripService;
import com.pgsa.trailers.service.util.SecurityUtil;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.List;

@RestController
@RequestMapping("/api/driver/mobile")
@PreAuthorize("hasRole('DRIVER')")
@RequiredArgsConstructor
public class DriverMobileController {

    private static final ZoneId DRIVER_EVENT_TIME_ZONE = ZoneId.of("Africa/Johannesburg");

    private final DriverRepository driverRepository;
    private final VehicleRepository vehicleRepository;
    private final TripRepository tripRepository;
    private final TripResponseMapper tripResponseMapper;
    private final TimesheetService timesheetService;
    private final LeaveService leaveService;
    private final LeaveTypeRepository leaveTypeRepository;
    private final TripService tripService;
    private final IncidentService incidentService;
    private final FuelSlipService fuelSlipService;
    private final DriverMobileActionService actionService;
    private final DriverTripUpdateRepository tripUpdateRepository;
    private final DriverMoneyRequestRepository moneyRequestRepository;
    private final SecurityUtil securityUtil;

    @GetMapping("/me")
    public DriverProfile getProfile() {
        Driver driver = getCurrentDriver();
        return new DriverProfile(driver.getId(), driver.getFirstName(), driver.getLastName(),
                driver.getEmail(), driver.getPhoneNumber(), driver.getAssignedVehicleId());
    }

    @GetMapping("/trips")
    @Transactional(readOnly = true)
    public Page<TripResponse> getTrips(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be non-negative and size must be between 1 and 100");
        }

        return tripRepository.findTripsByDriverIdNative(
                        getCurrentDriver().getId(),
                        PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id")))
                .map(tripResponseMapper::toResponse);
    }

    @GetMapping("/timesheets")
    public List<TimesheetEntryDTO> getTimesheets(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        LocalDate today = LocalDate.now();
        if (startDate.isAfter(endDate) || endDate.isAfter(today) || startDate.isBefore(today.minusMonths(3))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Timesheet dates must be ordered and within the previous three months");
        }

        return timesheetService.getEntriesByDriver(getCurrentDriver().getId(), startDate, endDate)
                .stream()
                .map(this::toTimesheetDto)
                .toList();
    }

    @GetMapping("/timesheets/active")
    public ResponseEntity<TimesheetEntryDTO> getActiveTimesheet() {
        TimesheetEntry entry = timesheetService.findActiveEntry(getCurrentDriver().getId());
        return entry == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(toTimesheetDto(entry));
    }

    @PostMapping("/punch")
    public TimesheetEntryDTO punch(
            @RequestHeader("X-Client-Action-Id") String clientActionId,
            @Valid @RequestBody PunchRequestDTO request) {
        Driver driver = getCurrentDriver();
        validateEventTime(request.getOccurredAt());
        request.setDriverId(driver.getId());
        return actionService.execute(driver, clientActionId, "PUNCH",
                TimesheetEntryDTO.class, () -> toTimesheetDto(timesheetService.punch(request)));
    }

    @PostMapping("/trips/{tripId}/start")
    public TripResponse startTrip(
            @PathVariable Long tripId,
            @RequestHeader("X-Client-Action-Id") String clientActionId,
            @Valid @RequestBody OdometerRequest request) {
        Driver driver = getCurrentDriver();
        verifyTripAssignment(tripId, driver);
        validateEventTime(request.occurredAt());
        return actionService.execute(driver, clientActionId, "TRIP_START", TripResponse.class,
                () -> tripService.startTrip(tripId, request.odometer(), securityUtil.getCurrentUserId(),
                        request.occurredAt()));
    }

    @PostMapping("/trips/{tripId}/end")
    public TripResponse endTrip(
            @PathVariable Long tripId,
            @RequestHeader("X-Client-Action-Id") String clientActionId,
            @Valid @RequestBody OdometerRequest request) {
        Driver driver = getCurrentDriver();
        verifyTripAssignment(tripId, driver);
        validateEventTime(request.occurredAt());
        return actionService.execute(driver, clientActionId, "TRIP_END", TripResponse.class,
                () -> tripService.endTrip(tripId, request.odometer(), securityUtil.getCurrentUserId(),
                        request.occurredAt()));
    }

    @GetMapping("/trips/{tripId}/incidents")
    public List<IncidentDTO> getTripIncidents(@PathVariable Long tripId) {
        verifyTripAssignment(tripId, getCurrentDriver());
        return incidentService.getIncidentsByTripId(tripId);
    }

    @PostMapping("/trips/{tripId}/incidents")
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentDTO reportIncident(
            @PathVariable Long tripId,
            @RequestHeader("X-Client-Action-Id") String clientActionId,
            @Valid @RequestBody CreateIncidentRequest request) {
        Driver driver = getCurrentDriver();
        verifyTripAssignment(tripId, driver);
        validateEventTime(request.getOccurredAt());
        return actionService.execute(driver, clientActionId, "INCIDENT", IncidentDTO.class,
                () -> incidentService.createIncident(tripId, request));
    }

    @PostMapping("/incidents")
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentDTO reportStandaloneIncident(
            @RequestHeader("X-Client-Action-Id") String clientActionId,
            @Valid @RequestBody CreateIncidentRequest request) {
        Driver driver = getCurrentDriver();
        validateEventTime(request.getOccurredAt());
        Long vehicleId = driver.getAssignedVehicleId();
        if (vehicleId == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No vehicle is currently assigned to this driver");
        }
        Vehicle vehicle = vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "The assigned vehicle could not be found"));
        return actionService.execute(driver, clientActionId, "STANDALONE_INCIDENT", IncidentDTO.class,
                () -> incidentService.createStandaloneIncident(driver, vehicle, request));
    }

    @GetMapping("/fuel-slips")
    public List<FuelSlipDTO> getFuelSlips() {
        return fuelSlipService.getFuelSlipsByDriver(getCurrentDriver().getId());
    }

    @PostMapping("/fuel-slips")
    @ResponseStatus(HttpStatus.CREATED)
    public FuelSlipDTO createFuelSlip(
            @RequestHeader("X-Client-Action-Id") String clientActionId,
            @Valid @RequestBody FuelSlipRequest request) {
        Driver driver = getCurrentDriver();
        request.setDriverId(driver.getId());
        if (request.getTripId() != null) {
            Trip trip = verifyTripAssignment(request.getTripId(), driver);
            if (trip.getVehicle() != null) {
                request.setVehicleId(trip.getVehicle().getId());
            }
        } else if (driver.getAssignedVehicleId() != null) {
            request.setVehicleId(driver.getAssignedVehicleId());
        }
        if (request.getVehicleId() == null && request.getVehicleRegistration() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A trip or assigned vehicle is required for a fuel slip");
        }
        request.setFinalized(false);
        return actionService.execute(driver, clientActionId, "FUEL_SLIP", FuelSlipDTO.class,
                () -> fuelSlipService.createFuelSlip(request));
    }

    @GetMapping("/trips/{tripId}/updates")
    public List<TripUpdateSummary> getTripUpdates(@PathVariable Long tripId) {
        verifyTripAssignment(tripId, getCurrentDriver());
        return tripUpdateRepository.findTop50ByTripIdOrderByOccurredAtDesc(tripId).stream()
                .map(this::toTripUpdateSummary)
                .toList();
    }

    @PostMapping("/trips/{tripId}/updates")
    @ResponseStatus(HttpStatus.CREATED)
    public TripUpdateSummary addTripUpdate(
            @PathVariable Long tripId,
            @RequestHeader("X-Client-Action-Id") String clientActionId,
            @Valid @RequestBody TripUpdateInput input) {
        Driver driver = getCurrentDriver();
        Trip trip = verifyTripAssignment(tripId, driver);
        Set<String> eventTypes = Set.of("ARRIVAL", "LOADING", "DELAY", "CHECKPOINT", "DRIVER_NOTE");
        if (!eventTypes.contains(input.eventType().toUpperCase())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported trip update type");
        }
        if (input.location() != null && input.location().length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Location must be 255 characters or fewer");
        }
        return actionService.execute(driver, clientActionId, "TRIP_UPDATE", TripUpdateSummary.class, () -> {
            LocalDateTime occurredAt = input.occurredAt() == null ? LocalDateTime.now() : input.occurredAt();
            DriverTripUpdate update = new DriverTripUpdate();
            update.setDriver(driver);
            update.setTrip(trip);
            update.setEventType(input.eventType().toUpperCase());
            update.setLocation(input.location());
            update.setNotes(input.notes());
            update.setOccurredAt(occurredAt);
            update.setCreatedAt(LocalDateTime.now());
            return toTripUpdateSummary(tripUpdateRepository.save(update));
        });
    }

    @GetMapping("/money-requests")
    public List<MoneyRequestSummary> getMoneyRequests() {
        return moneyRequestRepository.findByDriverIdOrderByRequestedAtDesc(getCurrentDriver().getId())
                .stream()
                .map(this::toMoneyRequestSummary)
                .toList();
    }

    @PostMapping("/money-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public MoneyRequestSummary requestMoney(
            @RequestHeader("X-Client-Action-Id") String clientActionId,
            @Valid @RequestBody MoneyRequestInput input) {
        Driver driver = getCurrentDriver();
        if (input.tripId() != null) {
            verifyTripAssignment(input.tripId(), driver);
        }
        Set<String> requestTypes = Set.of("FOOD", "SLEEPOUT", "HOTEL_BNB", "OTHER");
        String requestType = input.requestType().toUpperCase();
        if (!requestTypes.contains(requestType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported money request type");
        }
        String currency = input.currency() == null || input.currency().isBlank()
                ? "ZAR" : input.currency().toUpperCase();
        if (currency.length() != 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Currency must be a three-letter code");
        }
        return actionService.execute(driver, clientActionId, "MONEY_REQUEST", MoneyRequestSummary.class, () -> {
            DriverMoneyRequest request = new DriverMoneyRequest();
            request.setDriver(driver);
            request.setTripId(input.tripId());
            request.setRequestType(requestType);
            request.setAmount(input.amount());
            request.setCurrency(currency);
            request.setReason(input.reason().trim());
            request.setStatus("PENDING");
            request.setRequestedAt(LocalDateTime.now());
            return toMoneyRequestSummary(moneyRequestRepository.save(request));
        });
    }

    @GetMapping("/leave/types")
    public List<LeaveTypeSummary> getLeaveTypes() {
        return leaveTypeRepository.findByIsActiveTrue().stream()
                .map(type -> new LeaveTypeSummary(type.getId(), type.getName(), type.getCode(),
                        type.getDescription(), type.getIsPaid(), type.getRequiresApproval()))
                .toList();
    }

    @GetMapping("/leave/requests")
    public List<LeaveRequestSummary> getLeaveRequests() {
        return leaveService.getLeaveRequestsByDriver(getCurrentDriver().getId()).stream()
                .map(this::toLeaveRequestSummary)
                .toList();
    }

    @PostMapping("/leave/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public LeaveRequestSummary requestLeave(
            @RequestHeader("X-Client-Action-Id") String clientActionId,
            @Valid @RequestBody LeaveRequestDTO request) {
        Driver driver = getCurrentDriver();
        if (request.getLeaveTypeId() == null || request.getStartDate() == null || request.getEndDate() == null
                || request.getStartDate().isAfter(request.getEndDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A leave type and valid start and end dates are required");
        }
        request.setDriverId(driver.getId());
        return actionService.execute(driver, clientActionId, "LEAVE_REQUEST", LeaveRequestSummary.class,
                () -> toLeaveRequestSummary(leaveService.requestLeave(request)));
    }

    @GetMapping("/leave/balances")
    public List<LeaveBalanceSummary> getLeaveBalances() {
        return leaveService.getLeaveBalances(getCurrentDriver().getId()).stream()
                .map(balance -> new LeaveBalanceSummary(
                        balance.getLeaveType().getId(),
                        balance.getLeaveType().getName(),
                        balance.getYear(),
                        balance.getTotalDays(),
                        balance.getUsedDays(),
                        balance.getPendingDays(),
                        balance.getRemainingDays()))
                .toList();
    }

    private Driver getCurrentDriver() {
        return driverRepository.findByAppUserId(securityUtil.getCurrentUserId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "No driver profile is linked to this account"));
    }

    private Trip verifyTripAssignment(Long tripId, Driver driver) {
        Trip trip = tripRepository.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));
        if (trip.getDriver() == null || !trip.getDriver().getId().equals(driver.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Trip is not assigned to this driver");
        }
        return trip;
    }

    private void validateEventTime(LocalDateTime occurredAt) {
        if (isEventTimeTooFarAhead(occurredAt)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Event time cannot be in the future");
        }
    }

    static boolean isEventTimeTooFarAhead(LocalDateTime occurredAt) {
        return occurredAt != null
                && occurredAt.isAfter(LocalDateTime.now(DRIVER_EVENT_TIME_ZONE).plusMinutes(5));
    }

    private TimesheetEntryDTO toTimesheetDto(TimesheetEntry entry) {
        TimesheetEntryDTO dto = new TimesheetEntryDTO();
        dto.setId(entry.getId());
        dto.setDriverId(entry.getDriver().getId());
        dto.setEntryDate(entry.getEntryDate());
        dto.setStartTime(entry.getStartTime());
        dto.setEndTime(entry.getEndTime());
        dto.setBreakDuration(entry.getBreakDuration());
        dto.setTotalHours(entry.getTotalHours());
        dto.setActivityType(entry.getActivityType());
        dto.setStatus(entry.getStatus());
        dto.setNotes(entry.getNotes());
        dto.setPunchStatus(entry.getPunchStatus());
        dto.setPunchLocation(entry.getPunchLocation());
        dto.setPunchLatitude(entry.getPunchLatitude());
        dto.setPunchLongitude(entry.getPunchLongitude());
        dto.setClockInTime(entry.getClockInTime());
        dto.setClockOutTime(entry.getClockOutTime());
        dto.setBreakStartTime(entry.getBreakStartTime());
        dto.setBreakEndTime(entry.getBreakEndTime());
        return dto;
    }

    private LeaveRequestSummary toLeaveRequestSummary(LeaveRequest request) {
        return new LeaveRequestSummary(request.getId(), request.getLeaveType().getId(),
                request.getLeaveType().getName(), request.getStartDate(), request.getEndDate(),
                request.getDurationDays(), request.getStatus(), request.getReason(), request.getNotes(),
                request.getRejectionReason(), request.getRequestedAt());
    }

    private TripUpdateSummary toTripUpdateSummary(DriverTripUpdate update) {
        return new TripUpdateSummary(update.getId(), update.getTrip().getId(), update.getEventType(),
                update.getLocation(), update.getNotes(), update.getOccurredAt());
    }

    private MoneyRequestSummary toMoneyRequestSummary(DriverMoneyRequest request) {
        return new MoneyRequestSummary(request.getId(), request.getTripId(), request.getRequestType(),
                request.getAmount(), request.getCurrency(), request.getReason(), request.getStatus(),
                request.getRequestedAt(), request.getDecisionNotes());
    }

    public record DriverProfile(Long id, String firstName, String lastName, String email,
                                String phoneNumber, Long assignedVehicleId) {}

    public record LeaveTypeSummary(Long id, String name, String code, String description,
                                   Boolean paid, Boolean requiresApproval) {}

    public record LeaveRequestSummary(Long id, Long leaveTypeId, String leaveType,
                                       LocalDate startDate, LocalDate endDate, Integer durationDays,
                                       String status, String reason, String notes, String rejectionReason,
                                       java.time.LocalDateTime requestedAt) {}

    public record LeaveBalanceSummary(Long leaveTypeId, String leaveType, Integer year,
                                      java.math.BigDecimal totalDays, java.math.BigDecimal usedDays,
                                      java.math.BigDecimal pendingDays, java.math.BigDecimal remainingDays) {}

    public record OdometerRequest(@NotNull BigDecimal odometer, LocalDateTime occurredAt) {}

    public record TripUpdateInput(@NotBlank String eventType, String location, String notes,
                                  LocalDateTime occurredAt) {}

    public record TripUpdateSummary(Long id, Long tripId, String eventType, String location,
                                    String notes, LocalDateTime occurredAt) {}

    public record MoneyRequestInput(@NotBlank String requestType, @NotNull @DecimalMin("0.01") BigDecimal amount,
                                    String currency, Long tripId, @NotBlank String reason) {}

    public record MoneyRequestSummary(Long id, Long tripId, String requestType, BigDecimal amount,
                                      String currency, String reason, String status,
                                      LocalDateTime requestedAt, String decisionNotes) {}
}

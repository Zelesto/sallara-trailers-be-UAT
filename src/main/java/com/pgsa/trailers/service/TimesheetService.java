package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.PunchRequestDTO;
import com.pgsa.trailers.dto.TimesheetEntryDTO;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.attendance.TimesheetEntry;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.repository.TimesheetEntryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class TimesheetService {

    /** Max minutes we accept for a single shift before refusing to persist. */
    private static final long MAX_SHIFT_MINUTES = 24 * 60;

    private final TimesheetEntryRepository timesheetEntryRepository;
    private final DriverRepository driverRepository;
    private final JdbcTemplate jdbcTemplate;

    // ------------------------------------------------------------------
    // PUNCH
    // ------------------------------------------------------------------
    @Transactional
    public TimesheetEntry punch(PunchRequestDTO request) {
        log.info("📌 Punch request - Driver: {}, Type: {}, Location: {}",
                request.getDriverId(), request.getPunchType(), request.getLocation());

        Driver driver = driverRepository.findById(request.getDriverId())
                .orElseThrow(() -> {
                    log.error("❌ Driver not found with ID: {}", request.getDriverId());
                    return new RuntimeException("Driver not found");
                });

        log.info("👤 Driver: {}, Current Status: {}", driver.getFullName(), driver.getCurrentStatus());

        LocalDateTime occurredAt = request.getOccurredAt() != null
                ? request.getOccurredAt() : LocalDateTime.now();

        if ("Driver App GPS".equals(request.getLocation()) && !validCoordinates(request)) {
            throw new IllegalArgumentException("A valid GPS location is required");
        }

        switch (request.getPunchType().toUpperCase()) {

            // ----------------------------------------------------------
            case "CLOCK_IN": {
                log.info("⏰ Processing CLOCK_IN for driver: {}", driver.getFullName());

                // Defensive: close any orphan open rows left behind from previous days
                closeOrphanEntries(driver.getId(), occurredAt);
                if (findActiveEntry(driver.getId()) != null) {
                    throw new RuntimeException("Driver is already clocked in");
                }

                TimesheetEntry entry = new TimesheetEntry();
                entry.setDriver(driver);
                entry.setEntryDate(occurredAt.toLocalDate());
                entry.setPunchLocation(request.getLocation());
                entry.setPunchLatitude(request.getLatitude());
                entry.setPunchLongitude(request.getLongitude());
                entry.setStartTime(occurredAt.toLocalTime());
                entry.setClockInTime(occurredAt);
                entry.setPunchStatus("CLOCKED_IN");
                entry.setActivityType("DRIVING");
                entry.setStatus("ACTIVE");
                entry.setIsActive(true);

                driver.clockIn();
                driverRepository.save(driver);
                log.info("✅ Driver {} clocked in at {}", driver.getFullName(), driver.getLastClockIn());
                return savePunch(entry, request, occurredAt);
            }

            // ----------------------------------------------------------
            case "BREAK_START": {
                log.info("☕ Processing BREAK_START for driver: {}", driver.getFullName());

                TimesheetEntry activeEntry = findActiveEntry(driver.getId());
                if (activeEntry == null) {
                    log.error("❌ No active clock-in found for driver: {}", driver.getFullName());
                    throw new RuntimeException("No active clock-in found");
                }
                if ("ON_BREAK".equals(activeEntry.getPunchStatus())) {
                    throw new RuntimeException("Driver is already on break");
                }

                activeEntry.setBreakStartTime(occurredAt);
                activeEntry.setBreakEndTime(null);
                activeEntry.setPunchStatus("ON_BREAK");
                driver.startBreak();
                driverRepository.save(driver);

                log.info("✅ Driver {} started break at {}", driver.getFullName(), occurredAt);
                return savePunch(activeEntry, request, occurredAt);
            }

            // ----------------------------------------------------------
            case "BREAK_END": {
                log.info("🔄 Processing BREAK_END for driver: {}", driver.getFullName());

                TimesheetEntry breakEntry = findBreakEntry(driver.getId());
                if (breakEntry == null) {
                    log.error("❌ No active break found for driver: {}", driver.getFullName());
                    throw new RuntimeException("No active break found");
                }
                if (breakEntry.getBreakStartTime() == null) {
                    throw new RuntimeException("Break entry is missing break-start time");
                }

                long breakMinutes = ChronoUnit.MINUTES.between(breakEntry.getBreakStartTime(), occurredAt);
                if (breakMinutes < 0) {
                    throw new RuntimeException("Break-end time is before break-start time");
                }
                if (breakMinutes > MAX_SHIFT_MINUTES) {
                    throw new RuntimeException("Break duration exceeds 24 hours; refusing to persist");
                }

                breakEntry.setBreakEndTime(occurredAt);
                breakEntry.setPunchStatus("CLOCKED_IN");

                int currentBreak = breakEntry.getBreakDuration() != null
                        ? breakEntry.getBreakDuration() : 0;
                breakEntry.setBreakDuration(currentBreak + (int) breakMinutes);

                driver.endBreak();
                driverRepository.save(driver);

                log.info("✅ Driver {} ended break after {} minutes (total break: {} minutes)",
                        driver.getFullName(), breakMinutes, breakEntry.getBreakDuration());
                return savePunch(breakEntry, request, occurredAt);
            }

            // ----------------------------------------------------------
            case "CLOCK_OUT": {
                log.info("🏁 Processing CLOCK_OUT for driver: {}", driver.getFullName());

                TimesheetEntry clockOutEntry = findActiveEntry(driver.getId());
                if (clockOutEntry == null) {
                    log.error("❌ No active clock-in found for driver: {}", driver.getFullName());
                    throw new RuntimeException("No active clock-in found");
                }
                if (clockOutEntry.getClockInTime() == null) {
                    log.error("❌ Active entry {} has no clock-in time", clockOutEntry.getId());
                    throw new RuntimeException("Active entry is missing clock-in time");
                }

                // ---- sanity guard: blocks the 2897h overflow ----
                long totalMinutes = ChronoUnit.MINUTES.between(clockOutEntry.getClockInTime(), occurredAt);
                if (totalMinutes < 0) {
                    throw new RuntimeException("Clock-out time is before clock-in time");
                }
                if (totalMinutes > MAX_SHIFT_MINUTES) {
                    log.warn("⚠️ Shift duration {} min exceeds 24h for entry {} (driver {}). " +
                                    "Likely a stale open entry — refusing to persist.",
                            totalMinutes, clockOutEntry.getId(), driver.getId());
                    throw new RuntimeException(
                            "Shift duration exceeds 24 hours; please correct the open timesheet entry first.");
                }

                boolean wasOnBreak = "ON_BREAK".equals(clockOutEntry.getPunchStatus());
                clockOutEntry.setEndTime(occurredAt.toLocalTime());
                clockOutEntry.setClockOutTime(occurredAt);
                clockOutEntry.setPunchStatus("CLOCKED_OUT");
                clockOutEntry.setIsActive(false);

                // hours = (total minutes - break minutes) / 60, 2dp
                int breakMinutes = clockOutEntry.getBreakDuration() != null
                        ? clockOutEntry.getBreakDuration() : 0;
                if (wasOnBreak) {
                    if (clockOutEntry.getBreakStartTime() == null) {
                        throw new RuntimeException("Break entry is missing break-start time");
                    }
                    long currentBreak = ChronoUnit.MINUTES.between(clockOutEntry.getBreakStartTime(), occurredAt);
                    if (currentBreak < 0 || currentBreak > MAX_SHIFT_MINUTES) {
                        throw new RuntimeException("Invalid break duration");
                    }
                    breakMinutes += (int) currentBreak;
                    clockOutEntry.setBreakDuration(breakMinutes);
                    clockOutEntry.setBreakEndTime(occurredAt);
                }
                long workedMinutes = Math.max(0, totalMinutes - breakMinutes);
                BigDecimal totalHours = BigDecimal.valueOf(workedMinutes)
                        .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
                clockOutEntry.setTotalHours(totalHours);

                driver.clockOut();
                driverRepository.save(driver);

                log.info("✅ Driver {} clocked out at {} — {} h ({} min worked, {} min break)",
                        driver.getFullName(), occurredAt, totalHours, workedMinutes, breakMinutes);
                return savePunch(clockOutEntry, request, occurredAt);
            }

            // ----------------------------------------------------------
            default:
                log.error("❌ Invalid punch type: {}", request.getPunchType());
                throw new RuntimeException("Invalid punch type: " + request.getPunchType());
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private boolean validCoordinates(PunchRequestDTO request) {
        return request.getLatitude() != null && request.getLongitude() != null
                && request.getLatitude().abs().compareTo(BigDecimal.valueOf(90)) <= 0
                && request.getLongitude().abs().compareTo(BigDecimal.valueOf(180)) <= 0;
    }

    private TimesheetEntry savePunch(TimesheetEntry entry, PunchRequestDTO request, LocalDateTime occurredAt) {
        TimesheetEntry saved = timesheetEntryRepository.save(entry);
        if ("Driver App GPS".equals(request.getLocation())) {
            jdbcTemplate.update("INSERT INTO mobile_punch_location "
                            + "(timesheet_entry_id, punch_type, occurred_at, latitude, longitude) VALUES (?, ?, ?, ?, ?)",
                    saved.getId(), request.getPunchType().toUpperCase(), occurredAt,
                    request.getLatitude(), request.getLongitude());
        }
        return saved;
    }

    /** Open entry for *today*, most recent first. Falls back to the oldest open row
     *  across days but logs a warning so stale data gets noticed. */
    public TimesheetEntry findActiveEntry(Long driverId) {
        List<TimesheetEntry> todayEntries =
                timesheetEntryRepository.findOpenEntriesForDay(driverId, LocalDate.now());
        if (!todayEntries.isEmpty()) {
            if (todayEntries.size() > 1) {
                log.warn("⚠️ Multiple open entries today for driver {}; using most recent", driverId);
            }
            return todayEntries.get(0);
        }

        List<TimesheetEntry> anyOpen = timesheetEntryRepository.findAllOpenEntries(driverId);
        if (anyOpen.isEmpty()) {
            log.debug("No active entries found for driver {}", driverId);
            return null;
        }
        log.warn("⚠️ Driver {} has an open entry from an earlier date (id={}, clockIn={}). " +
                        "Using it, but this indicates a missed CLOCK_OUT.",
                driverId, anyOpen.get(0).getId(), anyOpen.get(0).getClockInTime());
        return anyOpen.get(0);
    }

    public TimesheetEntry findBreakEntry(Long driverId) {
        log.debug("🔍 Finding break entry for driver: {}", driverId);
        List<TimesheetEntry> entries =
                timesheetEntryRepository.findByDriverIdAndPunchStatus(driverId, "ON_BREAK");
        if (entries.isEmpty()) {
            log.debug("No break entries found");
            return null;
        }
        return entries.get(0);
    }

    /** Close any open rows older than `now` to prevent stale accumulation. */
    @Transactional
    public void closeOrphanEntries(Long driverId, LocalDateTime now) {
        List<TimesheetEntry> orphans = timesheetEntryRepository.findAllOpenEntries(driverId);
        for (TimesheetEntry orphan : orphans) {
            if (orphan.getClockInTime() == null) {
                orphan.setPunchStatus("CLOCKED_OUT");
                orphan.setIsActive(false);
                timesheetEntryRepository.save(orphan);
                continue;
            }
            long minutes = ChronoUnit.MINUTES.between(orphan.getClockInTime(), now);
            if (minutes <= MAX_SHIFT_MINUTES) {
                // legitimate — leave it alone
                continue;
            }
            log.warn("🧹 Closing orphan timesheet entry {} for driver {} (open {} min)",
                    orphan.getId(), driverId, minutes);
            orphan.setClockOutTime(now);
            orphan.setEndTime(now.toLocalTime());
            orphan.setPunchStatus("CLOCKED_OUT");
            orphan.setIsActive(false);
            orphan.setTotalHours(BigDecimal.ZERO);
            timesheetEntryRepository.save(orphan);
        }
    }

    // ------------------------------------------------------------------
    // Read-side (unchanged)
    // ------------------------------------------------------------------

    public TimesheetEntryDTO toDto(TimesheetEntry entry) {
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

    public List<TimesheetEntry> getEntriesByDriver(Long driverId, LocalDate startDate, LocalDate endDate) {
        log.info("📋 Fetching timesheet entries for driver: {} from {} to {}", driverId, startDate, endDate);
        return timesheetEntryRepository.findByDriverIdAndEntryDateBetween(driverId, startDate, endDate);
    }

    public List<TimesheetEntry> getEntriesByDateRange(Long driverId, LocalDateTime start, LocalDateTime end) {
        log.info("📋 Fetching timesheet entries for driver: {} between {} and {}", driverId, start, end);
        return timesheetEntryRepository.findByClockInTimeBetween(driverId, start, end);
    }

    public BigDecimal getTotalHours(Long driverId, LocalDate startDate, LocalDate endDate) {
        log.info("📊 Calculating total hours for driver: {} from {} to {}", driverId, startDate, endDate);
        BigDecimal hours =
                timesheetEntryRepository.sumTotalHoursByDriverAndDateRange(driverId, startDate, endDate);
        return hours != null ? hours : BigDecimal.ZERO;
    }

    public String getDriverStatus(Long driverId) {
        Driver driver = driverRepository.findById(driverId)
                .orElseThrow(() -> new RuntimeException("Driver not found"));
        return driver.getCurrentStatus();
    }

    public boolean isDriverClockedIn(Long driverId) {
        Driver driver = driverRepository.findById(driverId)
                .orElseThrow(() -> new RuntimeException("Driver not found"));
        return driver.isClockedIn();
    }
}

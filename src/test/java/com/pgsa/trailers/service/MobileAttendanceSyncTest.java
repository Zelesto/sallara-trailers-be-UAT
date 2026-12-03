package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.PunchRequestDTO;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.attendance.TimesheetEntry;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.repository.TimesheetEntryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MobileAttendanceSyncTest {
    private final TimesheetEntryRepository entries = mock(TimesheetEntryRepository.class);
    private final DriverRepository drivers = mock(DriverRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TimesheetService service = new TimesheetService(entries, drivers, jdbc);

    @Test
    void staleDriverStatusDoesNotPreventExplicitClockIn() {
        Driver driver = new Driver();
        driver.setId(7L);
        driver.clockIn();
        when(drivers.findById(7L)).thenReturn(Optional.of(driver));
        when(entries.findAllOpenEntries(7L)).thenReturn(List.of());
        when(entries.findOpenEntriesForDay(eq(7L), any(LocalDate.class))).thenReturn(List.of());
        when(entries.save(any())).thenAnswer(invocation -> {
            TimesheetEntry entry = invocation.getArgument(0);
            entry.setId(11L);
            return entry;
        });

        PunchRequestDTO request = request("CLOCK_IN");
        TimesheetEntry entry = service.punch(request);
        assertEquals("CLOCKED_IN", entry.getPunchStatus());
        verify(jdbc).update(anyString(), eq(11L), eq("CLOCK_IN"), eq(request.getOccurredAt()),
                eq(request.getLatitude()), eq(request.getLongitude()));
    }

    @Test
    void rejectsMissingGpsBeforeCreatingPunch() {
        Driver driver = new Driver();
        when(drivers.findById(7L)).thenReturn(Optional.of(driver));
        PunchRequestDTO request = request("CLOCK_IN");
        request.setLatitude(null);
        assertThrows(IllegalArgumentException.class, () -> service.punch(request));
        verify(entries, never()).save(any());
    }

    @Test
    void secondBreakClearsPreviousEndAndRecordsItsLocation() {
        Driver driver = new Driver();
        driver.setId(7L);
        TimesheetEntry entry = new TimesheetEntry();
        entry.setId(11L);
        entry.setPunchStatus("CLOCKED_IN");
        entry.setBreakEndTime(LocalDateTime.of(2026, 1, 1, 10, 0));
        when(drivers.findById(7L)).thenReturn(Optional.of(driver));
        when(entries.findOpenEntriesForDay(eq(7L), any(LocalDate.class))).thenReturn(List.of(entry));
        when(entries.save(entry)).thenReturn(entry);

        PunchRequestDTO request = request("BREAK_START");
        service.punch(request);
        assertNull(entry.getBreakEndTime());
        assertEquals("ON_BREAK", entry.getPunchStatus());
        verify(jdbc).update(anyString(), eq(11L), eq("BREAK_START"), eq(request.getOccurredAt()),
                eq(request.getLatitude()), eq(request.getLongitude()));
    }

    @Test
    void clockOutWhileOnBreakCountsTheOngoingBreak() {
        Driver driver = new Driver();
        driver.setId(7L);
        TimesheetEntry entry = new TimesheetEntry();
        entry.setId(11L);
        entry.setPunchStatus("ON_BREAK");
        entry.setClockInTime(LocalDateTime.of(2026, 1, 1, 10, 0));
        entry.setBreakStartTime(LocalDateTime.of(2026, 1, 1, 11, 45));
        entry.setBreakDuration(10);
        when(drivers.findById(7L)).thenReturn(Optional.of(driver));
        when(entries.findOpenEntriesForDay(eq(7L), any(LocalDate.class))).thenReturn(List.of(entry));
        when(entries.save(entry)).thenReturn(entry);

        service.punch(request("CLOCK_OUT"));
        assertEquals(25, entry.getBreakDuration());
        assertEquals(new BigDecimal("1.58"), entry.getTotalHours());
        assertEquals(LocalDateTime.of(2026, 1, 1, 12, 0), entry.getBreakEndTime());
    }

    private PunchRequestDTO request(String type) {
        PunchRequestDTO request = new PunchRequestDTO();
        request.setDriverId(7L);
        request.setPunchType(type);
        request.setLocation("Driver App GPS");
        request.setLatitude(new BigDecimal("-26.1"));
        request.setLongitude(new BigDecimal("28.1"));
        request.setOccurredAt(LocalDateTime.of(2026, 1, 1, 12, 0));
        return request;
    }
}

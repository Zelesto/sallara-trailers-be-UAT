package com.pgsa.trailers.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record LeaveApprovalDTO(
        Long id,
        Long driverId,
        String driverName,
        String leaveType,
        LocalDate startDate,
        LocalDate endDate,
        Integer durationDays,
        String status,
        String reason,
        String notes,
        String rejectionReason,
        LocalDateTime requestedAt
) {}

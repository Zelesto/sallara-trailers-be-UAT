package com.pgsa.trailers.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record DriverMoneyRequestDTO(
        Long id,
        Long driverId,
        String driverName,
        Long tripId,
        String requestType,
        BigDecimal amount,
        String currency,
        String reason,
        String status,
        LocalDateTime requestedAt,
        String decisionNotes
) {}

package com.pgsa.trailers.dto;

import java.time.LocalDateTime;

public record AppNotificationDTO(
        Long id,
        String title,
        String message,
        String type,
        String entityType,
        Long entityId,
        String targetPath,
        LocalDateTime readAt,
        LocalDateTime createdAt
) {}

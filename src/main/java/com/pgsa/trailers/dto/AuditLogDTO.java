package com.pgsa.trailers.dto;

import com.pgsa.trailers.entity.finance.AuditLog;

import java.time.LocalDateTime;

public record AuditLogDTO(
        Long id,
        String auditUuid,
        LocalDateTime createdAt,
        String actorName,
        String username,
        String userRole,
        String actionType,
        String module,
        String entityType,
        String endpoint,
        Integer responseStatus,
        Integer durationMs
) {
    public static AuditLogDTO from(AuditLog auditLog) {
        String actorName = auditLog.getActorName();
        if (actorName == null || actorName.isBlank()) {
            actorName = auditLog.getUsername();
        }

        return new AuditLogDTO(
                auditLog.getId(),
                auditLog.getAuditUuid() != null ? auditLog.getAuditUuid().toString() : null,
                auditLog.getCreatedAt(),
                actorName,
                auditLog.getUsername(),
                auditLog.getUserRole(),
                auditLog.getActionType(),
                auditLog.getModule(),
                auditLog.getEntityType(),
                auditLog.getEndpoint(),
                auditLog.getResponseStatus(),
                auditLog.getDurationMs()
        );
    }
}

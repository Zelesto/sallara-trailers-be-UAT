package com.pgsa.trailers.repository;

import com.pgsa.trailers.entity.attendance.AppNotification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AppNotificationRepository extends JpaRepository<AppNotification, Long> {
    List<AppNotification> findTop20ByRecipient_IdOrderByCreatedAtDesc(Long recipientId);
    long countByRecipient_IdAndReadAtIsNull(Long recipientId);
    Optional<AppNotification> findByIdAndRecipient_Id(Long id, Long recipientId);
}

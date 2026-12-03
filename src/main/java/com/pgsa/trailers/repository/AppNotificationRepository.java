package com.pgsa.trailers.repository;

import com.pgsa.trailers.entity.attendance.AppNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AppNotificationRepository extends JpaRepository<AppNotification, Long> {
    List<AppNotification> findTop20ByRecipient_IdOrderByCreatedAtDesc(Long recipientId);
    long countByRecipient_IdAndReadAtIsNull(Long recipientId);
    Optional<AppNotification> findByIdAndRecipient_Id(Long id, Long recipientId);

    @Query("SELECT n FROM AppNotification n WHERE n.recipient.id = :recipientId "
            + "AND n.type = 'FUEL_SLIP_PENDING' AND EXISTS "
            + "(SELECT f.id FROM FuelSlip f WHERE f.id = n.entityId AND f.verificationDate IS NULL) "
            + "ORDER BY n.createdAt DESC")
    List<AppNotification> findPendingFuelSlips(@Param("recipientId") Long recipientId);

    @Query("SELECT COUNT(n) FROM AppNotification n WHERE n.recipient.id = :recipientId "
            + "AND n.readAt IS NULL AND (n.type IS NULL OR n.type <> 'FUEL_SLIP_PENDING')")
    long countUnreadNonFuel(@Param("recipientId") Long recipientId);
}

package com.pgsa.trailers.repository;

import com.pgsa.trailers.entity.attendance.DriverMobileActionReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface DriverMobileActionReceiptRepository extends JpaRepository<DriverMobileActionReceipt, Long> {
    Optional<DriverMobileActionReceipt> findByDriverIdAndClientActionId(Long driverId, String clientActionId);
}

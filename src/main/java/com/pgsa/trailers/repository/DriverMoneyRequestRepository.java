package com.pgsa.trailers.repository;

import com.pgsa.trailers.entity.attendance.DriverMoneyRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DriverMoneyRequestRepository extends JpaRepository<DriverMoneyRequest, Long> {
    List<DriverMoneyRequest> findByDriverIdOrderByRequestedAtDesc(Long driverId);
    List<DriverMoneyRequest> findByStatusOrderByRequestedAtAsc(String status);
}

package com.pgsa.trailers.repository;

import com.pgsa.trailers.entity.attendance.DriverTripUpdate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DriverTripUpdateRepository extends JpaRepository<DriverTripUpdate, Long> {
    List<DriverTripUpdate> findTop50ByTripIdOrderByOccurredAtDesc(Long tripId);
}

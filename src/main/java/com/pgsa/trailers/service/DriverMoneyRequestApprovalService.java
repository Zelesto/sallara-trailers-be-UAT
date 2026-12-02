package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.DriverMoneyRequestDTO;
import com.pgsa.trailers.entity.attendance.DriverMoneyRequest;
import com.pgsa.trailers.repository.DriverMoneyRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class DriverMoneyRequestApprovalService {

    private final DriverMoneyRequestRepository repository;

    @Transactional(readOnly = true)
    public List<DriverMoneyRequestDTO> getPendingRequests() {
        return repository.findByStatusOrderByRequestedAtAsc("PENDING").stream()
                .map(this::toDto)
                .toList();
    }

    public DriverMoneyRequestDTO decide(Long id, boolean approved, String notes, Long approverId) {
        DriverMoneyRequest request = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Money request not found"));
        if (!"PENDING".equalsIgnoreCase(request.getStatus())) {
            throw new IllegalStateException("Money request is no longer pending");
        }
        request.setStatus(approved ? "APPROVED" : "REJECTED");
        request.setDecisionNotes(notes);
        request.setDecisionBy(approverId);
        request.setDecidedAt(LocalDateTime.now());
        return toDto(repository.save(request));
    }

    private DriverMoneyRequestDTO toDto(DriverMoneyRequest request) {
        String driverName = request.getDriver().getFirstName() + " " + request.getDriver().getLastName();
        return new DriverMoneyRequestDTO(request.getId(), request.getDriver().getId(), driverName,
                request.getTripId(), request.getRequestType(), request.getAmount(), request.getCurrency(),
                request.getReason(), request.getStatus(), request.getRequestedAt(), request.getDecisionNotes());
    }
}

package com.pgsa.trailers.controller;

import com.pgsa.trailers.dto.DriverMoneyRequestDTO;
import com.pgsa.trailers.service.DriverMoneyRequestApprovalService;
import com.pgsa.trailers.service.util.SecurityUtil;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/driver/money-requests")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'FINANCE')")
public class DriverMoneyRequestApprovalController {

    private final DriverMoneyRequestApprovalService approvalService;
    private final SecurityUtil securityUtil;

    @GetMapping("/pending")
    public List<DriverMoneyRequestDTO> getPendingRequests() {
        return approvalService.getPendingRequests();
    }

    @PutMapping("/{id}/approve")
    public DriverMoneyRequestDTO approve(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) DecisionRequest request) {
        return approvalService.decide(id, true, request == null ? null : request.notes(),
                securityUtil.getCurrentUserId());
    }

    @PutMapping("/{id}/reject")
    public DriverMoneyRequestDTO reject(
            @PathVariable Long id,
            @Valid @RequestBody DecisionRequest request) {
        return approvalService.decide(id, false, request.notes(), securityUtil.getCurrentUserId());
    }

    public record DecisionRequest(@Size(max = 2000) String notes) {}
}

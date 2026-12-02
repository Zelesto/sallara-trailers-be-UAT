// src/main/java/com/pgsa/trailers/service/LeaveService.java
package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.LeaveRequestDTO;
import com.pgsa.trailers.dto.LeaveApprovalDTO;
import com.pgsa.trailers.entity.assets.Driver;
import com.pgsa.trailers.entity.attendance.LeaveBalance;
import com.pgsa.trailers.entity.attendance.LeaveRequest;
import com.pgsa.trailers.entity.attendance.LeaveType;
import com.pgsa.trailers.repository.DriverRepository;
import com.pgsa.trailers.repository.LeaveBalanceRepository;
import com.pgsa.trailers.repository.LeaveRequestRepository;
import com.pgsa.trailers.repository.LeaveTypeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class LeaveService {

    private final LeaveRequestRepository leaveRequestRepository;
    private final LeaveBalanceRepository leaveBalanceRepository;
    private final LeaveTypeRepository leaveTypeRepository;
    private final DriverRepository driverRepository;
    private final NotificationService notificationService;

    @Transactional
    public LeaveRequest requestLeave(LeaveRequestDTO request) {
        Driver driver = driverRepository.findById(request.getDriverId())
                .orElseThrow(() -> new RuntimeException("Driver not found"));

        LeaveType leaveType = leaveTypeRepository.findById(request.getLeaveTypeId())
                .orElseThrow(() -> new RuntimeException("Leave type not found"));

        long days = ChronoUnit.DAYS.between(request.getStartDate(), request.getEndDate()) + 1;

        List<LeaveRequest> overlapping = leaveRequestRepository.findOverlappingApprovedLeave(
                driver.getId(), request.getStartDate(), request.getEndDate());
        if (!overlapping.isEmpty()) {
            throw new RuntimeException("Leave request overlaps with existing approved leave");
        }

        LeaveBalance balance = leaveBalanceRepository
                .findByDriverIdAndLeaveTypeIdAndYear(driver.getId(), leaveType.getId(), request.getStartDate().getYear())
                .orElseThrow(() -> new RuntimeException("Leave balance not found"));

        if (balance.getRemainingDays().compareTo(BigDecimal.valueOf(days)) < 0) {
            throw new RuntimeException("Insufficient leave balance");
        }

        LeaveRequest leaveRequest = LeaveRequest.builder()
                .driver(driver)
                .leaveType(leaveType)
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .durationDays((int) days)
                .status("PENDING")
                .reason(request.getReason())
                .notes(request.getNotes())
                .requestedAt(LocalDateTime.now())
                .build();

        balance.setPendingDays(balance.getPendingDays().add(BigDecimal.valueOf(days)));
        balance.setRemainingDays(balance.getRemainingDays().subtract(BigDecimal.valueOf(days)));
        leaveBalanceRepository.save(balance);

        LeaveRequest saved = leaveRequestRepository.save(leaveRequest);
        notificationService.notifyRoles(List.of("SUPER_ADMIN", "MANAGER"),
                "Leave request awaiting approval",
                driver.getFirstName() + " " + driver.getLastName() + " submitted a "
                        + leaveType.getName() + " leave request.",
                "LEAVE_REQUEST", "LEAVE", saved.getId(), "/approvals?tab=leave");
        return saved;
    }

    @Transactional
    public LeaveRequest approveLeave(Long leaveRequestId, Long approverId) {
        LeaveRequest leaveRequest = leaveRequestRepository.findById(leaveRequestId)
                .orElseThrow(() -> new RuntimeException("Leave request not found"));

        if (!"PENDING".equals(leaveRequest.getStatus())) {
            throw new RuntimeException("Leave request is not pending");
        }

        leaveRequest.setStatus("APPROVED");
        leaveRequest.setApprovedBy(approverId);
        leaveRequest.setApprovedAt(LocalDateTime.now());

        LeaveBalance balance = leaveBalanceRepository
                .findByDriverIdAndLeaveTypeIdAndYear(
                        leaveRequest.getDriver().getId(),
                        leaveRequest.getLeaveType().getId(),
                        leaveRequest.getStartDate().getYear())
                .orElseThrow(() -> new RuntimeException("Leave balance not found"));

        balance.setPendingDays(balance.getPendingDays().subtract(BigDecimal.valueOf(leaveRequest.getDurationDays())));
        balance.setUsedDays(balance.getUsedDays().add(BigDecimal.valueOf(leaveRequest.getDurationDays())));
        leaveBalanceRepository.save(balance);

        return leaveRequestRepository.save(leaveRequest);
    }

    @Transactional
    public LeaveRequest rejectLeave(Long leaveRequestId, String reason) {
        LeaveRequest leaveRequest = leaveRequestRepository.findById(leaveRequestId)
                .orElseThrow(() -> new RuntimeException("Leave request not found"));

        if (!"PENDING".equals(leaveRequest.getStatus())) {
            throw new RuntimeException("Leave request is not pending");
        }

        leaveRequest.setStatus("REJECTED");
        leaveRequest.setRejectionReason(reason);

        LeaveBalance balance = leaveBalanceRepository
                .findByDriverIdAndLeaveTypeIdAndYear(
                        leaveRequest.getDriver().getId(),
                        leaveRequest.getLeaveType().getId(),
                        leaveRequest.getStartDate().getYear())
                .orElseThrow(() -> new RuntimeException("Leave balance not found"));

        balance.setPendingDays(balance.getPendingDays().subtract(BigDecimal.valueOf(leaveRequest.getDurationDays())));
        balance.setRemainingDays(balance.getRemainingDays().add(BigDecimal.valueOf(leaveRequest.getDurationDays())));
        leaveBalanceRepository.save(balance);

        return leaveRequestRepository.save(leaveRequest);
    }

    public List<LeaveRequest> getLeaveRequestsByDriver(Long driverId) {
        return leaveRequestRepository.findByDriverId(driverId);
    }

    public List<LeaveBalance> getLeaveBalances(Long driverId) {
        return leaveBalanceRepository.findByDriverId(driverId);
    }

    @Transactional(readOnly = true)
    public List<LeaveRequest> getPendingLeaveRequests() {
        return leaveRequestRepository.findByStatusOrderByRequestedAtAsc("PENDING");
    }

    @Transactional(readOnly = true)
    public List<LeaveApprovalDTO> getPendingLeaveApprovals() {
        return getPendingLeaveRequests().stream().map(this::toApprovalDTO).toList();
    }

    @Transactional
    public LeaveApprovalDTO approveLeaveForApprover(Long id, Long approverId) {
        return toApprovalDTO(approveLeave(id, approverId));
    }

    @Transactional
    public LeaveApprovalDTO rejectLeaveForApprover(Long id, String reason) {
        return toApprovalDTO(rejectLeave(id, reason));
    }

    private LeaveApprovalDTO toApprovalDTO(LeaveRequest request) {
        return new LeaveApprovalDTO(request.getId(), request.getDriver().getId(),
                request.getDriver().getFirstName() + " " + request.getDriver().getLastName(),
                request.getLeaveType().getName(), request.getStartDate(), request.getEndDate(),
                request.getDurationDays(), request.getStatus(), request.getReason(), request.getNotes(),
                request.getRejectionReason(), request.getRequestedAt());
    }

}

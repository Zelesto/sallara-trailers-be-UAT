package com.pgsa.trailers.controller;

import com.pgsa.trailers.dto.IssueReportResponse;
import com.pgsa.trailers.dto.IssueReportSubmission;
import com.pgsa.trailers.service.IssueReportEmailService;
import com.pgsa.trailers.service.diagnostics.DiagnosticLogBuffer;
import com.pgsa.trailers.service.util.SecurityUtil;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/issue-reports")
@RequiredArgsConstructor
public class IssueReportController {
    private final IssueReportEmailService reportEmailService;
    private final DiagnosticLogBuffer diagnosticLogBuffer;
    private final SecurityUtil securityUtil;

    @PostMapping(value = "/diagnostics", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, List<String>> getCorrelatedDiagnostics(@Valid @RequestBody DiagnosticsRequest request) {
        List<String> requestIds = request == null ? List.of() : request.requestIds();
        return Map.of("events", diagnosticLogBuffer.findForUser(requestIds, securityUtil.getCurrentUsername()));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public IssueReportResponse submit(@Valid @RequestBody IssueReportSubmission report) {
        String ticketNumber = reportEmailService.send(report, securityUtil.getCurrentUsername());
        return new IssueReportResponse(ticketNumber, "Your issue report was emailed to the IT team.");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleReportError(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode())
                .body(ProblemDetail.forStatusAndDetail(error.getStatusCode(), error.getReason()));
    }

    public record DiagnosticsRequest(@Size(max = 50) List<@Size(max = 80) String> requestIds) {
    }
}

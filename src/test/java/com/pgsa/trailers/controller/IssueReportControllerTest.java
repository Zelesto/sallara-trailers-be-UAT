package com.pgsa.trailers.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pgsa.trailers.dto.IssueReportSubmission;
import com.pgsa.trailers.entity.GlobalExceptionHandler;
import com.pgsa.trailers.service.IssueReportEmailService;
import com.pgsa.trailers.service.diagnostics.DiagnosticLogBuffer;
import com.pgsa.trailers.service.util.SecurityUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IssueReportControllerTest {
    private final IssueReportEmailService service = mock(IssueReportEmailService.class);
    private final SecurityUtil security = mock(SecurityUtil.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        when(security.getCurrentUsername()).thenReturn("driver");
        mvc = MockMvcBuilders.standaloneSetup(
                        new IssueReportController(service, new DiagnosticLogBuffer(), security))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private String report() throws Exception {
        return reportWithLog("2026-12-04T15:00:00.000Z LOG " + "x".repeat(1800));
    }

    private String reportWithLog(String log) throws Exception {
        return objectMapper.writeValueAsString(new IssueReportSubmission(
                "Issue", "web", "/trips", "browser", List.of("request-12345678"),
                List.of(log), "image"));
    }

    @Test
    void acceptsExistingClientsDiagnosticLinesWithTimestampPrefix() throws Exception {
        when(service.send(any(), eq("driver"))).thenReturn("TKT-12345678");
        mvc.perform(post("/api/issue-reports").contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON).content(report()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketNumber").value("TKT-12345678"));
    }

    @Test
    void enforcesClientLogLengthLimit() throws Exception {
        when(service.send(any(), eq("driver"))).thenReturn("TKT-12345678");
        mvc.perform(post("/api/issue-reports").contentType(MediaType.APPLICATION_JSON)
                        .content(reportWithLog("x".repeat(1840))))
                .andExpect(status().isOk());
        mvc.perform(post("/api/issue-reports").contentType(MediaType.APPLICATION_JSON)
                        .content(reportWithLog("x".repeat(1841))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reportsDisabledEmailWithItsActualStatusAndMessage() throws Exception {
        when(service.send(any(), eq("driver"))).thenThrow(new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "Issue reporting email is not configured. Contact IT directly."));
        mvc.perform(post("/api/issue-reports").contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON).content(report()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("Issue reporting email is not configured. Contact IT directly."));
    }
}

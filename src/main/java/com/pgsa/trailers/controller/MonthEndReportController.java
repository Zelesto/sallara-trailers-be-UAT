package com.pgsa.trailers.controller;

import com.pgsa.trailers.dto.MonthEndReportData;
import com.pgsa.trailers.dto.MonthEndReportFilter;
import com.pgsa.trailers.service.MonthEndReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports/month-end")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'MANAGER', 'FINANCE', 'INVENTORY', 'DISPATCHER', 'DRIVER')")
public class MonthEndReportController {

    private final MonthEndReportService monthEndReportService;

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MonthEndReportData> getReport(
            @ModelAttribute MonthEndReportFilter filter,
            Authentication authentication
    ) {
        return ResponseEntity.ok(monthEndReportService.buildReport(filter, authentication));
    }

    @GetMapping(value = "/preview", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> getPreview(
            @ModelAttribute MonthEndReportFilter filter,
            Authentication authentication
    ) {
        MonthEndReportData report = monthEndReportService.buildReport(filter, authentication);
        return ResponseEntity.ok(monthEndReportService.buildHtml(report));
    }

    @GetMapping(value = "/excel", produces = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    public ResponseEntity<byte[]> downloadExcel(
            @ModelAttribute MonthEndReportFilter filter,
            Authentication authentication
    ) {
        MonthEndReportData report = monthEndReportService.buildReport(filter, authentication);
        String fileName = "month-end-" + filter.getStartDate() + "-to-" + filter.getEndDate() + ".xlsx";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName).build().toString())
                .body(monthEndReportService.buildExcel(report));
    }
}

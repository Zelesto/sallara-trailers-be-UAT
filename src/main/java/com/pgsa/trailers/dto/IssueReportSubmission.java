package com.pgsa.trailers.dto;

import java.util.List;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record IssueReportSubmission(
        @NotBlank
        @Size(max = 4000)
        String description,
        @Size(max = 200)
        String source,
        @Size(max = 200)
        String page,
        @Size(max = 200)
        String userAgent,
        @Size(max = 50)
        List<@Size(max = 80) String> requestIds,
        @Size(max = 250)
        List<@Size(max = 1840) String> clientLogs,
        @Size(max = 7_000_000)
        String screenshotBase64
) {
}

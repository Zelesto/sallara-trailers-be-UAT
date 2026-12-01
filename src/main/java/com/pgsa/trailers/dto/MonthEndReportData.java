package com.pgsa.trailers.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record MonthEndReportData(
        LocalDate startDate,
        LocalDate endDate,
        List<Section> sections,
        List<String> warnings,
        String logoDataUri
) {
    public record Section(
            String id,
            String title,
            Map<String, Object> metrics,
            List<Sheet> sheets
    ) {}

    public record Sheet(
            String name,
            List<Column> columns,
            List<Map<String, Object>> rows
    ) {}

    public record Column(
            String label,
            String key,
            boolean numeric
    ) {}
}

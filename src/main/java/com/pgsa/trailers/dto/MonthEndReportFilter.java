package com.pgsa.trailers.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

@Getter
@Setter
public class MonthEndReportFilter {

    private LocalDate startDate;
    private LocalDate endDate;
    private String section = "all";

    private Long locationId;
    private Long driverId;
    private Long vehicleId;
    private Long tripId;
    private Long customerId;

    private String category;
    private String status;
    private String approvalStatus;
    private String search;
    private String fuelType;
    private String activityType;
    private Boolean finalized;
}

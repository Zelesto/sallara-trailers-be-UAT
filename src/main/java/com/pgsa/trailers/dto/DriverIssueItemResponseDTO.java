package com.pgsa.trailers.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DriverIssueItemResponseDTO {
    private Long id;
    private Long itemId;
    private Long locationId;
    private String itemName;
    private String itemCategory;
    private BigDecimal quantityIssued;
    private BigDecimal quantityReturned;
    private BigDecimal quantityOutstanding;
    private String conditionIssued;
    private String conditionReturned;
    private String notes;
}

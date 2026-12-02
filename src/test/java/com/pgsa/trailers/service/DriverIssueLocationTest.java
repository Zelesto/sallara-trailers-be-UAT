package com.pgsa.trailers.service;

import com.pgsa.trailers.dto.DriverIssueItemRequestDTO;
import com.pgsa.trailers.dto.DriverIssueRequestDTO;
import com.pgsa.trailers.entity.inventory.DriverIssue;
import com.pgsa.trailers.entity.inventory.DriverIssueItem;
import com.pgsa.trailers.entity.inventory.InventoryItem;
import com.pgsa.trailers.repository.DriverIssueItemRepository;
import com.pgsa.trailers.repository.DriverIssueRepository;
import com.pgsa.trailers.repository.InventoryItemRepository;
import com.pgsa.trailers.repository.StockMovementRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DriverIssueLocationTest {

    @Test
    void issuesFromTheSelectedLocationAndReturnsThatLocationInTheResponse() {
        DriverIssueRepository issueRepository = mock(DriverIssueRepository.class);
        DriverIssueItemRepository issueItemRepository = mock(DriverIssueItemRepository.class);
        InventoryItemRepository inventoryItemRepository = mock(InventoryItemRepository.class);
        StockMovementRepository stockMovementRepository = mock(StockMovementRepository.class);
        InventoryLocationStockService locationStockService = mock(InventoryLocationStockService.class);
        InventoryItem inventoryItem = new InventoryItem();
        inventoryItem.setId(1L);
        inventoryItem.setName("Safety vest");
        inventoryItem.setCategory("Safety");
        inventoryItem.setQuantity(10);
        inventoryItem.setLocationId(10L);
        inventoryItem.setIsDriverIssuable(true);

        List<DriverIssueItem> savedItems = new ArrayList<>();
        when(inventoryItemRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(inventoryItem));
        when(inventoryItemRepository.findById(1L)).thenReturn(Optional.of(inventoryItem));
        when(locationStockService.getBalance(1L, 20L)).thenReturn(6);
        when(issueRepository.save(any(DriverIssue.class))).thenAnswer(invocation -> {
            DriverIssue issue = invocation.getArgument(0);
            issue.setId(55L);
            return issue;
        });
        when(issueItemRepository.save(any(DriverIssueItem.class))).thenAnswer(invocation -> {
            DriverIssueItem issueItem = invocation.getArgument(0);
            issueItem.setId(77L);
            savedItems.add(issueItem);
            return issueItem;
        });
        when(issueItemRepository.findByIssueId(55L)).thenReturn(savedItems);

        DriverIssueService service = new DriverIssueService(
                issueRepository, issueItemRepository, inventoryItemRepository,
                stockMovementRepository, locationStockService);
        DriverIssueItemRequestDTO item = DriverIssueItemRequestDTO.builder()
                .itemId(1L)
                .locationId(20L)
                .quantity(BigDecimal.valueOf(3))
                .condition("NEW")
                .build();
        DriverIssueRequestDTO request = new DriverIssueRequestDTO();
        request.setDriverId(9L);
        request.setItems(List.of(item));

        var response = service.issueItemsToDriver(request, 5L);

        verify(locationStockService).adjust(1L, 20L, -3);
        assertEquals(7, inventoryItem.getQuantity());
        assertEquals(20L, response.getItems().get(0).getLocationId());
    }
}

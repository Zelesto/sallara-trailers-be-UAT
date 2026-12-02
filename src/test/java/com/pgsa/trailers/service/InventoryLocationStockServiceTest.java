package com.pgsa.trailers.service;

import com.pgsa.trailers.entity.inventory.InventoryItem;
import com.pgsa.trailers.entity.inventory.InventoryLocationStock;
import com.pgsa.trailers.repository.InventoryItemRepository;
import com.pgsa.trailers.repository.InventoryLocationRepository;
import com.pgsa.trailers.repository.InventoryLocationStockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryLocationStockServiceTest {

    private final InventoryLocationStockRepository stockRepository = mock(InventoryLocationStockRepository.class);
    private final InventoryItemRepository itemRepository = mock(InventoryItemRepository.class);
    private final InventoryLocationRepository locationRepository = mock(InventoryLocationRepository.class);
    private InventoryLocationStockService service;

    @BeforeEach
    void setUp() {
        service = new InventoryLocationStockService(stockRepository, itemRepository, locationRepository);
        when(itemRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(new InventoryItem()));
        when(locationRepository.existsById(10L)).thenReturn(true);
        when(locationRepository.existsById(20L)).thenReturn(true);
    }

    @Test
    void transferMovesQuantityBetweenLocationsWithoutChangingItemQuantity() {
        InventoryLocationStock source = stock(10L, 8);
        InventoryLocationStock destination = stock(20L, 3);
        when(stockRepository.findForUpdate(1L, 10L)).thenReturn(Optional.of(source));
        when(stockRepository.findForUpdate(1L, 20L)).thenReturn(Optional.of(destination));

        service.transfer(1L, 10L, 20L, 5);

        assertEquals(3, source.getQuantity());
        assertEquals(8, destination.getQuantity());
        verify(stockRepository).save(source);
        verify(stockRepository).save(destination);
    }

    @Test
    void transferRejectsInsufficientSourceStockWithoutSavingBalances() {
        InventoryLocationStock source = stock(10L, 2);
        InventoryLocationStock destination = stock(20L, 3);
        when(stockRepository.findForUpdate(1L, 10L)).thenReturn(Optional.of(source));
        when(stockRepository.findForUpdate(1L, 20L)).thenReturn(Optional.of(destination));

        assertThrows(IllegalStateException.class, () -> service.transfer(1L, 10L, 20L, 5));

        assertEquals(2, source.getQuantity());
        assertEquals(3, destination.getQuantity());
        verify(stockRepository, never()).save(any(InventoryLocationStock.class));
    }

    private static InventoryLocationStock stock(Long locationId, int quantity) {
        InventoryLocationStock stock = new InventoryLocationStock();
        stock.setItemId(1L);
        stock.setLocationId(locationId);
        stock.setQuantity(quantity);
        return stock;
    }
}

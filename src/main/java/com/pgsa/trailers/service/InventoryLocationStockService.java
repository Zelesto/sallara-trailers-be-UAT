package com.pgsa.trailers.service;

import com.pgsa.trailers.entity.inventory.InventoryLocationStock;
import com.pgsa.trailers.repository.InventoryItemRepository;
import com.pgsa.trailers.repository.InventoryLocationRepository;
import com.pgsa.trailers.repository.InventoryLocationStockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class InventoryLocationStockService {

    private final InventoryLocationStockRepository stockRepository;
    private final InventoryItemRepository itemRepository;
    private final InventoryLocationRepository locationRepository;

    @Transactional(readOnly = true)
    public int getBalance(Long itemId, Long locationId) {
        if (locationId == null) {
            return 0;
        }
        return stockRepository.findByItemIdAndLocationId(itemId, locationId)
                .map(stock -> stock.getQuantity() == null ? 0 : stock.getQuantity())
                .orElse(0);
    }

    @Transactional(readOnly = true)
    public void validateLocation(Long locationId) {
        ensureLocationExists(locationId);
    }

    @Transactional(readOnly = true)
    public List<InventoryLocationStock> getBalances(Long itemId) {
        return stockRepository.findByItemId(itemId);
    }

    public void initialize(Long itemId, Long locationId, int quantity) {
        if (locationId == null) {
            return;
        }
        itemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new IllegalArgumentException("Inventory item not found"));
        ensureLocationExists(locationId);
        InventoryLocationStock stock = lockOrCreate(itemId, locationId);
        stock.setQuantity(quantity);
        stockRepository.save(stock);
    }

    public void adjust(Long itemId, Long locationId, int quantityDelta) {
        if (locationId == null || quantityDelta == 0) {
            return;
        }
        itemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new IllegalArgumentException("Inventory item not found"));
        ensureLocationExists(locationId);
        InventoryLocationStock stock = lockOrCreate(itemId, locationId);
        int current = stock.getQuantity() == null ? 0 : stock.getQuantity();
        int updated = current + quantityDelta;
        if (updated < 0) {
            throw new IllegalStateException("Insufficient stock at the selected location");
        }
        stock.setQuantity(updated);
        stockRepository.save(stock);
    }

    public void transfer(Long itemId, Long sourceLocationId, Long destinationLocationId, int quantity) {
        if (itemId == null || sourceLocationId == null || destinationLocationId == null) {
            throw new IllegalArgumentException("Item, source location, and destination location are required");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("Transfer quantity must be greater than zero");
        }
        if (sourceLocationId.equals(destinationLocationId)) {
            throw new IllegalArgumentException("Source and destination locations must be different");
        }

        itemRepository.findByIdForUpdate(itemId)
                .orElseThrow(() -> new IllegalArgumentException("Inventory item not found"));
        ensureLocationExists(sourceLocationId);
        ensureLocationExists(destinationLocationId);
        InventoryLocationStock source = lockOrCreate(itemId, sourceLocationId);
        InventoryLocationStock destination = lockOrCreate(itemId, destinationLocationId);
        int available = source.getQuantity() == null ? 0 : source.getQuantity();
        if (available < quantity) {
            throw new IllegalStateException(
                    "Insufficient stock at the source location. Available: " + available + ", requested: " + quantity);
        }
        source.setQuantity(available - quantity);
        destination.setQuantity((destination.getQuantity() == null ? 0 : destination.getQuantity()) + quantity);
        stockRepository.save(source);
        stockRepository.save(destination);
    }

    private void ensureLocationExists(Long locationId) {
        if (!locationRepository.existsById(locationId)) {
            throw new IllegalArgumentException("Inventory location not found");
        }
    }

    private InventoryLocationStock lockOrCreate(Long itemId, Long locationId) {
        return stockRepository.findForUpdate(itemId, locationId).orElseGet(() -> {
            InventoryLocationStock stock = new InventoryLocationStock();
            stock.setItemId(itemId);
            stock.setLocationId(locationId);
            stock.setQuantity(0);
            return stock;
        });
    }
}

package com.pgsa.trailers.repository;

import com.pgsa.trailers.entity.inventory.InventoryLocationStock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface InventoryLocationStockRepository extends JpaRepository<InventoryLocationStock, Long> {

    Optional<InventoryLocationStock> findByItemIdAndLocationId(Long itemId, Long locationId);

    List<InventoryLocationStock> findByItemId(Long itemId);

    List<InventoryLocationStock> findByLocationId(Long locationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM InventoryLocationStock s WHERE s.itemId = :itemId AND s.locationId = :locationId")
    Optional<InventoryLocationStock> findForUpdate(
            @Param("itemId") Long itemId,
            @Param("locationId") Long locationId);
}

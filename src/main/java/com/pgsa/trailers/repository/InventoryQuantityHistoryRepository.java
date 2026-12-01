package com.pgsa.trailers.repository;

import com.pgsa.trailers.entity.inventory.InventoryQuantityHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface InventoryQuantityHistoryRepository extends JpaRepository<InventoryQuantityHistory, Long> {

    @Query(value = """
            SELECT DISTINCT ON (item_id) *
            FROM inventory_quantity_history
            WHERE changed_at <= :asOf
            ORDER BY item_id, changed_at DESC, id DESC
            """, nativeQuery = true)
    List<InventoryQuantityHistory> findLatestSnapshotPerItem(@Param("asOf") LocalDateTime asOf);
}

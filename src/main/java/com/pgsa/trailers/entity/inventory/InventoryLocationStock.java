package com.pgsa.trailers.entity.inventory;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "inventory_location_stock",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_inventory_location_stock_item_location",
                columnNames = {"item_id", "location_id"}))
@Getter
@Setter
@NoArgsConstructor
public class InventoryLocationStock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "location_id", nullable = false)
    private Long locationId;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;
}

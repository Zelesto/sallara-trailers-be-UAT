package com.pgsa.trailers.entity.attendance;

import com.pgsa.trailers.entity.assets.Driver;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "driver_mobile_action_receipts",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_driver_mobile_action",
                columnNames = {"driver_id", "client_action_id"}))
@Getter
@Setter
@NoArgsConstructor
public class DriverMobileActionReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "driver_id", nullable = false)
    private Driver driver;

    @Column(name = "client_action_id", nullable = false, length = 36)
    private String clientActionId;

    @Column(name = "action_type", nullable = false, length = 64)
    private String actionType;

    @Column(name = "response_json", nullable = false, columnDefinition = "TEXT")
    private String responseJson;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}

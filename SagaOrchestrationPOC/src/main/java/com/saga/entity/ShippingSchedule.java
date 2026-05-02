package com.saga.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.Instant;

@Entity
@Table(name = "shipping_schedules")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ShippingSchedule {

    @Id
    @Column(name = "shipping_id", nullable = false, length = 36)
    private String shippingId;

    @Column(name = "saga_id", nullable = false, length = 36)
    private String sagaId;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Column(name = "product_sku", nullable = false)
    private String productSku;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "shipping_region", nullable = false)
    private String shippingRegion;

    @Column(name = "shipping_address")
    private String shippingAddress;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "estimated_delivery")
    private String estimatedDelivery;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "compensated_at")
    private Instant compensatedAt;
}

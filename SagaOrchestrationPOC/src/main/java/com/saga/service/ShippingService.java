package com.saga.service;

import com.saga.entity.ShippingSchedule;
import com.saga.repository.ShippingScheduleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ShippingService {

    private final ShippingScheduleRepository shippingRepository;

    /**
     * Schedule shipping for the order.
     * Fails if shippingRegion starts with "BLOCKED-" (simulates unavailable region).
     */
    @Transactional
    public ShippingSchedule scheduleShipping(String sagaId, String customerId, String productSku,
                                              Integer quantity, String shippingRegion, String shippingAddress) {
        log.info("[SHIPPING] Scheduling shipment sagaId={} region={} sku={}", sagaId, shippingRegion, productSku);

        if (shippingRegion != null && shippingRegion.toUpperCase().startsWith("BLOCKED-")) {
            log.warn("[SHIPPING] FAILED — blocked region={} sagaId={}", shippingRegion, sagaId);
            throw new ShippingException("Shipping failed: region '" + shippingRegion + "' is not serviceable");
        }

        String shippingId = UUID.randomUUID().toString();
        String estimatedDelivery = LocalDate.now().plusDays(5).toString();

        ShippingSchedule schedule = ShippingSchedule.builder()
                .shippingId(shippingId)
                .sagaId(sagaId)
                .customerId(customerId)
                .productSku(productSku)
                .quantity(quantity)
                .shippingRegion(shippingRegion)
                .shippingAddress(shippingAddress != null ? shippingAddress : "Default address, " + shippingRegion)
                .status("SCHEDULED")
                .estimatedDelivery(estimatedDelivery)
                .createdAt(Instant.now())
                .build();

        shippingRepository.save(schedule);
        log.info("[SHIPPING] SUCCESS shippingId={} sagaId={} estimatedDelivery={}", shippingId, sagaId, estimatedDelivery);
        return schedule;
    }

    /**
     * Compensating transaction — cancel the shipping.
     */
    @Transactional
    public void cancelShipping(String sagaId) {
        shippingRepository.findBySagaId(sagaId).ifPresent(schedule -> {
            schedule.setStatus("CANCELLED");
            schedule.setCompensatedAt(Instant.now());
            shippingRepository.save(schedule);
            log.info("[SHIPPING] COMPENSATED (cancelled) shippingId={} sagaId={}", schedule.getShippingId(), sagaId);
        });
    }

    public static class ShippingException extends RuntimeException {
        public ShippingException(String message) {
            super(message);
        }
    }
}

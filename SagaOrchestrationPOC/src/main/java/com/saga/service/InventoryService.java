package com.saga.service;

import com.saga.entity.InventoryReservation;
import com.saga.repository.InventoryReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class InventoryService {

    private final InventoryReservationRepository inventoryRepository;

    /**
     * Reserve inventory for the given SKU and quantity.
     * Fails if productSku starts with "OUT-" (simulates out-of-stock).
     */
    @Transactional
    public InventoryReservation reserveInventory(String sagaId, String productSku, Integer quantity) {
        log.info("[INVENTORY] Reserving inventory sagaId={} sku={} qty={}", sagaId, productSku, quantity);

        if (productSku != null && productSku.toUpperCase().startsWith("OUT-")) {
            log.warn("[INVENTORY] FAILED — out of stock sku={} sagaId={}", productSku, sagaId);
            throw new InventoryException("Inventory reservation failed: product '" + productSku + "' is out of stock");
        }

        if (quantity == null || quantity <= 0) {
            log.warn("[INVENTORY] FAILED — invalid quantity={} sagaId={}", quantity, sagaId);
            throw new InventoryException("Inventory reservation failed: invalid quantity " + quantity);
        }

        // Simulate insufficient stock for quantity > 100
        if (quantity > 100) {
            log.warn("[INVENTORY] FAILED — requested qty={} exceeds stock sagaId={}", quantity, sagaId);
            throw new InventoryException("Inventory reservation failed: requested quantity " + quantity + " exceeds available stock (max 100)");
        }

        String reservationId = UUID.randomUUID().toString();
        InventoryReservation reservation = InventoryReservation.builder()
                .reservationId(reservationId)
                .sagaId(sagaId)
                .productSku(productSku)
                .quantity(quantity)
                .status("RESERVED")
                .createdAt(Instant.now())
                .build();

        inventoryRepository.save(reservation);
        log.info("[INVENTORY] SUCCESS reservationId={} sagaId={} sku={} qty={}", reservationId, sagaId, productSku, quantity);
        return reservation;
    }

    /**
     * Compensating transaction — release the reserved inventory.
     */
    @Transactional
    public void releaseInventory(String sagaId) {
        inventoryRepository.findBySagaId(sagaId).ifPresent(reservation -> {
            reservation.setStatus("RELEASED");
            reservation.setCompensatedAt(Instant.now());
            inventoryRepository.save(reservation);
            log.info("[INVENTORY] COMPENSATED (released) reservationId={} sagaId={} sku={} qty={}",
                    reservation.getReservationId(), sagaId, reservation.getProductSku(), reservation.getQuantity());
        });
    }

    public static class InventoryException extends RuntimeException {
        public InventoryException(String message) {
            super(message);
        }
    }
}

package com.saga.orchestrator;

import com.saga.dto.OrderRequest;
import com.saga.dto.SagaResponse;
import com.saga.entity.SagaInstance;
import com.saga.entity.SagaStep;
import com.saga.model.SagaStatus;
import com.saga.model.StepStatus;
import com.saga.repository.SagaInstanceRepository;
import com.saga.service.InventoryService;
import com.saga.service.PaymentService;
import com.saga.service.ShippingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Saga Orchestrator — controls the forward execution and compensating transactions
 * for the Order Processing saga.
 *
 * Flow:
 *   START
 *     → Step 1: Payment (processPayment)
 *         ✔ success → Step 2
 *         ✘ fail    → SAGA_FAILED (no compensation needed — nothing succeeded)
 *     → Step 2: Inventory (reserveInventory)
 *         ✔ success → Step 3
 *         ✘ fail    → COMPENSATE: refundPayment → SAGA_COMPENSATED
 *     → Step 3: Shipping (scheduleShipping)
 *         ✔ success → SAGA_COMPLETED
 *         ✘ fail    → COMPENSATE: releaseInventory + refundPayment → SAGA_COMPENSATED
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SagaOrchestrator {

    private final SagaInstanceRepository sagaRepository;
    private final PaymentService paymentService;
    private final InventoryService inventoryService;
    private final ShippingService shippingService;

    public SagaResponse execute(OrderRequest request) {
        String sagaId = UUID.randomUUID().toString();
        String orderId = "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        log.info("[ORCHESTRATOR] ▶ Starting saga sagaId={} orderId={} customer={}", sagaId, orderId, request.getCustomerId());

        SagaInstance saga = SagaInstance.builder()
                .sagaId(sagaId)
                .orderId(orderId)
                .customerId(request.getCustomerId())
                .productSku(request.getProductSku())
                .quantity(request.getQuantity())
                .amount(request.getAmount())
                .shippingRegion(request.getShippingRegion())
                .shippingAddress(request.getShippingAddress())
                .status(SagaStatus.STARTED)
                .startedAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        sagaRepository.save(saga);

        // ─── Step 1: Payment ────────────────────────────────────────────────
        saga.setStatus(SagaStatus.PAYMENT_PROCESSING);
        saga.setUpdatedAt(Instant.now());
        sagaRepository.save(saga);

        String paymentTransactionId = null;
        try {
            var txn = paymentService.processPayment(sagaId, request.getCustomerId(), request.getAmount());
            paymentTransactionId = txn.getTransactionId();
            addStep(saga, "PAYMENT", StepStatus.COMPLETED,
                    "Payment of " + request.getAmount() + " charged successfully", paymentTransactionId);
            saga.setStatus(SagaStatus.PAYMENT_COMPLETED);
            saga.setUpdatedAt(Instant.now());
            sagaRepository.save(saga);
            log.info("[ORCHESTRATOR] Step 1 PAYMENT ✔ sagaId={}", sagaId);

        } catch (PaymentService.PaymentException e) {
            addStep(saga, "PAYMENT", StepStatus.FAILED, e.getMessage(), null);
            saga.setStatus(SagaStatus.PAYMENT_FAILED);
            saga.setFailureReason(e.getMessage());
            saga.setCompletedAt(Instant.now());
            saga.setUpdatedAt(Instant.now());
            sagaRepository.save(saga);
            log.warn("[ORCHESTRATOR] Step 1 PAYMENT ✘ sagaId={} reason={}", sagaId, e.getMessage());
            return buildResponse(saga, "Saga failed at PAYMENT step: " + e.getMessage());
        }

        // ─── Step 2: Inventory ───────────────────────────────────────────────
        saga.setStatus(SagaStatus.INVENTORY_RESERVING);
        saga.setUpdatedAt(Instant.now());
        sagaRepository.save(saga);

        String reservationId = null;
        try {
            var reservation = inventoryService.reserveInventory(sagaId, request.getProductSku(), request.getQuantity());
            reservationId = reservation.getReservationId();
            addStep(saga, "INVENTORY", StepStatus.COMPLETED,
                    "Reserved " + request.getQuantity() + " units of " + request.getProductSku(), reservationId);
            saga.setStatus(SagaStatus.INVENTORY_RESERVED);
            saga.setUpdatedAt(Instant.now());
            sagaRepository.save(saga);
            log.info("[ORCHESTRATOR] Step 2 INVENTORY ✔ sagaId={}", sagaId);

        } catch (InventoryService.InventoryException e) {
            addStep(saga, "INVENTORY", StepStatus.FAILED, e.getMessage(), null);
            saga.setStatus(SagaStatus.INVENTORY_FAILED);
            saga.setFailureReason(e.getMessage());
            saga.setUpdatedAt(Instant.now());
            sagaRepository.save(saga);
            log.warn("[ORCHESTRATOR] Step 2 INVENTORY ✘ sagaId={} — starting compensation", sagaId);

            // Compensate: refund payment
            compensatePayment(saga, paymentTransactionId);
            saga.setStatus(SagaStatus.COMPENSATED);
            saga.setCompletedAt(Instant.now());
            saga.setUpdatedAt(Instant.now());
            sagaRepository.save(saga);
            return buildResponse(saga, "Saga failed at INVENTORY step and compensation completed: " + e.getMessage());
        }

        // ─── Step 3: Shipping ────────────────────────────────────────────────
        saga.setStatus(SagaStatus.SHIPPING_SCHEDULING);
        saga.setUpdatedAt(Instant.now());
        sagaRepository.save(saga);

        try {
            var schedule = shippingService.scheduleShipping(
                    sagaId, request.getCustomerId(), request.getProductSku(),
                    request.getQuantity(), request.getShippingRegion(), request.getShippingAddress());

            addStep(saga, "SHIPPING", StepStatus.COMPLETED,
                    "Shipment scheduled to " + request.getShippingRegion() + ", ETA: " + schedule.getEstimatedDelivery(),
                    schedule.getShippingId());
            saga.setStatus(SagaStatus.COMPLETED);
            saga.setCompletedAt(Instant.now());
            saga.setUpdatedAt(Instant.now());
            sagaRepository.save(saga);
            log.info("[ORCHESTRATOR] Step 3 SHIPPING ✔ sagaId={} — SAGA COMPLETED", sagaId);
            return buildResponse(saga, "Order placed successfully. All saga steps completed.");

        } catch (ShippingService.ShippingException e) {
            addStep(saga, "SHIPPING", StepStatus.FAILED, e.getMessage(), null);
            saga.setStatus(SagaStatus.SHIPPING_FAILED);
            saga.setFailureReason(e.getMessage());
            saga.setUpdatedAt(Instant.now());
            sagaRepository.save(saga);
            log.warn("[ORCHESTRATOR] Step 3 SHIPPING ✘ sagaId={} — starting compensation", sagaId);

            // Compensate: release inventory + refund payment
            compensateInventory(saga, reservationId);
            compensatePayment(saga, paymentTransactionId);
            saga.setStatus(SagaStatus.COMPENSATED);
            saga.setCompletedAt(Instant.now());
            saga.setUpdatedAt(Instant.now());
            sagaRepository.save(saga);
            return buildResponse(saga, "Saga failed at SHIPPING step and compensation completed: " + e.getMessage());
        }
    }

    private void compensatePayment(SagaInstance saga, String transactionId) {
        try {
            paymentService.refundPayment(saga.getSagaId());
            addStep(saga, "PAYMENT_COMPENSATION", StepStatus.COMPENSATED,
                    "Payment refunded successfully", transactionId);
            log.info("[ORCHESTRATOR] COMPENSATION: payment refunded sagaId={}", saga.getSagaId());
        } catch (Exception ex) {
            addStep(saga, "PAYMENT_COMPENSATION", StepStatus.FAILED,
                    "Payment compensation failed: " + ex.getMessage(), transactionId);
            log.error("[ORCHESTRATOR] COMPENSATION FAILED: payment refund sagaId={}", saga.getSagaId(), ex);
        }
        sagaRepository.save(saga);
    }

    private void compensateInventory(SagaInstance saga, String reservationId) {
        try {
            inventoryService.releaseInventory(saga.getSagaId());
            addStep(saga, "INVENTORY_COMPENSATION", StepStatus.COMPENSATED,
                    "Inventory reservation released", reservationId);
            log.info("[ORCHESTRATOR] COMPENSATION: inventory released sagaId={}", saga.getSagaId());
        } catch (Exception ex) {
            addStep(saga, "INVENTORY_COMPENSATION", StepStatus.FAILED,
                    "Inventory compensation failed: " + ex.getMessage(), reservationId);
            log.error("[ORCHESTRATOR] COMPENSATION FAILED: inventory release sagaId={}", saga.getSagaId(), ex);
        }
        sagaRepository.save(saga);
    }

    private void addStep(SagaInstance saga, String stepName, StepStatus status, String message, String transactionId) {
        SagaStep step = SagaStep.builder()
                .sagaInstance(saga)
                .stepName(stepName)
                .status(status)
                .stepMessage(message)
                .transactionId(transactionId)
                .executedAt(Instant.now())
                .build();
        saga.getSteps().add(step);
    }

    public SagaResponse getStatus(String sagaId) {
        return sagaRepository.findById(sagaId)
                .map(saga -> buildResponse(saga, describeStatus(saga.getStatus())))
                .orElseThrow(() -> new IllegalArgumentException("Saga not found: " + sagaId));
    }

    public List<SagaResponse> getAllSagas() {
        return sagaRepository.findAllByOrderByStartedAtDesc().stream()
                .map(saga -> buildResponse(saga, describeStatus(saga.getStatus())))
                .collect(Collectors.toList());
    }

    private SagaResponse buildResponse(SagaInstance saga, String message) {
        List<SagaResponse.StepResult> stepResults = saga.getSteps().stream()
                .map(step -> SagaResponse.StepResult.builder()
                        .stepName(step.getStepName())
                        .status(step.getStatus())
                        .message(step.getStepMessage())
                        .transactionId(step.getTransactionId())
                        .executedAt(step.getExecutedAt())
                        .build())
                .collect(Collectors.toList());

        return SagaResponse.builder()
                .sagaId(saga.getSagaId())
                .orderId(saga.getOrderId())
                .status(saga.getStatus())
                .message(message)
                .steps(stepResults)
                .startedAt(saga.getStartedAt())
                .completedAt(saga.getCompletedAt())
                .amount(saga.getAmount())
                .customerId(saga.getCustomerId())
                .productSku(saga.getProductSku())
                .quantity(saga.getQuantity())
                .shippingRegion(saga.getShippingRegion())
                .build();
    }

    private String describeStatus(SagaStatus status) {
        return switch (status) {
            case COMPLETED   -> "Order placed successfully. All steps completed.";
            case COMPENSATED -> "Saga was rolled back. Compensating transactions applied.";
            case PAYMENT_FAILED    -> "Saga failed at payment step.";
            case INVENTORY_FAILED  -> "Saga failed at inventory step. Payment refunded.";
            case SHIPPING_FAILED   -> "Saga failed at shipping step. Payment refunded and inventory released.";
            default -> status.name();
        };
    }
}

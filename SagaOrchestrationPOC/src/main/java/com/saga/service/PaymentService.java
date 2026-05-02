package com.saga.service;

import com.saga.entity.PaymentTransaction;
import com.saga.repository.PaymentTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentService {

    private final PaymentTransactionRepository paymentRepository;

    /**
     * Process a payment for the given saga.
     * Fails if amount <= 0 (simulates insufficient balance).
     */
    @Transactional
    public PaymentTransaction processPayment(String sagaId, String customerId, BigDecimal amount) {
        log.info("[PAYMENT] Processing payment sagaId={} customerId={} amount={}", sagaId, customerId, amount);

        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            log.warn("[PAYMENT] FAILED — invalid amount={} sagaId={}", amount, sagaId);
            throw new PaymentException("Payment failed: invalid or zero amount for customer " + customerId);
        }

        // Simulate insufficient balance for amounts > 10000
        if (amount.compareTo(new BigDecimal("10000")) > 0) {
            log.warn("[PAYMENT] FAILED — insufficient balance amount={} sagaId={}", amount, sagaId);
            throw new PaymentException("Payment failed: insufficient balance. Amount " + amount + " exceeds limit of 10000.00");
        }

        String transactionId = UUID.randomUUID().toString();
        PaymentTransaction txn = PaymentTransaction.builder()
                .transactionId(transactionId)
                .sagaId(sagaId)
                .customerId(customerId)
                .amount(amount)
                .status("CHARGED")
                .createdAt(Instant.now())
                .build();

        paymentRepository.save(txn);
        log.info("[PAYMENT] SUCCESS transactionId={} sagaId={} amount={}", transactionId, sagaId, amount);
        return txn;
    }

    /**
     * Compensating transaction — refund the payment.
     */
    @Transactional
    public void refundPayment(String sagaId) {
        paymentRepository.findBySagaId(sagaId).ifPresent(txn -> {
            txn.setStatus("REFUNDED");
            txn.setCompensatedAt(Instant.now());
            paymentRepository.save(txn);
            log.info("[PAYMENT] COMPENSATED (refund) transactionId={} sagaId={} amount={}",
                    txn.getTransactionId(), sagaId, txn.getAmount());
        });
    }

    public static class PaymentException extends RuntimeException {
        public PaymentException(String message) {
            super(message);
        }
    }
}

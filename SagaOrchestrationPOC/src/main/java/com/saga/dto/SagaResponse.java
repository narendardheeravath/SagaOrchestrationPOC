package com.saga.dto;

import com.saga.model.SagaStatus;
import com.saga.model.StepStatus;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Data
@Builder
public class SagaResponse {
    private String sagaId;
    private String orderId;
    private SagaStatus status;
    private String message;
    private List<StepResult> steps;
    private Instant startedAt;
    private Instant completedAt;
    private BigDecimal amount;
    private String customerId;
    private String productSku;
    private Integer quantity;
    private String shippingRegion;

    @Data
    @Builder
    public static class StepResult {
        private String stepName;
        private StepStatus status;
        private String message;
        private String transactionId;
        private Instant executedAt;
    }
}

package com.saga.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI sagaOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Saga Orchestration POC")
                        .version("1.0.0")
                        .description("""
                                ## Saga Orchestration Pattern
                                
                                Demonstrates the **Saga Orchestration Pattern** for distributed transaction management across three microservices:
                                
                                | Service | Responsibility | Compensation |
                                |---|---|---|
                                | **Payment** | Charge customer | Refund |
                                | **Inventory** | Reserve stock | Release reservation |
                                | **Shipping** | Schedule delivery | Cancel shipment |
                                
                                ### Orchestration Flow
                                ```
                                Client → SagaOrchestrator
                                              │
                                              ▼
                                        [1] PaymentService.processPayment()
                                              │ ✔ success
                                              ▼
                                        [2] InventoryService.reserveInventory()
                                              │ ✔ success
                                              ▼
                                        [3] ShippingService.scheduleShipping()
                                              │ ✔ success
                                              ▼
                                          COMPLETED
                                ```
                                
                                ### Compensation Flow (on failure)
                                ```
                                Shipping fails → cancel shipping
                                              → release inventory
                                              → refund payment
                                              → COMPENSATED
                                
                                Inventory fails → release inventory
                                              → refund payment
                                              → COMPENSATED
                                
                                Payment fails → FAILED (nothing to compensate)
                                ```
                                
                                ### Test Scenarios
                                | Scenario | Trigger | Expected Outcome |
                                |---|---|---|
                                | 1 — Happy Path | Normal order, amount ≤ 10000, valid SKU, valid region | `COMPLETED` — all 3 steps succeed |
                                | 2 — Payment Failure | `amount > 10000` | `PAYMENT_FAILED` — no compensation |
                                | 3 — Inventory Failure | `productSku` starts with `OUT-` | `COMPENSATED` — payment refunded |
                                | 4 — Shipping Failure | `shippingRegion` starts with `BLOCKED-` | `COMPENSATED` — inventory + payment rolled back |
                                | 5 — Inventory Qty Exceeded | `quantity > 100` | `COMPENSATED` — payment refunded |
                                """)
                        .contact(new Contact().name("Saga POC").email("dev@saga.poc")));
    }
}

package com.saga.controller;

import com.saga.dto.OrderRequest;
import com.saga.dto.SagaResponse;
import com.saga.orchestrator.SagaOrchestrator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/saga")
@RequiredArgsConstructor
@Tag(name = "Saga Orchestration", description = "Order processing via Saga Orchestration Pattern — Payment → Inventory → Shipping with automatic compensation on failure")
public class SagaController {

    private final SagaOrchestrator orchestrator;

    @PostMapping("/orders")
    @Operation(
        summary = "Place an order (execute saga)",
        description = """
            Executes the full Saga Orchestration flow:
            
            **Step 1 — Payment**: Charges the customer's payment method.
            - ✔ Proceeds if amount is valid and ≤ 10000
            - ✘ Fails if amount > 10000 (insufficient balance) — no compensation needed
            
            **Step 2 — Inventory**: Reserves stock for the product.
            - ✔ Proceeds if SKU does not start with `OUT-` and quantity ≤ 100
            - ✘ Fails if SKU starts with `OUT-` (out of stock) or quantity > 100
            - 🔄 Compensation: refunds payment
            
            **Step 3 — Shipping**: Schedules delivery.
            - ✔ Proceeds if shippingRegion does not start with `BLOCKED-`
            - ✘ Fails if shippingRegion starts with `BLOCKED-` (region not serviceable)
            - 🔄 Compensation: releases inventory reservation + refunds payment
            
            **Failure simulation rules:**
            | Condition | Step fails |
            |---|---|
            | `amount > 10000` | Payment |
            | `productSku` starts with `OUT-` | Inventory |
            | `quantity > 100` | Inventory |
            | `shippingRegion` starts with `BLOCKED-` | Shipping |
            """,
        requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(
                schema = @Schema(implementation = OrderRequest.class),
                examples = {
                    @ExampleObject(name = "Scenario 1 — Happy Path",
                        value = """
                            {
                              "customerId": "CUST-001",
                              "productSku": "SKU-LAPTOP-PRO",
                              "quantity": 2,
                              "amount": 2499.99,
                              "shippingRegion": "US-EAST",
                              "shippingAddress": "123 Main St, New York, NY 10001"
                            }
                            """),
                    @ExampleObject(name = "Scenario 2 — Payment Failure",
                        value = """
                            {
                              "customerId": "CUST-002",
                              "productSku": "SKU-LAPTOP-PRO",
                              "quantity": 1,
                              "amount": 15000.00,
                              "shippingRegion": "US-WEST",
                              "shippingAddress": "456 Oak Ave, Los Angeles, CA 90001"
                            }
                            """),
                    @ExampleObject(name = "Scenario 3 — Inventory Failure + Payment Compensation",
                        value = """
                            {
                              "customerId": "CUST-003",
                              "productSku": "OUT-SKU-WIDGET",
                              "quantity": 5,
                              "amount": 499.99,
                              "shippingRegion": "EU-WEST",
                              "shippingAddress": "789 Rue de Rivoli, Paris, France"
                            }
                            """),
                    @ExampleObject(name = "Scenario 4 — Shipping Failure + Full Compensation",
                        value = """
                            {
                              "customerId": "CUST-004",
                              "productSku": "SKU-PHONE-X",
                              "quantity": 1,
                              "amount": 999.00,
                              "shippingRegion": "BLOCKED-REGION-X",
                              "shippingAddress": "Restricted Zone, Area 51"
                            }
                            """),
                    @ExampleObject(name = "Scenario 5 — Inventory Quantity Exceeded",
                        value = """
                            {
                              "customerId": "CUST-005",
                              "productSku": "SKU-HEADPHONES",
                              "quantity": 150,
                              "amount": 1200.00,
                              "shippingRegion": "APAC",
                              "shippingAddress": "10 Orchard Rd, Singapore"
                            }
                            """)
                }
            )
        )
    )
    @ApiResponse(responseCode = "200", description = "Saga executed (check status field for result)")
    public ResponseEntity<SagaResponse> placeOrder(@Valid @RequestBody OrderRequest request) {
        SagaResponse response = orchestrator.execute(request);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/orders/{sagaId}")
    @Operation(
        summary = "Get saga status by ID",
        description = "Retrieve the full saga status and all step details for a given saga ID."
    )
    @ApiResponse(responseCode = "200", description = "Saga found")
    @ApiResponse(responseCode = "404", description = "Saga not found")
    public ResponseEntity<SagaResponse> getSagaStatus(
            @Parameter(description = "Saga UUID returned from the place order endpoint") @PathVariable String sagaId) {
        try {
            return ResponseEntity.ok(orchestrator.getStatus(sagaId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/orders")
    @Operation(
        summary = "List all sagas",
        description = "Returns all saga instances ordered by start time (most recent first)."
    )
    public ResponseEntity<List<SagaResponse>> getAllSagas() {
        return ResponseEntity.ok(orchestrator.getAllSagas());
    }

    @GetMapping("/health")
    @Operation(summary = "Health check", description = "Returns service health status and Swagger UI URL.")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
            "service", "SagaOrchestrationPOC",
            "status", "UP",
            "port", "8097",
            "swaggerUi", "http://localhost:8097/swagger-ui.html",
            "pgAdmin", "http://localhost:5050"
        ));
    }
}

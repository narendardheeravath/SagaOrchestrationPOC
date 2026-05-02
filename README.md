# SagaOrchestrationPOC

**Spring Boot 3.4.5 / Java 21 / PostgreSQL 16** — Demonstrates the **Saga Orchestration Pattern** for distributed transaction management across three services: **Payment**, **Inventory**, and **Shipping**.

| Service | Action | Compensation |
|---|---|---|
| **PaymentService** | Charge customer | Refund payment |
| **InventoryService** | Reserve stock | Release reservation |
| **ShippingService** | Schedule delivery | Cancel shipment |

---

## Table of Contents

- [Architecture](#architecture)
- [Saga Flow Diagram](#saga-flow-diagram)
- [Prerequisites](#prerequisites)
- [Step 1 — Start PostgreSQL (Docker Compose)](#step-1--start-postgresql-docker-compose)
- [Step 2 — Build & Run the App](#step-2--build--run-the-app)
- [Step 3 — Open Swagger UI](#step-3--open-swagger-ui)
- [API Endpoints](#api-endpoints)
- [Failure Simulation Rules](#failure-simulation-rules)
- [Test Scenarios — Request & Response](#test-scenarios--request--response)
  - [Scenario 1 — Happy Path (All Steps Succeed)](#scenario-1--happy-path-all-steps-succeed)
  - [Scenario 2 — Payment Failure (No Compensation)](#scenario-2--payment-failure-no-compensation)
  - [Scenario 3 — Inventory Failure + Payment Compensation](#scenario-3--inventory-failure--payment-compensation)
  - [Scenario 4 — Shipping Failure + Full Compensation](#scenario-4--shipping-failure--full-compensation)
  - [Scenario 5 — Inventory Quantity Exceeded](#scenario-5--inventory-quantity-exceeded)
- [pgAdmin Dashboard](#pgadmin-dashboard)
- [Database Schema](#database-schema)
- [Project Structure](#project-structure)
- [Troubleshooting](#troubleshooting)

---

## Architecture

```
┌────────────────────────────────────────────────────────────────────┐
│                     SagaOrchestrationPOC :8097                      │
│                                                                      │
│  REST Client → SagaController                                        │
│                     │                                                │
│                     ▼                                                │
│            SagaOrchestrator  ◄── controls all steps                 │
│             │        │        │                                      │
│             ▼        ▼        ▼                                      │
│    PaymentService  InventoryService  ShippingService                 │
│         │                │                │                          │
│         └────────────────┴────────────────┘                          │
│                          │                                           │
│                          ▼                                           │
│               PostgreSQL :5433 (sagadb)                              │
│               ┌─────────────────────┐                               │
│               │ saga_instances      │                                │
│               │ saga_steps          │                                │
│               │ payment_transactions│                                │
│               │ inventory_reservations│                              │
│               │ shipping_schedules  │                                │
│               └─────────────────────┘                               │
└────────────────────────────────────────────────────────────────────┘
```

---

## Saga Flow Diagram

### Forward Path (Happy Path)
```
Client
  │
  └─► SagaOrchestrator
            │
            │  [Step 1] PaymentService.processPayment()
            │       status: PAYMENT_PROCESSING → PAYMENT_COMPLETED
            │
            │  [Step 2] InventoryService.reserveInventory()
            │       status: INVENTORY_RESERVING → INVENTORY_RESERVED
            │
            │  [Step 3] ShippingService.scheduleShipping()
            │       status: SHIPPING_SCHEDULING → SHIPPING_SCHEDULED
            │
            └──► Saga status: COMPLETED ✔
```

### Compensation — Shipping Fails
```
            [Step 1] Payment ✔  → CHARGED
            [Step 2] Inventory ✔ → RESERVED
            [Step 3] Shipping ✘  → SHIPPING_FAILED
                         │
                         ├─► [C1] ShippingService  ← cancel   → CANCELLED (skipped, never created)
                         ├─► [C2] InventoryService ← release  → RELEASED
                         └─► [C3] PaymentService   ← refund   → REFUNDED
                         
            Saga status: COMPENSATED 🔄
```

### Compensation — Inventory Fails
```
            [Step 1] Payment ✔  → CHARGED
            [Step 2] Inventory ✘ → INVENTORY_FAILED
                         │
                         └─► [C1] PaymentService ← refund → REFUNDED
                         
            Saga status: COMPENSATED 🔄
```

### Payment Fails — No Compensation Needed
```
            [Step 1] Payment ✘ → PAYMENT_FAILED
            
            Saga status: PAYMENT_FAILED ✘  (nothing to compensate)
```

---

## Prerequisites

| Requirement | Version | Check |
|---|---|---|
| Java | 21+ | `java -version` |
| Maven | 3.9+ | `mvn -version` |
| Docker Desktop | Latest | `docker --version` |
| Docker Compose | v2+ | `docker compose version` |

---

## Step 1 — Start PostgreSQL (Docker Compose)

```powershell
cd SagaOrchestrationPOC

# Start PostgreSQL + pgAdmin
docker compose up -d

# Verify containers are healthy
docker compose ps
```

Expected output:
```
NAME            STATUS          PORTS
saga-postgres   Up (healthy)    0.0.0.0:5433->5432/tcp
saga-pgadmin    Up              0.0.0.0:5050->80/tcp
```

> The `init.sql` is automatically run on first startup, creating all 5 tables.

### Stop
```powershell
docker compose down          # stop (data preserved)
docker compose down -v       # stop + wipe all data
```

---

## Step 2 — Build & Run the App

```powershell
cd SagaOrchestrationPOC
mvn spring-boot:run
```

**Expected startup log:**
```
Started SagaOrchestrationPocApplication in 4.1 seconds
Tomcat started on port 8097 (http)
```

---

## Step 3 — Open Swagger UI

```
http://localhost:8097/swagger-ui.html
```

---

## API Endpoints

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/saga/orders` | Execute full saga for a new order |
| `GET`  | `/api/saga/orders/{sagaId}` | Get saga status & all step details |
| `GET`  | `/api/saga/orders` | List all sagas (most recent first) |
| `GET`  | `/api/saga/health` | Service health check |

---

## Failure Simulation Rules

| Field | Value | Step That Fails |
|---|---|---|
| `amount` | `> 10000` | **Payment** — insufficient balance |
| `productSku` | Starts with `OUT-` | **Inventory** — out of stock |
| `quantity` | `> 100` | **Inventory** — exceeds available stock |
| `shippingRegion` | Starts with `BLOCKED-` | **Shipping** — region not serviceable |
| Everything valid | — | All steps succeed → `COMPLETED` |

---

## Test Scenarios — Request & Response

> All responses below are **real outputs** from a live test run on 2026-04-29 against PostgreSQL running in Docker.

---

### Scenario 1 — Happy Path (All Steps Succeed)

**Request:**
```powershell
Invoke-RestMethod "http://localhost:8097/api/saga/orders" `
  -Method POST -ContentType "application/json" `
  -Body '{
    "customerId": "CUST-001",
    "productSku": "SKU-LAPTOP-PRO",
    "quantity": 2,
    "amount": 2499.99,
    "shippingRegion": "US-EAST",
    "shippingAddress": "123 Main St, New York, NY 10001"
  }' | ConvertTo-Json -Depth 6
```

**Response:**
```json
{
  "sagaId":      "b9c75004-7686-4cd9-865a-d49c18327cfc",
  "orderId":     "ORD-55F7DC18",
  "status":      "COMPLETED",
  "message":     "Order placed successfully. All steps completed.",
  "customerId":  "CUST-001",
  "productSku":  "SKU-LAPTOP-PRO",
  "quantity":    2,
  "amount":      2499.99,
  "shippingRegion": "US-EAST",
  "startedAt":   "2026-04-30T01:17:29.243659Z",
  "completedAt": "2026-04-30T01:17:29.362288Z",
  "steps": [
    {
      "stepName":      "PAYMENT",
      "status":        "COMPLETED",
      "message":       "Payment of 2499.99 charged successfully",
      "transactionId": "f70f1634-7587-49d2-b027-9a12f736d427",
      "executedAt":    "2026-04-30T01:17:29.273651Z"
    },
    {
      "stepName":      "INVENTORY",
      "status":        "COMPLETED",
      "message":       "Reserved 2 units of SKU-LAPTOP-PRO",
      "transactionId": "29456303-aa64-4041-a4f6-315d4157552b",
      "executedAt":    "2026-04-30T01:17:29.325072Z"
    },
    {
      "stepName":      "SHIPPING",
      "status":        "COMPLETED",
      "message":       "Shipment scheduled to US-EAST, ETA: 2026-05-04",
      "transactionId": "01eb880c-9260-4807-884e-b0951102a9f5",
      "executedAt":    "2026-04-30T01:17:29.362288Z"
    }
  ]
}
```

**DB State:**
```
saga_instances:         status = COMPLETED
payment_transactions:   status = CHARGED
inventory_reservations: status = RESERVED
shipping_schedules:     status = SCHEDULED
```

---

### Scenario 2 — Payment Failure (No Compensation)

**Request:**
```powershell
Invoke-RestMethod "http://localhost:8097/api/saga/orders" `
  -Method POST -ContentType "application/json" `
  -Body '{
    "customerId": "CUST-002",
    "productSku": "SKU-LAPTOP-PRO",
    "quantity": 1,
    "amount": 15000.00,
    "shippingRegion": "US-WEST",
    "shippingAddress": "456 Oak Ave, Los Angeles, CA 90001"
  }' | ConvertTo-Json -Depth 6
```

**Response:**
```json
{
  "sagaId":      "81b50e0f-7a90-4a62-8dd9-eddc96b236a6",
  "orderId":     "ORD-235555C4",
  "status":      "PAYMENT_FAILED",
  "message":     "Saga failed at payment step.",
  "customerId":  "CUST-002",
  "productSku":  "SKU-LAPTOP-PRO",
  "quantity":    1,
  "amount":      15000.00,
  "shippingRegion": "US-WEST",
  "startedAt":   "2026-04-30T01:17:40.656348Z",
  "completedAt": "2026-04-30T01:17:40.683Z",
  "steps": [
    {
      "stepName":      "PAYMENT",
      "status":        "FAILED",
      "message":       "Payment failed: insufficient balance. Amount 15000.00 exceeds limit of 10000.00",
      "transactionId": null,
      "executedAt":    "2026-04-30T01:17:40.683Z"
    }
  ]
}
```

**DB State:**
```
saga_instances:         status = PAYMENT_FAILED
payment_transactions:   (no record — payment never completed)
inventory_reservations: (no record — never reached)
shipping_schedules:     (no record — never reached)
```

---

### Scenario 3 — Inventory Failure + Payment Compensation

**Request:**
```powershell
Invoke-RestMethod "http://localhost:8097/api/saga/orders" `
  -Method POST -ContentType "application/json" `
  -Body '{
    "customerId": "CUST-003",
    "productSku": "OUT-SKU-WIDGET",
    "quantity": 5,
    "amount": 499.99,
    "shippingRegion": "EU-WEST",
    "shippingAddress": "789 Rue de Rivoli, Paris, France"
  }' | ConvertTo-Json -Depth 6
```

**Response:**
```json
{
  "sagaId":      "3beb4e7c-8263-4e97-bc39-8746783755b9",
  "orderId":     "ORD-6B515438",
  "status":      "COMPENSATED",
  "message":     "Saga was rolled back. Compensating transactions applied.",
  "customerId":  "CUST-003",
  "productSku":  "OUT-SKU-WIDGET",
  "quantity":    5,
  "amount":      499.99,
  "shippingRegion": "EU-WEST",
  "startedAt":   "2026-04-30T01:17:49.756967Z",
  "completedAt": "2026-04-30T01:17:49.922336Z",
  "steps": [
    {
      "stepName":      "PAYMENT",
      "status":        "COMPLETED",
      "message":       "Payment of 499.99 charged successfully",
      "transactionId": "7539cc80-e818-4db5-bde2-127760fec7ec",
      "executedAt":    "2026-04-30T01:17:49.782022Z"
    },
    {
      "stepName":      "INVENTORY",
      "status":        "FAILED",
      "message":       "Inventory reservation failed: product 'OUT-SKU-WIDGET' is out of stock",
      "transactionId": null,
      "executedAt":    "2026-04-30T01:17:49.800156Z"
    },
    {
      "stepName":      "PAYMENT_COMPENSATION",
      "status":        "COMPENSATED",
      "message":       "Payment refunded successfully",
      "transactionId": "7539cc80-e818-4db5-bde2-127760fec7ec",
      "executedAt":    "2026-04-30T01:17:49.903041Z"
    }
  ]
}
```

**DB State:**
```
saga_instances:         status = COMPENSATED
payment_transactions:   status = REFUNDED  (transactionId: 7539cc80-...)
inventory_reservations: (no record — reservation never created)
shipping_schedules:     (no record — never reached)
```

---

### Scenario 4 — Shipping Failure + Full Compensation

**Request:**
```powershell
Invoke-RestMethod "http://localhost:8097/api/saga/orders" `
  -Method POST -ContentType "application/json" `
  -Body '{
    "customerId": "CUST-004",
    "productSku": "SKU-PHONE-X",
    "quantity": 1,
    "amount": 999.00,
    "shippingRegion": "BLOCKED-REGION-X",
    "shippingAddress": "Restricted Zone, Area 51"
  }' | ConvertTo-Json -Depth 6
```

**Response:**
```json
{
  "sagaId":      "ecb4a549-11b0-40f7-87fa-ef1a79055dd1",
  "orderId":     "ORD-1D79E32E",
  "status":      "COMPENSATED",
  "message":     "Saga was rolled back. Compensating transactions applied.",
  "customerId":  "CUST-004",
  "productSku":  "SKU-PHONE-X",
  "quantity":    1,
  "amount":      999.00,
  "shippingRegion": "BLOCKED-REGION-X",
  "startedAt":   "2026-04-30T01:18:00.653262Z",
  "completedAt": "2026-04-30T01:18:00.819918Z",
  "steps": [
    {
      "stepName":      "PAYMENT",
      "status":        "COMPLETED",
      "message":       "Payment of 999.00 charged successfully",
      "transactionId": "0471759d-1e29-4c43-b299-be6115761a94",
      "executedAt":    "2026-04-30T01:18:00.684865Z"
    },
    {
      "stepName":      "INVENTORY",
      "status":        "COMPLETED",
      "message":       "Reserved 1 units of SKU-PHONE-X",
      "transactionId": "56ed6927-ca7a-492b-bf19-01f4b5ba8b13",
      "executedAt":    "2026-04-30T01:18:00.711309Z"
    },
    {
      "stepName":      "SHIPPING",
      "status":        "FAILED",
      "message":       "Shipping failed: region 'BLOCKED-REGION-X' is not serviceable",
      "transactionId": null,
      "executedAt":    "2026-04-30T01:18:00.740415Z"
    },
    {
      "stepName":      "INVENTORY_COMPENSATION",
      "status":        "COMPENSATED",
      "message":       "Inventory reservation released",
      "transactionId": "56ed6927-ca7a-492b-bf19-01f4b5ba8b13",
      "executedAt":    "2026-04-30T01:18:00.771152Z"
    },
    {
      "stepName":      "PAYMENT_COMPENSATION",
      "status":        "COMPENSATED",
      "message":       "Payment refunded successfully",
      "transactionId": "0471759d-1e29-4c43-b299-be6115761a94",
      "executedAt":    "2026-04-30T01:18:00.797286Z"
    }
  ]
}
```

**DB State:**
```
saga_instances:         status = COMPENSATED
payment_transactions:   status = REFUNDED   (transactionId: 0471759d-...)
inventory_reservations: status = RELEASED   (transactionId: 56ed6927-...)
shipping_schedules:     (no record — shipping never succeeded)
```

---

### Scenario 5 — Inventory Quantity Exceeded

**Request:**
```powershell
Invoke-RestMethod "http://localhost:8097/api/saga/orders" `
  -Method POST -ContentType "application/json" `
  -Body '{
    "customerId": "CUST-005",
    "productSku": "SKU-HEADPHONES",
    "quantity": 150,
    "amount": 1200.00,
    "shippingRegion": "APAC",
    "shippingAddress": "10 Orchard Rd, Singapore"
  }' | ConvertTo-Json -Depth 6
```

**Response:**
```json
{
  "sagaId":      "c7f68f4b-da9a-4586-b1e6-d8834acdd828",
  "orderId":     "ORD-D1E918DB",
  "status":      "COMPENSATED",
  "message":     "Saga was rolled back. Compensating transactions applied.",
  "customerId":  "CUST-005",
  "productSku":  "SKU-HEADPHONES",
  "quantity":    150,
  "amount":      1200.00,
  "shippingRegion": "APAC",
  "startedAt":   "2026-04-30T01:18:11.785278Z",
  "completedAt": "2026-04-30T01:18:11.867101Z",
  "steps": [
    {
      "stepName":      "PAYMENT",
      "status":        "COMPLETED",
      "message":       "Payment of 1200.00 charged successfully",
      "transactionId": "6a905979-ae8d-457b-bcc1-a968fe271ba4",
      "executedAt":    "2026-04-30T01:18:11.811563Z"
    },
    {
      "stepName":      "INVENTORY",
      "status":        "FAILED",
      "message":       "Inventory reservation failed: requested quantity 150 exceeds available stock (max 100)",
      "transactionId": null,
      "executedAt":    "2026-04-30T01:18:11.829001Z"
    },
    {
      "stepName":      "PAYMENT_COMPENSATION",
      "status":        "COMPENSATED",
      "message":       "Payment refunded successfully",
      "transactionId": "6a905979-ae8d-457b-bcc1-a968fe271ba4",
      "executedAt":    "2026-04-30T01:18:11.853252Z"
    }
  ]
}
```

**DB State:**
```
saga_instances:         status = COMPENSATED
payment_transactions:   status = REFUNDED  (transactionId: 6a905979-...)
inventory_reservations: (no record — reservation never created)
shipping_schedules:     (no record — never reached)
```

---

### Run All Scenarios (PowerShell script)

```powershell
$base = "http://localhost:8097/api/saga"

function Run-Scenario($name, $body) {
    Write-Host "`n=== $name ===" -ForegroundColor Yellow
    $r = Invoke-RestMethod "$base/orders" -Method POST -ContentType "application/json" -Body $body -TimeoutSec 15
    Write-Host "  sagaId=$($r.sagaId)"
    Write-Host "  orderId=$($r.orderId)"
    Write-Host "  status=$($r.status)" -ForegroundColor $(if ($r.status -eq 'COMPLETED') { 'Green' } elseif ($r.status -like '*FAIL*') { 'Red' } else { 'Cyan' })
    Write-Host "  steps=$($r.steps.Count)"
    $r.steps | ForEach-Object { Write-Host "    [$($_.stepName)] $($_.status) — $($_.message)" }
}

Run-Scenario "Scenario 1 — Happy Path" '{
  "customerId":"CUST-001","productSku":"SKU-LAPTOP-PRO","quantity":2,
  "amount":2499.99,"shippingRegion":"US-EAST","shippingAddress":"123 Main St, NY"}'

Run-Scenario "Scenario 2 — Payment Failure" '{
  "customerId":"CUST-002","productSku":"SKU-LAPTOP-PRO","quantity":1,
  "amount":15000.00,"shippingRegion":"US-WEST","shippingAddress":"456 Oak Ave, LA"}'

Run-Scenario "Scenario 3 — Inventory Failure + Payment Refund" '{
  "customerId":"CUST-003","productSku":"OUT-SKU-WIDGET","quantity":5,
  "amount":499.99,"shippingRegion":"EU-WEST","shippingAddress":"789 Rue de Rivoli, Paris"}'

Run-Scenario "Scenario 4 — Shipping Failure + Full Compensation" '{
  "customerId":"CUST-004","productSku":"SKU-PHONE-X","quantity":1,
  "amount":999.00,"shippingRegion":"BLOCKED-REGION-X","shippingAddress":"Area 51"}'

Run-Scenario "Scenario 5 — Inventory Qty Exceeded" '{
  "customerId":"CUST-005","productSku":"SKU-HEADPHONES","quantity":150,
  "amount":1200.00,"shippingRegion":"APAC","shippingAddress":"10 Orchard Rd, Singapore"}'

Write-Host "`n=== All scenarios done! ===" -ForegroundColor Cyan
Write-Host "List all sagas: GET $base/orders"
```

---

## pgAdmin Dashboard

```
http://localhost:5050
Email:    admin@saga.com
Password: admin123
```

**Connect to the database:**
1. Right-click **Servers** → **Register** → **Server**
2. **General** tab → Name: `saga-postgres`
3. **Connection** tab:
   - Host: `saga-postgres` (or `host.docker.internal` from host machine)
   - Port: `5432`
   - Database: `sagadb`
   - Username: `saga`
   - Password: `saga123`

**Useful queries:**
```sql
-- View all sagas with step counts
SELECT s.saga_id, s.order_id, s.customer_id, s.status, s.amount,
       s.started_at, s.completed_at, COUNT(st.id) as steps
FROM saga_instances s
LEFT JOIN saga_steps st ON s.saga_id = st.saga_id
GROUP BY s.saga_id ORDER BY s.started_at DESC;

-- View all steps for a saga
SELECT step_name, status, step_message, transaction_id, executed_at
FROM saga_steps WHERE saga_id = '<your-saga-id>'
ORDER BY executed_at;

-- View payment transactions
SELECT * FROM payment_transactions ORDER BY created_at DESC;

-- View inventory reservations
SELECT * FROM inventory_reservations ORDER BY created_at DESC;

-- View shipping schedules
SELECT * FROM shipping_schedules ORDER BY created_at DESC;

-- Count sagas by status
SELECT status, COUNT(*) as count FROM saga_instances GROUP BY status;
```

---

## Database Schema

```
saga_instances
  saga_id         PK  VARCHAR(36)
  order_id            VARCHAR(36)
  customer_id         VARCHAR(100)
  product_sku         VARCHAR(100)
  quantity            INTEGER
  amount              NUMERIC(12,2)
  shipping_region     VARCHAR(100)
  shipping_address    VARCHAR(500)
  status              VARCHAR(30)   [STARTED|PAYMENT_PROCESSING|...|COMPLETED|COMPENSATED|FAILED]
  failure_reason      TEXT
  started_at          TIMESTAMPTZ
  completed_at        TIMESTAMPTZ
  updated_at          TIMESTAMPTZ

saga_steps
  id              PK  BIGSERIAL
  saga_id         FK  → saga_instances.saga_id
  step_name           VARCHAR(50)   [PAYMENT|INVENTORY|SHIPPING|PAYMENT_COMPENSATION|INVENTORY_COMPENSATION]
  status              VARCHAR(20)   [PENDING|COMPLETED|FAILED|COMPENSATED]
  step_message        TEXT
  transaction_id      VARCHAR(36)
  executed_at         TIMESTAMPTZ

payment_transactions
  transaction_id  PK  VARCHAR(36)
  saga_id             VARCHAR(36)
  customer_id         VARCHAR(100)
  amount              NUMERIC(12,2)
  status              VARCHAR(20)   [CHARGED|REFUNDED]
  created_at          TIMESTAMPTZ
  compensated_at      TIMESTAMPTZ

inventory_reservations
  reservation_id  PK  VARCHAR(36)
  saga_id             VARCHAR(36)
  product_sku         VARCHAR(100)
  quantity            INTEGER
  status              VARCHAR(20)   [RESERVED|RELEASED]
  created_at          TIMESTAMPTZ
  compensated_at      TIMESTAMPTZ

shipping_schedules
  shipping_id     PK  VARCHAR(36)
  saga_id             VARCHAR(36)
  customer_id         VARCHAR(100)
  product_sku         VARCHAR(100)
  quantity            INTEGER
  shipping_region     VARCHAR(100)
  shipping_address    VARCHAR(500)
  status              VARCHAR(20)   [SCHEDULED|CANCELLED]
  estimated_delivery  VARCHAR(20)
  created_at          TIMESTAMPTZ
  compensated_at      TIMESTAMPTZ
```

---

## Project Structure

```
SagaOrchestrationPOC/
├── docker-compose.yml                              # PostgreSQL + pgAdmin
├── pom.xml
├── README.md
└── src/
    └── main/
        ├── java/com/saga/
        │   ├── SagaOrchestrationPocApplication.java
        │   ├── config/
        │   │   └── OpenApiConfig.java              # Swagger/OpenAPI setup
        │   ├── controller/
        │   │   └── SagaController.java             # REST endpoints
        │   ├── dto/
        │   │   ├── OrderRequest.java               # Input: customerId, sku, qty, amount, region
        │   │   └── SagaResponse.java               # Output: sagaId, status, steps[]
        │   ├── entity/
        │   │   ├── SagaInstance.java               # Main saga table
        │   │   ├── SagaStep.java                   # Individual step records
        │   │   ├── PaymentTransaction.java         # Payment audit table
        │   │   ├── InventoryReservation.java       # Inventory audit table
        │   │   └── ShippingSchedule.java           # Shipping audit table
        │   ├── model/
        │   │   ├── SagaStatus.java                 # Saga lifecycle states
        │   │   └── StepStatus.java                 # Step result states
        │   ├── orchestrator/
        │   │   └── SagaOrchestrator.java           # ★ Core orchestration logic + compensation
        │   ├── repository/
        │   │   ├── SagaInstanceRepository.java
        │   │   ├── PaymentTransactionRepository.java
        │   │   ├── InventoryReservationRepository.java
        │   │   └── ShippingScheduleRepository.java
        │   └── service/
        │       ├── PaymentService.java             # processPayment() + refundPayment()
        │       ├── InventoryService.java           # reserveInventory() + releaseInventory()
        │       └── ShippingService.java            # scheduleShipping() + cancelShipping()
        └── resources/
            ├── application.yml                     # Port 8097, DB config
            └── db/
                └── init.sql                        # DDL: all 5 tables + indexes
```

---

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `Connection refused localhost:5433` | Postgres not started | `docker compose up -d` |
| `relation "saga_instances" does not exist` | DB not initialized | `docker compose down -v; docker compose up -d` |
| App fails to start: `Could not connect to server` | Postgres still starting | Wait 10s, retry `mvn spring-boot:run` |
| Port 8097 in use | Another app running | `netstat -ano \| findstr :8097` then kill PID |
| Port 5433 in use | Local Postgres | Stop local Postgres or change port in `docker-compose.yml` |

### Verify Postgres is ready
```powershell
docker exec saga-postgres pg_isready -U saga -d sagadb
# Expected: /var/run/postgresql:5432 - accepting connections

docker exec saga-postgres psql -U saga -d sagadb -c "\dt"
# Expected: lists all 5 tables
```

-- ============================================================
-- Saga Orchestration POC — Database Schema
-- PostgreSQL 16
-- ============================================================

-- ── Saga Instances ──────────────────────────────────────────
CREATE TABLE IF NOT EXISTS saga_instances (
    saga_id          VARCHAR(36)    PRIMARY KEY,
    order_id         VARCHAR(36)    NOT NULL,
    customer_id      VARCHAR(100)   NOT NULL,
    product_sku      VARCHAR(100)   NOT NULL,
    quantity         INTEGER        NOT NULL,
    amount           NUMERIC(12,2)  NOT NULL,
    shipping_region  VARCHAR(100)   NOT NULL,
    shipping_address VARCHAR(500),
    status           VARCHAR(30)    NOT NULL,
    failure_reason   TEXT,
    started_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    completed_at     TIMESTAMPTZ,
    updated_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

-- ── Saga Steps ───────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS saga_steps (
    id              BIGSERIAL      PRIMARY KEY,
    saga_id         VARCHAR(36)    NOT NULL REFERENCES saga_instances(saga_id) ON DELETE CASCADE,
    step_name       VARCHAR(50)    NOT NULL,
    status          VARCHAR(20)    NOT NULL,
    step_message    TEXT,
    transaction_id  VARCHAR(36),
    executed_at     TIMESTAMPTZ    DEFAULT NOW()
);

-- ── Payment Transactions ─────────────────────────────────────
CREATE TABLE IF NOT EXISTS payment_transactions (
    transaction_id  VARCHAR(36)    PRIMARY KEY,
    saga_id         VARCHAR(36)    NOT NULL,
    customer_id     VARCHAR(100)   NOT NULL,
    amount          NUMERIC(12,2)  NOT NULL,
    status          VARCHAR(20)    NOT NULL,
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    compensated_at  TIMESTAMPTZ
);

-- ── Inventory Reservations ───────────────────────────────────
CREATE TABLE IF NOT EXISTS inventory_reservations (
    reservation_id  VARCHAR(36)    PRIMARY KEY,
    saga_id         VARCHAR(36)    NOT NULL,
    product_sku     VARCHAR(100)   NOT NULL,
    quantity        INTEGER        NOT NULL,
    status          VARCHAR(20)    NOT NULL,
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    compensated_at  TIMESTAMPTZ
);

-- ── Shipping Schedules ───────────────────────────────────────
CREATE TABLE IF NOT EXISTS shipping_schedules (
    shipping_id         VARCHAR(36)   PRIMARY KEY,
    saga_id             VARCHAR(36)   NOT NULL,
    customer_id         VARCHAR(100)  NOT NULL,
    product_sku         VARCHAR(100)  NOT NULL,
    quantity            INTEGER       NOT NULL,
    shipping_region     VARCHAR(100)  NOT NULL,
    shipping_address    VARCHAR(500),
    status              VARCHAR(20)   NOT NULL,
    estimated_delivery  VARCHAR(20),
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    compensated_at      TIMESTAMPTZ
);

-- ── Indexes ──────────────────────────────────────────────────
CREATE INDEX IF NOT EXISTS idx_saga_customer ON saga_instances(customer_id);
CREATE INDEX IF NOT EXISTS idx_saga_status   ON saga_instances(status);
CREATE INDEX IF NOT EXISTS idx_steps_saga    ON saga_steps(saga_id);
CREATE INDEX IF NOT EXISTS idx_payment_saga  ON payment_transactions(saga_id);
CREATE INDEX IF NOT EXISTS idx_inventory_saga ON inventory_reservations(saga_id);
CREATE INDEX IF NOT EXISTS idx_shipping_saga  ON shipping_schedules(saga_id);

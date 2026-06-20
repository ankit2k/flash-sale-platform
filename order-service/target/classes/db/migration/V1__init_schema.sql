-- V1: Initial schema for order-service (MySQL / InnoDB)

CREATE TABLE products (
    id                BIGINT       AUTO_INCREMENT PRIMARY KEY,
    name              VARCHAR(255) NOT NULL,
    price             BIGINT       NOT NULL CHECK (price > 0),
    stock             INT          NOT NULL CHECK (stock >= 0),
    sale_start_time   DATETIME     NOT NULL,
    sale_end_time     DATETIME     NOT NULL,
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_products_window CHECK (sale_end_time > sale_start_time)
) ENGINE=InnoDB;

CREATE TABLE orders (
    id                      VARCHAR(40)  PRIMARY KEY,
    user_id                 BIGINT       NOT NULL,
    product_id              BIGINT       NOT NULL,
    quantity                INT          NOT NULL CHECK (quantity > 0),
    amount                  BIGINT       NOT NULL CHECK (amount > 0),
    status                  VARCHAR(30)  NOT NULL,
    idempotency_key         VARCHAR(100) NOT NULL,
    active_guard            INT,
    reservation_expires_at  DATETIME,
    version                 BIGINT       NOT NULL DEFAULT 0,
    created_at              DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_orders_idempotency_key UNIQUE (idempotency_key),
    -- NULL active_guard values are not considered equal by MySQL/InnoDB unique
    -- indexes either, so this enforces "one active/successful order per user
    -- per product" while still allowing retries once a prior attempt is
    -- FAILED/EXPIRED (which clears active_guard to NULL).
    CONSTRAINT uk_orders_user_product_active UNIQUE (user_id, product_id, active_guard),
    CONSTRAINT fk_orders_product FOREIGN KEY (product_id) REFERENCES products (id)
) ENGINE=InnoDB;

CREATE INDEX idx_orders_product_id ON orders (product_id);
CREATE INDEX idx_orders_user_id ON orders (user_id);

CREATE TABLE payments (
    id                  VARCHAR(40)  PRIMARY KEY,
    order_id            VARCHAR(40)  NOT NULL,
    amount              BIGINT       NOT NULL CHECK (amount > 0),
    payment_method      VARCHAR(20)  NOT NULL,
    status              VARCHAR(20)  NOT NULL,
    force_status        VARCHAR(20),
    idempotency_key     VARCHAR(100) NOT NULL,
    gateway_reference   VARCHAR(100),
    failure_reason      VARCHAR(255),
    version             BIGINT       NOT NULL DEFAULT 0,
    created_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_payments_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT uk_payments_order_id UNIQUE (order_id),
    CONSTRAINT fk_payments_order FOREIGN KEY (order_id) REFERENCES orders (id)
) ENGINE=InnoDB;

CREATE TABLE idempotency_records (
    id               BIGINT       AUTO_INCREMENT PRIMARY KEY,
    idempotency_key  VARCHAR(100) NOT NULL,
    request_type     VARCHAR(30)  NOT NULL,
    request_hash     VARCHAR(64)  NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    response_status  INT,
    response_body    LONGTEXT,
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_idempotency_key_type UNIQUE (idempotency_key, request_type)
) ENGINE=InnoDB;

CREATE TABLE outbox_events (
    id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
    aggregate_id  VARCHAR(40)  NOT NULL,
    topic         VARCHAR(100) NOT NULL,
    event_key     VARCHAR(100),
    payload       LONGTEXT     NOT NULL,
    status        VARCHAR(20)  NOT NULL,
    retry_count   INT          NOT NULL DEFAULT 0,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at  DATETIME
) ENGINE=InnoDB;

CREATE INDEX idx_outbox_status ON outbox_events (status, id);

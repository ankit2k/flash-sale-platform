-- V1: processed_payment_events - idempotency ledger for the gateway emulator (MySQL / InnoDB)

CREATE TABLE processed_payment_events (
    id                 BIGINT       AUTO_INCREMENT PRIMARY KEY,
    order_id           VARCHAR(40)  NOT NULL,
    payment_id         VARCHAR(40)  NOT NULL,
    result             VARCHAR(20)  NOT NULL,
    gateway_reference  VARCHAR(100),
    processed_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_processed_order_id UNIQUE (order_id)
) ENGINE=InnoDB;

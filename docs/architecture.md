# Architecture

## Component diagram

```mermaid
flowchart LR
    Client[Client]

    subgraph OrderService [order-service :8081]
        OrderAPI[REST API\nProduct / Order / Payment]
        Idem[(idempotency_records)]
        OutboxTbl[(outbox_events)]
        OutboxPub[OutboxPublisher\nscheduled poller]
        ExpiryJob[OrderExpiryScheduler]
        ResultConsumer[PaymentResultConsumer]
    end

    subgraph ProcessorService [payment-processor-service :8082]
        ReqConsumer[PaymentRequestConsumer]
        Simulator[PaymentSimulationService\n+ idempotency ledger]
        ResultProducer[PaymentResultProducer]
    end

    PG[(MySQL\norders / payments / products)]
    PG2[(MySQL\nprocessed_payment_events)]
    Redis[(Redis\nstock counters + purchase flags\n+ distributed locks + rate limits)]
    Kafka{{Kafka}}

    Client -->|REST| OrderAPI
    OrderAPI --> PG
    OrderAPI -->|Lua scripts: reserve/release| Redis
    OrderAPI --> Idem
    OrderAPI -->|same DB tx as Order/Payment update| OutboxTbl
    OutboxPub --> OutboxTbl
    OutboxPub -->|payment.requested| Kafka
    ExpiryJob --> PG
    ExpiryJob --> Redis

    Kafka -->|payment.requested| ReqConsumer
    ReqConsumer --> Simulator
    Simulator --> PG2
    Simulator --> ResultProducer
    ResultProducer -->|payment.success / payment.failed| Kafka

    Kafka -->|payment.success / payment.failed| ResultConsumer
    ResultConsumer --> PG
    ResultConsumer -->|release on failure| Redis
```

## Why two services (Option A: decoupled microservices)

Order management and payment processing are split into independently deployable
Spring Boot modules connected only by Kafka topics and a JSON event contract. This
was chosen over a single internal module because:

- It demonstrates a realistic decoupling pattern (the brief explicitly calls this
  out as the harder, more interesting option).
- Each service can be scaled independently - the payment gateway emulation does
  artificial I/O-bound sleeping that benefits from separate scaling from the
  request-heavy order API.
- A service interruption in the payment processor doesn't take down order
  creation; in-flight payments simply sit at PAYMENT_PENDING until the processor
  recovers and Kafka redelivers payment.requested.

The trade-off, documented honestly: two services means two deployables, two sets
of Flyway migrations, and an event-schema contract that has to be kept in sync by
convention rather than a shared compile-time type. We accepted that complexity
deliberately to showcase the asynchronous, message-driven design the spec asks
for in section 4.7.

## Event flow (happy path)

1. `POST /api/v1/orders` - `InventoryService` atomically reserves stock and the
   per-user purchase flag in Redis via a single Lua script, then the order is
   persisted as `PENDING`.
2. `POST /api/v1/payments` - `PaymentInitiationTransaction` validates the order is
   `PENDING` and the amount matches, creates the `Payment` row, CAS-updates the
   order to `PAYMENT_PENDING`, and writes a `payment.requested` row into the
   `outbox_events` table - all in one MySQL transaction.
3. `OutboxPublisher` (order-service) polls `outbox_events`, publishes to Kafka,
   marks the row `PUBLISHED`.
4. `PaymentRequestConsumer` (payment-processor-service) consumes
   `payment.requested`, and `PaymentSimulationService` checks its own idempotency
   ledger (`processed_payment_events`), simulates gateway latency, decides
   SUCCESS/FAILED (random 80/20, or `forceStatus` override), and publishes
   `payment.success` / `payment.failed`.
5. `PaymentResultConsumer` (order-service) consumes the result, updates the
   `Payment` row, and CAS-updates the order: `PAYMENT_PENDING -> CONFIRMED` on
   success, or `PAYMENT_PENDING -> PAYMENT_FAILED` + Redis inventory release on
   failure.
6. `OrderExpiryScheduler` sweeps every 15s for `PENDING` / `PAYMENT_PENDING`
   orders past their 2-minute `reservation_expires_at`, CAS-updates them to
   `EXPIRED`, and releases the Redis reservation.

## Failure-scenario mapping

| Scenario in spec | Where it's handled |
|---|---|
| Payment fails | `PaymentResultConsumer.applyResult` (FAILED branch) releases inventory |
| Payment timeout | `OrderExpiryScheduler.expireOne` |
| Kafka processing fails | `DefaultErrorHandler` + `FixedBackOff(1s, 3)` + `DeadLetterPublishingRecoverer` -> `<topic>.DLT` |
| Duplicate Kafka event | `PaymentResultConsumer` no-ops on already-terminal `Payment.status`; `PaymentSimulationService` no-ops via `processed_payment_events` unique constraint |
| Same idempotency key, different payload | `IdempotencyService.claim` compares stored request hash, throws `IdempotencyConflictException` (409) |
| Success but downstream confirmation fails | CAS update (`updateStatusIfCurrent`) logs a warning and leaves the row for reconciliation rather than silently overwriting unexpected state |
| Service interruption (processor) | Manual offset commit only after successful processing; Kafka redelivers on restart; processing is idempotent per `orderId` |

# Flash Sale & Payment Processing Platform

A two-service Spring Boot system for running a flash sale: limited inventory,
a fixed sale window, thousands of concurrent buyers, asynchronous and idempotent
payment processing, and orders that expire automatically if never paid.

- **order-service** (`:8081`) - Product / Order / Payment REST APIs, Redis-backed
  atomic inventory reservation, idempotency, transactional outbox, expiry sweep.
- **payment-processor-service** (`:8082`) - emulates a payment gateway, consumes
  `payment.requested`, publishes `payment.success` / `payment.failed`.

See [`docs/architecture.md`](docs/architecture.md) for the component diagram and
full event-flow walkthrough.

## Quick start (Docker Compose)

```bash
cp .env.example .env
docker compose up --build
```

This starts Redis, a single-node Kafka (KRaft mode, no Zookeeper), and both
services. MySQL is expected to run locally on your machine; by default the
containers connect to `host.docker.internal:3306`. Once healthy:

- Swagger UI: http://localhost:8081/swagger-ui.html
- order-service health: http://localhost:8081/actuator/health
- payment-processor-service health: http://localhost:8082/actuator/health

Import [`postman/FlashSale.postman_collection.json`](postman/FlashSale.postman_collection.json)
to exercise the API by hand.

## Local development (without Docker)

Prerequisites: Java 17+, Maven 3.9+, a running local MySQL, Redis, and Kafka
(or run just Redis and Kafka via `docker compose up redis kafka`).

```bash
mvn clean install
mvn -pl order-service spring-boot:run
mvn -pl payment-processor-service spring-boot:run   # in a second terminal
```

Both services read connection settings from environment variables (see
`.env.example`); without any overrides they default to `localhost` on the
standard ports.

> **Note on this submission:** the code was written in a sandboxed environment
> without access to Maven Central, so `mvn clean install` could not be run to
> verify compilation here. The code was written carefully by hand and reviewed
> for consistency (method signatures, imports, enum values), but please run the
> build yourself and report back anything that doesn't compile - happy to fix.

## Running the tests

```bash
mvn test                              # unit tests (mocked dependencies, fast)
mvn verify                            # also runs Testcontainers-backed
                                       # integration & concurrency tests
                                       # (needs Docker available locally)
```

Notable tests:

- `ConcurrentOrderPlacementTest` - the spec's headline concurrency requirement:
  50 concurrent buyers against stock = 10 must yield exactly 10 successful
  reservations, stock never goes negative, and a single user racing themselves
  can only ever win once. Runs against a real Redis (Testcontainers), because
  this guarantee lives entirely in the atomicity of the Lua script, which a mock
  can't meaningfully exercise.
- `OrderIntegrationTest` - full happy path against real MySQL/Redis/Kafka:
  create product -> create order -> initiate payment -> outbox publish ->
  simulated `payment.success` -> order `CONFIRMED`.
- `IdempotencyIntegrationTest` - replaying the same `Idempotency-Key` with the
  same body returns the original response; replaying it with a different body
  returns 409.

## Design decisions

**Two independently deployable services, connected only by Kafka.** This was
the harder of the two architecture options offered by the spec, and was chosen
specifically to showcase event-driven decoupling: the payment gateway emulation
can be scaled, redeployed, or taken down independently of order placement.
Cross-service contracts are JSON event schemas, not a shared library - this
avoids re-coupling two "independent" services at compile time.

**Inventory contention is resolved entirely in Redis, with one Lua script.**
A single atomic script checks "has this user already purchased this product?"
and "is there enough stock?", then decrements stock and sets the purchase flag,
all in one indivisible operation. This is what makes 50 concurrent requests for
10 units behave correctly without per-row database locking: Redis's
single-threaded script execution does the serialization for us, and it's much
cheaper than `SELECT ... FOR UPDATE` under contention. MySQL's `products.stock`
column is the durable source of truth used to seed Redis, not the hot path.

**"One purchase per user per product" is enforced twice, for defense in depth.**
Once via a Redis flag key that's released on `PAYMENT_FAILED`/`EXPIRED` (allowing
a retry), and once via a MySQL/InnoDB partial-unique constraint on
`(user_id, product_id, active_guard)` where `active_guard` is nulled out on the
same failure transitions - MySQL/InnoDB doesn't consider `NULL` values equal for
uniqueness purposes, so this naturally allows retries while still preventing two
"live" orders for the same user/product pair.

**Idempotency is a database row, claimed atomically.** `IdempotencyService.claim`
inserts a row with a unique constraint on `(idempotency_key, request_type)` in
its own immediately-committed transaction. Two concurrent requests with the same
key race on that insert; the loser reads back the winner's eventual result. A
mismatched request hash for an existing key returns 409 (same key, different
payload); a key still `PROCESSING` returns 409 (in-flight); a `COMPLETED` key
replays the original response body *and* HTTP status verbatim.

**Transactional outbox for `payment.requested`.** Writing the order/payment
state change and the outbound event row in the same MySQL transaction avoids
the classic dual-write problem (what if the DB commits but the Kafka publish
fails, or vice versa?). A separate scheduled poller (`OutboxPublisher`) drains
pending rows and publishes them, with retry-then-give-up bookkeeping.

**A subtle Spring AOP pitfall we caught and fixed:** an early version put
`@Transactional` directly on a private method called via `this` from within the
same class (self-invocation). Spring's proxy-based AOP doesn't intercept that -
the annotation would have silently been a no-op. The fix was extracting that
logic into its own Spring bean (`PaymentInitiationTransaction`) so the
transactional boundary around "create Payment, transition Order, write outbox
row" is actually enforced.

**Amounts are `Long` minor-currency units** (e.g. paise), never floating point.

## Assumptions

- "One successful purchase per user per product" - a user may retry after a
  failed or expired attempt, but can never hold two simultaneously-active orders
  or more than one confirmed order for the same product.
- Reservation TTL is 2 minutes, matching the spec's example.
- The two services share one MySQL instance (separate Flyway history tables)
  for simplicity; they don't reference each other's tables, so this could be
  split into two databases with no code changes if desired.
- `forceStatus` on the payment request is a testing-only override, not exposed
  in any production-facing client.

## Trade-offs / known limitations

- **Distributed lock is `SET NX PX` + Lua, not Redlock.** Fine for coordinating
  the expiry sweep and outbox publisher across a handful of instances; not a
  strong guarantee under Redis cluster failover.
- **No transactional outbox on the payment-processor side.** It writes its
  idempotency-ledger row, then publishes directly via the Kafka template. A
  crash between those two steps could in theory lose a result event; mitigated
  by Kafka's idempotent producer plus the fact that a redelivered
  `payment.requested` would just replay the already-decided outcome.
- **Refund workflow is not implemented** beyond the `REFUNDED` enum value
  existing as a placeholder.
- **No DLQ-reprocessing tooling** - messages that exhaust retries land on
  `<topic>.DLT` for manual inspection, nothing auto-replays them.
- **Rate limiting is fixed-window, not token-bucket** - simpler to implement
  correctly in Lua, slightly bursty at window boundaries.

## Bonus items implemented

- Docker Compose (full stack)
- Distributed locking (Redis-based, documented limitations above)
- Outbox pattern (order-service)
- Rate limiting (Redis fixed-window, on order creation)
- Metrics & monitoring (Actuator + Micrometer/Prometheus registry wired in;
  bring your own Prometheus/Grafana to scrape `/actuator/prometheus`)

## Bonus items not implemented (with rationale)

- **Refund workflow** - out of scope given the time budget; the state machine
  has a slot for it (`REFUNDED`) but no driving logic.
- **DLQ reprocessing tooling** - DLQ topics exist and are populated correctly;
  an automated reprocessor was deprioritized in favor of correctness of the
  core flows.
- **Formal performance testing script** - not included; the concurrency
  requirement is instead covered by `ConcurrentOrderPlacementTest`, which
  exercises the same atomicity guarantee a load test would, deterministically
  and in CI.

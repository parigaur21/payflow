# PayFlow design document

Last updated 30 December 2026.

## 1. What it does

PayFlow is a digital wallet that uses test money only. It never touches a real bank or card.

**Functional requirements**
- Register, log in, and get one INR wallet
- Add test money to the wallet
- Transfer money to another user
- See balance and payment history
- Admin: view payments and refund a completed transfer

**Non-functional requirements**
- Money is never created, lost or counted twice
- Retrying a request never repeats a payment
- Every balance can be explained from the ledger
- The app holds no session state, so more than one copy can run

**Out of scope:** real payments, KYC, multiple currencies, interest and fees.

## 2. Assumed scale

These are assumptions for design, not measurements.

| | Estimate |
|---|---|
| Registered users | 100,000 |
| Payments per day | 200,000 |
| Average rate | about 2.3 per second |
| Peak rate (10x average) | about 23 per second |
| Ledger rows per day | 400,000 (2 per payment) |
| Ledger rows per year | about 146 million |

One PostgreSQL server should handle this write rate. The ledger's growth is the first long-term concern, so it is the first table to partition.

## 3. Architecture

```mermaid
flowchart LR
  UI[React app] --> API
  subgraph API[Spring Boot modular monolith]
    AUTH[auth]
    PAY[payment]
    WALLET[wallet]
    LEDGER[ledger]
    OUTBOX[outbox]
    NOTIFY[notification]
    CHECK[reconciliation]
  end
  API --> PG[(PostgreSQL)]
  API -- rate limits --> REDIS[(Redis)]
  OUTBOX --> KAFKA[[Kafka]]
  KAFKA --> NOTIFY
  API -. metrics and traces .-> OTEL[OpenTelemetry + Grafana]
```

Kafka, Redis and OpenTelemetry are switched on by settings. Without them, notifications are written straight from the outbox and each app instance counts its own rate limits. This smaller setup fits free hosting.

**Why one application?** A transfer changes two balances, a payment and the ledger. In one database this is a single transaction. Split across services it would need a saga and compensation logic, which this scale does not justify.

## 4. Data model

```mermaid
erDiagram
  USERS ||--o{ ACCOUNTS : owns
  ACCOUNTS ||--o{ LEDGER_ENTRIES : has
  PAYMENTS ||--|{ LEDGER_ENTRIES : records
  PAYMENTS ||--o| PAYMENTS : refunds
  USERS ||--o{ IDEMPOTENCY_KEYS : sends
```

- **Money is a whole number of paise** (`BIGINT`), so there is no rounding error. ₹10.50 is `1050`.
- **Credit raises a balance, debit lowers it.** One system account funds top-ups and goes negative, so all balances always add up to zero.
- `accounts.balance_paise` is a stored copy for fast reads. The ledger is the source of truth.

**Rules enforced by the database itself**

| Rule | How |
|---|---|
| A user wallet cannot go below zero | `CHECK` constraint |
| Debits equal credits for each payment | Deferred trigger, checked at commit |
| Ledger rows cannot be changed or removed | Trigger |
| One wallet per user and currency | Unique constraint |
| A payment is refunded at most once | Partial unique index |
| An idempotency key is used once per user | Primary key |

The Java code will check these too, to give clear errors. The database is the last line of defence.

## 5. Login

- Passwords are stored as BCrypt hashes. A wrong password and an unknown email get the same reply.
- The user and their wallet are created in one transaction, so neither exists alone.
- Login returns a JWT signed with HS256 that lasts one hour. It holds only the user id and role, because anyone holding a token can read it.
- The signing key comes from `JWT_SECRET`. Without it, the app makes a random key once and stores it in the database. The trade-off: anyone who can read the database could forge tokens, so a larger system would keep the key in a secrets manager.
- The wallet is found from the user id in the token, never from the URL, so one user cannot ask for another's.
- **Trade-off:** no session lookup is needed, but a stolen token works until it expires. Refresh tokens and logout are not built.
- Login and sign-up are limited to 20 requests a minute per IP address, and payments to 30 a minute per user.
- **Known gap:** emails are not verified. For this reason, the first admin is created from settings, and an existing user is never promoted.

## 6. One transfer, step by step

1. The client sends `POST /api/transfers` with an `Idempotency-Key` header.
2. Start a database transaction and insert the key. If it already exists with the same request, return the first payment. If the request differs, return 409. If another request is using the key right now, PostgreSQL waits for it.
3. Lock both accounts with `SELECT ... FOR UPDATE`, **always in id order**. Without a fixed order, A→B and B→A at the same moment can deadlock.
4. Check the balance.
5. Update both balances, then insert the payment, two ledger entries and an outbox event.
6. Save the payment id against the key and commit.
7. After the commit, the outbox relay sends the event and both users are notified.

If the app crashes before the commit, nothing is saved and the client can safely retry.

## 7. When something fails

| Failure | Behaviour |
|---|---|
| Client retries after a timeout | Same response, no second payment |
| App crashes mid-transfer | Transaction rolls back |
| PostgreSQL is down | Payments stop. Correct money matters more than availability |
| Redis is down | Each instance counts limits on its own until Redis is back |
| Kafka is down | Payments continue. Events wait in the outbox and are tried 5 times over about 30 seconds, then set aside with `dead_at` |
| An event is delivered twice | The unique key on `notifications` ignores the second one |
| A Kafka message cannot be handled | 3 tries, then the dead-letter topic |

## 8. Decisions and trade-offs

| Decision | Alternative | Reason |
|---|---|---|
| PostgreSQL | MongoDB | Relations, constraints and multi-row transactions are the core of the problem |
| Row locks | Optimistic locking | Simpler to reason about, and no retry loop on busy wallets. The cost is waiting |
| Stored balance | Sum the ledger each time | Fast reads. The cost is a second copy, which reconciliation checks |
| Two switches for Kafka and Redis | Always require them | The app can run on free hosting. The cost is a second path to test |
| Outbox table | Send to Kafka directly | Avoids saving a payment but losing its event |
| Modular monolith | Microservices | See section 3 |

## 9. At 100 times the traffic

- Partition `ledger_entries` by month
- Serve history from read replicas
- Split the system account into several, because every top-up locks the same row
- Move notifications into their own service first, since they do not touch money

## 10. Load test

k6, 20 users at once making random transfers between 50 wallets for 30 seconds, through Nginx. Everything ran on one 12-thread Windows laptop with Docker, so treat these as a comparison, not as production numbers.

| | Outbox sends one event at a time | Outbox sends batches of 100 |
|---|---|---|
| Transfers per second | 137 | 195 |
| p95 response time | 187 ms | 141 ms |
| Failed requests | 0 | 0 |
| Events still waiting at the end | 4,458 | 0 |
| Longest wait for delivery | not measured | 1.2 s |

The first run showed that waiting for Kafka after every event could not keep up with payments. Starting all deliveries first and then waiting for them fixed it. After both runs, all balances added up to zero.

## 11. Not built

- Email verification, refresh tokens and password reset
- An alert when reconciliation finds a mismatch. It is only logged
- A tool to resend events that were set aside

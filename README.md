# PayFlow

A digital wallet that never pays twice. Built with Java, Spring Boot, React and PostgreSQL. It uses test money only.

**Live demo:** https://payflow-eta-five.vercel.app (the first request after a quiet spell takes about 10 seconds)

[![CI](https://github.com/parigaur21/payflow/actions/workflows/ci.yml/badge.svg)](https://github.com/parigaur21/payflow/actions/workflows/ci.yml)

## What it does

- Sign up, add test money, send it to other users, and see payments and notifications
- Admins can refund a transfer and check every balance against the ledger

## What makes it interesting

| Problem | Solution | Code |
|---|---|---|
| The network drops and the user presses Send again | Idempotency keys, saved in the same transaction as the payment | [IdempotencyKeys](backend/src/main/java/com/payflow/payment/IdempotencyKeys.java) |
| Two transfers spend the same money | Row locks, always taken in the same order so they cannot deadlock | [TransferService](backend/src/main/java/com/payflow/payment/TransferService.java) |
| A bug writes a wrong balance | Double-entry ledger with rules enforced by PostgreSQL | [V1 migration](backend/src/main/resources/db/migration/V1__core_schema.sql) |
| A payment is saved but its event is lost | Transactional outbox, retries and a dead-letter topic | [OutboxRelay](backend/src/main/java/com/payflow/outbox/OutboxRelay.java) |

The reasons, failure cases and trade-offs are in the [design document](docs/DESIGN.md).

**Load test on one laptop:** 195 transfers per second, p95 141 ms, no failed requests, and every balance still matched the ledger. [Details](docs/DESIGN.md#10-load-test)

## Technology

- **Backend:** Java 25 runtime (Java 21 code), Spring Boot 4, Spring Security with JWT, JPA, Flyway, virtual threads
- **Data and messaging:** PostgreSQL 17, Redis 8, Kafka 4
- **Frontend:** React 19, TypeScript, Vite
- **Tests:** JUnit, Testcontainers, Vitest, k6
- **Cloud and DevOps:** Docker, Kubernetes, GitHub Actions, CodeQL, image scanning, Dependabot, OpenTelemetry, Grafana

## Run it

You need Docker.

```
docker compose up -d --build
```

Open http://localhost:3000. To check it from the outside, run `node deploy/smoke.mjs`.

**With Grafana** on http://localhost:3001: set `OTEL_ENABLED=true` and add `--profile monitoring` before `up`.

**With an admin user:** put `ADMIN_EMAIL` and `ADMIN_PASSWORD` (12 characters or more) in a `.env` file first.

## Develop it

```
docker compose up -d postgres
mvn -f backend/pom.xml spring-boot:run
npm --prefix frontend install
npm --prefix frontend run dev
```

Tests: `mvn -f backend/pom.xml test` and `npm --prefix frontend test`. The backend tests start their own PostgreSQL, Kafka and Redis.

## API

| Method | URL | Purpose |
|---|---|---|
| POST | `/api/auth/register`, `/api/auth/login` | Get an access token |
| GET | `/api/wallet` | Balance in paise |
| POST | `/api/top-ups` | Add test money. Needs an `Idempotency-Key` header |
| POST | `/api/transfers` | Send money. Needs an `Idempotency-Key` header |
| GET | `/api/payments?before=&limit=` | Payment history |
| GET | `/api/notifications` | Latest notifications |
| GET | `/api/admin/payments` | Latest payments (admin) |
| POST | `/api/admin/payments/{id}/refund` | Refund a transfer (admin) |
| GET, POST | `/api/admin/reconciliations` | Past ledger checks, or run one (admin) |

## Deploy it

**Kubernetes:** the steps are at the top of [kustomization.yaml](deploy/k8s/kustomization.yaml). CI deploys to a real cluster and tests it on every push.

**Vercel and Neon:** [vercel.json](vercel.json) runs the React app and the backend container in one project. Set `DATABASE_URL` (the Neon integration does this), `CLIENT_IP_HEADER=x-forwarded-for` and `DB_POOL_SIZE=5`. `JWT_SECRET`, `ADMIN_EMAIL` and `ADMIN_PASSWORD` are optional.

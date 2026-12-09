![CI](https://github.com/Lalithprakash0427/secure-fund-transfer-api/actions/workflows/ci.yml/badge.svg)

# Secure Fund Transfer API

Spring Boot 3 / Java 17 REST API for moving money between accounts with strict ACID guarantees, built on PostgreSQL.

## Highlights
- **Atomic transfers**: debit + credit + ledger entry in one `@Transactional(rollbackFor = Exception.class)` unit. A failure at any step rolls everything back.
- **Concurrency safe**: pessimistic row locks (`SELECT ... FOR UPDATE`) taken in a fixed account order, so A->B and B->A transfers can't deadlock. `@Version` is a second safety net.
- **Idempotent**: a client-supplied `referenceId` (unique constraint) makes retries safe, so money never moves twice.
- **Clean layering**: controller -> service -> repository, DTO records, entities never exposed through the API.
- **Consistent errors**: `@RestControllerAdvice` maps domain exceptions to HTTP 400/404/409/422.
- **Versioned schema**: Flyway migrations, with Hibernate set to `validate`.
- **API docs**: Swagger UI via springdoc-openapi.
- **Tests**: Mockito unit tests plus Testcontainers integration tests (real PostgreSQL rollback and a concurrency test), run by GitHub Actions on every push.

## Tech stack
Java 17, Spring Boot 3.3, Spring Data JPA / Hibernate, PostgreSQL, Flyway, JUnit 5, Mockito, Testcontainers, springdoc-openapi, GitHub Actions.

## Run locally
Prerequisites: JDK 17+, Maven, PostgreSQL on port 5432.

1. Create the database:
   ```sql
   CREATE DATABASE transferdb;
   ```
2. Optional: set credentials. The defaults are `postgres` / `postgres`.
   ```
   DB_USERNAME=postgres
   DB_PASSWORD=your_password
   ```
3. Start the app:
   ```
   mvn spring-boot:run
   ```

Two demo accounts are seeded on first start: `ACC1000001` (Alice, 5000.00 USD) and `ACC2000002` (Bob, 1000.00 USD).

Swagger UI: http://localhost:8080/swagger-ui.html

## Run the tests
```
mvn test
```
Integration tests need Docker running.

- `TransferServiceTest`: 13 Mockito tests (success, insufficient funds, idempotency, lock ordering, validation, failed credit).
- `TransferServiceIntegrationTest`: runs against real PostgreSQL via Testcontainers. It proves a debit is rolled back when the credit fails, and that 20 concurrent opposite-direction transfers conserve money without deadlock.

## API
```bash
curl -X POST localhost:8080/api/v1/transfers -H "Content-Type: application/json" -d '{
  "referenceId": "tx-001",
  "sourceAccountNumber": "ACC1000001",
  "destinationAccountNumber": "ACC2000002",
  "amount": 150.00,
  "description": "Rent"
}'
curl localhost:8080/api/v1/transfers/tx-001
curl localhost:8080/api/v1/accounts/ACC1000001
```

| Status | Meaning |
|-------:|---------|
| 201 | Transfer completed (also returned for an idempotent replay) |
| 400 | Validation error / invalid transfer |
| 404 | Account or transfer not found |
| 409 | referenceId reused with a different payload, or lock contention (retry) |
| 422 | Insufficient funds |

## Design decisions
| Decision | Why |
|---|---|
| Pessimistic locks in account-number order | Prevents lost updates and A->B / B->A deadlocks |
| `rollbackFor = Exception.class` | Spring rolls back only on unchecked exceptions by default |
| Explicit `saveAndFlush` for both accounts | A failure on the credit still surfaces inside the transaction and rolls back the already-flushed debit |
| Unique `reference_id` | Idempotency enforced by the database, safe under concurrent retries |
| `BigDecimal` with scale 2 | No floating-point rounding errors with money |
| DTO records | Entities never leak through the API |
| Testcontainers | Proves rollback against real PostgreSQL, which mocks cannot |

## Roadmap
- Spring Security + JWT authentication
- Audit trail for FAILED attempts using `REQUIRES_NEW`
- Rate limiting and metrics (Micrometer / Actuator)

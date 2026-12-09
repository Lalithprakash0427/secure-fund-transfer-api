# Secure Fund Transfer API

Spring Boot 3 / Java 17 REST API for moving money between accounts with strict ACID guarantees.

## Highlights
- **Atomic transfers**: debit + credit + ledger entry in one `@Transactional(rollbackFor = Exception.class)` unit.
- **Concurrency safe**: pessimistic row locks (`SELECT ... FOR UPDATE`) taken in a fixed account order, so A->B and B->A can't deadlock. `@Version` as a second safety net.
- **Idempotent**: client-supplied `referenceId` (unique constraint) makes retries safe.
- **Clean layering**: controller -> service -> repository, DTO records, entities never exposed.
- **Consistent errors**: `@RestControllerAdvice` maps domain exceptions to HTTP 400/404/409/422.
- **Tests**: Mockito unit tests + Testcontainers integration tests (real rollback, concurrency).

## Run locally
```bash
createdb transferdb            # or: CREATE DATABASE transferdb;
export DB_USERNAME=postgres DB_PASSWORD=postgres
./mvnw spring-boot:run         # or run TransferApplication in IntelliJ
./mvnw test                    # integration tests need Docker
```

## API
```bash
curl -X POST localhost:8080/api/v1/transfers -H 'Content-Type: application/json' -d '{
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
| 409 | referenceId reused with different payload, or lock contention (retry) |
| 422 | Insufficient funds |

## Roadmap
Flyway migrations, Spring Security + JWT, OpenAPI docs, audit trail for FAILED attempts (`REQUIRES_NEW`), CI via GitHub Actions.

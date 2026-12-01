# AGENTS.md

Instructions for anyone, human or agent, changing this repository.

## Purpose

This repository holds the AlinedBank back-end: Java 25 / Spring Boot 4.2 microservices that talk to each other over REST (decisions the caller needs before it can continue) and Kafka (facts that already happened). How it works and why is documented in [alinedbank-brain](https://github.com/alinedmooner/alinedbank-brain), under `backend/`. That documentation describes what is merged here, never what is planned.

## Workflow

- `main` is protected: pull request required, `ci` check green and the branch up to date, linear history, squash merges only, enforced for administrators.
- One roadmap step per pull request (see `roadmap.md` in the brain). Branch names: `<type>/<step>-<slug>`, for example `feat/b11-ledger-reference-data`.
- **Test first.** Every branch shows a failing `test(scope): …` commit before the `feat(scope): …` or `fix(scope): …` commit that makes it pass. `scripts/check-tdd.sh` checks the order in CI; the pull request shows the failing run.
- Conventional Commits with a scope from `commitlint.config.mjs`. The pull request title becomes the squashed commit message, so it follows the same rules.
- **No AI attribution**: no `Co-Authored-By` trailers for assistants and no "generated with" footers, in commits or pull requests. commitlint rejects them.
- Every pull request has a paired pull request in alinedbank-brain on a branch with the same name, opened at the same time and linked both ways. It holds the log entry, the pages the change affects, contracts, the data dictionary for new migrations, and an ADR when a decision with alternatives was taken.
- `make verify` runs locally what CI runs. `make install` installs the Node tooling and the Git hooks.

## Repository layout

```text
platform/<library>/     Shared libraries, consumed as Spring Boot auto-configurations
schemas/                Avro event schemas: the source of truth for every Kafka topic
schemas-java/           Java classes generated from schemas/
services/<service>/     One deployable Spring Boot application per directory
infra/                  Docker, PostgreSQL, Kafka, Kafka Connect and Keycloak configuration
config/                 Linter configuration
scripts/                Repository scripts, tested by scripts/tests
```

## Java

- English everywhere: identifiers, JavaDoc, comments, log messages, error details.
- **JavaDoc on every type, constructor, method and field**, whatever its visibility (Checkstyle). Non-private methods document `@param`, `@return` and type parameters. Explain the why, the invariant or the consequence, not what the code already says. Every package has a `package-info.java` with its JavaDoc and `@NullMarked`.
- Null safety with JSpecify: packages are `@NullMarked`; anything that may be absent is `@Nullable`. NullAway turns violations into compile errors.
- google-java-format (`make format`). Error Prone and every `javac` lint warning are errors.
- Constructor injection only, constructors package-private where Spring allows. No Lombok. Records for value objects and DTOs.
- Inject `Clock`; never call `Instant.now()`, `LocalDate.now()` or `System.currentTimeMillis()` directly.
- Money is a `Money` value object: a `long` amount in minor units plus an ISO 4217 currency. Never `double`, `float` or `BigDecimal` arithmetic on amounts outside `platform-money`.
- Configuration through `@ConfigurationProperties` records with validation, never scattered `@Value`.
- Domain and application code throw domain exceptions. Only the web layer (`platform-web`) maps them to RFC 9457 problem details.
- Services with a rich domain (ledger, payments, risk, cards, lending) use ports and adapters: the domain has no Spring, JPA or HTTP types. Simpler services use layers per feature. ArchUnit tests enforce both.

## Data

- One PostgreSQL database per service, with three roles: `<service>_owner` runs migrations, `<service>_app` is what the service connects as (DML only), `<service>_cdc` lets Debezium read the outbox. No service reads another service's database.
- Strict normalization (BCNF unless a documented exception says otherwise), declared keys and foreign keys, `CHECK` constraints for closed value sets, lookup tables for open ones, no PostgreSQL `ENUM` types, `timestamptz` for instants, `bigint` minor units for amounts.
- Invariants that protect money are enforced by the database as well as by the code.
- Flyway migrations: `V<NNNN>__<verb>_<object>.sql`, never edited once merged. Each starts with the documentation header described in the brain (`backend/data/README.md`), and every table and column gets a `COMMENT ON`. Reference data is migrated; demo data never is.

## Events

- Facts are published through the transactional outbox (`platform-outbox`) in the same transaction as the change they describe. Services never write to Kafka directly from a request.
- Topics are `<domain>.<event-kebab-case>.v<N>`, keyed by the aggregate id. Schemas live in `schemas/`, carry `eventId`, `occurredAt` and `schemaVersion`, and evolve compatibly.
- Consumers are idempotent (`platform-messaging`): each event id is processed once, in the same transaction as its effect; poison messages go to `<topic>.dlt` after bounded retries.

## Tests

- `*Test`: unit tests, no Docker, no full Spring context. `*IT`: integration tests with Testcontainers.
- Test names are sentences in camelCase: `rejectsATransactionWhoseDebitsAndCreditsDiffer`.
- The ledger and money code also have property-based tests.
- Coverage gates are set per module in the POMs and are not lowered to make a build pass.

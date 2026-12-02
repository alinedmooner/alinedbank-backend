# AlinedBank · back-end

Back-end of AlinedBank, an educational digital bank: Java 25 and Spring Boot microservices that communicate over Kafka, with PostgreSQL as the system of record.

## Develop

Requirements: JDK 25, Docker, Node.js 24 with pnpm, and [uv](https://docs.astral.sh/uv/). Versions are pinned in `mise.toml`, `.java-version`, `.nvmrc` and the Maven wrapper.

```bash
make install   # Node tooling and Git hooks
make verify    # every linter, the script tests and the full Maven build
make help      # every target
```

## Conventions

- Conventional Commits with a scope from `commitlint.config.mjs`.
- JavaDoc on every type, constructor, method and field; `@NullMarked` packages (JSpecify, NullAway).
- google-java-format (`make format`); Error Prone and `javac` lint warnings fail the build.
- One PostgreSQL database per service; Flyway migrations with a documentation header and `COMMENT ON` for every object.
- Events through the transactional outbox, with Avro schemas in `schemas/`.

Operating a bank with real money requires a licence or a sponsor bank. This project uses simulators and sandboxes only.

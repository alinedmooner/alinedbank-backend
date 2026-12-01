# AlinedBank · back-end

Back-end of AlinedBank, an educational digital bank: Java 25 and Spring Boot microservices that communicate over Kafka, with PostgreSQL as the system of record.

How the system works, why it was built this way and how the front-end connects to it is documented in [alinedbank-brain](https://github.com/alinedmooner/alinedbank-brain), under `backend/`.

## Develop

Requirements: JDK 25, Docker, Node.js 24 with pnpm, and [uv](https://docs.astral.sh/uv/). Versions are pinned in `mise.toml`, `.java-version`, `.nvmrc` and the Maven wrapper.

```bash
make install   # Node tooling and Git hooks
make verify    # every linter, the script tests and the full Maven build
make help      # every target
```

## Contributing

Read [AGENTS.md](AGENTS.md). In short: protected `main`, one pull request per roadmap step, test first, Conventional Commits, JavaDoc on everything, and a paired pull request in the brain.

Operating a bank with real money requires a licence or a sponsor bank. This project uses simulators and sandboxes only.

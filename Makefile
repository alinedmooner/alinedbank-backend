# Single entry point for local work and CI. `make help` lists the targets.
#
# Linters that are not Java or Node packages run from pinned container images or through uvx, so
# nothing has to be installed globally. Renovate updates the versions below.

SHELL := bash
.SHELLFLAGS := -euo pipefail -c
.DEFAULT_GOAL := help

# Pinned linter versions.
ACTIONLINT_IMAGE := rhysd/actionlint:1.7.12
GITLEAKS_IMAGE := ghcr.io/gitleaks/gitleaks:v8.30.1
HADOLINT_IMAGE := hadolint/hadolint:v2.15.1-debian
SHELLCHECK_IMAGE := koalaman/shellcheck:v0.11.0
YAMLLINT := uvx --quiet yamllint==1.38.0

# Runs a container with the repository mounted read-only as its working directory.
DOCKER_RUN := docker run --rm -v "$(CURDIR):/repo:ro" -w /repo

# Branch the TDD order check compares against.
BASE ?= origin/main

.PHONY: help
help: ## List the targets
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk -F ':.*## ' '{printf "  %-16s %s\n", $$1, $$2}'

.PHONY: install
install: ## Install the Node tooling and the Git hooks
	pnpm install --frozen-lockfile

.PHONY: verify
verify: lint test-scripts build ## Everything CI checks, except the commit range

.PHONY: build
build: ## Compile, analyse, run unit and integration tests, check coverage
	./mvnw verify

.PHONY: test-unit
test-unit: ## Compile, analyse and run unit tests only (no Docker needed)
	./mvnw verify -DskipITs

.PHONY: format
format: ## Format Java sources and POMs
	./mvnw spotless:apply

.PHONY: lint
lint: lint-java lint-sql lint-md lint-yaml lint-sh lint-actions lint-docker lint-secrets ## Run every linter

.PHONY: lint-java
lint-java: ## Formatting and Checkstyle (compiler checks run in `build`)
	./mvnw spotless:check checkstyle:check

.PHONY: lint-sql
lint-sql: ## Flyway migrations: header check, Squawk and SQLFluff
	scripts/lint-sql.sh

.PHONY: lint-md
lint-md: ## Markdown
	pnpm exec markdownlint-cli2

.PHONY: lint-yaml
lint-yaml: ## YAML
	$(YAMLLINT) --strict .

.PHONY: lint-sh
lint-sh: ## Shell scripts
	$(DOCKER_RUN) $(SHELLCHECK_IMAGE) --external-sources $$(git ls-files '*.sh')

.PHONY: lint-actions
lint-actions: ## GitHub Actions workflows
	$(DOCKER_RUN) $(ACTIONLINT_IMAGE) -color

.PHONY: lint-docker
lint-docker: ## Dockerfiles
	@files=$$(git ls-files '*Dockerfile*'); \
	if [[ -n "$$files" ]]; then $(DOCKER_RUN) $(HADOLINT_IMAGE) hadolint $$files; else echo "no Dockerfiles"; fi

.PHONY: lint-secrets
lint-secrets: ## Secrets in the working tree and in the history
	$(DOCKER_RUN) $(GITLEAKS_IMAGE) git --redact --no-banner /repo

.PHONY: lint-commits
lint-commits: ## Commit messages and test-first order of the current branch
	pnpm exec commitlint --from "$(BASE)" --to HEAD
	scripts/check-tdd.sh "$(BASE)" HEAD

.PHONY: up
up: ## Start the core local stack and wait until it is healthy
	scripts/stack-up.sh

.PHONY: up-cdc
up-cdc: ## Start the core stack plus Kafka Connect with Debezium
	scripts/stack-up.sh --profile cdc

.PHONY: up-apps
up-apps: ## Start the core stack plus the back-end services, built from this repository
	scripts/stack-up.sh --profile apps

.PHONY: down
down: ## Stop the local stack (keeps the data volumes)
	docker compose --profile cdc --profile apps down

.PHONY: smoke
smoke: ## Start the stack, check every piece works, then remove it
	scripts/smoke-infra.sh

.PHONY: test-scripts
test-scripts: ## Tests of the repository scripts
	scripts/tests/run.sh

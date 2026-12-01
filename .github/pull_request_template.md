<!-- markdownlint-disable-file MD041 -->
## What

What this pull request adds or changes, in a few lines.

## Why

The roadmap step, decision or bug it addresses. Link the ADR when a decision with alternatives was taken.

## Test first

- Failing test commit: `test(scope): …`
- Output of the run that failed before the implementation (trimmed):

```text
```

## Database

Migrations added (file, purpose, expand/migrate/contract phase), or "None".

## Brain

Paired pull request in alinedbank-brain: link.

## Checklist

- [ ] `make verify` passes locally.
- [ ] Every new type, method and field has JavaDoc.
- [ ] Every new migration has its header and `COMMENT ON` for each table and column.
- [ ] Events: schema added to `schemas/`, compatible with the previous version.
- [ ] The paired brain pull request documents the change.

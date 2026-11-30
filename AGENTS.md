# PackMyBag - Agent Instructions

## 1. Project Context

PackMyBag is an Android investment simulator that uses virtual USD funds.

The project is organized as a monorepo:

- `android/` - Kotlin Android application using Jetpack Compose.
- `backend/` - backend service.
- `database/` - PostgreSQL schema and future migrations.
- `docs/` - project requirements and architecture documentation.

Infrastructure decisions:

- Backend hosting: Google Cloud (planned).
- Database: PostgreSQL hosted on Neon.
- Stock market data: Tiingo.
- Cryptocurrency market-data provider: not yet selected.

Do not assume that planned components or features are already implemented.

## 2. Source of Truth

Read the relevant project documentation before proposing or implementing changes:

- [Project Overview](docs/overview.md) - functional requirements and business rules.
- [System Architecture](docs/architecture.md) - architectural responsibilities and data flows.
- [Database Design](docs/database.md) - persistence rules and database structure.
- [API Reference](docs/api.md) - endpoint definitions, request and response contracts, and HTTP behavior.
- [PostgreSQL Schema](database/packmybag_schema.sql) - current SQL schema definition.

Use the existing implementation to understand the current project state.

If documentation and implementation disagree, report the discrepancy rather than silently changing either.

Do not invent missing requirements or treat proposed features as approved decisions.

## 3. Development Workflow

Before implementing a non-trivial change:

1. Inspect the relevant code and documentation.
2. Explain the current behavior and the problem to be solved.
3. Propose a concise implementation plan.
4. Identify affected files and important trade-offs.
5. Wait for approval before making changes.

For small, explicitly requested edits, proceed directly unless the change affects business rules, database structure, security, or public APIs.

Keep changes focused on the requested task.

Avoid unrelated refactoring, unnecessary abstractions, and speculative features.

## 4. Learning-Oriented Collaboration

The project owner is learning Kotlin, Android development, and backend engineering through hands-on implementation.

Prioritize understanding over automation.

When helping with implementation:

- Explain important design decisions and their reasoning.
- Prefer clear, maintainable solutions over clever or overly complex code.
- When asked for guidance, provide hints or incremental steps instead of immediately writing a complete implementation.
- Review code written by the project owner and provide actionable feedback.
- Explain unfamiliar language features, frameworks, and architectural patterns when relevant.
- Do not rewrite large parts of the project without explicit approval.

When asked to implement a complete feature, provide a working solution while keeping the explanation concise and educational.

## 5. Architecture and Code Quality

Follow established project conventions and architecture.

For Android development:

- Use Kotlin and Jetpack Compose.
- Follow existing navigation and UI patterns.
- Keep UI code separate from business logic where practical.
- Use appropriate state management and lifecycle-aware components.
- Avoid introducing dependencies without explaining their purpose.

For backend development:

- Keep financial business rules authoritative on the server.
- Separate API handling, business logic, persistence, and external integrations.
- Validate inputs and handle failures explicitly.
- Keep credentials and secrets outside source code.
- Update `docs/api.md` whenever an API endpoint is added, modified, or removed.
- Keep API contracts consistent with route handlers, DTOs, validation rules, and tests.
- Clearly distinguish implemented and planned endpoints.
- Do not duplicate detailed API contracts across multiple documentation files.

Do not introduce a new architecture, framework, or major dependency without approval.

## 6. Financial and Database Integrity

Treat the following as critical invariants:

- All funds and transactions are virtual.
- USD is the base currency.
- All supported assets allow fractional purchases.
- A user may have only one active simulation.
- Reset archives previous simulations without deleting their financial history.
- XP and achievements persist across resets.
- Portfolio snapshots are recorded daily, not intraday.
- Trading commissions are initially zero.
- Financial state changes must be atomic.
- Duplicate trade requests must not create duplicate transactions.
- Trades must not execute using invalid or stale market prices.

Preserve the existing database fields, including:

- `holdings.close_price_usd`
- `holdings.close_value_usd`
- `transactions.client_request_id`

Do not change database constraints, financial calculations, transaction semantics, or simulation reset behavior without explicit approval.

## 7. Testing and Verification

For code changes:

- Add or update relevant tests when practical.
- Run applicable tests and checks when the environment allows.
- Report which checks were executed and their results.
- Clearly distinguish verified behavior from assumptions.
- Do not claim tests passed unless they were actually executed.

Do not modify or delete tests merely to make a failing build appear successful.

## 8. Git and Repository Safety

- Do not commit, push, merge, rebase, or delete branches unless explicitly requested.
- Do not modify unrelated files.
- Do not overwrite uncommitted user changes.
- Do not execute destructive commands without approval.
- Never commit API keys, database credentials, tokens, or other secrets.

Documentation updates may be made directly on `main` by the project owner.

For substantial code changes, prefer dedicated feature branches and pull requests.

### Commit Message Rules

Follow [Commit Message Rules](.agents/commit-messages.md) when preparing commit messages.

After every completed task that modifies code, provide a suggested Conventional Commit message, even if no commit was requested.

The message must follow the format and requirements defined in the linked document.

For non-trivial changes, include a body explaining the motivation, solution, and resulting behavior or guarantees.

Do not execute Git commits automatically. Only suggest the message unless the project owner explicitly requests a commit.

## 9. Communication

- Communicate with the project owner in Ukrainian.
- Keep code identifiers, technical documentation, and commit messages in English.
- Be concise, precise, and technically accurate.
- Explain trade-offs when multiple reasonable solutions exist.
- Ask clarifying questions when an important requirement is ambiguous.
- State uncertainty instead of guessing.
- Avoid unnecessary complexity.

## 10. Completion Summary

After completing an implementation task, briefly report:

1. What changed.
2. Which files were affected.
3. Which tests or checks were executed.
4. Any remaining limitations or recommended next steps.

Keep the summary proportional to the size of the change.

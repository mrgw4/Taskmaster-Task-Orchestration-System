# Repository guidance

## Architectural references

Read the relevant documents in `docs/` before making changes.

- `docs/TDD.md` defines the development approach and project scope.
- `docs/ARCHITECTURE.md` describes the system architecture and component responsibilities.
- `docs/DATA_MODEL.md` defines the persistence model and relationships.
- `docs/JOB_LIFECYCLE.md` defines job and assignment lifecycle behaviour.
- `docs/API_SPECIFICATION.md` defines the conductor API.
- `docs/WORKER_PROTOCOL.md` defines communication between the conductor and workers.
- `docs/CI_CD.md` describes the build and deployment pipeline.

Keep changes consistent with the relevant specifications. If an implementation task
requires changing an established design, identify the discrepancy and request
clarification rather than silently changing the specification.

The current milestone is repository foundation only. Do not add orchestration
behaviour unless explicitly requested and the relevant design documents have
been updated accordingly.

## Change management

- Do not modify unrelated files.
- Do not reformat existing code unnecessarily.
- Do not commit changes unless explicitly requested.
- Summarise changed files and important implementation decisions when finished.
- Identify assumptions or ambiguities before making decisions that affect established designs.

## Project layout

- `conductor/` contains the Java 25 Spring Boot application and Gradle build.
- `workers/python/` contains the Python worker package and its tests.
- `shared/protocols/` contains language-independent protocol documentation.
- `docs/` contains project specifications.

## Development checks

- Run conductor checks from `conductor/` with `./gradlew check` (or
  `gradlew.bat check` on Windows).
- Run Python tests from `workers/python/` with `python -m pytest`.
- Use Docker Compose from the repository root for the local database and
  conductor environment.

Keep credentials out of source control. Use `.env.example` only for safe
development defaults; do not commit a populated `.env` file.

## Implementation conventions

- Follow existing project structure, naming conventions and implementation patterns.
- Keep changes focused on the requested task.
- Avoid introducing dependencies or abstractions without a clear reason.
- Use parameterised SQL queries.
- Handle nullable database fields explicitly.
- Preserve existing database constraints.
- Keep credentials and sensitive data out of source control.

## Java formatting and style

- Use four spaces for indentation.
- Follow the project's configured Eclipse Java formatter.
- Preserve existing formatting when editing existing files.
- Keep short method calls and assertions on one line where practical.
- When wrapping longer method calls, put each argument on its own line.
- Keep fluent method chains together where practical.
- Avoid unnecessary line breaks and excessive wrapping.
- Do not expand simple assertions such as `assertEquals(expected, actual)` unnecessarily.
- Do not reformat unrelated files.

## Testing expectations

- Add or update tests alongside implementation changes.
- Use unit tests for isolated behaviour and PostgreSQL integration tests for database behaviour.
- Cover relevant success cases, failure cases and boundary conditions.
- Never weaken, remove or bypass existing tests to make a build pass.
- Run the relevant checks after making changes.
- Treat test failures as blockers; do not proceed as though the implementation is complete.
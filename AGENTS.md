# Repository guidance

## Architectural reference

Read [Documents/TDD.md](Documents/TDD.md) before making architectural changes.
Keep changes within its stated scope. The current milestone is repository
foundation only; do not add orchestration behavior unless a later task requests
it and updates the design accordingly.

## Project layout

- `conductor/` contains the Java 25 Spring Boot application and Gradle build.
- `workers/python/` contains the Python worker package and its tests.
- `shared/protocols/` contains language-independent protocol documentation.
- `docs/` contains project specifications.

## Development checks

- Run conductor tests from `conductor/` with `./gradlew test` (or
  `gradlew.bat test` on Windows).
- Run Python tests from `workers/python/` with `python -m pytest`.
- Use Docker Compose from the repository root for the local database and
  conductor environment.

Keep credentials out of source control. Use `.env.example` only for safe
development defaults; do not commit a populated `.env` file.

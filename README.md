# Taskmaster

Taskmaster is the initial foundation for a distributed job orchestration
platform. This repository establishes the Java conductor project, Python worker
package, and local development infrastructure. Orchestration behavior is not
implemented yet.

## Requirements

- Java 25 LTS
- Gradle 9.7.1 or the included Gradle wrapper
- Python 3.11 or newer
- Docker with Docker Compose

## Compatibility note

The conductor uses Spring Boot 4.2.0, which supports Java 25 and Gradle 9.x.

## Conductor

From `conductor/`:

```shell
./gradlew test
./gradlew bootRun
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

## Python worker package

From `workers/python/`:

```shell
python -m pip install -e ".[dev]"
python -m pytest
```

## Local development environment

Copy `.env.example` to `.env`, then run from the repository root:

```shell
docker compose up --build
```

This starts PostgreSQL and the conductor container. The Python package image can
be built separately with `docker build -t taskmaster-worker workers/python`.
The shared secret in the example environment is for local development only and
is not currently consumed by application code.

## Project documentation

- [Technical design document](Documents/TDD.md)
- [Architecture](docs/ARCHITECTURE.md)
- [API specification](docs/API_SPECIFICATION.md)
- [Data model](docs/DATA_MODEL.md)
- [Job lifecycle](docs/JOB_LIFECYCLE.md)
- [Worker protocol and registration](docs/WORKER_PROTOCOL.md)
- [Worker protocol notes](shared/protocols/README.md)

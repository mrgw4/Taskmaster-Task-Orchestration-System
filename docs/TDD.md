# Technical Design Document
## Distributed Job Orchestration Platform

**Document status:** Draft  
**Version:** 0.1  
**Project status:** Initial repository setup  
**Last updated:** 7 December 2026

---

## 1. Purpose

This document describes the technical design of a distributed job orchestration platform.

The platform will provide a central service through which applications can submit jobs for execution by independently running worker processes. Workers will advertise the types of jobs they can execute and the conditions under which they can accept them. The orchestrator will match submitted jobs to eligible workers, manage execution, and make completed results available to the requesting application.

The initial implementation is intended to establish the repository structure, development environment, tooling and foundational project configuration. It is not expected to provide a functional orchestration system in its first commit.

This document describes both the intended architecture and the scope of the initial implementation.

## 2. Goals and Non-Goals

### 2.1 Goals

The project aims to:

- Provide a reusable job orchestration service independent of the language used to implement individual workers.
- Allow multiple independent workers to register and advertise their capabilities.
- Match jobs to workers based on job type and declared requirements.
- Support asynchronous job execution and later result retrieval.
- Persist job state and results so that jobs can survive application and service restarts.
- Track worker reliability and manage capability eligibility.
- Provide a containerised development environment.
- Demonstrate practical experience with distributed systems, backend development, database design, and multiple programming languages.

### 2.2 Non-Goals

The initial implementation will not attempt to:

- Provide a graphical dashboard or frontend.
- Support arbitrary executable code supplied by requesters.
- Automatically inspect or verify worker hardware.
- Guarantee exactly-once job execution.
- Provide permanent storage for completed result payloads.
- Implement a production-grade authentication and authorisation system.
- Support unrestricted worker-to-worker communication.

## 3. Technology Stack

| Component | Technology | Purpose |
|---|---|---|
| Orchestrator | Java 25 LTS | Main application runtime |
| Backend framework | Spring Boot | HTTP API and application infrastructure |
| Build system | Gradle | Dependency and build management |
| Initial worker | Python | Demonstrate language-independent worker protocol |
| Database | Relational database; PostgreSQL proposed | Persistent system state |
| Containerisation | Docker | Isolated service execution |
| Local environment | Docker Compose | Coordinated development environment |
| API documentation | OpenAPI | Requester-facing HTTP API |
| Worker protocol | JSON over persistent connection; WebSocket proposed | Worker communication |

The worker protocol must remain independent of the implementation language. Future workers should be able to implement the same protocol without requiring changes to the orchestrator.

The exact database and worker transport implementations remain subject to confirmation.

## 4. System Architecture

### 4.1 Overview

The platform consists of three primary components:

1. **Conductor:** The central orchestration service.
2. **Workers:** Independent processes responsible for executing jobs.
3. **Database:** Persistent storage for job and worker information.

Applications interact with the conductor rather than communicating directly with workers.

Workers initiate connections to the conductor and advertise their capabilities. The conductor uses these connections to assign work and receive execution updates.

### 4.2 Conductor

The conductor is responsible for:

- Exposing the application-facing HTTP API.
- Accepting and validating job submissions.
- Persisting job information.
- Registering workers and recording their capabilities.
- Matching jobs against eligible workers.
- Managing worker capacity and job assignments.
- Dispatching jobs to workers.
- Tracking heartbeats, assignment cancellation, completion and failure.
- Applying retry policies.
- Managing worker reliability and capability eligibility.
- Retaining completed results according to the configured retention policy.
- Providing job status and result retrieval.

The conductor owns orchestration decisions. It does not implement the actual work performed by job handlers.

### 4.3 Workers

Workers are independent execution environments that connect to the conductor.

A worker is responsible for:

- Establishing and maintaining its connection to the conductor.
- Authenticating and registering itself.
- Dynamically registering its identity, capabilities, accepted requirements and execution capacity.
- Receiving assigned jobs.
- Executing the appropriate handler.
- Reporting completion and failure outcomes.
- Reporting active assignment status through heartbeats.

The initial worker implementation will use Python.

The worker runtime will manage communication and job lifecycle integration. Individual job handlers will implement the actual task-specific functionality.

Workers are independent, long-running processes. They may connect to and disconnect from the conductor without interrupting it. A disconnection removes that worker's capabilities from active availability, but does not delete submitted jobs or execution history.

### 4.4 Worker Capabilities

Workers advertise the job types they can perform and the conditions under which they accept those jobs.

For example:

```json
{
  "capabilities": {
    "process_csv": [
      {
        "requirements": {
          "record_count": {
            "type": "integer",
            "operator": "lessThanOrEqual",
            "value": 10000
          }
        }
      }
    ],
    "resize_image": [
      {
        "requirements": {}
      }
    ]
  },
  "capacity": 3
}
```

This is an illustrative registration structure, not a final protocol contract.
The exact registration payload schemas remain in the worker protocol
specification.

The conductor trusts the worker's advertised capabilities. It does not independently inspect the worker's hardware or verify its claims.

Job requirements are evaluated against the worker's advertised acceptance criteria. Multiple workers may advertise the same job type while accepting different inputs or constraints.

Every requirement declares a `type`; `operator` is optional. Without an operator,
type validation alone accepts any non-null value of that type. Operators within
one requirement and requirements within one declaration use AND semantics.
Multiple declarations for the same job type are alternatives using OR semantics.
Repeating a job type or registering multiple declarations does not create
multiple workers or additional execution capacity.

The initial supported types and operators are:

- `boolean`: `equals`, `notEquals`
- `integer` and `number`: `equals`, `notEquals`, `lessThan`,
  `lessThanOrEqual`, `greaterThan`, `greaterThanOrEqual`
- `string`: `equals`, `notEquals`, `in`, `notIn`
- `array`: `contains`, `notContains`

String comparisons use a configurable case-sensitivity setting. JSON integers
and fractional numbers are distinguished by declared type and validated by the
conductor; null, implicit incompatible conversions, unsupported types and
unsupported operators are rejected.

Matching is strict in both directions: every worker requirement must be
satisfied by the submitted job, every submitted requirement must have a
corresponding worker declaration, missing fields do not match, and extra fields
are rejected unless declared. The conductor does not infer job-specific
business logic or unadvertised worker capabilities.

Capability declarations use a shared validation and normalisation process.
The conductor validates structure, types, operator compatibility and
contradictions, rejects declarations whose accepted set can be established as
empty, and normalises supported constraints for comparison. Numeric constraints
may become ranges, disjoint ranges remain separate, and string constraints may
become accepted or excluded sets.

Normalisation and consolidation are separate:

- Normalisation identifies a declaration's accepted set.
- Containment determines whether one accepted set is encompassed by another.
- Conservative consolidation removes exact duplicates and declarations enclosed
  by a broader declaration; overlapping and disjoint declarations remain
  separate.
- Complete declarations are compared together, never as independent field
  combinations that no worker supports.

Aggressive consolidation is optional and defaults off/conservative. It may
broaden fleet candidate matches, so assignment still requires checking the
actual candidate worker's original declarations and capacity.

Original worker declarations remain associated with their workers. The derived
fleet-wide catalogue is an optimisation for finding candidates, not proof of
individual worker eligibility. Registration adds declarations to active
availability; disconnection removes them. The catalogue must be rebuildable
from original declarations.

The fleet catalogue is represented conceptually as a consolidation tree.
Broader acceptance spaces are above narrower branches. The structure follows
consolidation relationships rather than a fixed requirement-field hierarchy.
Consolidated nodes retain links to the original worker declarations that
contribute to them. Unique declarations remain separate checks or branches
when no consolidation relationship exists.

New declarations are conceptually inserted by starting at a broad applicable
consolidation and traversing toward narrower branches. The exact data structure,
insertion and traversal algorithm, and handling of ambiguous parent relationships
remain implementation/design questions.

Worker removal affects the active original declarations and requires only
affected consolidation branches to be reconsidered where possible. The exact
incremental maintenance algorithm is unresolved and is not implemented by this
design.

The conductor may inspect file metadata such as type or size, but it does not
inspect file contents or decide whether a file is valid for a domain-specific
format. The worker performs processing and content validation. File transfer
and metadata field details remain unresolved.

Worker-advertised capabilities must remain distinct from conductor-managed eligibility. Advertised capabilities are available for matching only while the worker is connected and eligible. The conductor may suspend a particular worker's ability to receive a job type without changing the worker's original registration.

Capacity is registered by the worker and used by the conductor when managing assignments. The exact capacity semantics and update mechanism remain open.

### 4.5 Database

The database is responsible for durable system state.

It will store information such as:

- Job definitions and submitted payloads.
- Job status and lifecycle timestamps.
- Execution attempts and failure information.
- Completed result payloads and their expiry information.
- Worker registrations.
- Advertised worker capabilities.
- Worker capability eligibility and suspension records.
- Relevant job and worker event history.

Live connections and currently available worker slots are runtime state rather than durable database state. They must be reconstructed or refreshed when workers reconnect.

Database transactions will be important for operations involving job assignment and capacity reservation, preventing multiple workers from being assigned the same available job.

## 5. Communication Design

### 5.1 Requester-to-Conductor Communication

Applications communicate with the conductor through a fixed HTTP API.

The initial API will support:

- Submitting jobs.
- Checking job status.
- Retrieving completed results.
- Receiving relevant job updates or completion notifications.

A job submission returns a unique job identifier rather than requiring the requester to remain connected until execution finishes.

Example:

```http
POST /api/jobs
```

Example response:

```json
{
  "job_id": "job-123",
  "status": "queued"
}
```

The requester can subsequently use the returned identifier to check the job's status and retrieve its result when available.

### 5.2 Conductor-to-Worker Communication

Worker communication will use a push-based model.

Workers establish outbound persistent connections to the conductor. The conductor dispatches assignments through these connections rather than requiring workers to poll for work.

WebSocket is the proposed transport.

The protocol will use structured messages for:

- Registration and registration responses.
- Heartbeats and cancellation.
- Assignment delivery.
- Completion and failure reports.
- Completion acknowledgements.
- Graceful disconnection.

The exact message inventory and behavior are maintained in
[the worker protocol specification](./WORKER_PROTOCOL.md). It includes
`REGISTER`, `REGISTER_ACCEPTED`, `REGISTER_REJECTED`, `HEARTBEAT`, `ASSIGN`,
`CANCEL`, `COMPLETED`, `FAILED`, `ACKNOWLEDGED` and `LEAVING`. There is no
separate assignment acceptance message and no separate progress message.

The protocol must be documented independently of the Python implementation. Its communication and registration design is described in [the worker protocol specification](./WORKER_PROTOCOL.md); that document records which details remain undecided.

Heartbeats provide worker liveness and assignment reconciliation. A worker
sends a periodic, one-way `HEARTBEAT` containing active assignment IDs, job IDs
and execution statuses. `WAITING`, `WORKING` and `CANCELLING` are supported
statuses. Completed and failed assignments are removed from the active list.
The conductor compares the report with its authoritative assignment state,
updates its worker execution view and issues `CANCEL` messages for invalid or
stale assignments. Heartbeat interval and timeout are orchestrator
configuration settings; they are not fixed protocol constants.

## 6. Job Lifecycle

The intended high-level lifecycle is:

1. A requester submits a job.
2. The conductor validates and normalises its requirements.
3. The conductor checks the fleet capability catalogue for a potential match
   using the job type and requirements.
4. The conductor persists and enqueues a potentially matching job and returns a
   job identifier. Submission does not require an idle or capacity-ready worker.
5. The job waits in the main queue until a suitable, connected and eligible
   worker becomes available; it may wait through worker disconnections.
6. The conductor reserves worker capacity and dispatches the job.
7. The worker begins executing the assignment; no separate assignment acceptance message is required.
8. The worker executes the requested handler.
9. The worker reports completion or failure.
10. The conductor records the final outcome.
11. The requester receives a completion notification and can retrieve the result.

Jobs must remain identifiable after completion, including after their result payload has expired.

Jobs waiting for an eligible, connected worker remain in the main scheduling queue for a configurable queue-expiry period. If that period expires without an eligible worker becoming available, the job is abandoned and the original requester is notified. Queue expiry is independent of the worker disconnection grace period.

Jobs have configurable expiry conditions for queue waiting. Completed-result retention remains a separate policy. An expired job is no longer executable, and its requester must be informed.

The precise state machine, expiry conditions and permitted transitions are described at a high level in [the job lifecycle specification](./JOB_LIFECYCLE.md); unresolved mechanics remain marked as open questions there.

## 7. Persistence and Result Retention

### 7.1 Persistent Jobs

Job records will be persisted so that the conductor can recover job state after a restart.

The requester does not need to remain connected while a job is executing. It can reconnect later and retrieve the current status or completed result.

Jobs remain persisted while waiting for suitable workers. A worker disconnection does not automatically fail an assigned job or delete its execution history. On reconnect, a worker may report outstanding assignment status; unfinished work may continue and completed results may be submitted if the assignment remains valid.

The conductor is authoritative over assignment ownership and job state. Assignment IDs identify assignments, and attempt numbers distinguish execution attempts. A stale assignment must not overwrite or complete a job after it has been reassigned.

### 7.2 Result Retention

Completed results will be stored temporarily rather than retained indefinitely.

Every completed result will have an expiry time calculated from its completion
time using the orchestrator-configured result retention duration.

The intended policy is:

- A result is stored when a worker reports successful completion.
- The conductor validates the assignment and stores the result before sending
  `ACKNOWLEDGED` for that assignment.
- Workers retain pending completion results and retransmit `COMPLETED` on the
  heartbeat interval until acknowledgement is received.
- If acknowledgement is lost, retransmission is acknowledged and is not treated
  as a new completion.
- Multiple valid results for the same still-valid assignment replace the stored
  result before requester delivery; the newest result wins.
- Once delivered to the requester, later results for that assignment are
  discarded.
- Results for invalidated or superseded assignments are always discarded.
- The conductor attempts to deliver the result to the requester.
- The requester can retrieve the result through a status check while it remains available.
- Successful initial delivery does not remove the result immediately.
- Result retention duration is an orchestrator configuration setting.
- Failed delivery does not extend the result's expiry.
- Retrieving a result does not reset its expiry.
- Expired result payloads are deleted regardless of whether they have been collected.

The job record itself remains after the result payload is removed.

The system should distinguish between a job being completed and its result still being available.

### 7.3 Cleanup

A background cleanup process will identify and delete expired result payloads.

The cleanup process must not delete the associated job history or final job status.

## 8. Reliability and Failure Handling

The system must account for failures across the conductor, workers and database.

### 8.1 Execution Guarantees

The platform will initially provide at-least-once execution semantics.

A worker may execute a job even if the conductor does not successfully record its completion. In such cases, the job may be reassigned and executed again.

Exactly-once execution cannot be guaranteed through database persistence alone.

Handlers should therefore be designed to tolerate duplicate execution where practical.

### 8.2 Job Failures

Job failures and worker reliability failures must be treated separately.

A job may fail because of invalid input, an external dependency, or an expected handler error. These failures should affect the job's outcome and retry policy, not automatically damage the worker's reliability record.

Unexpected worker crashes, invalid protocol behaviour and repeated execution timeouts may indicate worker reliability problems.

The conductor should track reliability per worker and job type, allowing an individual capability to be suspended without globally banning the worker.

Worker-supplied failure information is opaque to the conductor. The conductor
controls whether a failed job is retried. A retry receives a new assignment ID
while retaining the original job ID. Failed jobs permitted to retry return to
the back of the main queue. The retry limit is configured at orchestrator
startup.

### 8.3 Restart Recovery

The conductor must restore persisted job and assignment state after restart and reconcile that state with workers that reconnect.

**Normal recovery**

- Workers repeatedly attempt to register with the conductor while it is unavailable.
- The conductor attempts to restore its previous state from persistent storage.
- Workers reconnect and register using their existing identities.
- The conductor reconciles outstanding worker assignments against the restored job state.
- Normal scheduling resumes only after recovery is successful.

**Failed recovery**

- If restoring the previous state fails, the conductor raises a recovery-failure flag.
- While this flag is active, newly registering workers must not receive new jobs.
- Workers registering during this process are instructed to cancel all outstanding assignments and executions.
- Queued and unassigned jobs are marked as failed.
- Requesters are notified that their jobs have failed.
- Previously completed job history is preserved.
- The system returns to normal operation only after the recovery flush has completed.

Cancellation is cooperative. The conductor must invalidate affected assignments independently of whether a worker acknowledges or stops promptly, and late or stale results cannot be accepted. Worker assignment reporting and reconciliation occur through heartbeats or reconnect/registration information as determined by the protocol design.

This describes recovery outcomes and sequencing, not exact persistence formats, failure flags, heartbeat or registration payloads, or notification delivery. Those remain implementation and protocol decisions. Assignment IDs and attempt numbers allow stale updates to be rejected after reassignment. See the [job lifecycle specification](./JOB_LIFECYCLE.md) and [worker protocol specification](./WORKER_PROTOCOL.md) for related principles and open questions.

## 9. Dynamic Worker Registration and Availability

Workers are independent, long-running processes that can connect to and disconnect from the conductor without interrupting the conductor.

On connection, workers dynamically register their identity, capabilities, accepted requirements and execution capacity. Whether and how registration can be updated while connected remains to be defined.

Workers connect to the conductor's configured WebSocket endpoint, send
`REGISTER` as the first application-level message, and retry registration every
few seconds until accepted or rejected. A successful registration using an
existing worker ID replaces that worker's previous connection. Registration of
a different worker does not disturb existing workers, and invalid registration
does not displace an existing connection. Messages from a superseded connection
are no longer accepted as worker messages. Worker identity persists across
connections.

New workers authenticate with the orchestrator registration passkey. Returning
workers authenticate using their worker ID and key. An expired key may be
replaced after successful registration-passkey authentication. The replacement
is confirmed only after the worker proves possession of it by using it to
authenticate.

Advertised capabilities are available for job matching only while their worker is connected and eligible to accept work. The conductor controls eligibility separately from the worker's advertised registration.

Disconnecting a worker removes its capabilities from active availability but does not delete submitted jobs or execution history. Jobs that have no suitable available worker remain persisted and may wait for a worker to reconnect or for another suitable worker to become available.

If a worker disconnects while executing a job, the conductor starts a configurable reconnection grace period. If the worker reconnects within that period while the assignment is still authoritative, it may continue executing or submit a completed result. If the grace period expires before reconnection, the assignment is invalidated and the job returns to the back of the main scheduling queue for normal eligibility-based scheduling. Recovered jobs receive no special priority.

The scheduler assigns jobs to eligible, connected workers based on their advertised capabilities, job requirements and available capacity. If a valid assignment is reassigned, the conductor instructs the original worker to cancel it. The worker must not be able to submit a result for an assignment that is no longer authoritative. Assignment identifiers or generations distinguish previous assignments from the current assignment and prevent stale results from being accepted.

An intentionally disconnecting worker sends `LEAVING` with an empty payload.
The conductor immediately removes the worker's active capabilities and treats
it as disconnected. `LEAVING` needs no complicated acknowledgement; if lost,
heartbeat timeout handling detects the disconnection.

Jobs waiting for an eligible worker have a configurable queue-expiry period. If no eligible worker becomes available before expiry, the job is abandoned and the original requester is notified. Queue expiry is separate from, and must not replace, the worker disconnection grace period.

Jobs have configurable queue-expiry and worker-reconnection grace conditions. Exact timeout durations are unresolved. The exact expiry evaluation and requester notification mechanisms remain open design questions.

The [worker protocol specification](./WORKER_PROTOCOL.md) and [job lifecycle specification](./JOB_LIFECYCLE.md) expand these principles without defining unresolved protocol or recovery mechanics.

## 10. Initial Repository Structure

The initial repository will be a monorepo containing the conductor, worker implementations, shared protocol documentation and project documentation.

Proposed structure:

```text
job-orchestrator/
├── conductor/
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/
│   │   │   └── resources/
│   │   └── test/
│   │       └── java/
│   ├── build.gradle
│   └── settings.gradle
│
├── workers/
│   └── python/
│       ├── src/
│       │   └── worker/
│       ├── tests/
│       ├── pyproject.toml
│       └── Dockerfile
│
├── shared/
│   └── protocols/
│       └── README.md
│
├── docs/
│   ├── TDD.md
│   ├── ARCHITECTURE.md
│   ├── API_SPECIFICATION.md
│   ├── DATA_MODEL.md
│   ├── JOB_LIFECYCLE.md
│   └── WORKER_PROTOCOL.md
│
├── docker-compose.yml
├── .env.example
├── .gitignore
├── README.md
└── AGENTS.md
```

This structure is a starting point. Directories may be adjusted as implementation requirements become clearer.

## 11. Initial Implementation Scope

The first commit establishes the development environment and repository foundation.

### 11.1 Included

- Initialise the monorepo.
- Create the Java 25 Spring Boot conductor project.
- Configure Gradle and its dependency management.
- Create the initial Python worker package.
- Configure Python dependency management.
- Create Dockerfiles for the application components.
- Create a Docker Compose development environment.
- Configure the database service and application connection settings.
- Add environment variable templates.
- Establish basic application and test package structures.
- Add initial project documentation.
- Configure basic build and development commands.

### 11.2 Excluded

The first commit does not need to implement:

- Job submission or retrieval.
- Job scheduling or dispatch.
- Worker registration or authentication.
- Worker capability matching.
- Job execution.
- Result delivery or retention.
- Retry and recovery logic.
- Worker reliability tracking.
- A frontend or dashboard.

The initial projects should build successfully, dependencies should install, and the development infrastructure should be capable of starting. Functional orchestration is outside this commit's scope.

## 12. Development and Testing Approach

The project will use separate test suites for the conductor and worker implementations.

The conductor will use Java testing tools integrated with Gradle and Spring Boot.

The Python worker will use a Python testing framework configured through its project dependency management.

Future testing will include:

- Unit tests for individual components.
- Integration tests for database interactions.
- Protocol tests between conductor and workers.
- Containerised integration tests.
- Failure and recovery tests.
- End-to-end job submission and retrieval tests.

The initial boilerplate should establish test locations and basic test execution commands without requiring comprehensive application behaviour.

## 13. Security Considerations

The initial worker authentication design uses two separate credentials:

- An orchestrator registration passkey shared for worker admission.
- Individual worker authentication keys issued to and used by workers.

Worker authentication keys expire based on their creation time. Valid keys are
retained across reconnection, while an expired key is replaced after
registration-passkey authentication.

The replacement key is considered confirmed when the worker subsequently uses
it successfully to authenticate.

Secrets must be provided through environment configuration and must not be committed to source control.

The system must not expose database credentials or internal connection details through its public API.

A production authentication and authorisation model will be designed separately.

## 14. Future Development Milestones

The anticipated implementation order is:

1. **Repository foundation:** Tooling, project structure, containers and database configuration.
2. **Worker connectivity:** Establish worker connections, authentication and registration.
3. **Capability management:** Advertise, store and evaluate worker capabilities.
4. **Job submission:** Implement requester-facing job submission and persistence.
5. **Job dispatch:** Implement scheduling, capacity reservation and assignment delivery.
6. **Job execution:** Implement the Python worker runtime and initial handlers.
7. **Result management:** Implement completion, notification, retrieval and expiry.
8. **Reliability:** Implement retries, failure classification and worker capability suspension.
9. **Recovery:** Implement restart handling and interrupted assignment recovery.
10. **Additional worker runtime:** Introduce another language implementation to demonstrate protocol independence.

---

## 15. Open Decisions

The following decisions remain provisional or require further design.

| Topic | Current position |
|---|---|
| Database engine | PostgreSQL recommended; confirmation pending |
| Worker transport | Persistent WebSocket connection to the configured conductor endpoint |
| Capability declaration payload | Exact wire fields for jobs, declarations and requirements remain to be formalized |
| Aggregation storage and rebuild mechanism | Fleet catalogue derivation and persistence details remain to be designed |
| File metadata fields | Exact metadata names and file transfer representation remain to be defined |
| Worker result delivery acknowledgement | `ACKNOWLEDGED` by assignment ID; retransmission and replacement behavior established |
| Job retry policy | Conductor-controlled; configurable startup retry limit; exact backoff and terminal-state mechanics remain open |
| Queue-expiry duration and requester notification mechanism | Configurable setting; exact duration and mechanism to be defined |
| Worker disconnection reconnection grace | Configurable setting; exact duration to be defined |
| Assignment validity, stale-result rejection and recovery | Assignment and generation identifiers required; lease and reassignment mechanics to be defined |
| Heartbeat interval and timeout | Configurable; exact values to be defined |
| Cancellation for unresponsive workers | Handling workers that do not stop promptly remains to be defined |
| Recovery-failure state and flush tracking | Recovery-failure flag and flush completion representation to be defined |
| Recovery requester failure notification | Notification delivery and acknowledgement mechanism to be defined |
| Registration update and capacity reporting semantics | To be defined |
| Connection liveness and registration reconnection semantics | Heartbeat timeout and reconnection grace are configurable; exact implementation to be defined |
| Result retention duration | Configurable; exact duration to be defined |
| Worker payload schemas | Exact `ASSIGN.payload`, `ASSIGN.jobType`, `FAILED.failure` and formal JSON schemas remain open |
| Future worker language | C++ is a possible later addition |

These decisions should be resolved before implementing the features that depend on them. They do not prevent the initial repository foundation from being created.


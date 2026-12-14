# Technical Design Document
## Distributed Job Orchestration Platform

**Document status:** Draft  
**Version:** 0.1  
**Project status:** Initial repository setup  
**Last updated:** 7 December 2026

---

## 1. Purpose

This document describes the technical design of a distributed job orchestration platform.

The platform will provide a central service through which applications can submit Requests for Jobs to be executed by independently running worker processes. Workers will advertise the types of Jobs they can execute and the conditions under which they can accept them. The orchestrator will match Requests to eligible workers, manage execution, and make completed results available to the requesting application.

The initial implementation is intended to establish the repository structure, development environment, tooling and foundational project configuration. It is not expected to provide a functional orchestration system in its first commit.

This document describes both the intended architecture and the scope of the initial implementation.

## 2. Goals and Non-Goals

### 2.1 Goals

The project aims to:

- Provide a reusable job orchestration service independent of the language used to implement individual workers.
- Allow multiple independent workers to register and advertise their capabilities.
- Match Requests to workers based on Job type and declared requirements.
- Support asynchronous Request execution and later result retrieval.
- Persist Request state and results so that Requests can survive application and service restarts.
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
| Database | PostgreSQL | Persistent system state |
| Containerisation | Docker | Isolated service execution |
| Local environment | Docker Compose | Coordinated development environment |
| API documentation | OpenAPI | Requester-facing HTTP API |
| Worker protocol | JSON over persistent WebSocket connection | Worker communication |

The worker protocol must remain independent of the implementation language. Future workers should be able to implement the same protocol without requiring changes to the orchestrator.

PostgreSQL is the selected database. WebSocket transport and the single
configured worker endpoint are confirmed.

## 4. System Architecture

### 4.1 Overview

The platform consists of three primary components:

1. **Conductor:** The central orchestration service.
2. **Workers:** Independent processes responsible for executing jobs.
3. **Database:** Persistent storage for Request, Job and worker information.

Applications interact with the conductor rather than communicating directly with workers.

Workers initiate connections to the conductor and advertise their capabilities. The conductor uses these connections to assign work and receive execution updates.

### 4.2 Conductor

The conductor is responsible for:

- Exposing the application-facing HTTP API.
- Accepting and validating Request submissions.
- Persisting Request and Job information.
- Registering workers and recording persistent worker identity and credential information.
- Matching Requests against eligible workers.
- Managing worker capacity and Assignments.
- Dispatching Requests to Workers as Assignments.
- Tracking heartbeats, assignment cancellation, completion and failure.
- Applying retry policies.
- Managing worker reliability and capability eligibility.
- Retaining completed results according to the configured retention policy.
- Providing Request status and result retrieval.

The conductor owns orchestration decisions. It does not implement the actual work performed by job handlers.

### 4.3 Workers

Workers are independent execution environments that connect to the conductor.

A worker is responsible for:

- Establishing and maintaining its connection to the conductor.
- Authenticating and registering itself.
- Dynamically registering its identity, capabilities, accepted requirements and execution capacity.
- Receiving Assignments from the conductor.
- Executing the handler for the assigned Job.
- Reporting completion and failure outcomes.
- Reporting execution-slot status through heartbeats.

The initial worker implementation will use Python.

The worker runtime will manage communication and job lifecycle integration. Individual job handlers will implement the actual task-specific functionality.

Workers are independent, long-running processes. They may connect to and disconnect from the conductor without interrupting it. A disconnection removes that worker's advertised capabilities and registered execution capacity from active availability, but does not delete submitted Requests or execution history. Historical worker identity and records remain preserved.

### 4.4 Worker Capabilities

Workers advertise the job types they can perform and the conditions under which they accept those jobs.

For example:

```json
{
  "jobs": [
    {
      "name": "process_csv",
      "requirements": {
        "record_count": {
          "type": "integer",
          "operators": [
            {
              "operator": "lessThanOrEqual",
              "value": 10000
            }
          ],
        }
      }
    },
    {
      "name": "resize_image",
      "requirements": {}
    }
  ],
  "count": 3,
  "versions": ["1.0", "1.1"],
  "passkey": "registration-passkey"
}
```

Returning workers additionally supply `id` and `key`. New workers omit those
optional fields.

This is a registration example, not a complete implementation specification.
The formal field definitions and registration rules remain in the [worker
protocol specification](./WORKER_PROTOCOL.md).

The conductor trusts the worker's advertised capabilities. It does not independently inspect the worker's hardware or verify its claims.

Job requirements are evaluated against the worker's advertised acceptance criteria. Multiple workers may advertise the same job type while accepting different inputs or constraints.

Every requirement declares a `type`; `operator` is optional. Without an operator,
type validation alone accepts any non-null value of that type. Operators within
one requirement and requirements within one declaration use AND semantics.
Multiple declarations for the same job type are alternatives using OR semantics.
Registering multiple declarations for the same Job type does not create
multiple workers or additional execution capacity. Each declaration represents
an alternative set of acceptance criteria for that Job type.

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
satisfied by the submitted Request, every submitted requirement must have a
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

Worker execution capacity is registered in `count` as a required positive
integer. Registration supplies a complete replacement of the worker's
advertised capabilities and capacity, including on reconnection. Changes to
capabilities or capacity require the worker to register again; heartbeats do
not modify declarations. Requirement validation and normalisation follow the
capability and requirement rules, while the exact internal implementation
remains open.

Job definitions and their associated requirement metadata are persistent. As Workers register their capability declarations, the conductor accumulates and updates the requirements associated with each Job, including requirement names, types and mandatory status. Mandatory status is derived from the current and previous Worker declarations. This metadata remains stored even when Workers disconnect. It is distinct from the runtime fleet capability catalogue, which is derived from the declarations of currently connected Workers and is used to determine which Jobs the active fleet can potentially accept.

### 4.5 Database

The database is responsible for durable system state.

Persistent information includes Job definitions, submitted Request payloads,
Request status and lifecycle timestamps, Assignment history and outcome
information, completed result information and expiry information, and persistent
Worker identity records. Persistent Worker information includes authentication
key hashes and expiry information, including pending replacement key information,
optional Worker names, creation and last-seen information, removal information
and historical Assignments.

The following information is runtime-only:

- Active WebSocket connections.
- Current Worker capability declarations.
- Current registered Worker capacity.
- Heartbeat slot state.
- The derived fleet capability catalogue and consolidation structure.
- Other transient scheduling state.

The conductor rebuilds active capability information as Workers register.
Registered capability declarations and capacity are not durable historical
registration data. Worker declarations are replaced on re-registration.

Persistence of conductor-managed capability eligibility or suspension decisions
remains unresolved.

Database transactions will be important for operations involving Assignment creation and capacity reservation, preventing multiple workers from be assigned the same available Request.

## 5. Communication Design

### 5.1 Requester-to-Conductor Communication

Applications communicate with the conductor through a fixed HTTP API.

The initial API will support:

- Submitting Requests for Jobs.
- Checking Request status.
- Retrieving completed results.
- Receiving relevant job updates or completion notifications.

A Request submission returns a unique request identifier rather than requiring the requester to remain connected until execution finishes.

Example:

```http
POST /api/jobs
```

Example response:

```json
{
  "request_id": "request-123",
  "status": "queued"
}
```

The requester can subsequently use the returned identifier to check the Request's status and retrieve its result when available.

### 5.2 Conductor-to-Worker Communication

Worker communication will use a push-based model.

The conductor exposes one configured WebSocket endpoint. Each worker establishes
its own outbound persistent connection to that endpoint. The connection is used
for all subsequent communication between that worker and the conductor; the
conductor dispatches assignments through it rather than requiring workers to poll
for work.

Protocol versions use the `X.x` format. A major version change (`X`) is not
backwards-compatible, while a minor version change (`x`) is
backwards-compatible. The conductor and worker negotiate a mutually supported
version during registration, and negotiation occurs again on every new
connection.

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
sends a periodic, one-way `HEARTBEAT` containing the state of every execution
slot in a `slots` collection. A slot includes its status and a required
`metrics` collection; occupied slots also include `requestId` and `assignmentId`.
Waiting slots are reported as `WAITING`. `WORKING` and `CANCELLING` describe
occupied slots. Completed and failed assignments are removed from the slot
collection and reported through dedicated protocol messages.

The conductor treats worker-reported state as reconciliation information, not
as authoritative truth, and compares it with its own assignment records. It
issues `CANCEL` messages for invalid or stale assignments. Heartbeats do not
independently trigger scheduling checks. Scheduling checks occur on worker
registration after the first heartbeat, Assignment completion and new Request submission.
Heartbeat interval, timeout and reconnection grace period are orchestrator
configuration settings; they are not fixed protocol constants.

## 6. Request and Assignment Lifecycle

The intended high-level lifecycle is:

1. A requester submits a Request for a Job.
2. The conductor validates and normalises its requirements.
3. The conductor checks the fleet capability catalogue for a potential match
   using the job type and requirements.
4. The conductor persists and enqueues a Request for a potentially matching Job and returns a
   request identifier. Submission does not require an idle or capacity-ready worker.
5. The Request waits in the main queue until a suitable, connected and eligible
   worker becomes available; it may wait through worker disconnections.
6. The conductor reserves worker capacity and dispatches an Assignment.
7. The worker begins executing the assignment; no separate assignment acceptance message is required.
8. The worker executes the requested handler.
9. The worker reports completion or failure.
10. The conductor records the final Request outcome when a successful result is selected or no further retry is permitted.
11. The requester receives a completion notification and can retrieve the result.

Requests must remain identifiable after completion, including after their result payload has expired.

Requests waiting for an eligible, connected worker remain in the main scheduling queue for a configurable queue-expiry period. If that period expires without an eligible worker becoming available, the Request status becomes `FAILED`, with queue expiry recorded as the failure reason. Queue expiry is independent of the worker disconnection grace period. Persistent Request statuses do not include `ABANDONED` or `TIMED_OUT`.

Requests have configurable expiry conditions for queue waiting. Completed-result retention remains a separate policy. An expired Request is no longer executable, and its requester must be informed.

The precise state machine, expiry conditions and permitted transitions are described at a high level in [the job lifecycle specification](./JOB_LIFECYCLE.md); unresolved mechanics remain marked as open questions there.

When a Request is submitted, the conductor first validates the supplied requirements against the stored definition of the requested Job. It then normalises the requirements and checks the resulting specification against the runtime fleet capability catalogue. This precheck determines whether the active fleet has a potential capability match; it does not check current Worker availability or execution capacity. Requests that pass the applicable checks can be accepted into the queue, with actual Worker eligibility and capacity evaluated when scheduling occurs.

## 7. Persistence and Result Retention

### 7.1 Persistent Requests

Request records will be persisted so that the conductor can recover Request state after a restart.

The requester does not need to remain connected while a Request is executing. It can reconnect later and retrieve the current status or completed result.

Requests remain persisted while waiting for suitable workers. A worker disconnection does not automatically fail an assigned Request or delete its execution history. On reconnect, a worker may report outstanding Assignment status; unfinished work may continue and completed results may be submitted if the Assignment remains valid.

The conductor is authoritative over Assignment ownership and Request state.
Persistent Request statuses are `QUEUED`, `RUNNING`, `SUCCEEDED` and `FAILED`.
Persistent Assignment statuses are `RUNNING`, `SUCCEEDED`, `FAILED` and
`CANCELED`.

`assignmentId` identifies each individual execution attempt and uses
`<requestId>_<incrementing number>`. The incrementing number is per Request and
persistent across conductor restarts. Each retry receives a new Assignment ID
while retaining the original Request ID. No separate protocol attempt identifier
is introduced. The exact database representation remains an implementation detail.
A stale Assignment must not overwrite or complete a Request after it has been
reassigned.

### 7.2 Result Retention

Completed results will be stored temporarily rather than retained indefinitely.

Every completed result will have an expiry time calculated from its completion
time using the orchestrator-configured result retention duration.

The intended policy is:

- A result is stored when a worker reports successful completion.
- The conductor validates the assignment and stores the result before sending
  `ACKNOWLEDGED` for that assignment.
- Workers retain pending `COMPLETED` and `FAILED` outcomes and retransmit the
  original outcome until acknowledgement is received.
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
- Result retention duration is an orchestrator configuration setting through a multiplier of replyAfter polling time.
- Failed delivery does not extend the result's expiry.
- Retrieving a result does not reset its expiry.
- Expired result payloads are deleted regardless of whether they have been collected.

The Request record itself remains after the result payload is removed.

The system should distinguish between a Request being completed and its result still being available.

When a Worker reports an Assignment outcome, the conductor validates it against the authoritative Request and Assignment records. An ACKNOWLEDGED response confirms that the conductor has handled the outcome message; it does not indicate that the requester has received or collected the result. The requester retrieves the Request's current status and, when available, its result or failure information through the HTTP API. Result retention is governed separately by the configured retention policy and is not extended by retrieval or delivery attempts.

### 7.3 Cleanup

A background cleanup process will identify and delete expired result payloads.

The cleanup process must not delete the associated Request history or final Request status.

## 8. Reliability and Failure Handling

The system must account for failures across the conductor, workers and database.

### 8.1 Execution Guarantees

The platform will initially provide at-least-once execution semantics.

A Worker may complete an Assignment even if the conductor does not successfully
record its completion. In such cases, the Request may be reassigned to another
Worker, potentially resulting in the Request being executed more than once if not cancelled in time.

Exactly-once execution cannot be guaranteed through database persistence alone.

Handlers should therefore be designed to tolerate duplicate execution where practical.

### 8.2 Request Failures

Request failures and worker reliability failures must be treated separately.

A Request may fail because of invalid input, an external dependency, or an expected handler error. These failures should affect the Request's outcome and retry policy, not automatically damage the worker's reliability record.

Unexpected worker crashes, invalid protocol behaviour and repeated execution timeouts may indicate worker reliability problems.

The conductor should track reliability per worker and job type, allowing an individual capability to be suspended without globally banning the worker.

Worker-supplied failure information is opaque to the conductor. A worker-reported
failed execution makes that Assignment `FAILED`. The conductor controls whether
the Request is retried. If retries remain, the Request returns to `QUEUED` and
the retry goes to the back of the main queue with a new Assignment ID while
retaining the original Request ID. The retry limit is configured at orchestrator
startup. A failed Assignment does not necessarily mean that the Request has failed.

### 8.3 Restart Recovery

The conductor must restore persisted Request and Assignment state after restart and reconcile that state with workers that reconnect.

**Normal recovery after conductor restart**

- Restore persistent state.
- Reconstruct the in-memory Request queue from active Requests ordered by
  `createdAt`; exact previous queue ordering is not required.
- Make outstanding Requests available for reassignment rather than waiting for
  their previous Workers to reconnect.
- Do not perform capability prechecks on recovered Requests before Workers
  reconnect.
- As Workers register and send their first heartbeat, reconcile reported
  Assignments against authoritative persistent records.
- If another Worker has not already received the Request, restore the original
  Assignment, retain its original Assignment ID and remove the Request from the
  reconstructed queue.
- If another Worker has already received the Request, invalidate the old
  Assignment, mark it `CANCELED`, and send `CANCEL` to the reconnecting Worker.

**Failed recovery**

- Outstanding Assignments are invalidated and become `CANCELED`.
- Their associated Requests become `FAILED` if their outcomes have not already
  been accepted.
- Queued and unassigned Requests become `FAILED`.
- Previously completed Requests, accepted outcomes and their history are preserved.
- Requesters are notified through the eventual requester notification mechanism.

Cancellation uses the existing `CANCEL` protocol message for each affected
Assignment; no bulk cancellation message or separate protocol operation is
introduced. Cancellation remains cooperative, but conductor-side invalidation
is authoritative regardless of whether the Worker stops promptly. Late or stale
results must not be accepted.

This describes recovery outcomes and sequencing. Recovery-failure flag tracking,
flush completion, unresponsive Worker handling and requester notification delivery
remain open implementation and design questions. See the [job lifecycle
specification](./JOB_LIFECYCLE.md) and [worker protocol
specification](./WORKER_PROTOCOL.md) for the established protocol principles.

## 9. Dynamic Worker Registration and Availability

Workers are independent, long-running processes that can connect to and disconnect from the conductor without interrupting the conductor.

On connection, workers dynamically register their identity, capabilities,
accepted requirements and execution capacity. Registration supplies a complete
replacement of advertised capabilities and capacity, including on reconnection.
Changes require the Worker to register again; heartbeats do not update
registration declarations.

Workers connect to the conductor's configured WebSocket endpoint and send
`REGISTER` as the first application-level message. If registration cannot be
completed because of a connection failure or missing response, the worker may
retry registration. A `REGISTER_REJECTED` response ends that registration
attempt; whether another attempt is appropriate depends on the rejection reason.
Registration retry timing remains an implementation or operational decision
and is not specified. A successful registration using an
existing worker ID replaces that worker's previous connection. Registration of
a different worker does not disturb existing workers, and invalid registration
does not displace an existing connection. Messages from a superseded connection
are no longer accepted as worker messages. Worker identity persists across
connections.

The orchestrator registration passkey is the actual security credential and is
required for every Worker registration, including returning Workers. A new
Worker supplies the passkey and receives a new worker ID and authentication key.

A returning Worker supplies its existing worker ID and Worker key to identify
its persistent identity, historical Assignments and statistics, and supplies the
registration passkey to authenticate the registration. Possession of a Worker
key alone does not grant registration or conductor access.

A valid registration passkey is required regardless of whether the Worker key
is valid, expired or being replaced. An expired Worker key does not prevent a
returning Worker from registering under its existing identity. Worker-key expiry
and rotation are credential hygiene and identity-continuity mechanisms, not the
primary security mechanism.

If a replacement Worker key is lost in transit, the Worker can register again
with its existing identity information and the registration passkey so the
conductor can issue another replacement key. The Worker does not need to create
a new identity because of expiry or a lost replacement.

Advertised capabilities are available for job matching only while their worker is connected and eligible to accept work. The conductor controls eligibility separately from the worker's advertised registration.

Disconnecting a worker removes both its advertised capabilities and its
registered execution capacity from active availability, but does not delete
submitted Requests or execution history. Historical worker identity and records
remain preserved. Requests that have no suitable available worker remain persisted
and may wait for a worker to reconnect or for another suitable worker to become
available.

If a Worker disconnects while executing a Request, the conductor starts a
configurable reconnection grace period. If the Worker reconnects within that
period while the Assignment is still authoritative, it may continue executing
or submit a completed result. If the grace period expires before reconnection,
the Assignment becomes `CANCELED` and the Request returns to `QUEUED` at the
back of the main scheduling queue for normal eligibility-based scheduling.
Recovered Requests receive no special priority.

The scheduler assigns Requests to eligible, connected Workers based on their
advertised capabilities, Job requirements and available capacity. If a valid
Assignment is reassigned, the conductor instructs the original Worker to cancel
it and marks the old Assignment `CANCELED`. The Worker must not submit a result
for an Assignment that is no longer authoritative. `assignmentId` distinguishes
individual execution attempts and prevents stale results from being accepted.

An intentionally disconnecting worker sends `LEAVING` with an empty payload.
The conductor immediately removes the worker's active capabilities and registered
execution capacity and treats it as disconnected. Historical worker identity and
records remain preserved. `LEAVING` needs no complicated acknowledgement; if
lost, heartbeat timeout handling detects the disconnection.

If a reconnecting worker's assignment remains authoritative and has not been
reassigned, the conductor may restore it. If reassignment has already occurred,
the old assignment is invalidated and the worker receives `CANCEL`.
Cancellation is cooperative and does not itself trigger a scheduling check.

Requests waiting for an eligible worker have a configurable queue-expiry period. If no eligible worker becomes available before expiry, the Request becomes `FAILED` with queue expiry recorded as the failure reason. Queue expiry is separate from, and must not replace, the worker disconnection grace period.

Requests have configurable queue-expiry and worker-reconnection grace conditions. Exact timeout durations are unresolved. The exact expiry evaluation and requester notification mechanisms remain open design questions.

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

- Request submission or retrieval.
- Assignment scheduling or dispatch.
- Worker registration or authentication.
- Worker capability matching.
- Request execution.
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
- End-to-end Request submission and retrieval tests.

The initial boilerplate should establish test locations and basic test execution commands without requiring comprehensive application behaviour.

## 13. Security Considerations

The initial worker authentication design uses two separate credential concepts:

- The orchestrator registration passkey, which is mandatory for worker admission
  and is the actual security credential.
- Individual Worker keys, which identify a persistent Worker identity and do not
  grant conductor access by themselves.

Worker authentication keys expire based on their creation time, subject to
configured expiry. Changing the configured expiry period does not alter the
expiry timestamps of keys already issued. Existing active and pending keys retain
their recorded expiry timestamps until they are replaced or rotated.

An expired Worker key does not prevent registration by a returning Worker when
the correct registration passkey is supplied. The Worker retains its existing
identity and may receive a replacement key. A lost replacement key can be
replaced through a later registration using the existing identity information
and the registration passkey.

For established key rotation, the configured key expiry period determines the
expiry of replacement keys. The conductor can generate and persist a pending
replacement key hash and expiry while retaining the active key. The worker
supplies the replacement key in the optional `newKey` field of subsequent
`HEARTBEAT` messages until acknowledged. Key rotation does not require
re-registration.

Once the conductor validates the pending key, promotes it to active, invalidates
the old key and successfully commits the database update, it sends
`ACKNOWLEDGED` with `passwordRotated: true`, correlated to the relevant heartbeat.
If that acknowledgement is lost, the worker continues supplying `newKey`; the
conductor recognises the already-promoted key and acknowledges it again. The
worker stops supplying `newKey` after receiving confirmation.

Secrets must be provided through environment configuration and must not be committed to source control.

The system must not expose database credentials or internal connection details through its public API.

A production authentication and authorisation model will be designed separately.

## 14. Future Development Milestones

The anticipated implementation order is:

1. **Repository foundation:** Tooling, project structure, containers and database configuration.
2. **Worker connectivity:** Establish worker connections, authentication and registration.
3. **Capability management:** Advertise and evaluate runtime worker declarations;
   persist Worker identities and historical information separately.
4. **Request submission:** Implement requester-facing Request submission and persistence.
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
| Fleet capability catalogue maintenance | Incremental insertion, removal and rebuild algorithms remain to be designed; the catalogue itself is runtime-only |
| File metadata fields | Exact metadata names and file transfer representation remain to be defined |
| Worker outcome acknowledgement | `ACKNOWLEDGED` confirms that the conductor has handled a worker outcome; requester notification and result delivery acknowledgement remain separate concerns |
| Request retry policy | Conductor-controlled; configurable startup retry limit; exact backoff and terminal-state mechanics remain open |
| Queue-expiry duration and requester notification mechanism | Configurable setting; exact duration and mechanism to be defined |
| Worker disconnection reconnection grace | Configurable setting; exact duration to be defined |
| Assignment validity and recovery | Assignment IDs, conductor-side invalidation and stale-result rejection are established; lease and reassignment mechanics beyond the documented reconciliation rules remain to be defined |
| Heartbeat interval and timeout | Configurable; exact values to be defined |
| Cancellation for unresponsive workers | Handling workers that do not stop promptly remains to be defined |
| Recovery-failure state and flush tracking | Recovery-failure flag and flush completion representation to be defined |
| Recovery requester failure notification | Notification delivery and acknowledgement mechanism to be defined |
| Result retention duration | Configurable; exact duration to be defined |
| Future worker language | C++ is a possible later addition |

These decisions should be resolved before implementing the features that depend on them. They do not prevent the initial repository foundation from being created.


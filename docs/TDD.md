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

Workers advertise the Job types they can perform and the conditions under which they accept those Jobs. Each entry in `jobs` represents an individual capability declaration. A Worker may advertise the same Job multiple times with different requirements, providing alternative acceptance criteria.

For example, a Worker might register with the following declarations:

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
          ]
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

In this example, the Worker accepts `process_csv` Requests with a `record_count` no greater than 10,000. Its `resize_image` declaration imposes no requirements of its own, so it accepts Requests with an empty requirements object.

The Worker advertises capacity for up to three concurrent Assignments through `count`.

Within a declaration, all requirements must be satisfied. Where a requirement contains multiple operators, all operators must also be satisfied. Multiple declarations for the same Job are alternatives, so satisfying any one of them is sufficient for that Worker to be eligible.

#### Requirement Normalisation

Worker declarations and incoming Request requirements use the same validation and normalisation system. Requirements are validated against their declared types and supported operators, and normalised into representations that allow the conductor to compare their accepted values.

Normalisation allows the conductor to determine relationships between acceptance criteria, including whether two declarations are equivalent, whether one declaration's accepted set is entirely contained within another, and whether their accepted sets are disjoint.

Contradictory requirements that the conductor can identify as impossible are rejected during validation. The conductor must not assume that a combination is contradictory merely because it cannot normalise or compare it.

Comparisons apply to complete declarations rather than individual fields independently. This preserves relationships between requirements and prevents consolidation from introducing combinations that no Worker actually accepts.

#### Fleet-wide Capability Consolidation

The conductor maintains a runtime fleet-wide capability catalogue, organised as a consolidation tree. The tree groups compatible declarations according to their accepted sets, allowing the conductor to build specialised validation checks for each Job.

Consolidation is based on the relationships between complete declarations. Exact duplicates and declarations whose accepted sets are entirely encompassed by broader declarations can be represented without retaining redundant checks. Partially overlapping and disjoint declarations remain separate unless they can be combined without changing the accepted space represented by the catalogue.

Each consolidation represents the combined acceptance space of the declarations beneath it. The resulting Job-specific validation checks describe the requirements that the currently connected Worker fleet can collectively accept.

These checks are used to validate incoming Requests against the active fleet's capabilities. A Request must not pass validation unless its requirements fall within the acceptance space represented by the relevant Job's checks.

The consolidation tree is a derived runtime structure rather than the source of truth for individual Worker capabilities. It must be rebuildable from the original declarations associated with connected Workers. When a Worker disconnects or re-registers, its previous declarations are removed from active availability and the affected parts of the catalogue are updated accordingly.

#### Individual Worker Eligibility

Fleet-wide validation establishes whether a Request can be handled by the active fleet. It does not establish that every Worker advertising the relevant Job can execute that particular Request.

When assigning a Request, the conductor checks individual Workers using their original declarations and current available execution capacity. A Worker is eligible only if at least one of its declarations accepts the Request's complete requirements and the Worker has available capacity.

If an eligible Worker is currently waiting, the conductor can assign the Request immediately. Otherwise, the Request is queued until a suitable connected Worker becomes available.

This keeps fleet-wide Request validation separate from individual Worker selection and ensures that consolidated checks cannot cause a Request to be assigned to a Worker that does not actually accept it.

#### Persistent Job Requirement Metadata

Job definitions and their associated requirement metadata are persistent. As Workers register their capability declarations, the conductor accumulates and updates the requirements associated with each Job, including requirement names, types and mandatory status. Mandatory status is derived from the current and previous Worker declarations.

This metadata remains stored even when Workers disconnect. It is distinct from the runtime fleet capability catalogue, which is derived from the declarations of currently connected Workers and is used to build the specialised validation checks for incoming Requests.

### 4.5 Database

The database is responsible for durable system state.

Persistent information includes Job definitions, submitted Request payloads, Request status and lifecycle timestamps, Assignment history and outcome information, completed result information and expiry information, and persistent Worker identity records. Persistent Worker information includes active authentication key hashes and expiry information, optional Worker names, creation and last-seen information, removal information and historical Assignments.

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

- Listing available and previously supported Jobs.
- Retrieving Job requirement metadata and current acceptance checks.
- Submitting Requests for Jobs.
- Checking Request status and retrieving completed results or failure information.
- Cancelling Requests.

Request submission returns a unique Request identifier rather than requiring the requester to remain connected until execution finishes.

Example:

```http
POST /requests
```

Example response:

```json
{
  "requestId": "request-123",
  "status": "QUEUED"
}
```

The requester can subsequently use the returned identifier to check the Request's current status and retrieve its result or failure information when available. The initial API uses polling for status updates and result retrieval. Push notifications, such as webhooks, may be considered as a future extension.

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
2. The conductor validates and normalises its requirements using the Job's current consolidated validation checks, derived from active Worker declarations.
3. If validation succeeds, the conductor checks whether any currently waiting Worker is eligible to perform the Request. Individual Worker eligibility is determined using the original Worker declarations and available execution capacity.
4. If a suitable Worker is waiting, the conductor persists the Request and immediately creates and dispatches an Assignment to that Worker.
5. If no suitable Worker is currently waiting, the conductor persists the Request and adds it to the main scheduling queue.
6. Queued Requests remain in the main queue until a suitable, connected and eligible Worker becomes available. Scheduling checks occur when a Worker registers and sends its first heartbeat, when an Assignment completes, and when a new Request is submitted.
7. When a suitable Worker becomes available, the conductor reserves its capacity and dispatches an Assignment.
8. The Worker begins executing the Assignment; no separate Assignment acceptance message is required.
9. The Worker executes the requested handler.
10. The Worker reports completion or failure.
11. The conductor records the outcome and updates the Request status. If retries remain after a failed Assignment, the Request returns to the back of the main queue with a new Assignment.
12. The requester can retrieve the Request's current status and available result or failure information through the HTTP API.

Requests must remain identifiable after completion, including after their result payload has expired.

Requests waiting for an eligible, connected Worker remain in the main scheduling queue for a configurable queue-expiry period. If that period expires without an eligible Worker becoming available, the Request status becomes `FAILED`, with queue expiry recorded as the failure reason. Queue expiry is independent of the Worker disconnection grace period. Persistent Request statuses do not include `ABANDONED` or `TIMED_OUT`.

Requests have configurable expiry conditions for queue waiting. Completed-result retention remains a separate policy. An expired Request is no longer executable, and its requester must be informed.

The precise state machine, expiry conditions and permitted transitions are described at a high level in [the job lifecycle specification](./JOB_LIFECYCLE.md); unresolved mechanics remain marked as open questions there.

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

Result strings are retained permanently as part of the Assignment's historical record.

Result files are stored temporarily. Their contents have an expiry time calculated from their Assignment completion time using the orchestrator-configured file retention policy.

The intended policy is:

- An outcome is stored when a Worker reports successful completion or failure and the conductor validates it against the authoritative Request and Assignment records.
- The conductor stores the outcome before sending `ACKNOWLEDGED` for that Assignment.
- Workers retain pending `COMPLETED` and `FAILED` outcomes and retransmit the original outcome until acknowledgement is received.
- If acknowledgement is lost, retransmission is acknowledged and is not treated as a new outcome.
- Multiple valid outcomes for the same still-valid Assignment replace the stored outcome before requester retrieval; the newest outcome wins.
- Once the requester has retrieved the outcome, later outcomes for that Assignment are discarded.
- Outcomes from invalidated or superseded Assignments are always discarded.
- The requester can retrieve the outcome through a status check. Result strings remain available permanently, while file contents are available only until their retention period expires.
- File retention duration is an orchestrator configuration setting expressed as a multiplier of the `replyAfter` polling interval. The exact multiplier remains to be defined.
- Retrieving an outcome does not reset or extend file retention.
- Expired file contents are deleted regardless of whether they have been collected.

The Request and Assignment records themselves remain after file contents are removed. Associated result summaries and output-file metadata are retained for historical and diagnostic purposes.

The system should distinguish between a Request being completed and its result files still being available.

When a Worker reports an Assignment outcome, the conductor validates it against the authoritative Request and Assignment records. An `ACKNOWLEDGED` response confirms that the conductor has handled the outcome message; it does not indicate that the requester has received or collected the outcome. The requester retrieves the Request's current status and, when available, its result or failure information through the HTTP API. File retention is governed separately by the configured retention policy and is not extended by retrieval.

### 7.3 Cleanup

A background cleanup process will identify and delete expired result-file contents.

The cleanup process must not delete permanently retained result strings, associated Request history, final Request status or output-file metadata.

## 8. Reliability and Failure Handling

The system must account for failures across the conductor, workers and database.

### 8.1. Execution Guarantees

The platform provides guarantees around Request tracking, Assignment authority and outcome handling, but does not guarantee that a Request will execute exactly once or successfully complete.

- **Request persistence:** Accepted Requests are stored persistently by the conductor. Their status and execution history can be recovered after a conductor restart.
- **Assignment identity:** Each execution attempt receives a unique Assignment ID. Retries and reassignment create new Assignments while retaining the original Request ID.
- **Assignment authority:** The conductor maintains the authoritative state of each Assignment. Outcomes from Assignments that have been invalidated, superseded or otherwise ceased to be authoritative are discarded and cannot overwrite the current Request outcome.
- **Outcome acknowledgement:** Workers retain and retransmit COMPLETED and FAILED messages until they receive an acknowledgement. The conductor acknowledges an outcome after handling it, and repeated submissions of an already-handled outcome are acknowledged without recording it again as a new outcome.
- **Bounded retries:** The conductor applies the configured retry limit when an Assignment fails. Once no further attempts are permitted, the Request is marked FAILED.
- **Execution uncertainty:** A Worker may execute a task without the conductor successfully recording its outcome. For example, a Worker may finish executing an Assignment but lose its connection before the outcome is acknowledged. Depending on subsequent recovery and reassignment, the same Request may therefore be executed more than once.

These guarantees do not prevent duplicate execution, guarantee that every accepted Request will be executed, or guarantee successful completion. Workers should be designed to tolerate duplicate execution where practical, and Requesters should use the Request ID to track the overall outcome rather than treating an individual Assignment as the Request itself.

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

### 8.3. Restart Recovery

The conductor must restore persisted Request and Assignment state after restart and reconcile that state with Workers that reconnect.

**Normal recovery after conductor restart**

- Restore persistent state.
- Reconstruct the in-memory Request queue from active Requests ordered by `createdAt`; exact previous queue ordering is not required.
- Move Requests with outstanding Assignments to the back of the reconstructed queue, after ordering by `createdAt`. This gives their original Workers a better opportunity to reconnect and reclaim their Assignments before another Worker receives them.
- Make outstanding Requests available for reassignment rather than waiting for their previous Workers to reconnect.
- Do not perform capability prechecks on recovered Requests before Workers reconnect.
- As Workers register and send their first heartbeat, reconcile reported Assignments against authoritative persistent records.
- If another Worker has not already received the Request, restore the original Assignment, retain its original Assignment ID and remove the Request from the reconstructed queue.
- If another Worker has already received the Request, invalidate the old Assignment, mark it `CANCELED`, and send `CANCEL` to the reconnecting Worker.

**Failed recovery**

- Outstanding Assignments are invalidated and become `CANCELED`.
- Their associated Requests become `FAILED` if their outcomes have not already been accepted.
- Queued and unassigned Requests become `FAILED`.
- Previously completed Requests, accepted outcomes and their history are preserved.

Cancellation uses the existing `CANCEL` protocol message for each affected Assignment; no bulk cancellation message or separate protocol operation is introduced. Cancellation remains cooperative, but conductor-side invalidation is authoritative regardless of whether the Worker stops promptly. Late or stale results must not be accepted.

From the Worker's perspective, recovery does not guarantee that previously assigned work remains valid. The original Assignment may be restored if it has not been reassigned, or canceled if another Worker has already received the Request. Workers must reconcile their reported Assignments with the conductor rather than assuming that previously active work can continue.

Requesters can retrieve the resulting Request status through the HTTP API. Push notifications and webhooks are outside the initial recovery design.

This describes recovery outcomes and sequencing. Recovery-failure flag tracking, flush completion and unresponsive Worker handling remain open implementation and design questions. See the [job lifecycle specification](./JOB_LIFECYCLE.md) and [worker protocol specification](./WORKER_PROTOCOL.md) for the established protocol principles.

## 9. Dynamic Worker Registration and Availability

Workers are independent, long-running processes that can connect to and disconnect from the conductor without interrupting it.

### Worker Registration

On connection, Workers dynamically register their identity, capabilities, accepted requirements and execution capacity. Registration supplies a complete replacement of advertised capabilities and capacity, including on reconnection. Changes require the Worker to register again; heartbeats do not update registration declarations.

Workers connect to the conductor's configured WebSocket endpoint and send `REGISTER` as the first application-level message. If registration cannot be completed because of a connection failure or missing response, the Worker may retry registration. A `REGISTER_REJECTED` response ends that registration attempt; whether another attempt is appropriate depends on the rejection reason. Registration retry timing remains an implementation or operational decision and is not specified.

A successful registration using an existing Worker ID replaces that Worker's previous connection. Registration of a different Worker does not disturb existing Workers, and invalid registration does not displace an existing connection. Messages from a superseded connection are no longer accepted as Worker messages. Worker identity persists across connections.

The orchestrator registration passkey is the actual security credential and is required for every Worker registration, including returning Workers. A new Worker supplies the passkey and receives a new Worker ID and authentication key.

A returning Worker supplies its existing Worker ID and Worker key to identify its persistent identity, historical Assignments and statistics, and supplies the registration passkey to authenticate the registration. Possession of a Worker key alone does not grant registration or conductor access.

The conductor validates the supplied Worker key against the claimed Worker identity:

- A correct, unexpired Worker key and valid registration passkey allow registration.
- A correct but expired Worker key and valid registration passkey allow registration under the existing identity and permit the conductor to issue a replacement key.
- An incorrect Worker key is rejected, even when the registration passkey is valid.

Worker-key expiry and rotation are credential hygiene and identity-continuity mechanisms, not the primary security mechanism. Expiry does not permanently prevent a Worker from recovering its existing identity.

When a returning Worker registers using an expired but matching Worker key, the conductor generates a replacement key and delivers it through the registration response. The replacement is held in conductor memory until the Worker returns it through the `newKey` heartbeat field and the conductor successfully commits the rotation. If the conductor restarts before this happens, the pending replacement is lost and the existing database key remains valid. The Worker can register again using its existing identity information and registration passkey to receive another replacement.

### Worker Availability and Capabilities

Advertised capabilities are included in the active fleet capability catalogue while their Worker is connected. The catalogue describes the Jobs the connected fleet can collectively accept, independently of current execution capacity.

The conductor determines individual Worker eligibility separately, using the Worker's original declarations and available execution capacity. A Worker may therefore contribute to fleet-wide capability validation while having no currently available slots.

Disconnecting a Worker removes both its advertised capabilities and its registered execution capacity from active availability, but does not delete submitted Requests or execution history. Historical Worker identity and records remain preserved.

Requests that have no suitable available Worker remain persisted and may wait for a suitable Worker to reconnect or another suitable Worker to become available.

### Disconnection and Reconnection

If a Worker disconnects while executing an Assignment, the conductor starts a configurable reconnection grace period. If the Worker reconnects within that period, it registers normally and reports its active Assignments in its first heartbeat.

The conductor reconciles the reported Assignments against its authoritative records:

- If an Assignment remains authoritative and has not been reassigned, the conductor restores it and the Worker may continue execution or submit its completed result.
- If the Assignment has already been reassigned, the original Assignment is invalidated and the Worker receives `CANCEL`. The Worker must not submit a result for that Assignment.

If the grace period expires before the Worker reconnects, any outstanding Assignment becomes `CANCELED` and its Request returns to `QUEUED` at the back of the main scheduling queue for normal eligibility-based scheduling. Recovered Requests receive no special priority.

The `assignmentId` distinguishes individual execution attempts and prevents stale results from being accepted. Cancellation is cooperative and does not itself trigger a scheduling check.

An intentionally disconnecting Worker sends `LEAVING` with an empty payload. The conductor immediately removes the Worker's active capabilities and registered execution capacity and treats it as disconnected. Historical Worker identity and records remain preserved. `LEAVING` requires no acknowledgement; if lost, heartbeat timeout handling detects the disconnection.

### Request Scheduling and Expiry

The scheduler assigns Requests to eligible, connected Workers based on their original advertised capabilities, Job requirements and available execution capacity. If a suitable Worker is waiting when a Request is submitted, the conductor can assign it immediately. Otherwise, the Request remains in the main scheduling queue until a suitable Worker becomes available.

Requests waiting for an eligible Worker have a configurable queue-expiry period. If no eligible Worker becomes available before expiry, the Request becomes `FAILED`, with queue expiry recorded as the failure reason.

Queue expiry is separate from, and must not replace, the Worker disconnection grace period. Both timeout durations are configurable, but their exact default values remain unresolved.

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

- The orchestrator registration passkey, which is mandatory for worker admission and is the actual security credential.
- Individual Worker keys, which identify a persistent Worker identity and do not grant conductor access by themselves.

Worker authentication keys expire based on their creation time, subject to configured expiry. Changing the configured expiry period does not alter the expiry timestamps of keys already issued.

An expired Worker key does not prevent registration by a returning Worker when the correct registration passkey is supplied. If the supplied key matches the existing Worker identity, the conductor accepts the registration and generates a replacement key. The replacement key is held in conductor memory and delivered to the Worker as part of the registration response. The existing database key remains unchanged at this stage.

The Worker includes the replacement key in the optional `newKey` field of subsequent `HEARTBEAT` messages until the conductor acknowledges the rotation. The conductor validates the replacement key and, only after successfully committing the database update, replaces the old key with the new key. The old key then becomes invalid. The conductor sends `ACKNOWLEDGED` with `passwordRotated: true`, correlated to the relevant heartbeat, only after the database update succeeds. The Worker replaces its locally stored key and stops supplying `newKey` after receiving this acknowledgement.

If the acknowledgement is lost, the Worker continues supplying `newKey`. The conductor recognises that the replacement key has already been committed and acknowledges it again. This allows the Worker and conductor to complete the rotation without requiring another registration.

A replacement key that has been generated but has not yet been returned by the Worker is not persisted. If the conductor restarts before the replacement is committed, the pending replacement is lost and the existing database key remains valid. The Worker can register again using that existing key and the registration passkey, allowing the conductor to generate another replacement.

The conductor does not automatically rotate keys merely because they expire. An expired key is replaced only when it is presented by a returning Worker during registration. The configured expiry period determines the expiry of newly generated keys.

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
7. **Result management:** Implement completion handling, result availability, retrieval and expiry.
8. **Reliability:** Implement retries and worker capability suspension.
9. **Recovery:** Implement restart handling and interrupted assignment recovery.
10. **Additional worker runtime:** Introduce another language implementation to demonstrate protocol independence.

---

## 15. Open Decisions

The following decisions remain provisional or require further design.

| Topic | Current position |
|---|---|
| Fleet capability catalogue maintenance | Incremental insertion, removal and rebuild algorithms remain to be designed; the catalogue itself is runtime-only |
| File metadata fields | Exact metadata names and file transfer representation remain to be defined |
| Request retry policy | Conductor-controlled; configurable startup retry limit; exact backoff and terminal-state mechanics remain open |
| Queue-expiry duration | Configurable setting; exact duration to be defined |
| Worker disconnection reconnection grace | Configurable setting; exact duration to be defined |
| Heartbeat interval and timeout | Configurable; exact values to be defined |
| Cancellation for unresponsive workers | Handling workers that do not stop promptly remains to be defined |
| Recovery-failure state and flush tracking | Recovery-failure flag and flush completion representation to be defined |
| Result retention duration | Configurable multiple of `replyAfter`; exact multiplier to be defined |
| Future worker language | C++ is a possible later addition |

These decisions should be resolved before implementing the features that depend on them. They do not prevent the initial repository foundation from being created.

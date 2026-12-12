# Worker protocol and registration

This document records the agreed communication and registration principles for
workers. It is language-independent and describes intended behavior, not an
implemented protocol contract.

## Worker model

Workers are independent, long-running processes. They connect to the conductor
to register and receive work. A worker may disconnect or reconnect without
interrupting the conductor.

Workers initiate persistent WebSocket connections to the conductor's configured
endpoint. JSON is the message format used over that connection. The conductor
remains responsible for orchestration; workers execute handlers and report
assignment outcomes.

## Message inventory

The established worker protocol messages are:

| Message | Direction |
|---|---|
| `REGISTER` | Worker -> Conductor |
| `REGISTER_ACCEPTED` | Conductor -> Worker |
| `REGISTER_REJECTED` | Conductor -> Worker |
| `HEARTBEAT` | Worker -> Conductor |
| `ASSIGN` | Conductor -> Worker |
| `CANCEL` | Conductor -> Worker |
| `COMPLETED` | Worker -> Conductor |
| `FAILED` | Worker -> Conductor |
| `ACKNOWLEDGED` | Conductor -> Worker |
| `LEAVING` | Worker -> Conductor |

There is no separate assignment acceptance message and no separate `PROGRESS`
message. A worker may begin executing an assignment after `ASSIGN` is delivered;
its execution state is reported through `HEARTBEAT`, and its final outcome is
reported through `COMPLETED` or `FAILED`.

## Common message envelope

Every message in both directions uses the following envelope:

- `messageId`: The identifier of this message.
- `type`: The message type.
- `correlationId`: The `messageId` of the request being answered, or `null` for
  an unsolicited message.
- `payload`: The message-type-specific data.

The envelope has no timestamp field. Protocol version negotiation occurs during
registration, so the negotiated protocol version is not repeated in every
message envelope.

`correlationId` identifies the message that a response answers; it does not
establish a global sequence or ordering relationship.

```json
{
  "messageId": "worker-123_1",
  "type": "REGISTER",
  "correlationId": null,
  "payload": {}
}
```

## Message identification

Worker-originated message IDs use `<workerId>_<number>`. Conductor-originated
message IDs use `<workerId>c_<number>`. The worker ID and direction marker
distinguish the sender.

Message numbers increment independently for each sender. A sender must not reuse
a message number. These IDs identify individual messages; they do not imply
global message ordering.

Each sender maintains its own outgoing message counter. The worker maintains
its worker-originated counter, and the conductor maintains its
conductor-originated counter. During registration, the conductor supplies the
worker's starting outgoing message number in `REGISTER_ACCEPTED.start`. The
worker does not need to persist its message counter across restarts.

The conductor maintains the authoritative persisted records needed to supply
that worker start value and to continue its own conductor-originated numbering.

Worker IDs are unique and are not reused during normal operation. A database
wipe may remove historical worker-ID records and allow the ID space to reset.

## Registration

Workers connect to the orchestrator's configured WebSocket endpoint before
registration. The endpoint is an orchestrator configuration detail and is not
part of the shared worker protocol.

`REGISTER` is the first application-level message sent over a new connection.
Workers retry registration periodically until they receive `REGISTER_ACCEPTED`
or `REGISTER_REJECTED`; the retry interval is an orchestrator or worker
configuration setting and is not a protocol constant.
`REGISTER_ACCEPTED` confirms registration and provides the worker's assigned or
retained identity, authentication key, outgoing message counter starting point
and negotiated protocol version. `REGISTER_REJECTED` terminates that
registration attempt and provides one or more rejection reasons.

### REGISTER

`REGISTER` is a worker-originated message. Its payload contains:

- `jobs`: The job types the worker supports, each accompanied by its previously
  established acceptance requirements.
- `count`: The maximum number of jobs the worker can execute concurrently.
- `id`: The existing worker ID when returning as a previously registered
  worker.
- `key`: The existing worker authentication key when returning as a previously
  registered worker.
- `versions`: The protocol versions supported by the worker.
- `passkey`: The orchestrator registration passkey.

The registration describes worker-advertised capability and capacity. The
conductor independently determines eligibility to receive work. A capability
is actively available only while its worker is connected and eligible.

For a **new worker**, `id` and `key` are not yet assigned and should not be
supplied. The worker uses the orchestrator registration passkey for initial
registration.

For a **returning worker**, `id` and `key` contain the worker's existing values.
The worker authentication key may remain valid or may require renewal using the
registration passkey.

The negotiated protocol version applies only to the current WebSocket
connection. Reconnecting workers negotiate the protocol version again during
registration.

```json
{
  "messageId": "worker-123_1",
  "type": "REGISTER",
  "correlationId": null,
  "payload": {
    "jobs": {
      "process_csv": [
        {
          "requirements": {
            "file": {
              "type": "array",
              "operator": "contains",
              "value": "csv"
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
    "count": 3,
    "id": null,
    "key": null,
    "versions": ["example-version"],
    "passkey": "configured-passkey"
  }
}
```

The example version value is illustrative only; this protocol does not define
a version-numbering scheme.

Whether and how a worker may update registration or capabilities while
connected is not yet decided.

## Requirement and capability matching

Worker capability declarations and submitted job requirements use the same
requirement validation and normalisation system.

### Requirement structure

Every requirement declares a `type`. An `operator` is optional:

- Without an operator, the conductor validates the declared type and accepts
  any value of that type.
- With one or more operators, all operators on that requirement are combined
  using AND semantics.
- Requirements within a single declaration are combined using AND semantics.
- Multiple declarations for the same job type are alternatives and are combined
  using OR semantics.

A worker may advertise the same job type multiple times with different
acceptance criteria. These declarations describe alternatives in one worker
registration; they do not represent multiple workers or increase the worker's
execution capacity.

The following JSON is illustrative. It shows alternatives for a job type
without defining a global job-type schema:

```json
{
  "jobType": "image_resize",
  "declarations": [
    {
      "width": {
        "type": "integer",
        "operator": "lessThanOrEqual",
        "value": 1920
      },
      "source": {
        "type": "string",
        "operator": "in",
        "value": ["jpeg", "png"]
      }
    },
    {
      "width": {
        "type": "integer",
        "operator": "lessThanOrEqual",
        "value": 4096
      },
      "source": {
        "type": "string",
        "operator": "equals",
        "value": "tiff"
      }
    }
  ]
}
```

In this example, a submitted job must satisfy one complete declaration.
It must not be matched merely because one field happens to match.

### Supported types and operators

| Type | Supported operators |
|---|---|
| `boolean` | `equals`, `notEquals` |
| `integer` | `equals`, `notEquals`, `lessThan`, `lessThanOrEqual`, `greaterThan`, `greaterThanOrEqual` |
| `number` | `equals`, `notEquals`, `lessThan`, `lessThanOrEqual`, `greaterThan`, `greaterThanOrEqual` |
| `string` | `equals`, `notEquals`, `in`, `notIn` |
| `array` | `contains`, `notContains` |

String comparisons use a configurable case-sensitivity setting. There are no
separate case-sensitive or case-insensitive operator names.

An `integer` is a mathematically whole number. A `number` may include fractional
components. JSON numbers do not distinguish integer and decimal types, so the
conductor validates and applies the declared type itself. No implicit conversion
between incompatible types is performed.

Null values are rejected. Unsupported types and unsupported operators are
rejected. The catalogue may be extended later, but each added operator must
define validation, evaluation, and containment or comparison behaviour before
it is supported. Unsupported operators must not be guessed or inferred.

### Strict matching

Matching requires compatibility in both directions:

- Every requirement declared by the worker must be satisfied by the submitted
  job.
- Every requirement supplied by the job must correspond to a declaration from
  the worker.
- A missing submitted field cannot satisfy a worker requirement.
- An extra submitted field cannot be accepted when the worker has not declared
  it.
- All declared conditions must be satisfied.

The conductor must not assume that a worker can handle an undeclared field or
job-specific requirement.

### File requirements

The conductor may inspect file metadata, including file type and file size.
It does not inspect or validate file contents and is not responsible for
determining whether a file is valid or usable for a domain-specific format.
The worker performs actual processing and content-specific validation.

The exact file transfer, metadata field names and wire representation remain
unresolved. Existing documentation may describe file metadata separately, but
this matching system does not introduce a dedicated file-size type or a
global file schema.

### Validation and normalisation

The conductor applies the following validation sequence to capability
declarations and submitted job requirements:

1. Validate the requirement structure.
2. Validate declared types and values.
3. Validate that operators are compatible with the declared type.
4. Evaluate whether the declared constraints are internally contradictory.
5. Reject declarations that can be established as impossible to satisfy.
6. Normalise supported constraints into representations suitable for comparison.

Supported normalisation examples include numeric ranges, bounded or unbounded
ranges for multiple numeric constraints, separate ranges for disjoint accepted
ranges, and accepted or excluded sets for string equality and membership.

The conductor must not classify a declaration as contradictory merely because
it cannot normalise it. It rejects a declaration only when it can establish
that the accepted set is empty.

Contradictory declarations must be rejected during validation and must not enter
the capability catalogue.

### Containment and consolidation

Normalisation identifies the set of values accepted by a declaration.
Containment determines whether one declaration's accepted set is entirely
encompassed by another declaration.

Consolidation uses containment to remove redundant declarations from the derived
fleet capability catalogue:

- Exact duplicate declarations may be removed.
- If one declaration encompasses another, the narrower declaration is redundant
  and may be removed from the consolidated catalogue.
- Partially overlapping declarations remain separate under conservative
  consolidation.
- Disjoint declarations remain separate.
- Requirements are compared as complete declarations. Fields must not be merged
  in a way that creates combinations no worker actually supports.

Each operator must provide reliable containment or comparison behaviour before
it may be admitted to the supported catalogue. An operator that cannot reliably
support containment must not be introduced.

Aggressive consolidation is an optional setting. It defaults to conservative
consolidation. Aggressive consolidation may broaden candidate matches, so the
conductor must still check the actual candidate worker's original declarations
and current capacity before assignment.

### Worker-specific declarations and fleet catalogue

The original declarations remain associated with their advertising worker.
The fleet-wide capability catalogue is derived from active connected workers,
but is only an optimisation for finding potential matches. It is not proof that
one individual worker can execute a job.

Before assignment, the conductor checks the candidate worker's original
declarations and current capacity. Worker registration adds its declarations to
the active catalogue, while disconnection removes that worker's declarations.
The catalogue must be rebuildable from the retained original declarations.

### Consolidation tree

The fleet catalogue is organised conceptually as a consolidation tree:

- Nodes represent consolidated acceptance spaces.
- Consolidation relationships determine the tree structure rather than a
  predefined hierarchy of requirement fields.
- Broader consolidations are parents of narrower acceptance spaces.
- Existing declarations or consolidations may become children of a newly
  established broader consolidation.
- Declarations that cannot be consolidated remain unique checks or separate
  branches.
- Each consolidated node preserves relationships to the original worker
  declarations that contribute to it.

The tree is a derived index. It does not replace the original declarations and
is not the source of truth for individual worker eligibility.

Conceptually, insertion and lookup start from the broadest applicable
consolidation and traverse progressively narrower branches. A new declaration
is placed into an appropriate existing consolidation when one exists. A new
consolidation node or branch is created when a relationship can be established.
Declarations for which no suitable consolidation exists remain unique checks or
unconsolidated branches.

The exact insertion algorithm, tree data structure, traversal implementation
and handling of ambiguous parent relationships are implementation/design
considerations. They are not specified by this document.

### Worker removal

When a worker disconnects or sends `LEAVING`, its active advertised
declarations are removed from the fleet catalogue. Any original declarations
associated with that worker are removed from active availability.

Only affected consolidation branches need to be reconsidered where possible;
unrelated branches do not require complete reconstruction. This is an intended
incremental-maintenance property, not a guarantee that a particular
implementation has already been completed. The derived catalogue must remain
rebuildable from the original active-worker declarations.

### REGISTER_ACCEPTED

`REGISTER_ACCEPTED` is a conductor-originated response to `REGISTER`. Its
payload contains:

- `key`: The worker authentication key. It is newly generated for a new worker,
  retained when an existing key is valid, or replaced when an existing key has
  expired and the worker has successfully authenticated using the registration
  passkey.
- `id`: The worker ID assigned to or retained by the worker.
- `start`: The next message number the worker must use for its outgoing
  messages.
- `version`: The protocol version selected by the conductor from the versions
  supported by both parties.

```json
{
  "messageId": "worker-123c_1",
  "type": "REGISTER_ACCEPTED",
  "correlationId": "worker-123_1",
  "payload": {
    "key": "issued-worker-key",
    "id": "worker-123",
    "start": 1,
    "version": "example-version"
  }
}
```

### REGISTER_REJECTED

`REGISTER_REJECTED` is a conductor-originated response to `REGISTER`. Its
payload contains `reasons`, a JSON dictionary or collection of rejection
reasons. Each reason has a machine-readable identifier and a human-readable
explanation.

Multiple reasons may be returned in one response. Registration rejection uses
this ordinary message response mechanism rather than a separate error protocol.

```json
{
  "messageId": "worker-123c_1",
  "type": "REGISTER_REJECTED",
  "correlationId": "worker-123_1",
  "payload": {
    "reasons": [
      {
        "code": "invalid_passkey",
        "explanation": "The provided orchestrator registration passkey is invalid."
      },
      {
        "code": "no_compatible_protocol_version",
        "explanation": "The worker and conductor have no mutually supported protocol version."
      }
    ]
  }
}
```

## Connection and availability

Workers may connect and disconnect without stopping the conductor. A
disconnection withdraws that worker's capabilities from active matching. It
does not delete submitted jobs or execution history.

A successful registration using an existing worker ID replaces that worker's
previous WebSocket connection. Registering a different worker does not disturb
existing workers' connections. Invalid registration must not displace an
existing connection.

When a connection is superseded, messages arriving from that older connection
are no longer accepted as messages from the worker. Worker identity persists
independently of its WebSocket connection.

Jobs without a suitable connected and eligible worker remain persisted while
waiting. A worker reconnecting may make its capabilities available again after
the conductor has established that it is connected and eligible.

## Assignment communication

The conductor pushes assignments to workers over their established
connections. The conductor selects workers using their advertised capabilities,
accepted requirements and available capacity. Workers are expected to execute
assignments that fall within their advertised capabilities.

Assignment IDs identify individual assignments, while attempt numbers
distinguish execution attempts. The conductor is authoritative over assignment
ownership and job state. Worker reports, including reports submitted after
reconnection, are accepted only when the assignment remains valid. A stale
assignment cannot overwrite or complete a job that has been reassigned.

Disconnection alone does not mean that an assignment or job has failed.
Unfinished work may continue after reconnection if the conductor determines
that the assignment remains valid.

## HEARTBEAT

`HEARTBEAT` is a one-way worker-originated message. It has no dedicated
response.

Its payload reports the worker's current execution state:

- `activeJobs`: The number of currently active jobs.
- `assignments`: The currently active assignments.

Each entry in `assignments` contains:

- `jobId`: The job identifier.
- `assignmentId`: The assignment identifier.
- `status`: The worker's current assignment status.

The worker reports only currently active assignments. It does not maintain or
report historical assignments or completed jobs.

```json
{
  "messageId": "worker-123_5",
  "type": "HEARTBEAT",
  "correlationId": null,
  "payload": {
    "activeJobs": 2,
    "assignments": [
      {
        "jobId": "job-456",
        "assignmentId": "assignment-789",
        "status": "WORKING"
      },
      {
        "jobId": "job-457",
        "assignmentId": "assignment-790",
        "status": "WAITING"
      }
    ]
  }
}
```

Worker-reported assignment statuses are:

- `WAITING`: The assignment was received, but execution has not started.
- `WORKING`: The assignment is actively executing.
- `CANCELLING`: Cancellation was received, but execution has not finished
  stopping.

Completed and failed jobs are reported through their own messages and are
removed from the active assignment list.

The conductor uses heartbeat reports to:

- Monitor worker liveness.
- Update its view of worker execution status.
- Reconcile reported assignments against authoritative assignment records.
- Detect invalid or stale assignments and issue cancellation instructions.

Worker responsiveness is monitored through heartbeat timeouts and connection
health. There is no dedicated heartbeat-response message.

## CANCEL

`CANCEL` is a conductor-originated message. Its payload identifies the
assignment to cancel with `assignmentId`.

```json
{
  "messageId": "worker-123c_4",
  "type": "CANCEL",
  "correlationId": null,
  "payload": {
    "assignmentId": "assignment-789"
  }
}
```

The assignment ID is required because the same job may be assigned to the same
worker more than once, and a job ID alone cannot distinguish those executions.

On receiving `CANCEL`, the worker behaves as follows:

- If the assignment is active, begin cancellation.
- If it is already cancelling, ignore duplicate cancellation instructions.
- If it is no longer active, do nothing.
- Once cancellation completes, remove the assignment from the active assignment
  list.

No separate cancellation acknowledgement is required. The next heartbeat
naturally shows that the assignment is no longer active.

## ASSIGN

`ASSIGN` is a conductor-originated message. It identifies the job and assignment
and supplies the worker with the job type and input payload. The established
payload fields are:

- `jobId`: The original job identifier.
- `assignmentId`: The identifier for this assignment attempt.
- `jobType`: The type of work to execute.
- `payload`: The input payload for the worker.

An assignment is accepted by executing it; no separate assignment acceptance
message is required.

## COMPLETED

`COMPLETED` is a worker-originated message. Its established payload fields are:

- `assignmentId`: The assignment that produced the result.
- `result`: The result payload returned to the conductor.

## FAILED

`FAILED` is a worker-originated message. Its established payload fields are:

- `assignmentId`: The assignment that failed.
- `failure`: Worker-supplied failure information.

The conductor treats `failure` as opaque. It does not interpret or diagnose
worker failure details. Retry decisions belong to the conductor.

Each retry is a new assignment and receives a new `assignmentId` while retaining
the original `jobId`. Jobs that fail and are permitted to retry return to the
back of the main queue. The retry limit is configurable at orchestrator startup
and is not a fixed protocol constant.

## ACKNOWLEDGED

`ACKNOWLEDGED` is a conductor-originated response to `COMPLETED`. It identifies
the completed assignment using `assignmentId`.

Workers retain pending completion results until they receive `ACKNOWLEDGED`.
The worker retransmits `COMPLETED` on the heartbeat interval until an
acknowledgement is received. The conductor validates the assignment and stores
the result before sending `ACKNOWLEDGED`.

If acknowledgement is lost, the worker may retransmit `COMPLETED`. The conductor
acknowledges retransmission for an assignment whose result is already stored
without treating that retransmission as a new completion.

There is no generic acknowledgement mechanism for every message.

### Completion replacement and delivery

If multiple valid results arrive for the same still-valid assignment before
delivery to the requester, the newest result replaces the previously stored
result. Once the result has been delivered to the requester, later results for
that assignment are discarded.

Results from invalidated or superseded assignments are always discarded.

## LEAVING

`LEAVING` is a worker-originated message sent when the worker intentionally
disconnects. Its payload is empty.

On receiving `LEAVING`, the conductor removes the worker's advertised
capabilities from active availability and treats the worker as disconnected.
No complicated acknowledgement is required. If `LEAVING` is lost, normal
heartbeat timeout handling detects the disconnection.

## Protocol negotiation

The worker advertises the protocol versions it supports in `REGISTER.versions`.
The conductor selects one mutually supported version and returns it in
`REGISTER_ACCEPTED.version`. The protocol version negotiated during
registration is not repeated in subsequent common message envelopes.

If the worker and conductor have no compatible protocol version, the conductor
rejects registration with `REGISTER_REJECTED`.

The negotiated protocol version applies only to the current WebSocket
connection. A reconnecting worker negotiates again from the versions it supports.

## Authentication and key lifecycle

The protocol distinguishes two credential types with separate responsibilities.

### Orchestrator registration passkey

- It is a shared credential configured for the orchestrator.
- It is required for initial worker registration.
- It is required when an expired worker key needs to be renewed.
- It represents the common security dependency for admitting workers to the
  orchestrator.

Credentials must be supplied through environment configuration and must not be
committed to source control.

### Worker authentication key

- It is unique to each worker.
- It is issued by the conductor.
- It authenticates a returning worker and preserves that worker's identity.
- It may expire based on its creation time, subject to orchestrator
  configuration.
- A valid key is retained when the worker reconnects.
- An expired key is replaced after the worker successfully authenticates using
  the orchestrator registration passkey.
- A replacement key is considered confirmed only when the worker subsequently
  proves possession of it by using it to authenticate.

The conductor should store an appropriate verifier for worker keys rather than
unnecessarily storing raw credentials.

Exact key-storage implementation, encryption algorithms, passkey rotation and
credential expiry duration are not defined by this protocol.

## Orchestrator configuration

The following values are orchestrator configuration settings rather than fixed
protocol constants:

- Heartbeat interval.
- Heartbeat timeout.
- Reconnection grace period.
- Queue expiry.
- Retry limit.
- Result retention duration.

No default values are established by this protocol document.

## Open questions

The following protocol details are intentionally unresolved:

- Can registration and capabilities change while connected, and if so, how
  are registration changes and capacity updates sent, validated and applied?
- Exact field definitions for `ASSIGN.jobType` and `ASSIGN.payload`, including
  whether payload typing is standardized or opaque.
- Exact field definitions for `FAILED.failure`, including whether it is a
  structured object or opaque data.
- Exact field definition for `ACKNOWLEDGED.assignmentId`; the assignment ID
  name is established but the exact envelope/payload representation needs
  formal schema review.
- How are completion and cancellation correlated with assignment identifiers,
  generations and stale reports?
- How does the conductor establish that an assignment remains valid, including
  lease, timeout and reassignment rules?
- What production authentication and authorization model will be used?

## Schema status

The following structures are already specified at the behavioral and field level:

- The common message envelope and message counter conventions.
- `REGISTER`, `REGISTER_ACCEPTED` and `REGISTER_REJECTED` payload fields shown
  in this document.
- `HEARTBEAT` payload fields: `activeJobs`, `assignments`, `jobId`,
  `assignmentId` and `status`.
- `CANCEL.payload.assignmentId`.
- `ASSIGN.payload.jobId`, `assignmentId`, `jobType` and `payload`.
- `COMPLETED.payload.assignmentId` and `result`.
- `FAILED.payload.assignmentId` and `failure`.
- `ACKNOWLEDGED.payload.assignmentId`.
- `LEAVING.payload` as an empty payload.

Exact formal JSON schemas, validation rules and wire encodings for these
structures may still require implementation specification. In particular,
`ASSIGN.payload`, `ASSIGN.jobType`, `FAILED.failure` and the exact JSON shape of
failure and result data remain open; this document does not infer additional
fields.

## Related documents

- [Technical design document](./TDD.md)
- [Job lifecycle](./JOB_LIFECYCLE.md)

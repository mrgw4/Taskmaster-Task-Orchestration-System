# Worker protocol and registration

This document records the agreed communication and registration principles for
workers. It is language-independent and describes intended behavior, not an
implemented protocol contract.

## Worker model

Workers are independent processes. They communicate with the conductor over
WebSockets and execute handlers and report assignment outcomes. The protocol is
independent of the language used to implement a worker.

The conductor exposes one configured WebSocket endpoint. Each worker establishes
its own persistent connection to that endpoint. That connection is used for all
subsequent communication between the worker and the conductor.

Workers are dynamically registered; they do not need to be statically configured
in the conductor.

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

Every established message uses the following envelope:

```json
{
  "messageId": "...",
  "type": "...",
  "correlationId": "0",
  "payload": {}
}
```

The fields are:

- `messageId`: Identifies a message from its sender.
- `type`: Identifies the message type.
- `correlationId`: Always a string. `"0"` is reserved to indicate that the
  message does not correlate to another message; any other value references the
  `messageId` of the message being answered.
- `payload`: Contains the message-specific data.

`correlationId` is always present and is never `null` or omitted.

The envelope has no timestamp field. Protocol version negotiation occurs during
registration, so the negotiated protocol version is not repeated in every
message envelope.

## Message identifiers

Worker-originated message IDs use `<workerId>_<number>`. Conductor-originated
message IDs for a particular worker use `<workerId>c_<number>`. The `c`
identifies conductor-originated messages.

Each sender maintains its own incrementing counter. Worker counters do not need
to persist across restarts. The conductor supplies the next outgoing worker
message number during registration. Conductor outgoing counters persist.
Message IDs are unique per sender, not globally. Retransmissions reuse the
original message ID. Message IDs do not establish global ordering.

### Registration handshake exceptions

`REGISTER` has no `messageId` because the worker has not yet been assigned an
identity. It still contains `correlationId: "0"`, `type` and `payload`.

`REGISTER_ACCEPTED` has a conductor-generated message ID using the assigned
worker ID. `REGISTER_REJECTED` has a conductor-generated message ID using
`c_<number>` because no worker ID has been established. Both registration
responses use `correlationId: "0"`.

## Registration

### Connection lifecycle

1. A worker connects to the conductor's configured WebSocket endpoint.
2. The worker sends `REGISTER` as its first application-level message.
3. The conductor validates the registration and either accepts or rejects it.
4. If accepted, the existing WebSocket connection becomes the worker's
   communication channel.
5. The worker sends its first `HEARTBEAT` after registration is accepted.
6. The conductor reconciles the worker's reported slots before
   considering it available for new work.

Workers must not send operational messages before registration is accepted.

A worker reconnects to the same configured endpoint after disconnection.
Reconnection uses the normal registration process.

A successful registration for an existing worker ID replaces that worker's
previous connection. An invalid registration must not displace an existing valid
connection. Messages from a superseded connection are no longer accepted.
Registering a different worker does not affect existing worker connections.

A worker can send `LEAVING` before intentionally disconnecting. It is a
courtesy notification, not a requirement for correct disconnect handling;
heartbeat timeout detection handles cases where it is not received. The
conductor does not need a special shutdown message. Workers detect conductor
disconnection and use the normal reconnection process.

`REGISTER_ACCEPTED` confirms registration and provides the worker's assigned or
retained identity, authentication key, next outgoing worker message number and
negotiated protocol version. `REGISTER_REJECTED` rejects that registration
attempt and provides one or more rejection reasons.

### REGISTER

`REGISTER` is a worker-originated message.

```json
{
  "jobs": [
    {
      "name": "Image_Resize",
      "requirements": {
        "format": {
          "type": "string",
          "operators": [
            {
              "operator": "equals",
              "value": "PNG"
            }
          ]
        }
      }
    }
  ],
  "count": 4,
  "versions": ["1.0", "1.1"],
  "passkey": "registration-passkey"
}
```

Returning workers additionally supply:

```json
{
  "id": "42",
  "key": "worker-authentication-key"
}
```

| Field | Type | Requirement |
|---|---|---|
| `jobs` | Array of job declarations | Required |
| `count` | Positive integer | Required |
| `versions` | Array of version strings | Required |
| `passkey` | String | Required |
| `id` | String | Optional; supplied by returning workers |
| `key` | String | Optional; supplied by returning workers |

Each job declaration contains:

- `name`: the job type identifier.
- `requirements`: the worker's acceptance criteria for that job type.

The following registration rules apply:

- `jobs` must be non-empty.
- `count` must be greater than zero.
- `versions` must be non-empty.
- New workers omit `id` and `key`.
- Returning workers supply both `id` and `key`.
- All workers supply `passkey`.
- Registration always provides a complete capability and capacity declaration,
  including on reconnection.
- Newly supplied declarations replace the worker's previous declarations.
- Multiple declarations may use the same job type with different acceptance
  criteria.
- Identical declarations are silently deduplicated by the conductor.
- Deduplication does not affect worker capacity.
- Requirements validation and normalisation follow the existing capability and
  requirement rules documented elsewhere in this project.

The negotiated protocol version applies only to the current WebSocket
connection. Reconnecting workers negotiate the protocol version again during
registration.

```json
{
  "type": "REGISTER",
  "correlationId": "0",
  "payload": {
    "jobs": [
      {
        "name": "Image_Resize",
        "requirements": {
          "format": {
            "type": "string",
            "operators": [
              {
                "operator": "equals",
                "value": "PNG"
              }
            ]
          }
        }
      }
    ],
    "count": 4,
    "versions": ["1.0", "1.1"],
    "passkey": "registration-passkey"
  }
}
```

Workers cannot update their registration or capabilities during an established connection. To change its advertised jobs, acceptance criteria or execution capacity, a worker must disconnect and register again with a complete replacement declaration.

## Requirement and capability matching

Worker capability declarations and submitted Request requirements use the same
requirement validation and normalisation system.

### Requirement structure

A Job type may have one or more declarations. Each declaration defines one
complete set of acceptance criteria for that Job type.

Each declaration contains zero or more requirements. Each requirement declares a `type` and may optionally include an `operators` field.

A declaration with an empty `requirements` object accepts requests for that Job type without requiring any specific input fields.

The matching rules are:

- Without `operators`, the conductor validates the declared type and accepts
  any value of that type.
- With one or more operators, all operators on that requirement are combined
  using AND semantics.
- Requirements within a single declaration are combined using AND semantics.
- Multiple declarations for the same Job type are alternatives and are combined
  using OR semantics.

A Worker may advertise the same Job type multiple times with different
acceptance criteria. These declarations describe alternatives in one Worker
registration; they do not represent multiple Workers or increase the Worker's
execution capacity.

### Requirement representation

Each requirement is represented by an object containing:

- `type`: the required data type.
- `operators`: an optional array of operator objects.
  - `operator`: the comparison operator to apply.
  - `value`: the value used by that operator.

Each operator in the array must be satisfied for the requirement to match.

The following JSON is illustrative. It shows alternative declarations for a
Job type without defining a global Job-type schema:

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
              "operator": "greaterThan",
              "value": 100
            },
            {
              "operator": "lessThanOrEqual",
              "value": 10000
            }
          ]
        },
        "source": {
          "type": "string",
          "operators": [
            {
              "operator": "equals",
              "value": "database"
            }
          ]
        }
      }
    },
    {
      "name": "process_csv",
      "requirements": {
        "record_count": {
          "type": "integer",
          "operators": [
            {
              "operator": "greaterThan",
              "value": 10000
            }
          ]
        },
        "source": {
          "type": "string",
          "operators": [
            {
              "operator": "equals",
              "value": "file"
            }
          ]
        }
      }
    }
  ]
}
```

In this example, the Worker advertises `process_csv` twice, with two different acceptance declarations:

- The first accepts database requests containing between 101 and 10,000 records.
- The second accepts file requests containing more than 10,000 records.

A Request must satisfy every requirement within at least one declaration to be eligible for that Worker. It does not need to satisfy both declarations.

Multiple entries with the same `name` therefore represent alternative acceptance criteria for the same Job type. They do not represent separate Job types or additional execution capacity.

### Supported types and operators

| Type | Supported operators |
|---|---|
| `boolean` | `equals`, `notEquals` |
| `integer` | `equals`, `notEquals`, `lessThan`, `lessThanOrEqual`, `greaterThan`, `greaterThanOrEqual` |
| `number` | `equals`, `notEquals`, `lessThan`, `lessThanOrEqual`, `greaterThan`, `greaterThanOrEqual` |
| `string` | `equals`, `notEquals`, `in`, `notIn` |
| `case_string` | `equals`, `notEquals`, `in`, `notIn` |
| `array` | `contains`, `notContains` |

string comparisons do not use case sensitivity while case_strings do use case sensitivity. There are no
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
  Request.
- Every requirement supplied by the Request must correspond to a declaration from
  the worker.
- A missing submitted field cannot satisfy a worker requirement.
- An extra submitted field cannot be accepted when the worker has not declared
  it.
- All declared conditions must be satisfied.
- A declaration with no requirements accepts a Request for that Job type without requiring any specific input fields, and rejects Requests that contain any.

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
declarations and submitted Request requirements:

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
agreed payload is:

```json
{
  "id": "42",
  "key": "worker-authentication-key",
  "start": 1,
  "version": "1.1"
}
```

| Field | Type | Purpose |
|---|---|---|
| `id` | String | Assigned or retained worker ID |
| `key` | String | New or retained worker authentication key |
| `start` | Integer | Worker's next outgoing message number |
| `version` | String | Protocol version selected for this connection |

Rules:

- New workers receive a newly assigned ID and key.
- Returning workers supply their existing worker ID and Worker key to identify
  their persistent identity.
- Returning Workers must also supply the correct registration passkey.
- A valid Worker key may identify and associate the returning Worker with its
  existing identity and history; it is not the primary access credential.
- An expired Worker key does not prevent the returning Worker from registering
  when the registration passkey is valid. The conductor associates the Worker
  with the existing identity and may issue a replacement key.
- `start` supplies the worker's next outgoing message number.
- `version` is the mutually supported protocol version selected by the
  conductor.
- Returning Workers must supply a Worker key matching the supplied Worker ID.
- An incorrect Worker key results in registration rejection, even when the registration passkey is correct.
- An expired Worker key is accepted for identifying the existing Worker, provided it matches the supplied Worker ID and the registration passkey is valid.
- An unknown Worker ID is rejected when supplied as an existing identity.

```json
{
  "messageId": "42c_1",
  "type": "REGISTER_ACCEPTED",
  "correlationId": "0",
  "payload": {
    "id": "42",
    "key": "worker-authentication-key",
    "start": 1,
    "version": "1.1"
  }
}
```

### REGISTER_REJECTED

`REGISTER_REJECTED` is a conductor-originated response to `REGISTER`. Its agreed
payload is:

```json
{
  "reasons": [
    {
      "code": "INVALID_PASSKEY",
      "message": "The supplied registration passkey is invalid."
    }
  ]
}
```

Rules:

- `reasons` is a collection of rejection reasons.
- Multiple reasons may be supplied.
- Each reason should contain a machine-readable identifier and a human-readable
  explanation.
- Exact rejection codes are not yet exhaustive and can be established separately.

```json
{
  "messageId": "c_1",
  "type": "REGISTER_REJECTED",
  "correlationId": "0",
  "payload": {
    "reasons": [
      {
        "code": "INVALID_PASSKEY",
        "message": "The supplied registration passkey is invalid."
      }
    ]
  }
}
```

## Connection and availability

Workers may connect and disconnect without stopping the conductor. A
disconnection withdraws that worker's capabilities from active matching. It
does not delete submitted Requests or execution history.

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

Each Assignment has a unique `assignmentId` identifying that particular execution attempt. Assignment IDs use the format `<requestId>_<incrementing number>`, with the number incrementing for each new Assignment belonging to the same Request. The conductor is authoritative over Assignment ownership and Request state. Worker reports, including reports submitted after reconnection, are accepted only when the Assignment remains valid. A stale Assignment cannot overwrite or complete a Request that has been reassigned.

Disconnection alone does not mean that an assignment or job has failed.
Unfinished work may continue after reconnection if the conductor determines
that the assignment remains valid.

## HEARTBEAT

`HEARTBEAT` is a periodic, one-way worker-originated status report. It is not
ping/pong and has no dedicated response. It reports the state of every execution
slot so the conductor can monitor liveness and reconcile assignments.

Its payload contains:

- `slots`: the worker's complete collection of execution slots.
- `newKey`: Optional worker replacement authentication key. It is included
  only while a key replacement is pending.

Each slot contains:

- `status`: the current state of that individual slot.
- `metrics`: a required collection, which may be empty.

Slots with an assignment also contain `requestId` and `assignmentId`.

Slot statuses are:

- `WAITING`: The slot is available and waiting for an assignment.
- `WORKING`: The slot has an assignment and is preparing to execute it or
  actively executing it.
- `CANCELLING`: The slot has received a cancellation instruction and is in the
  process of stopping its assignment.

A worker reports every slot, including waiting slots. The number of reported
slots corresponds to the worker's registered capacity (`count`). Completed and
failed assignments are removed from the slot collection and reported through
their dedicated protocol messages.

`metrics` is present for every slot regardless of status. Its internal structure
and specific metric definitions remain deferred to future monitoring design.

Example with occupied and waiting slots:

```json
{
  "messageId": "worker-123_5",
  "type": "HEARTBEAT",
  "correlationId": "0",
  "payload": {
    "newKey": "worker-replacement-authentication-key",
    "slots": [
      {
        "status": "WORKING",
        "metrics": {},
        "requestId": "request-456",
        "assignmentId": "assignment-789"
      },
      {
        "status": "CANCELLING",
        "metrics": {},
        "requestId": "request-457",
        "assignmentId": "assignment-790"
      },
      {
        "status": "WAITING",
        "metrics": {}
      },
      {
        "status": "WAITING",
        "metrics": {}
      }
    ]
  }
}
```

Idle-worker example:

```json
{
  "messageId": "worker-123_6",
  "type": "HEARTBEAT",
  "correlationId": "0",
  "payload": {
    "slots": [
      {
        "status": "WAITING",
        "metrics": {}
      },
      {
        "status": "WAITING",
        "metrics": {}
      },
      {
        "status": "WAITING",
        "metrics": {}
      },
      {
        "status": "WAITING",
        "metrics": {}
      }
    ]
  }
}
```

The conductor uses heartbeat reports to:

- Monitor worker liveness.
- Reconcile reported assignments against authoritative assignment records.
- Detect invalid or stale assignments and issue cancellation instructions.

Worker-reported state is informational for reconciliation, not authoritative
truth; conductor records remain authoritative. Worker responsiveness is
monitored through heartbeat timeouts and connection health. Heartbeat interval,
timeout and reconnection grace period are orchestrator configuration settings,
not protocol constants. Heartbeats do not independently trigger scheduling
checks.

## CANCEL

`CANCEL` is a conductor-to-worker message. Its payload is:

| Field | Type | Purpose |
|---|---|---|
| `assignmentId` | String | Identifies the particular assignment attempt to cancel |

```json
{
  "messageId": "worker-123c_4",
  "type": "CANCEL",
  "correlationId": "0",
  "payload": {
    "assignmentId": "assignment-789"
  }
}
```

The assignment ID is required because the same Request may be assigned to the same
worker more than once. `requestId` identifies the individual Request;
`assignmentId` identifies the particular execution attempt.

On receiving `CANCEL`, the worker behaves as follows:

- If the assignment is active, begin cancellation.
- If it is already cancelling, ignore duplicate cancellation instructions.
- If it is no longer active, do nothing.
- Cancellation is cooperative: the worker is responsible for stopping the
  execution.
- Once cancellation completes, move the affected slot to `WAITING` and remove
  its assignment fields.

No separate cancellation acknowledgement is required. The next heartbeat
naturally reports the slot as `WAITING`.

The conductor independently invalidates assignments it decides to cancel or
reassign. Cancellation cooperation does not determine validity. Results from
invalidated assignments must not be accepted as authoritative. Cancellation
itself does not trigger a scheduling check.

## ASSIGN

`ASSIGN` is a conductor-to-worker message. Its payload contains:

| Field | Type | Purpose |
|---|---|---|
| `requestId` | String | Identifies the original Request |
| `assignmentId` | String | Identifies this particular execution attempt |
| `jobType` | String | Identifies the operation the worker must perform |
| `requirements` | Opaque object | The actual original requirements supplied by the requester |

```json
{
  "messageId": "worker-123c_5",
  "type": "ASSIGN",
  "correlationId": "0",
  "payload": {
    "requestId": "request-456",
    "assignmentId": "assignment-789",
    "jobType": "image_resize",
    "requirements": {}
  }
}
```

`requestId` identifies the individual Request. `assignmentId` identifies a
particular attempt to execute that request. Each retry receives a new
`assignmentId` while retaining the original `requestId`. `requirements` is the
actual job specification; it is not unrelated metadata and no separate `input`
field is used.

The worker is expected to execute a received assignment. There is no separate
assignment acceptance or rejection message. The worker may send `FAILED` if it
cannot execute the assignment, including when a local operational problem
prevents execution.

When a duplicate `ASSIGN` arrives, the worker checks the incoming
`assignmentId` against its current assignments:

- If that assignment is already active, the worker discards the duplicate.
- Otherwise, the worker accepts the assignment and begins execution.
- The worker reports its current assignments through `HEARTBEAT`.
- If the conductor believes an assignment should be active but it is absent
  from the worker's heartbeat, the conductor may resend `ASSIGN`.

Existing authoritative assignment validation and reconciliation rules continue
to apply.

## COMPLETED

`COMPLETED` is a worker-to-conductor message. Its payload contains:

| Field | Type | Purpose |
|---|---|---|
| `requestId` | String | Identifies the original Request |
| `assignmentId` | String | Identifies the execution attempt that produced the result |
| `result` | Opaque | Result payload intended for the requester |

```json
{
  "messageId": "worker-123_8",
  "type": "COMPLETED",
  "correlationId": "0",
  "payload": {
    "requestId": "request-456",
    "assignmentId": "assignment-789",
    "result": {}
  }
}
```

The conductor validates both identifiers and checks whether the assignment is
still authoritative. If valid, the conductor records the outcome and makes the
result available to the requester according to the result-retention and delivery
rules.

## FAILED

`FAILED` is a worker-to-conductor message. Its payload contains:

| Field | Type | Purpose |
|---|---|---|
| `requestId` | String | Identifies the original Request |
| `assignmentId` | String | Identifies the failed execution attempt |
| `failure` | Opaque, optional | Worker-supplied failure information |

```json
{
  "messageId": "worker-123_9",
  "type": "FAILED",
  "correlationId": "0",
  "payload": {
    "requestId": "request-456",
    "assignmentId": "assignment-789",
    "failure": {}
  }
}
```

The conductor does not interpret or classify `failure`. It owns retry decisions.
A failed Assignment does not necessarily mean that the overall Request has failed.

Each retry is a new Assignment and receives a new `assignmentId` while retaining
the original `requestId`. Requests that fail and are permitted to retry return to the
back of the main queue. The retry limit is configurable at orchestrator startup
and is not a fixed protocol constant.

If retries are exhausted, the Request enters the `FAILED` state. The requester can observe the final status and retrieve the available outcome through the requester-facing API according to the lifecycle rules.

## ACKNOWLEDGED

`ACKNOWLEDGED` is a conductor-to-worker message sent in response to receiving
`COMPLETED`, `FAILED`, or a heartbeat containing a pending worker key
replacement.

### Assignment outcome acknowledgement

Its assignment-outcome payload contains:

| Field | Type | Purpose |
|---|---|---|
| `requestId` | String | Identifies the original Request |
| `assignmentId` | String | Identifies the execution attempt |

```json
{
  "messageId": "worker-123c_6",
  "type": "ACKNOWLEDGED",
  "correlationId": "worker-123_8",
  "payload": {
    "requestId": "request-456",
    "assignmentId": "assignment-789"
  }
}
```

The acknowledgement tells the worker that the outcome message was received and
handled, allowing the worker to discard its pending outcome. It confirms receipt
and handling, not necessarily acceptance as the authoritative result.

If the assignment has been invalidated, superseded or otherwise rejected, the
conductor discards the outcome but still sends `ACKNOWLEDGED`. No independent or
unsolicited acknowledgement is sent.

There is no generic acknowledgement mechanism for every message.

### Completion replacement and delivery

Outcome retransmission uses the same reliability behaviour for `COMPLETED` and
`FAILED`:

1. The worker sends its outcome.
2. The conductor validates and handles it.
3. The conductor sends `ACKNOWLEDGED`.
4. The worker discards its pending outcome after receiving the acknowledgement.
5. If the acknowledgement is lost, the worker retransmits the original outcome
   using the same `messageId`.
6. The conductor recognises that the assignment outcome has already been handled
   and sends `ACKNOWLEDGED` again.

Normal acknowledgement handling means the worker stops retransmitting after the
first successful acknowledgement. Retransmitted outcomes do not use a generic
retry message.

Once an outcome has been recorded for an Assignment, subsequent submissions for that Assignment are treated as duplicates and do not replace the recorded outcome. The conductor acknowledges duplicate outcomes so the worker can stop retransmitting. Outcomes from invalidated or superseded Assignments are always discarded.

### Worker key-rotation acknowledgement

The key-rotation acknowledgement uses `passwordRotated` to indicate that the replacement key has been successfully committed as the active worker key. It does not contain `requestId` or `assignmentId`. Its `correlationId` references the heartbeat message that carried the replacement key.

Example:

```json
{
  "messageId": "worker-123c_7",
  "type": "ACKNOWLEDGED",
  "correlationId": "worker-123_10",
  "payload": {
    "passwordRotated": true
  }
}
```

When a returning Worker registers using an expired but matching key and the correct registration passkey, the conductor generates a replacement key and holds it in memory only. The replacement is provided through `REGISTER_ACCEPTED.key`. It is not persisted at this stage, and the existing database key remains active.

The Worker includes the replacement key in `HEARTBEAT.newKey` and continues including it in every subsequent heartbeat until acknowledged.

When the conductor receives the replacement key, it validates it and commits it as the active worker key in the database. The previous key is invalidated as part of this update. Only after the database commit succeeds does the conductor send `ACKNOWLEDGED` with `passwordRotated: true`.

If the acknowledgement is lost, the Worker continues including `newKey` in every heartbeat. The conductor recognises that the replacement key has already been committed and sends `ACKNOWLEDGED` again.

Once the Worker receives `ACKNOWLEDGED.passwordRotated`, it replaces its locally stored key with the new key and stops including `newKey` in subsequent heartbeats.

If the conductor restarts before the replacement key has been committed, the in-memory replacement is lost. The original database key remains active. The Worker must register again using its existing identity, original key and registration passkey to receive another replacement key.

The conductor does not automatically rotate expired keys that have not been presented by a registering Worker.

`newKey` is the replacement worker authentication key used for rotation. `passkey` is the orchestrator registration credential supplied by `REGISTER`. The two fields are distinct.

No heartbeat response mechanism or separate key-rotation message type is added.

## Result retention

Result strings, including failure information, are retained permanently as part of the Assignment history.

Result files, whether produced by a successful or failed Assignment, are retained for a configurable period measured from Assignment completion. The retention period is configurable as a multiple of the Request's `replyAfter` value; the exact multiplier is an implementation/configuration detail.

Retrieving a result does not reset or extend its retention period.

File metadata remains associated with its Assignment permanently for historical and debugging purposes. However, once a file has expired and its contents have been deleted, its metadata is no longer included in results returned to the requester.

Result retention does not depend on whether the requester successfully retrieves the result.

## LEAVING

`LEAVING` is a worker-to-conductor message sent to indicate that the worker is
intentionally disconnecting. Its payload is empty:

```json
{
  "messageId": "worker-123_7",
  "type": "LEAVING",
  "correlationId": "0",
  "payload": {}
}
```

On receiving `LEAVING`, the conductor removes the worker's advertised
capabilities and capacity from active availability and treats the worker as
disconnected. Historical worker identity and records remain preserved. No
separate deregistration handshake or acknowledgement is required.

If `LEAVING` is lost or is never received, normal heartbeat timeout and
connection-health handling eventually detects the disconnection.

## Protocol negotiation

The worker advertises the protocol versions it supports in `REGISTER.versions`.
The conductor selects one mutually supported version and returns it in
`REGISTER_ACCEPTED.version`. The protocol version negotiated during
registration is not repeated in subsequent common message envelopes.

If the worker and conductor have no compatible protocol version, the conductor
rejects registration with `REGISTER_REJECTED`.

The negotiated protocol version applies only to the current WebSocket
connection. A reconnecting worker negotiates again from the versions it supports.
Every new connection performs version negotiation again.

Versions use the `X.x` format. A major version change (`X`) is not
backwards-compatible. A minor version change (`x`) is backwards-compatible.

## Authentication and key lifecycle

The protocol distinguishes two credential types with separate responsibilities.

### Orchestrator registration passkey

- The registration passkey is the actual security credential.
- Every registration requires the correct orchestrator registration passkey,
  including registrations from returning Workers.
- A new worker supplies the registration passkey and does not supply an existing
  worker identity.
- A returning worker supplies its existing worker ID, Worker key and the
  registration passkey.
- A Worker key identifies a persistent Worker identity and its historical
  Assignments and statistics. Possession of a Worker key without the registration
  passkey does not grant registration or conductor access.
- The passkey is generated by the conductor using a cryptographically secure
  random generator.
- The passkey has 256 bits of entropy.
- The operator can copy the generated passkey into worker configuration.
- The conductor stores a hash rather than the original passkey.
- Argon2id is the preferred passkey hashing algorithm.
- The passkey must not be committed to source control.

### Worker authentication key

- New workers receive a newly assigned worker ID and authentication key.
- A returning worker supplies its existing Worker key so the conductor can
  associate it with the existing persistent identity and history.
- A valid registration passkey is required regardless of Worker key validity or
  expiry.
- Expired Worker keys do not prevent a returning Worker from registering under
  its existing identity when the registration passkey is valid.
- Worker-key expiry and rotation provide credential hygiene and identity
  continuity; they are not the primary security mechanism.
- If a replacement key was lost in transit or not successfully activated, the
  returning Worker can register again with its existing identity information
  and the registration passkey so the conductor can issue another replacement
  key.
- The Worker does not create a new identity merely because its key expired or a
  replacement was lost.
- A worker choosing to register without existing identity information registers
  as a new identity and receives a new worker ID.
- Authentication keys are generated by the conductor using a cryptographically
  secure random generator.
- Authentication keys have 256 bits of entropy.
- The conductor stores a SHA-256 hash of each worker key rather than the original
  key.
- Worker keys are verified using constant-time comparison.

Production communication uses secure WebSockets (`wss://`).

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

- How does the conductor establish that an assignment remains valid, including
  lease, timeout and reassignment rules?
- What authentication and authorization model will be used for requester/client access to the conductor API?

## Schema status

The following structures are already specified at the behavioral and field level:

- The common message envelope and message counter conventions.
- `REGISTER`, `REGISTER_ACCEPTED` and `REGISTER_REJECTED` payload fields shown
  in this document.
- `HEARTBEAT` payload fields: `slots`, `status`, `metrics`, `requestId`,
  `assignmentId`, and optional `newKey`.
- `CANCEL.payload.assignmentId`.
- `ASSIGN.payload.requestId`, `assignmentId`, `jobType` and `requirements`.
- `COMPLETED.payload.requestId`, `assignmentId` and `result`.
- `FAILED.payload.requestId`, `assignmentId` and optional `failure`.
- `ACKNOWLEDGED` assignment acknowledgements: `payload.requestId` and
  `payload.assignmentId`.
- `ACKNOWLEDGED` key-rotation acknowledgements:
  `payload.passwordRotated`.
- `LEAVING.payload` as an empty payload.

Exact formal JSON validation rules and wire encodings for these structures may
still require implementation specification. The result and failure payloads
remain opaque; this document does not infer additional fields.

## Related documents

- [Technical design document](./TDD.md)
- [Job lifecycle](./JOB_LIFECYCLE.md)

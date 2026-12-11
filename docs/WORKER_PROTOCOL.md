# Worker protocol and registration

This document records the agreed communication and registration principles for
workers. It is language-independent and describes intended behavior, not an
implemented protocol contract.

## Worker model

Workers are independent, long-running processes. They connect to the conductor
to register and receive work. A worker may disconnect or reconnect without
interrupting the conductor.

Workers initiate persistent connections to the conductor. JSON messages over
WebSocket are the current transport proposal, not a finalized decision. The
conductor remains responsible for orchestration; workers execute handlers and
report assignment progress and outcomes.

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
      "process_csv": {
        "requirements": {
          "file": {
            "types": ["csv"],
            "max_size_mb": 100
          }
        }
      },
      "resize_image": {}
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

Jobs without a suitable connected and eligible worker remain persisted while
waiting. A worker reconnecting may make its capabilities available again after
the conductor has established that it is connected and eligible.

## Assignment communication

The conductor pushes assignments to workers over their established
connections. The protocol is expected to support assignment delivery,
acknowledgements, progress, completion, failure, reconnection reconciliation,
cancellation and connection management.

Assignment IDs identify individual assignments, while attempt numbers
distinguish execution attempts. The conductor is authoritative over assignment
ownership and job state. Worker reports, including reports submitted after
reconnection, are accepted only when the assignment remains valid. A stale
assignment cannot overwrite or complete a job that has been reassigned.

Disconnection alone does not mean that an assignment or job has failed. On
reconnection, a worker may report the status of its outstanding assignments.
Unfinished work may continue, and completed results may be submitted after
reconnection, if the conductor determines that the assignment remains valid.

## Reconnection and recovery messages

The protocol should provide a reconnection report that identifies the worker
and lists each outstanding assignment it believes it is executing. The report
should include enough assignment context for the conductor to determine whether
the assignment remains authoritative.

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

## Required worker and conductor behaviours

The protocol contract is expected to include these message categories:

- **Reconnect/report outstanding assignments:** sent by a worker after
  reconnection to identify assignments it believes it is still executing.
- **Heartbeat:** sent periodically as a one-way worker-originated message to
  report liveness and active assignment state.
- **Cancel:** sent by the conductor to cancel a specific active assignment.
- **Progress update:** sent by a worker for an authoritative assignment,
  including assignment and attempt context.
- **Completed work submission:** sent by a worker for an authoritative
  assignment, including the assignment and attempt context and completed
  result.
- **Assignment acknowledgement:** sent by the worker to confirm receipt and
  execution authority for a delivered assignment.

The exact message names and acknowledgement semantics for these behaviours are
not yet established. Assignment identifiers or generations must be unambiguous,
but whether they are separate fields or combined with an attempt identifier is
an open protocol decision.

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
- It has a configured expiry measured from its creation time, not its last use.
- A valid key is retained when the worker reconnects.
- An expired key is replaced after the worker successfully authenticates using
  the orchestrator registration passkey.
- During key rotation, the conductor should account for delivery of the
  replacement key before the old key is invalidated.

The conductor should store an appropriate verifier for worker keys rather than
unnecessarily storing raw credentials.

The orchestrator registration passkey and worker authentication key expiry
durations, exact key-storage implementation, encryption algorithms, and passkey
rotation mechanism are not defined by this protocol.

## Open questions

The following protocol details are intentionally unresolved:

- Is WebSocket the final transport, and what are the connection and session
  semantics?
- Can registration and capabilities change while connected, and if so, how
  are registration changes and capacity updates sent, validated and applied?
- What heartbeat interval and timeout rules apply?
- Which reconnect message reports outstanding assignments, and what details
  must it contain?
- What exact reconnect acknowledgement message name and fields are required?
- How are progress, completion and cancellation correlated with assignment
  identifiers and generations, and how are stale reports acknowledged or
  rejected?
- How does the conductor establish that an assignment remains valid, including
  lease, timeout and reassignment rules?
- How are heartbeats and reconnection reports reconciled with each other?
- What production authentication and authorization model will be used?

## Related documents

- [Technical design document](./TDD.md)
- [Job lifecycle](./JOB_LIFECYCLE.md)

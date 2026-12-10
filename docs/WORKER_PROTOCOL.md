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

## Registration

When connecting, a worker dynamically registers:

- Its identity.
- The capabilities and job types it offers.
- The requirements it accepts for those capabilities.
- Its execution capacity.

The registration describes worker-advertised capability and capacity. The
conductor independently determines eligibility to receive work. A capability
is actively available only while its worker is connected and eligible.

Whether and how a worker may update registration or capabilities while
connected is not yet decided. The example in the TDD is illustrative and is
not a normative message schema.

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

## Heartbeat reconciliation

Heartbeats serve two purposes:

- Confirm that a worker is still connected and operational.
- Allow the conductor to reconcile the worker's locally tracked assignments
  against the conductor's authoritative assignment state.

The worker reports its current execution state through heartbeats. The exact
set of execution-state and assignment information reported is an open protocol
design decision. The conductor checks whether each reported assignment is still
valid and can determine whether it has been invalidated or reassigned.

If a worker is executing an assignment that is no longer authoritative, the
conductor instructs the worker to cancel that execution. A heartbeat response
may carry cancellation instructions or authoritative assignment information.
The worker must stop or ignore cancelled or stale executions and must not submit
results for assignments that the conductor has invalidated.

Conductor-side invalidation is authoritative and does not depend on receiving a
cancellation acknowledgement. Cancellation is cooperative: a late heartbeat or
result may arrive after cancellation, but the conductor must still reject the
stale assignment and cannot accept its result.

Heartbeats complement reconnection reconciliation. Exact heartbeat request and
response schemas and the mechanism for reporting assignments and execution
states remain unresolved.

For each outstanding assignment, the conductor replies with one of these
conceptual outcomes:

- **Assignment is valid:** the worker may continue execution and may report
  progress or submit a completed result for that assignment.
- **Assignment is cancelled:** the worker must stop the previous execution. A
  new assignment, if any, is delivered separately with a new assignment
  identifier or generation.
- **Assignment is stale or unknown:** the worker must ignore the local
  execution and must not submit work as a result of that assignment.

If the assignment remains valid after reconnection, progress and completed
result messages must include the assignment identifier or generation so the
conductor can verify authority. A worker must not submit a result for an
assignment that is no longer authoritative.

## Required worker and conductor behaviours

The protocol contract is expected to include these message categories:

- **Reconnect/report outstanding assignments:** sent by a worker after
  reconnection to identify assignments it believes it is still executing.
- **Progress update:** sent by a worker for an authoritative assignment,
  including assignment and attempt context.
- **Completed work submission:** sent by a worker for an authoritative
  assignment, including the assignment and attempt context and completed
  result.
- **Assignment cancellation:** sent by the conductor when reassignment invalidates
  a previous assignment. The worker must cease execution and treat subsequent
  reports or results for that assignment as non-authoritative.
- **Assignment acknowledgement:** sent by the worker to confirm receipt and
  execution authority for a delivered assignment.

The exact message names, envelope fields, acknowledgement semantics and
transport framing are not yet established. Assignment identifiers or generations
must be unambiguous, but whether they are separate fields or combined with an
attempt identifier is an open protocol decision.

## Security

The TDD proposes a shared development secret for initial worker authentication.
Production authentication and authorization remain outside the defined
protocol. Credentials must be supplied through environment configuration and
must not be committed to source control.

## Open questions

The following protocol details are intentionally unresolved:

- Is WebSocket the final transport, and what are the connection and session
  semantics?
- What fields identify a worker, and how are identity uniqueness and
  authentication handled?
- What is the normative registration and capability schema, including whether
  accepted criteria are called `requirements` or `accepts`?
- Can registration and capabilities change while connected, and if so, how
  are registration changes and capacity updates sent, validated and applied?
- How does the conductor detect a lost connection, and what heartbeat or
  timeout rules apply?
- What message envelope, protocol versioning, acknowledgement and error
  handling rules are required?
- Which reconnect message reports outstanding assignments, and what details
  must it contain?
- What exact reconnect acknowledgement and cancellation message names and
  fields are required?
- How are progress, completion and cancellation correlated with assignment
  identifiers and generations, and how are stale reports acknowledged or
  rejected?
- How does the conductor establish that an assignment remains valid, including
  lease, timeout and reassignment rules?
- What exact heartbeat request and response schemas should be used?
- How should workers report their current assignments and execution states?
- How should cancellation acknowledgements work?
- How should the conductor handle workers that fail to acknowledge cancellation?
- How are heartbeats and reconnection reports reconciled with each other?
- What production authentication and authorization model will be used?

## Related documents

- [Technical design document](./TDD.md)
- [Job lifecycle](./JOB_LIFECYCLE.md)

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
acknowledgements, progress, completion, failure, and connection management.

Assignment IDs identify individual assignments, while attempt numbers
distinguish execution attempts. The conductor is authoritative over assignment
ownership and job state. Worker reports, including reports submitted after
reconnection, are accepted only when the assignment remains valid. A stale
assignment cannot overwrite or complete a job that has been reassigned.

Disconnection alone does not mean that an assignment or job has failed. On
reconnection, a worker may report the status of its outstanding assignments.
Unfinished work may continue, and completed results may be submitted after
reconnection, if the conductor determines that the assignment remains valid.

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
- How does the conductor establish that an assignment remains valid, including
  lease, timeout and reassignment rules?
- What production authentication and authorization model will be used?

## Related documents

- [Technical design document](../Documents/TDD.md)
- [Job lifecycle](./JOB_LIFECYCLE.md)

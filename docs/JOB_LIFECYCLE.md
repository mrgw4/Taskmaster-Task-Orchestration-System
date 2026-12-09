# Job lifecycle

This document records the agreed job availability, expiry, assignment and
recovery principles. The exact state machine and implementation are not defined
yet.

## Submission and availability

The requester submits a job to the conductor. The conductor validates and
persists it, then returns a job identifier. The requester does not need to
remain connected while the job waits or executes.

A job remains persisted while waiting for a suitable worker. A suitable worker
must be connected, eligible, advertise a compatible capability, accept the
job's requirements and have capacity available. If no such worker is currently
available, the job may wait for a worker to reconnect or for another suitable
worker to become available.

The conductor owns matching, assignment and job state. Workers do not claim
ownership of jobs by registering capabilities or by reconnecting.

## Queue expiry

Jobs that are waiting for an eligible, connected worker remain in the main
scheduling queue for a configurable queue-expiry period. If no eligible worker
becomes available before the period expires, the job is abandoned and the
original requester is notified.

The queue-expiry period is separate from the worker disconnection grace period.
The exact queue-expiry duration is unresolved and must remain configurable.
Queue expiry also differs from completed-result retention. Completed results
are intended to remain available for approximately one minute after completion,
according to the TDD's existing retention policy. Expiring a result payload
does not by itself delete the job record or change the job's completed outcome.

## Assignment and execution attempts

When a suitable worker is selected, the conductor reserves capacity and
dispatches an assignment. The worker acknowledges, executes and reports
progress and an outcome. The conductor records the authoritative state.

An assignment ID distinguishes an individual assignment. An attempt number
distinguishes execution attempts for the job. At-least-once execution is the
current delivery guarantee; duplicate execution may occur, and exactly-once
execution is not guaranteed.

## Disconnection and recovery

A worker disconnection does not automatically constitute job failure. It
withdraws that worker's capabilities from active availability but does not
delete the job or its execution history.

When a worker disconnects while executing a job, the conductor allows a
configurable reconnection grace period:

- If the worker reconnects before the grace period expires and the assignment
  remains authoritative, it may report progress and submit a completed result
  for that assignment.
- If the grace period expires without reconnection, the assignment is
  invalidated and the job is returned to the back of the main scheduling queue.
- Recovered jobs receive no special priority. They compete for scheduling under
  the same rules as new jobs.
- The scheduler selects only eligible, connected workers whose advertised
  capabilities and requirements accept the job and whose available capacity can
  accommodate the assignment.

If the job is reassigned before the original worker reconnects, the original
worker must receive a cancellation instruction for the previous execution. The
worker must stop or ignore that stale execution and must not submit a result
that would alter the current job outcome.

Assignment identifiers or generations distinguish the authoritative assignment
from previous assignments. Assignment and attempt identifiers are checked before
progress is recorded or a result is accepted. A stale report or result is
rejected and must not overwrite or complete the job.

The exact reconnection grace duration is unresolved and must remain
configurable. Queue expiry and reconnection grace are independently configured
timeouts.

## Detailed states and transitions

The following states describe the agreed job and assignment behaviour. Exact
state names, persistence representation and transition implementation remain
open.

- **Queued:** the job is persisted and eligible for scheduling, but no eligible
  worker is currently connected or no worker has available capacity.
- **Assigned:** the conductor has reserved capacity and sent an assignment to
  a worker. The assignment is authoritative until invalidated or reassigned.
- **Executing:** the worker has acknowledged and is executing the assignment.
- **Completed:** the authoritative worker submitted a valid result and the
  conductor recorded the final outcome.
- **Abandoned (queue expiry):** the queued job exceeded its configurable
  queue-expiry period without an eligible worker becoming available. The
  requester is notified.
- **Invalidated / reassigned:** the previous assignment is no longer
  authoritative because its worker exceeded the reconnection grace period,
  reassignment occurred, or another valid authority transition took place.

Agreed transitions include:

1. **Queued -> Assigned:** a suitable, eligible, connected worker is selected
   and capacity is reserved.
2. **Assigned -> Executing:** the assignment is acknowledged and execution
   starts.
3. **Executing -> Completed:** a valid result for the current assignment is
   accepted.
4. **Assigned or Executing -> Queued:** reconnection grace expires before the
   assigned worker reconnects. The current assignment is invalidated and the
   job is appended to the back of the main queue.
5. **Queued -> Abandoned:** queue expiry occurs before an eligible worker
   becomes available.
6. **Executing -> Invalidated / reassigned:** a reassignment is established,
   the old worker is instructed to cancel and stale reports are rejected.
7. **Invalidated -> Assigned:** normal scheduling assigns the job again, with
   a new authoritative assignment identifier or generation.

After conductor restart, assignment validity and in-flight reconciliation rules
require additional design. The conductor must determine whether an assignment
can remain authoritative, but a restart must not itself invent a worker recovery
or queue-expiry timeout.

## Requester information

The requester must be informed when a job expires. The TDD also intends
completion notification and later status/result retrieval. The exact
notification and delivery acknowledgement mechanisms have not been decided.

## Open questions

- What exact reconnection grace duration should be used, where is it
  configured, and what is the default?
- What exact queue-expiry duration should be used, where is it configured, and
  what is the default?
- How are reconnection grace and queue expiry evaluated when the conductor
  restarts or workers remain disconnected?
- What requester notification mechanism is used for expiry and completion, and
  how are delivery failures or acknowledgements handled?
- Which job states and assignment transitions are permitted, particularly
  after expiry, worker loss, conductor restart and reassignment?
- What makes an assignment valid after reconnect, and how do leases, timeouts
  and reassignment interact?
- What retry limits and backoff rules apply, and when does an execution
  failure make the job terminal?
- How are assignment IDs and attempt numbers generated and persisted?
- How long are expired job records and execution history retained?

## Related documents

- [Technical design document](../Documents/TDD.md)
- [Worker protocol and registration](./WORKER_PROTOCOL.md)

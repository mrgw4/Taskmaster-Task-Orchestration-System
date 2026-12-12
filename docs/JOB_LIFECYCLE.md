# Job lifecycle

This document records the agreed job availability, expiry, assignment and
recovery principles. The exact state machine and implementation are not defined
yet.

## Submission and availability

The requester submits a job to the conductor. The conductor:

1. Validates and normalises the submitted requirements.
2. Checks the fleet capability catalogue for a potential match using the job
   type and requirements.
3. Enqueues the job if the catalogue indicates a potential match.
4. Does not require a matching worker to be idle or have available capacity at
   submission time.

The fleet catalogue is only a precheck. The exact behavior for a job with no
catalogue match remains unresolved and must not be assumed to introduce a
rejection policy.

The conductor persists an accepted queued job and returns a job identifier.
The requester does not need to remain connected while the job waits or executes.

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
remain available for the orchestrator-configured result retention duration.
Expiring a result payload does not by itself delete the job record or change
the job's completed outcome.

## Assignment and execution attempts

When a suitable worker is selected, the conductor reserves capacity and
dispatches an assignment. The worker executes it and reports `COMPLETED` or
`FAILED`. No separate assignment acceptance message is required. The conductor
records the authoritative state.

Worker scheduling uses the main queue in its existing order:

1. When a worker becomes available, inspect queued jobs in order.
2. Filter candidates to job types advertised by that worker.
3. Check each candidate against the worker's original declarations.
4. A candidate is eligible if at least one original declaration for that worker
   satisfies the complete submitted requirement set.
5. Assign the first suitable job if the worker has available capacity.
6. If no suitable job exists, the worker remains available.

Actual assignment is based on the worker's original declarations and current
capacity, never on the consolidated fleet catalogue alone.

An assignment ID distinguishes an individual assignment. An attempt number
distinguishes execution attempts for the job. At-least-once execution is the
current delivery guarantee; duplicate execution may occur, and exactly-once
execution is not guaranteed.

The conductor controls retries. A retry receives a new assignment ID and retains
the original job ID. Failed jobs that are permitted to retry return to the back
of the main queue. The retry limit is configured at orchestrator startup.

## Disconnection and recovery

A worker disconnection does not automatically constitute job failure. It
withdraws that worker's capabilities from active availability but does not
delete the job or its execution history.

When a worker disconnects while executing a job, the conductor allows a
configurable reconnection grace period:

- If the worker reconnects before the grace period expires and the assignment
  remains authoritative, it may continue execution and submit a completed result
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
a result is accepted. A stale result is rejected and must not overwrite or
complete the job.

The exact reconnection grace duration is unresolved and must remain
configurable. Queue expiry and reconnection grace are independently configured
timeouts.

An intentional worker shutdown sends `LEAVING` with an empty payload. The
conductor removes that worker's advertised capabilities from active
availability and treats it as disconnected. If `LEAVING` is lost, heartbeat
timeout handling provides the fallback disconnection detection.

## Heartbeat reconciliation

Heartbeats provide liveness confirmation and assignment reconciliation while
the worker and conductor remain connected. The worker reports its current
execution state, and the conductor compares its locally tracked assignments
with the conductor's authoritative assignment state.

When the conductor determines that an executing assignment has been invalidated
or reassigned, it sends a `CANCEL` message identifying the assignment by
assignment ID. The worker cooperatively stops that execution and must not
submit a result for the invalidated assignment.

The conductor invalidates an assignment independently of cancellation
cooperation. A late result for the old assignment is treated as stale and
discarded.

`HEARTBEAT` is one-way and has no dedicated response. It reports the number of
active jobs and only the worker's currently active assignments. The worker
reports each assignment's job ID, assignment ID and status. Completed and
failed jobs are omitted.

There is no separate cancellation acknowledgement. Cancellation is reflected
naturally in the next heartbeat after the worker finishes stopping the
execution and removes the assignment from the active list.

## Completion acknowledgement and result replacement

A worker retains a successful result until the conductor acknowledges the
assignment with `ACKNOWLEDGED`. The conductor validates the assignment and
stores the result before acknowledging it.

The worker retransmits `COMPLETED` on the heartbeat interval until it receives
the acknowledgement. If the acknowledgement is lost, retransmission is
allowed. The conductor acknowledges a retransmitted result for an assignment
already stored and does not treat it as a new completion.

If multiple results arrive for the same still-valid assignment before delivery
to the requester, the newest result replaces the previously stored result.
Once delivered, later results for that assignment are discarded. Results from
invalidated or superseded assignments are always discarded.

## Detailed states and transitions

The following states describe the agreed job and assignment behaviour. Exact
state names, persistence representation and transition implementation remain
open.

- **Queued:** the job is persisted and eligible for scheduling, but no eligible
  worker is currently connected or no worker has available capacity.
- **Assigned:** the conductor has reserved capacity and sent an assignment to
  a worker. The assignment is authoritative until invalidated or reassigned.
- **Executing:** the worker is executing the delivered assignment. No separate
  assignment acceptance acknowledgement is required.
- **Completed:** the authoritative worker submitted a valid result and the
  conductor recorded the final outcome.
- **Abandoned (queue expiry):** the queued job exceeded its configurable
  queue-expiry period without an eligible worker becoming available. The
  requester is notified.
- **Invalidated / reassigned:** the previous assignment is no longer
  authoritative because its worker exceeded the reconnection grace period,
  reassignment occurred, or another valid authority transition took place.
- **Failed (recovery):** a queued or unassigned job is terminally failed because
  conductor state restoration failed. Previously completed jobs remain
  **Completed**, and their history is preserved.

Agreed transitions include:

1. **Queued -> Assigned:** a suitable, eligible, connected worker is selected
   and capacity is reserved.
2. **Assigned -> Executing:** the assignment is delivered and execution starts;
   no separate acceptance acknowledgement is required.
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
8. **Queued or Unassigned -> Failed (recovery):** recovery restoration fails,
   the outstanding queue is flushed, and affected requesters are notified.
9. **Assigned or Executing -> Invalidated:** failed-recovery handling
   invalidates each outstanding assignment and directs the worker to cancel its
   execution. The job outcome is **Failed (recovery)**, not **Completed**,
   when the result was not already accepted.
10. **Executing -> Queued:** the conductor accepts a failed execution that is
    permitted to retry. The retry is queued behind existing work with a new
    assignment ID and the original job ID.

After conductor restart, assignment validity and in-flight reconciliation rules
require a defined recovery sequence. The conductor must restore persisted state
from storage and reconcile that state against reconnecting workers.

**Normal recovery**

1. Workers repeatedly attempt to register while the conductor is unavailable.
2. The conductor attempts to restore its previous persisted state.
3. Workers reconnect and register using their existing identities.
4. The conductor reconciles outstanding assignments with restored job state.
5. Normal scheduling resumes only after recovery succeeds.

**Failed recovery**

1. If state restoration fails, the conductor raises a recovery-failure flag.
2. While the flag is active, newly registering workers must not receive new
   jobs.
3. Workers registering during this process are instructed to cancel all
   outstanding assignments and executions.
4. Queued and unassigned jobs are marked as failed.
5. Requesters are notified that their jobs have failed.
6. Previously completed job history is preserved.
7. The system returns to normal operation only after the recovery flush has
   completed.

Cancellation remains cooperative and does not replace conductor-side
invalidation. The affected assignments are invalidated when the recovery failure
is established, so later worker reports or results cannot be accepted. Exact
timeout values are unchanged and no restart-specific timeout is introduced.

The exact mechanisms for tracking the recovery-failure flag and flush
completion, handling workers that remain unresponsive or do not stop promptly,
and delivering requester failure notifications remain unresolved.

## Requester information

The requester must be informed when a job expires. The TDD also intends
completion notification and later status/result retrieval. Worker-to-conductor
completion acknowledgement is defined by `ACKNOWLEDGED`, but the exact
requester notification and delivery acknowledgement mechanisms have not been
decided.

## Open questions

- What exact reconnection grace duration should be used?
- What exact queue-expiry duration should be used?
- How are reconnection grace and queue expiry evaluated when the conductor
  restarts or workers remain disconnected?
- What heartbeat interval and timeout rules apply?
- How are workers that remain unresponsive or fail to stop promptly handled?
- How are the recovery-failure flag and recovery flush completion tracked?
- How are requester failure notifications for failed recovery delivered?
- What requester notification mechanism is used for expiry and completion, and
  how are delivery failures or acknowledgements handled?
- Which job states and assignment transitions are permitted, particularly
  after expiry, worker loss, conductor restart and reassignment?
- What makes an assignment valid after reconnect, and how do leases, timeouts
  and reassignment interact?
- What retry backoff rules apply, and what failure details or state transitions
  determine that a job is terminal?
- How are assignment IDs and attempt numbers generated and persisted?
- How long are expired job records and execution history retained?

## Related documents

- [Technical design document](./TDD.md)
- [Worker protocol and registration](./WORKER_PROTOCOL.md)

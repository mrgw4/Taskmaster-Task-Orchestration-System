# Request and Assignment lifecycle

This document records the agreed Request availability, assignment, expiry and
recovery principles. The persistent Request statuses are `QUEUED`, `RUNNING`,
`SUCCEEDED` and `FAILED`, and the persistent Assignment statuses are `RUNNING`,
`SUCCEEDED`, `FAILED` and `CANCELED`. Some transition details and implementation
mechanisms remain undecided.

## Submission and availability

The requester submits a Request for a Job to the conductor. The conductor:

1. Validates and normalises the submitted requirements.
2. Checks the fleet capability catalogue for a potential match using the job
   type and requirements.
3. Enqueues the Request if the catalogue indicates a potential match.
4. Does not require a matching worker to be idle or have available capacity at
   submission time.

The fleet catalogue is only a precheck. The exact behavior for a Request with no
catalogue match remains unresolved and must not be assumed to introduce a
rejection policy.

The conductor persists an accepted queued Request and returns a request identifier.
The requester does not need to remain connected while the Request waits or executes.

A Request remains persisted while waiting for a suitable worker. A suitable worker
must be connected, eligible, advertise a compatible capability, accept the
Request's requirements and have capacity available. If no such worker is currently
available, the Request may wait for a worker to reconnect or for another suitable
worker to become available.

The conductor owns matching, Assignment and Request state. Workers do not claim
ownership of Requests by registering capabilities or by reconnecting.

## Queue expiry

Requests that are waiting for an eligible, connected worker remain in the main
scheduling queue for a configurable queue-expiry period. If no eligible worker
becomes available before the period expires, the Request transitions to
`FAILED`. Queue expiry is represented by the failure reason recorded for the
Request, not by an additional persistent status. The original requester is
notified according to the eventually established notification mechanism.

The queue-expiry period is separate from the worker disconnection grace period.
The exact queue-expiry duration is unresolved and must remain configurable.
Queue expiry also differs from completed-result retention. Completed results
remain available for the orchestrator-configured result retention duration.
Expiring a result payload does not by itself delete the Request record or change
the Request's completed outcome.

## Assignment and execution attempts

When a suitable worker is selected, the conductor reserves capacity and
dispatches an assignment. The worker executes it and reports `COMPLETED` or
`FAILED`. No separate assignment acceptance message is required. The conductor
records the authoritative state.

Worker scheduling uses the main queue in its existing order when one of the
established scheduling triggers occurs:

1. Inspect queued Requests in order.
2. Filter candidates to job types advertised by that worker.
3. Check each candidate against the worker's original declarations.
4. A candidate is eligible if at least one original declaration for that worker
   satisfies the complete submitted requirement set.
5. Assign the first suitable Request if the worker has available capacity.
6. If no suitable Request exists, the worker remains available.

Actual assignment is based on the worker's original declarations and current
capacity, never on the consolidated fleet catalogue alone.

An `assignmentId` distinguishes an individual Assignment. Assignment IDs use
`<requestId>_<incrementing number>`; for example, Request `125` may have
Assignments `125_001`, `125_002` and `125_003`.

The incrementing number is per Request and persistent across conductor
restarts. It is not a separate protocol attempt identifier. The exact database
representation of the counter remains an implementation detail.

At-least-once execution is the current delivery guarantee; duplicate execution
may occur, and exactly-once execution is not guaranteed.

The conductor controls retries. A worker-reported failed execution makes that
Assignment `FAILED`. If the Request is permitted to retry, the Request returns
to `QUEUED` and is appended to the back of the main queue. The retry creates a
new Assignment ID while retaining the original `requestId`. The retry limit is
configured at orchestrator startup.

## Disconnection and recovery

### Normal worker disconnection

A normal worker disconnection does not automatically constitute Request failure.
It withdraws that worker's advertised capabilities and registered execution
capacity from active availability but does not delete the Request or its
execution history. Historical worker identity and records remain preserved.

When a worker disconnects while executing a Request, a configurable reconnection
grace period applies:

- If the Worker reconnects while the Assignment remains authoritative, it may
  continue execution or submit its result.
- If the Assignment is still authoritative and has not been reassigned, it can
  be restored to the reconnecting Worker.
- If the Assignment has already been reassigned, the old Assignment is
  invalidated, becomes `CANCELED`, and the reconnecting Worker receives `CANCEL`.
- If the grace period expires, the Assignment is invalidated and becomes
  `CANCELED`; the Request returns to `QUEUED` and goes to the back of the main
  scheduling queue.
- Recovered Requests receive no special priority. They compete for scheduling
  under the same rules as new Requests.

The scheduler checks eligibility against the Worker's original declarations and
current capacity. It does not infer eligibility solely from the consolidated
fleet capability catalogue.

Assignment identifiers distinguish the authoritative Assignment from previous
Assignments. A stale result is rejected and must not overwrite or complete the
Request.

The exact reconnection grace duration is unresolved and must remain
configurable. Queue expiry and reconnection grace are independently configured
timeouts.

An intentional worker shutdown sends `LEAVING` with an empty payload. The
conductor removes that worker's advertised capabilities and registered execution
capacity from active availability and treats it as disconnected. Historical
worker identity and records remain preserved. If `LEAVING` is lost, heartbeat
timeout handling provides the fallback disconnection detection.

### Conductor restart recovery

Conductor restart recovery is separate from the normal worker reconnection grace
period:

1. Restore persistent state.
2. Reconstruct the Request queue from active Requests ordered by `createdAt`.
   Perfect restoration of the previous queue ordering is not required.
3. Make outstanding Requests available for reassignment rather than waiting for
   their previous Workers to reconnect.
4. Do not perform capability prechecks on recovered Requests during startup;
   the fleet catalogue is incomplete until Workers reconnect.
5. As Workers reconnect and send their first heartbeat, reconcile their reported
   Assignments against authoritative database records.
6. If another Worker has not already received the Request, restore the original
   Assignment and retain its original `assignmentId`; restoration does not create
   a new Assignment. Remove the associated Request from the reconstructed
   scheduling queue so another Worker cannot assign it while the original
   Assignment remains authoritative.
7. If another Worker has already received the Request, invalidate the old
   Assignment, mark it `CANCELED`, and send `CANCEL` to the reconnecting Worker.

Requests that cannot currently be serviced remain queued and eventually become
`FAILED` through the normal timeout mechanism.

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

Cancellation itself does not trigger a scheduling check. A reassignment or
restoration decision remains subject to the established scheduling rules.

`HEARTBEAT` is a periodic, one-way status report and has no dedicated response.
It reports every execution slot, including waiting slots. Each slot has a
status and required `metrics` collection; an occupied slot also includes its
request ID and assignment ID. Completed and failed assignments are removed from the
slot collection and reported through their dedicated protocol messages.

When a duplicate `ASSIGN` arrives, the worker checks the incoming
`assignmentId` against its current assignments. An already-active assignment is
discarded and is not executed again. If the conductor believes an assignment
should be active but it is absent from heartbeat reporting, the conductor may
resend `ASSIGN`.

The conductor uses heartbeats for liveness monitoring and reconciliation
against its authoritative Assignment records, not as a general-purpose
scheduling trigger.

Scheduling checks occur only on:

1. Worker registration, after the Worker sends its first heartbeat.
2. Assignment completion, whether successful or failed.
3. New Request submission.

Subsequent heartbeats do not independently trigger scheduling. Cancellation
itself does not trigger scheduling.

There is no separate cancellation acknowledgement. Cancellation is reflected
naturally in the next heartbeat after the worker finishes stopping the
execution and changes the affected slot to `WAITING`.

## Completion acknowledgement and result replacement

A worker retains pending `COMPLETED` or `FAILED` outcomes until the conductor
acknowledges them with `ACKNOWLEDGED`. The acknowledgement confirms receipt and
handling, even if the assignment was invalidated or the outcome was rejected as
non-authoritative.

If an acknowledgement is lost, the worker retransmits the original outcome using
the same `messageId`. The conductor recognises an outcome already handled and
sends `ACKNOWLEDGED` again. Normal acknowledgement handling means the worker
stops retransmitting after successful acknowledgement.
Outcomes for invalidated assignments are not accepted as authoritative, but the
conductor still sends `ACKNOWLEDGED`.

If multiple results arrive for the same still-valid assignment before delivery to the requester, the newest result is discarded and the oldest result is retained. The conductor does not accept a new result for an assignment that has already been completed and acknowledged.
Once delivered, later results for that assignment are discarded. Results from
invalidated or superseded assignments are always discarded.

Result-payload expiry is separate from queue expiry. Results are retained with
an expiry measured from completion, and successful delivery retains the result
for approximately one additional minute. This additional retention is
provisional and configurable, not a fixed protocol constant. Failed delivery
does not extend expiry, retrieval does not reset expiry, and expired payloads
are deleted while Request records and historical outcome information remain.

## Persistent statuses and lifecycle terms

Persistent Request statuses are:

- `QUEUED`
- `RUNNING`
- `SUCCEEDED`
- `FAILED`

Queue expiry and failed recovery set the affected Request to `FAILED`, with an
appropriate failure reason. `ABANDONED`, `TIMED_OUT` and `FAILED_RECOVERY` are
not separate persistent Request statuses.

Persistent Assignment statuses are:

- `RUNNING`
- `SUCCEEDED`
- `FAILED`
- `CANCELED`

An Assignment invalidated by the conductor becomes `CANCELED`, including when
it is superseded by reassignment. It must not be recorded as `FAILED` merely
because the conductor invalidated it. This distinction matters for worker
reliability tracking.

Terms such as Assigned, Executing, Abandoned, Invalidated and Reassigned are
descriptive lifecycle terms. They do not replace the persistent status values
listed above.

Agreed transitions include:

1. **QUEUED -> RUNNING:** a suitable Worker is selected and an Assignment is
   created and dispatched.
2. **RUNNING Assignment -> SUCCEEDED:** a valid outcome is accepted for the
   current Assignment.
3. **RUNNING Assignment -> FAILED:** the worker reports a failed execution.
4. **RUNNING Assignment -> CANCELED:** the conductor invalidates or supersedes
   the Assignment.
5. **RUNNING Request -> QUEUED:** a failed execution is permitted to retry and
   the Request is queued behind existing work.
6. **QUEUED or RUNNING Request -> FAILED:** queue expiry or another established
   terminal failure condition is reached.

A successful Assignment makes the Request `SUCCEEDED` only if its result is
selected according to the result rules. A retry moves the Request back to
`QUEUED`; a failed Assignment alone does not necessarily fail the Request.

If state restoration fails, the conductor uses its failed-recovery handling:
affected outstanding Assignments are invalidated and become `CANCELED`, queued
or unassigned Requests become `FAILED`, and Requests with outstanding
Assignments become `FAILED` if their outcomes have not already been accepted.
Previously completed Requests and their history remain preserved. Canceled
outstanding Assignments must not leave their associated Requests in `RUNNING`.
Cancellation is cooperative and does not replace conductor-side invalidation;
stale worker reports or results are not accepted.

The exact mechanisms for tracking a recovery-failure flag and flush completion,
handling workers that remain unresponsive or do not stop promptly, and
delivering requester failure notifications remain unresolved.

## Requester information

The requester must be informed when a Request expires. The TDD also intends
completion notification and later status/result retrieval. Worker-to-conductor
completion acknowledgement is defined by `ACKNOWLEDGED`, but the exact
requester notification and delivery acknowledgement mechanisms have not been
decided.

## Open questions

- What exact reconnection grace duration should be used?
- What exact queue-expiry duration should be used?
- How are reconnection grace and queue expiry durations evaluated during normal
  worker disconnections?
- What heartbeat interval and timeout rules apply?
- How are workers that remain unresponsive or fail to stop promptly handled?
- How are the recovery-failure flag and recovery flush completion tracked?
- How are requester failure notifications for failed recovery delivered?
- What requester notification mechanism is used for expiry and completion, and
  how are delivery failures or acknowledgements handled?
- What makes an assignment valid after reconnect, and how do leases, timeouts
  and reassignment interact?
- What retry backoff rules apply, and what failure details or state transitions
  determine that a Request is terminal?
- How long are expired Request records and execution history retained?

## Related documents

- [Technical design document](./TDD.md)
- [Worker protocol and registration](./WORKER_PROTOCOL.md)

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

## Expiry

Jobs have configurable expiry conditions. The exact conditions are not yet
specified. Once a job expires, it is no longer executable, including by a
worker that becomes available later. The requester must be informed that the
job expired.

Job expiry is separate from completed-result retention. Completed results are
intended to remain available for approximately one minute after completion,
according to the TDD's existing retention policy. Expiring a result payload
does not by itself delete the job record or change the job's completed
outcome.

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

On reconnect, a worker may report the status of outstanding assignments. The
conductor decides whether each assignment remains valid and retains authority
over assignment ownership and job state. If an assignment remains valid,
unfinished work may continue. A completed result may also be submitted after
reconnection if that assignment remains valid.

If work has been reassigned, reports from the stale assignment must not
overwrite or complete the job. Assignment IDs and attempt numbers distinguish
the stale assignment from the current assignment and execution attempt.

Disconnection and reconnection handling does not establish a retry policy,
lease duration or exact recovery transition. Those rules require further
design.

## Requester information

The requester must be informed when a job expires. The TDD also intends
completion notification and later status/result retrieval. The exact
notification and delivery acknowledgement mechanisms have not been decided.

## Open questions

- Which expiry conditions are configurable, where are they configured, and
  what is the default?
- When and how are expiry conditions evaluated, including while the conductor
  or a worker is disconnected?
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

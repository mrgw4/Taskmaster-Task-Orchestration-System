# Data model

This document describes the conceptual persistent data model intended for
Taskmaster. It is not implemented and does not prescribe SQL columns, indexes,
cascade rules, migration details or a particular database implementation.
PostgreSQL is the selected database. The conceptual entities and relationships
are established, but tables, columns, indexes, cascade rules and detailed
persistence behavior remain to be designed.

The detailed wire protocol remains in [the worker protocol specification](./WORKER_PROTOCOL.md).
The runtime scheduling and reconnection behavior is described in [the job
lifecycle specification](./JOB_LIFECYCLE.md).

## Terminology

- **Job:** An operation type, such as `Image_Resize` or `Process_CSV`.
- **Request:** An individual invocation of a Job submitted by a user.
- **Assignment:** One execution attempt to fulfil a Request.
- **Worker:** A persistent identity representing a worker process.

A Request can have multiple Assignments. Each Assignment belongs to exactly one
Request and one Worker.

## Jobs

A Job is a persistent definition of an operation type. It contains:

- A unique name identifying the operation type.
- An optional, manually supplied description.

No additional permanent Job metadata is established though aditional workers can add to the requirements asociated with a given job.

### Job requirements

Job requirements are stored separately in a relational `job_requirements`
table. Each requirement belongs to one Job and contains:

- A requirement name.
- A requirement type.
- Whether the requirement is mandatory.

Similar requirements belonging to different Jobs are separate records, even
when their names and types match.

Usage counts can be derived from Requests that reference the Job. They are not
independent permanent Job metadata.

Job requirements are accumulated and updated as Workers register their declarations. The stored Job definition reflects the requirements known for that Job, including requirement names, types and mandatory status.

Requirement mandatory status is derived from the current and previous Worker declarations. Changes in the active Worker fleet may therefore change the mandatory status of a requirement without removing its stored metadata.

## Requests

A Request represents an individual invocation of a Job.

A Request:

- References its Job definition.
- Stores the actual supplied requirements as PostgreSQL JSONB.
- Retains the original request information needed for debugging and recovery.
- Has a unique request ID.
- Has a lifecycle status and relevant timestamps.
- References the Assignment whose outcome is authoritative after an outcome is
  selected.

The supplied requirements are validated against the Job definition before the
Request is accepted.

Limits for Request payload size and individual string size remain to be selected
and configured. They are required to prevent excessive memory consumption but
must not be invented as fixed protocol values.

Request statuses are:

- `QUEUED`
- `RUNNING`
- `SUCCEEDED`
- `FAILED`

Timeouts are failure reasons. They do not create separate Request statuses.

The Request does not duplicate the result payload of an Assignment. It instead
retains a reference to the authoritative Assignment.

## Request input files

Input files belong to their parent Request.

While a Request is active, actual input file contents are retained in separate
file storage. File metadata retained for the Request includes:

- Filename.
- Size.
- Type.
- A storage reference while the file contents exist.

Once the Request finishes, actual input file contents are deleted and file
metadata remains retained. The specific file-storage implementation remains
unresolved.

## Assignments

An Assignment is one execution attempt for a Request.

Each Assignment has:

- A unique `assignmentId`.
- A `requestId` identifying its parent Request.
- A `workerId` identifying the associated Worker.
- A status.
- Result or failure information.
- An `assignedAt` timestamp.
- A `finishedAt` timestamp.

Assignment statuses are:

- `RUNNING`
- `SUCCEEDED`
- `FAILED`
- `CANCELED`

`FAILED` represents a failed execution. `CANCELED` represents an Assignment
invalidated by the conductor. A conductor-canceled Assignment does not
automatically count as a worker failure.

Each retry creates a new Assignment with a new `assignmentId` while retaining
the original Request ID. Assignment IDs use the format
`<requestId>_<incrementing number>`, with the number incrementing independently
for each Request and persisting across conductor restarts. No separate protocol
attempt identifier is introduced.

Assignments are permanent historical records. An outstanding Assignment
invalidated through reassignment is marked `CANCELED` as quickly as possible.
An Assignment that reports an execution failure remains `FAILED`, even when the
Request is subsequently retried with a new Assignment. A previous Assignment
being replaced by a new retry is not, by itself, sufficient to mark that
previous Assignment `CANCELED`; it is `CANCELED` only when the conductor
invalidates or supersedes it as an outstanding Assignment.

### Assignment results

Results belong to Assignments, not directly to Requests.

A result may contain opaque data and/or files. Request outcome selection follows
these rules:

- A successful result becomes authoritative when selected for delivery to the
  requester.
- If multiple successful outcomes exist, the selected and delivered result is
  authoritative; later successes are discarded.
- If no success occurs, the last failure is sufficient as the Request's final
  outcome.

Result payloads and output-file contents are subject to a retention period measured from Assignment completion. The retention period is fixed and is not reset by retrieval.

Failed delivery does not extend the expiry. The exact retention period and extension remain configurable implementation details.

When the retention period expires, actual result contents are deleted whether or not the requester has collected them. Any result summaries and output-file metadata, along with historical Assignment information, remain available permanently.

Output/response files produced by an Assignment belong to that Assignment, not to the Request directly. Output-file metadata remains associated with the Assignment for historical and debugging purposes, including when the Assignment is `FAILED` or `CANCELED`. Retaining metadata does not imply that file contents are retained indefinitely.

The Request record must not duplicate the result payload.

## Workers

A Worker is a persistent identity representing a worker process.

The conceptual Worker record contains:

- `workerId`
- `activeKeyHash`
- `activeKeyExpiry`
- `pendingReplacementKeyHash`, when a replacement is pending
- `pendingReplacementKeyExpiry`, when a replacement is pending
- Optional user-assigned `name`
- `createdAt`
- `lastSeenAt`
- `removedAt`

`lastSeenAt` is updated on valid heartbeats.

Worker capabilities, registered capacity, active WebSocket connection and
active WebSocket session are runtime-only. Assignment history is obtained
through the relationship with Assignments and is not duplicated in the Worker
record.

Workers remain as persistent historical identities until manually removed.
Manual removal sets `removedAt`, deletes the active authentication key hash,
clears pending replacement key information and removes the Worker from active
runtime state. It does not physically delete the historical Worker identity or
destroy historical Assignment records or their identity references.

## Worker authentication

Worker authentication keys are generated by the conductor using a
cryptographically secure random generator with 256 bits of entropy.

The active credential and any pending replacement credential are distinguished
conceptually:

- `activeKeyHash` identifies the Worker authentication key currently associated with the Worker identity.
- `activeKeyExpiry` records the expiry of that issued active credential.
- `pendingReplacementKeyHash` identifies a replacement credential awaiting
  heartbeat validation.
- `pendingReplacementKeyExpiry` records the expiry of that replacement
  credential.

The configured key expiry period is used when generating a replacement key.
Changing the configured expiry period does not retroactively change the expiry
of keys already issued. The default key expiry duration remains unresolved.

The conductor stores replacement key hashes in the database before providing
the replacement key to the worker. The existing active key remains valid while
the replacement is pending, and no re-registration is required.

Only after the conductor successfully validates the pending replacement and
commits the promotion does it remove or invalidate the previous active key.
The pending replacement then becomes `activeKeyHash` and receives the
corresponding active expiry. The pending credential fields are cleared.

The conductor stores SHA-256 hashes rather than plaintext keys. Constant-time
comparison is used when verifying keys.

An expired active key does not prevent a Worker from registering under its
existing identity when it supplies the correct registration passkey. The Worker
key identifies the returning Worker and associates it with historical
Assignments and statistics; it is not the primary security credential.

A replacement key lost in transit does not require the Worker to create a new
identity. The Worker can register again using its existing identity information
and the valid registration passkey, allowing the conductor to issue another
replacement key. Key expiry and rotation provide credential hygiene and
identity continuity rather than the primary security boundary.

The default key expiry duration remains unresolved. The replacement and
acknowledgement protocol is established. The initial mechanism for delivering
a replacement key to the Worker remains unresolved.

A worker registering again as a new identity receives a new Worker ID.
Historical records retain the old identity.

The registration passkey is mandatory for every registration and is the actual
security credential. It is not a Worker record field. It may be generated and
stored according to the authentication rules in [the worker protocol
specification](./WORKER_PROTOCOL.md).

## Message history and counters

Message history is diagnostic and operational information, not the primary
business history.

Message records may be retained for:

- Debugging.
- Crash diagnostics.
- Protocol investigation.
- Auditing.

Operators may configure a global maximum message count, a per-worker maximum,
or unlimited retention. Unlimited retention carries a storage-consumption
warning. Message history can be exported and cleaned up.

Removing message history must not affect Requests, Assignments or persistent
protocol counters.

Worker-originated message counters survive conductor restarts.

Conductor-originated message IDs use one global persistent conductor-outgoing
message counter, not a separate persistent counter for each Worker.

The Worker record stores the last accepted worker-originated message number.
This allows the conductor to provide the next worker-originated message number
during registration.

A complete message-history schema and retention algorithm remain unresolved.
No complete protocol order or business authority is derived solely from message
history.

## Runtime-only information

The following information is runtime state, not persistent business data:

- Active WebSocket connections.
- Current Worker capabilities and declarations.
- Current Worker registered capacity.
- Current heartbeat slot state.
- Consolidated fleet capability catalogue or tree.
- In-memory Request queue.
- Other transient scheduling state.

Worker declarations are replaced on re-registration and are not persisted as
historical capability records.

The consolidated capability catalogue is derived from active declarations and
is rebuildable from those declarations. It is not a persistent source of truth
for individual Worker eligibility.

## Queue reconstruction and crash recovery

The Request queue is maintained in memory during normal operation.

After a crash, the conductor reconstructs the queue by loading active Requests
ordered by `createdAt`. Perfect restoration of the previous queue order is not
required and no persistent queue position or queue-order field is introduced.

Requests with outstanding Assignments may need to be moved to the back of the
reconstructed queue.

Recovered Requests must not undergo capability prechecks against the currently
connected fleet during startup. The capability catalogue is incomplete until
Workers reconnect.

As Workers reconnect:

1. They register normally.
2. They send their first heartbeat.
3. The conductor reconciles their reported Assignments against authoritative
   database records.
4. If the Request has not been picked up by another Worker, restore the original
   Assignment and remove the Request from the queue. Restoration retains the
   original `assignmentId`; it does not create a new Assignment.
5. If another Worker has already picked up the Request, invalidate the old
   Assignment, mark it `CANCELED`, and send the reconnecting Worker `CANCEL`.

Requests that cannot currently be serviced remain queued and eventually fail
through the normal timeout mechanism.

## Conceptual relationships

```text
Job
  ├── many Job Requirements
  └── many Requests

Request
 ├── many Assignments
 ├── many input-file metadata records
 └── zero or one authoritative Assignment reference

Assignment
 ├── one Request
 ├── one Worker
 └── many output-file metadata records

Worker
  └── many historical Assignments
```

The authoritative Assignment reference belongs to the Request and identifies
the Assignment selected for delivery or, if no success exists, the final outcome
context. It does not duplicate the Assignment result payload.

## Unresolved implementation choices

The following remain to be decided outside this conceptual model:

- Exact database column structures, constraints and indexes.
- Cascade and retention implementation.
- Request payload and individual string size limits.
- Result-file storage implementation.
- Exact message-history schema and cleanup algorithm.
- Storage details for the global conductor counter and per-Worker accepted
  worker-originated message number.

These choices do not alter the conceptual entities or relationships established
above.

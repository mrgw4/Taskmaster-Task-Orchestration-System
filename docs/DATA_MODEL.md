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

Job definitions and their associated requirement metadata are persistent. As Workers register their capability declarations, the conductor accumulates and updates the requirements associated with each Job, including requirement names, types and mandatory status. This metadata remains stored even when Workers disconnect.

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
- Records whether the Request was cancelled and the relevant cancellation metadata. Cancellation does not introduce a new Request lifecycle status.
- References the Assignment whose outcome is authoritative after an outcome is selected.

The supplied requirements are validated against the Job's current consolidated fleet validation checks before the Request is accepted. The conductor also checks individual Worker declarations when determining Worker eligibility.

Limits for Request payload size and individual string size remain to be selected and configured. They are required to prevent excessive memory consumption but must not be invented as fixed protocol values.

Request statuses are:

- `QUEUED`
- `RUNNING`
- `SUCCEEDED`
- `FAILED`

Timeouts are failure reasons. They do not create separate Request statuses.

The Request does not duplicate the result payload of an Assignment. It instead retains a reference to the authoritative Assignment.

## Request input files

Input files belong to their parent Request.

While a Request is active, actual input file contents are retained in separate file storage. File metadata retained for the Request includes:

- Filename.
- Size.
- Type.
- A storage reference while the file contents exist.

Once the Request finishes or its cancellation is accepted, actual input file contents are deleted and file metadata remains retained. The specific file-storage implementation remains unresolved.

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

Result strings are retained permanently as part of the Assignment's historical record.

Result files, including files produced by successful or failed Assignments, are subject to a retention period measured from Assignment completion. This period is fixed and is not reset or extended by retrieval. The retention period is configurable as a multiple of the Request's `replyAfter` value, with the exact multiplier remaining to be selected.

File metadata and Assignment history remain stored permanently for historical and debugging purposes. Expired file metadata is not included when results are returned to the requester.

Output-file metadata remains associated with its Assignment for historical and debugging purposes, including when the Assignment is FAILED or CANCELED. Retaining metadata does not imply that file contents are retained indefinitely.

## Workers

A Worker is a persistent identity representing a worker process.

The conceptual Worker record contains:

- `workerId`
- `activeKeyHash`
- `activeKeyExpiry`
- Optional user-assigned `name`
- `createdAt`
- `lastSeenAt`
- `removedAt`

`lastSeenAt` is updated on valid heartbeats.

Worker capabilities, registered capacity, active WebSocket connection, active WebSocket session and pending replacement credentials are runtime-only. Assignment history is obtained through the relationship with Assignments and is not duplicated in the Worker record.

Workers remain as persistent historical identities until manually removed. Manual removal sets `removedAt`, deletes the active authentication key hash and removes the Worker from active runtime state. It does not physically delete the historical Worker identity or destroy historical Assignment records or their identity references.

## Worker authentication

Worker authentication keys are generated by the conductor using a cryptographically secure random generator with 256 bits of entropy.

The persistent Worker record contains:

- `activeKeyHash`, identifying the Worker authentication key currently associated with the Worker identity.
- `activeKeyExpiry`, recording the expiry of that issued credential.

The configured key expiry period is used when generating a replacement key. Changing the configured expiry period does not retroactively change the expiry of keys already issued. The default key expiry duration remains unresolved.

The conductor stores SHA-256 hashes rather than plaintext keys. Constant-time comparison is used when verifying keys.

### Registration and expired keys

An expired active key does not prevent a Worker from registering under its existing identity. A returning Worker must provide its existing Worker ID, matching Worker key and valid registration passkey.

The registration passkey is the actual security credential. The Worker key identifies the returning Worker and associates it with historical Assignments and statistics.

An incorrect Worker key is rejected even when the registration passkey is correct. An expired but matching Worker key is accepted when accompanied by the correct registration passkey.

When a returning Worker registers with an expired but matching key, the conductor generates a replacement key and delivers it through `REGISTER_ACCEPTED`. The replacement is held in conductor memory only; it is not stored in the database at this stage. The existing active key remains unchanged and valid until the replacement is successfully committed.

### Replacement key rotation

After receiving the replacement key, the Worker includes it in the optional `newKey` field of subsequent `HEARTBEAT` messages until the conductor acknowledges the rotation.

When the conductor receives a valid replacement key, it commits the new key hash and expiry to the database. Only after the database commit succeeds does the conductor send `ACKNOWLEDGED` with `passwordRotated: true`, correlated to the heartbeat carrying the replacement key.

The previous active key is invalidated when the replacement is committed. The new key then becomes the active credential.

After receiving the acknowledgement, the Worker replaces its locally stored key with the new key and stops including `newKey` in heartbeats.

If the acknowledgement is lost, the Worker continues sending the replacement key. The conductor recognises that the replacement has already been committed and acknowledges it again.

A replacement key generated during registration but not yet returned by the Worker is not persisted. If the conductor restarts before receiving and committing that key, the pending replacement is lost and the existing database key remains valid. The Worker can register again using its existing identity information, old key and valid registration passkey to receive another replacement.

The conductor does not automatically rotate expired keys that have not been presented by a registering Worker.

Key expiry and rotation provide credential hygiene and identity continuity rather than the primary security boundary.

### New Worker identities

A Worker registering as a new identity receives a new Worker ID and authentication key. Historical records retain their previous Worker identity.

The registration passkey is mandatory for every registration and is the actual security credential. It is not a Worker record field. It may be generated and stored according to the authentication rules in [the worker protocol specification](./WORKER_PROTOCOL.md).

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

Worker-originated message counters survive conductor restarts. The Worker record persistently stores the last accepted worker-originated message number, allowing the conductor to provide the next number during registration.

Conductor-originated message IDs use one global persistent conductor-outgoing message counter, shared across all Workers rather than maintaining a separate persistent counter for each Worker.

These counters are persistent protocol state and are independent of message-history retention. Removing message-history records must not reset or otherwise affect them.

A complete message-history schema and retention algorithm remain unresolved. Message history is diagnostic information and is not the authoritative source of protocol state or business history.

## Runtime-only information

The following information is runtime state, not persistent business data:

- Active WebSocket connections.
- Current Worker capabilities and declarations.
- Current Worker registered capacity.
- Current heartbeat slot state.
- Consolidated fleet capability catalogue or tree.
- In-memory Request queue.
- Pending Worker key replacement credentials.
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
5. If another Worker has already picked up the Request, invalidate the old Assignment, mark it CANCELED, and send CANCEL to the Worker holding the invalidated Assignment.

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

These choices do not alter the conceptual entities, relationships or behavioural rules established above:

- Exact database column structures, constraints and indexes.
- Cascade and retention implementation.
- Request payload and individual string size limits.
- Result-file storage implementation.
- Exact message-history schema and cleanup algorithm.
- Storage details for the global conductor counter and per-Worker accepted
  worker-originated message number.

These choices do not alter the conceptual entities or relationships established
above.

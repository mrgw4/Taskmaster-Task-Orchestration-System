# Requester-facing API specification
## Summary

This document defines the initial HTTP API between applications and the
conductor. It does not define the Worker WebSocket protocol. Worker registration
authentication and requester/client authentication are separate concerns.

The API uses JSON request and response bodies. Resource identifiers are carried
in URL paths. Polling is the initial notification mechanism; Webhooks are not
part of this API.

The established domain terminology is:

- **Job:** an operation type.
- **Request:** an individual invocation of a Job submitted by a requester.
- **Assignment:** one execution attempt for a Request.

Related project rules are maintained in [the data model](./DATA_MODEL.md),
[the Request and Assignment lifecycle](./JOB_LIFECYCLE.md),
[the Worker protocol](./WORKER_PROTOCOL.md), and [the TDD](./TDD.md).

## General conventions

- Conventional HTTP methods and status codes apply.
- GET requests do not have request bodies.
- JSON uses the existing `requestId`, `assignmentId`, `jobName`, `replyAfter`,
  `QUEUED`, `RUNNING`, `SUCCEEDED`, and `FAILED` terminology where applicable.
- Authentication of requester applications is optional and depends on conductor
  configuration. When enabled, unauthenticated or invalid requests receive
  `401 Unauthorized` or `403 Forbidden`; authentication rules must not be
  confused with the Worker registration passkey or Worker key.
- Validation failures use `400 Bad Request`.
- Missing resources use `404 Not Found`.
- Conflicts with the Request or Assignment lifecycle use `409 Conflict`.
- Temporary inability to access a required resource or perform a precheck uses
  `503 Service Unavailable` where appropriate.

## Job discovery

### `GET /jobs`

Lists Jobs currently and previously supported by the Worker fleet. Job names and requirement metadata are retrieved from the conductor's stored Job definitions.

The response is structured JSON. Each Job entry includes the Job name and the
requirements currently known for that Job. A requirement includes its name,
declared type, and mandatory status. 

Success: `200 OK`

Example:

```json
{
  "jobs": [
    {
      "name": "resize_image",
      "requirements": [
        {
          "name": "width",
          "type": "integer",
          "mandatory": true
        },
        {
          "name": "source",
          "type": "string",
          "mandatory": true
        }
      ]
    }
  ]
}
```

An optional manually maintained Job description may be returned if the existing
Job data model supports it. It is not required by this endpoint.

Relevant errors:

- `401 Unauthorized` or `403 Forbidden` when requester authentication is
  configured and the requester is not authorized.
- `503 Service Unavailable` when the stored Job data is temporarily unavailable.

### `GET /jobs/{jobName}`

Returns the current acceptance checks the conductor uses to validate Requests
for the named Job. The response exposes the actual structured checks and
supported operators and constraints; it does not translate those checks into
human-readable descriptions.

Multiple Workers may advertise different acceptance criteria for the same Job.
This endpoint represents the fleet's consolidated acceptance possibilities,
derived from active Worker declarations. The conductor uses these consolidated
checks to validate submitted Requests without evaluating every Worker
declaration individually. Original Worker declarations remain the source of
truth when determining which individual Workers are eligible to execute a
Request.

Success: `200 OK`

The illustrative shape below uses the established requirement structure:

```json
{
  "name": "resize_image",
  "declarations": [
    {
      "width": {
        "type": "integer",
        "operators": [
          {
            "operator": "greaterThan",
            "value": 0
          },
          {
            "operator": "lessThanOrEqual",
            "value": 4096
          }
        ]
      },
      "source": {
        "type": "string",
        "operators": [
          {
            "operator": "equals",
            "value": "tiff"
          }
        ]
      }
    }
  ]
}
```

Supported type/operator combinations are:

| Type | Supported operators |
|---|---|
| `boolean` | `equals`, `notEquals` |
| `integer` | `equals`, `notEquals`, `lessThan`, `lessThanOrEqual`, `greaterThan`, `greaterThanOrEqual` |
| `number` | `equals`, `notEquals`, `lessThan`, `lessThanOrEqual`, `greaterThan`, `greaterThanOrEqual` |
| `string` | `equals`, `notEquals`, `in`, `notIn` |
| `array` | `contains`, `notContains` |

Without an operator, a requirement accepts any non-null value of its declared
type. Requirements within a declaration use AND semantics. Multiple declarations
for the same Job are alternatives using OR semantics.

An optional Job description may be included if manually maintained Job
information is available.

Relevant errors:

- `404 Not Found` when no current Job with `jobName` is available.
- `401 Unauthorized` or `403 Forbidden` when requester authentication is
  configured and the requester is not authorized.
- `503 Service Unavailable` when the fleet catalogue is temporarily unavailable.

## Request submission

### `POST /requests`

Submits an invocation of a Job. The request body accepts a Job name and the
Request's requirements:

```json
{
  "jobName": "resize_image",
  "requirements": {
    "width": 1920,
    "source": "png"
  }
}
```

Before accepting the Request, the conductor:

1. Validates the submitted requirements against the Job's current consolidated
   validation checks and normalises the requirements.
2. Checks whether any currently waiting Worker can perform the Request, using
   the original Worker declarations to determine eligibility.
3. Persists the accepted Request and either assigns it immediately to a suitable
   waiting Worker or adds it to the queue if no suitable Worker is currently
   available.

A Request can only pass validation if the active Worker fleet has the capability
to handle it. However, this does not guarantee that a suitable Worker is
currently available to execute it.

Requests that cannot be assigned immediately remain queued. When a Worker
finishes its current Assignment, the conductor checks the queue and can assign
an eligible queued Request to that Worker.

Success: `202 Accepted`

```json
{
  "requestId": "request-123",
  "status": "QUEUED",
  "replyAfter": 30
}
```

`replyAfter` communicates the recommended interval before the client checks 'GET /requests/{requestId}' again. Its representation and units are conductor configuration decisions to be specified during implementation.

Relevant errors:

- `400 Bad Request` for malformed JSON, an unknown or invalid Job requirement,
  unsupported types or operators, contradictory constraints, or strict
  mismatch between the submitted requirements and the Job.
- `401 Unauthorized` or `403 Forbidden` when requester authentication is
  configured and the requester is not authenticated or authorized.
- `404 Not Found` when the named Job is not currently known.
- `409 Conflict` if submission conflicts with a conductor state that prevents
  acceptance.
- `503 Service Unavailable` when the conductor cannot complete its validation or
  fleet capability precheck and must temporarily reject submission.

A submission that passes validation but has no current catalogue match remains
subject to the unresolved queue/no-match lifecycle policy; this API specification
does not assume that no-match submissions are rejected. The existing lifecycle
allows such Requests to wait and eventually fail by queue expiry.

## Request status and result

### `GET /requests/{requestId}`

Returns the Request's current persistent status and the conductor-configured
recommended polling interval:

- `QUEUED`
- `RUNNING`
- `SUCCEEDED`
- `FAILED`

The response includes available result or failure information. A result is
omitted until it is available. If no result payload is available because it has
expired, the response explicitly indicates that the result is expired rather than
changing or deleting the Request's historical status.

Example while running:

```json
{
  "requestId": "request-123",
  "status": "RUNNING",
  "replyAfter": 30,
}
```

Example after success:

```json
{
  "requestId": "request-123",
  "status": "SUCCEEDED",
  "replyAfter": 30,
  "result": {
    "data": "opaque successful result"
  }
}
```

Example after failure:

```json
{
  "requestId": "request-123",
  "status": "FAILED",
  "replyAfter": 30,
  "failure": {
    "reason": "Worker execution failed",
  }
}
```

`result` and `failure` are response representations rather than separate
endpoints. Polling this endpoint is the initial result-notification mechanism.
The exact result payload shape and exact failure codes remain opaque or
implementation-configurable details unless established by a later Job-specific
or protocol specification.

The state of an unavailable or expired result must be clear:

- Before a result exists, `result` is omitted or `null`.
- After expiry, `result` is omitted or `null` and the response indicates
  `resultExpired: true` without altering `status` or historical Assignment
  records.

There is no separate `/requests/{requestId}/result` endpoint.

Result retention starts when the authoritative Assignment completes. The
conductor applies a configurable multiple of `replyAfter` as the result
retention period. The exact multiple is operator-configurable and is not
established in the current design. Retrieval does not reset expiry. Expired
payloads are deleted, while the Request record, historical status, outcome
summary, and Assignment history remain available.

Relevant errors:

- `404 Not Found` when `requestId` does not identify a Request.
- `401 Unauthorized` or `403 Forbidden` when requester authentication is
  configured and the requester is not authorized to view the Request.
- `503 Service Unavailable` if Request status cannot currently be read.

## Request cancellation

### `DELETE /requests/{requestId}`

The conductor handles cancellation as follows:

- It checks whether the Request has an assigned Worker.
- If a Worker is assigned, the conductor sends that Worker a `CANCEL`
  message identifying the Assignment.
- The Request is removed from the queue and its metadata records that
  it was cancelled.
- If no Worker is assigned, the Request is simply removed from the
  queue and its metadata records the cancellation.
- If the Request's result is already available, cancellation fails.

The conductor's invalidation of an Assignment is authoritative.
An invalidated Assignment is recorded as `CANCELED`, and any subsequent
result from it is rejected.

Cancellation does not introduce a new persistent Request status. The
existing Request statuses remain `QUEUED`, `RUNNING`, `SUCCEEDED`,
and `FAILED`.

Possible HTTP responses are:

- `202 Accepted` if the conductor accepts a cancellation request while it can
  still be processed.
- `404 Not Found` if `requestId` does not identify a Request.
- `409 Conflict` if the Request is already in a terminal status or cancellation
  is no longer possible under lifecycle rules.
- `401 Unauthorized` or `403 Forbidden` when requester authentication is
  configured and the requester is not authorized to cancel the Request.
- `503 Service Unavailable` if cancellation cannot currently be processed.

The exact persistent and client-visible representation of accepted cancellation
remains unresolved and must be decided in the lifecycle or data-model
documentation before implementation.

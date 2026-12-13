# Architecture

The intended system architecture is described in [the TDD](./TDD.md).
This repository foundation does not implement orchestration components or
finalize the outstanding architecture decisions.

## Capability and scheduling overview

The conductor maintains original worker capability declarations and a derived
fleet-wide capability catalogue. Original declarations remain the authoritative
source for whether a particular worker can execute a Job. The catalogue is used
as a precheck for submitted Request requirements and as an optimisation for finding
potential workers.

The catalogue is conceptually a consolidation tree. Broader consolidated
acceptance spaces sit above narrower branches, and nodes retain relationships
to contributing original declarations. The exact tree structure and insertion
algorithm remain implementation/design considerations.

At submission, the conductor validates and normalises requirements and uses the
catalogue to determine whether the connected fleet has a potential capability
match. At scheduling time, the conductor uses the worker's original declarations
and current capacity to select the first suitable queued Request.

Heartbeats provide worker liveness monitoring and assignment reconciliation.
They do not independently trigger scheduling checks. Scheduling checks occur on
worker registration after the first heartbeat, Assignment completion and new Request
submission. The conductor reconciles worker-reported slots against authoritative
assignment records and retains ownership of Assignment and Request state.

The conductor independently invalidates a cancelled or reassigned assignment.
Late results for invalidated assignments are not authoritative. `CANCEL`
cancellation is cooperative and does not itself trigger scheduling. When a
worker intentionally disconnects, `LEAVING` removes its active capabilities and
capacity without deleting historical worker records.

Assignment outcomes are identified by `requestId` and `assignmentId`. `COMPLETED`
and `FAILED` are acknowledged by `ACKNOWLEDGED`; retransmission reuses the
original outcome message ID and acknowledgement confirms receipt and handling,
not necessarily authoritative acceptance.

This document describes the architectural separation of these functions; it
does not define implementation data structures or alter the worker protocol.

# Architecture

The intended system architecture is described in [the TDD](./TDD.md). This repository foundation does not implement orchestration components or finalize the outstanding architecture decisions.

## Capability and scheduling overview

The conductor maintains persistent Job definitions and runtime Worker capability declarations, alongside a derived fleet-wide capability catalogue.

Job definitions accumulate and update requirement metadata as Workers register their declarations. Requirement names, types and mandatory status are maintained as persistent Job metadata. Mandatory status is derived from current and previous Worker declarations, while the requirement metadata remains available when Workers disconnect.

Worker declarations are runtime-only and are replaced when a Worker registers again. The catalogue is derived from currently active declarations. Original declarations remain the authoritative source for whether a particular Worker can execute a Job. The catalogue is used as a precheck for submitted Request requirements and as an optimisation for finding potential workers.

The catalogue is conceptually a consolidation tree. Broader consolidated acceptance spaces sit above narrower branches, and nodes retain relationships to contributing original declarations. The exact tree structure and insertion algorithm remain implementation/design considerations.

At submission, the conductor validates and normalises requirements and uses the catalogue to determine whether the connected fleet has a potential capability match. At scheduling time, the conductor filters queued Requests by the Job types advertised by the Worker, then checks their requirements against the Worker's original declarations and current capacity to select the first suitable Request.

Heartbeats provide Worker liveness monitoring and Assignment reconciliation. They do not independently trigger scheduling checks. Scheduling checks occur on Worker registration after the first heartbeat, Assignment completion and new Request submission. The conductor reconciles Worker-reported slots against authoritative Assignment records and retains ownership of Assignment and Request state.

The conductor independently invalidates a cancelled or reassigned Assignment. Late results for invalidated Assignments are not authoritative. Cancellation through `CANCEL` is cooperative and does not itself trigger scheduling. When a Worker intentionally disconnects, `LEAVING` removes its active capabilities and capacity without deleting historical Worker records.

Assignment outcomes are identified by `requestId` and `assignmentId`. `COMPLETED` and `FAILED` are acknowledged by `ACKNOWLEDGED`; retransmission reuses the original outcome message ID and acknowledgement confirms receipt and handling, not necessarily authoritative acceptance.

This document describes the architectural separation of these functions; it does not define implementation data structures or alter the Worker protocol.
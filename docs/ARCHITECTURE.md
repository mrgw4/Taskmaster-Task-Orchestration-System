# Architecture

The intended system architecture is described in [the TDD](./TDD.md).
This repository foundation does not implement orchestration components or
finalize the outstanding architecture decisions.

## Capability and scheduling overview

The conductor maintains original worker capability declarations and a derived
fleet-wide capability catalogue. Original declarations remain the authoritative
source for whether a particular worker can execute a job. The catalogue is used
as a precheck for submitted job requirements and as an optimisation for finding
potential workers.

The catalogue is conceptually a consolidation tree. Broader consolidated
acceptance spaces sit above narrower branches, and nodes retain relationships
to contributing original declarations. The exact tree structure and insertion
algorithm remain implementation/design considerations.

At submission, the conductor validates and normalises requirements and uses the
catalogue to determine whether the connected fleet has a potential capability
match. At scheduling time, the conductor uses the worker's original declarations
and current capacity to select the first suitable queued job.

This document describes the architectural separation of these functions; it
does not define implementation data structures or alter the worker protocol.

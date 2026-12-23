# 0005: Modules register workflows with the engine

Status: accepted with RFC 0001, 2026-12-23

**Decision:** `engine` depends on no module. Modules publish `WorkflowDefinition`
beans from `engine.api`; later, `ai` implements a repair interface declared there.
**Why:** no dependency cycles, and new work needs no engine change.
**Trade-off:** what runs is found from the registry, not by reading engine code.

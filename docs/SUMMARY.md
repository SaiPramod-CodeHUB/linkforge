# Engineering summary

## Plan and rationale

1. **Engine first.** A stateful graph with gates, approvals and recovery is the core of the task.
2. **Then let it deliver.** The shortener is the output of three runs, so every claim about the
   engine can be checked against real code and real tests.
3. **Then break it.** Two drills show failure handling, not only success.

## Where each requirement is met

| Requirement | Where |
|---|---|
| Understanding and ambiguity | `requirements` stage, gate `spec-complete`, scenario 3 |
| Decomposition | `plan` stage, gate `plan-valid`: cycles, coverage of criteria, shared files, impact |
| Codebase reasoning | `ImpactAnalyzer`, scenario 2 |
| Dependency graph with entry and exit gates | `config/pipeline.yaml`, `Gates` |
| Parallel paths and synchronisation | `Engine.startReady`, scenario 1 |
| Context and lineage | Input hashes on every stage, `./linkforge why` |
| Approval for high-impact actions | `approvalTriggers` in `config/policy.yaml` |
| Retries, fallback, rollback, safe stop | `Engine`, drills 4 and 5 |
| Policy guardrails | `config/policy.yaml`, gate `policy`, `review` stage |
| Audit trail | `EventLog`, `./linkforge audit` |
| Success rate, retries, rollbacks, MTTR, latency | `./linkforge metrics`, [`evidence/metrics.md`](../evidence/metrics.md) |
| Re-planning | `Engine.invalidateOutdated`, scenario 3 |

## Testing

| What | How | Tests |
|---|---|---|
| Engine, gates, recovery | Real engine, config and git with a scripted agent | 36 |
| Service | Real HTTP against a running service and database, with a clock that tests can move | 79 |
| Everything together | `./linkforge demo --expect service`, also in CI | 3 scenarios |

Each service test is tagged with the criterion it proves. The `traceable` gate blocks a release when
a criterion has no passing test.

**A bug this found.** The first full run of scenario 3 released on an approval given before the limit
was changed. The cause: publishing one approval did not make the engine look again for outdated work.
Now it does, pending approvals are withdrawn when their foundation changes, and a stage waits for
everything before it, not only its direct neighbours. Two tests in `EngineTest.Replanning` cover it.

## Risks and guardrails

| Risk | Guardrail | What remains |
|---|---|---|
| An agent writes where it should not | Allowed paths per stage and per task, protected paths, no direct access | Harmful code inside an allowed file needs tests or a reviewer to notice |
| An agent weakens the tests | Build tasks cannot write tests, tests cannot be disabled or reduced in number | A test can still be weak. People should read the tests |
| A stale approval is used | Approval is tied to a content hash and withdrawn on change | None known |
| The log is edited | Hash chain | Someone who can rewrite the whole file can rebuild the chain. Storing the last hash elsewhere would close this |
| Runaway cost | Limits on attempts, repairs, time and tokens | The token limit is checked between stages |
| Instructions hidden in a request | The model has no tools, and gates treat its output like any other | People still have to read what they approve |
| Generated code runs during the build | Separate checkout, no shell access in production code | The build is not sandboxed. Use a container for requests from strangers |

## Trade-offs

- **Recorded drafts by default.** Repeatable and free, but a recording shows the orchestration and
  not how good a model is.
- **Whole files instead of patches.** Simple to check and to roll back. More text for a live model.
- **Rules instead of a model for review.** Predictable, but narrow.
- **H2 and in-memory limits.** No setup. Several instances would need PostgreSQL, a shared limiter
  and a decision about the cache.

## Assumptions

- One person at a time works on a run, on one machine.
- The shortener sits behind a gateway that handles login and TLS.
- The service under change is a Java project built with Maven.

## Limitations

- The live Claude agent has been tested only against a stand-in for the API.
- `--by` records a name but does not prove it. A real setup needs single sign-on.
- Nothing is deployed. `./linkforge promote` copies an approved release out, and a person runs it.
- Impact analysis matches type names. It does not see reflection or calls from other systems.
- In the recorded runs the scripted people answer at once, so "waiting for people" is close to zero.
- MTTR comes from a handful of recoveries on one machine. It shows the measurement, not a trend.
- The service has no load test, and anyone who can reach its API can read statistics.

## Next steps

1. Run the live agent on a set of requests and measure how often the first draft passes.
2. Run builds in a container without network.
3. Use pull requests for approvals, so that identity comes from the code host.

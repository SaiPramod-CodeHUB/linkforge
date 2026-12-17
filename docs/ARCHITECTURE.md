# Architecture

## Components

```mermaid
flowchart LR
    P([Person]) -->|answer, approve, reject, amend, stop| CLI
    CLI --> E[Engine]
    E -->|request with inputs and feedback| A[Agents<br/>recorded or Claude]
    E --> T[Tools<br/>impact, verify, review,<br/>readiness, release]
    A -->|proposal| G{Gates and policy}
    T -->|measurement| G
    G --> E
    E -->|the only writer| L[(Event log)]
    E -->|the only writer| W[(Git workspace)]
```

| Component | Job |
|---|---|
| `engine.Engine` | Starts stages whose dependencies are done, handles one result at a time, retries, repairs, rolls back |
| `engine.Gates` | Entry and exit checks, by the names used in `pipeline.yaml` |
| `run.EventLog`, `run.RunState` | Hash-chained log, and the state computed from it |
| `run.Workspace` | Git repository: the baseline plus one layer of files per stage |
| `worker.*` | Agents that propose, tools that measure |
| `report.*` | Metrics, Markdown report, HTML timeline |

## The graph

Defined in [`config/pipeline.yaml`](../config/pipeline.yaml). The `build` stage is a template. Once a
person approves the plan, it becomes one stage per task. This is the brownfield run:

```mermaid
flowchart LR
    requirements[requirements 👤] --> impact --> design[design 👤] --> plan[plan 👤]
    plan --> T1[build T1 👤] --> T2[build T2] --> T4[build T4]
    T1 --> T3[build T3] --> T4
    plan --> tests & docs
    T4 --> verify & review
    tests --> verify & review
    docs --> review
    verify & review --> readiness --> release[release 👤]
    verify -. failed test .-> T4
```

👤 waits for a person. Requirements, plan and release always do. Design and build stages do when they
touch the API contract, the database schema or dependencies.

## How one stage runs

1. All stages before it are finished, and the entry gates pass.
2. The worker gets its inputs, earlier feedback and a copy of the files. It cannot write anywhere.
3. The exit gates check the result. Problems go back to the agent as feedback.
4. If a person is needed, the result waits. The approval is tied to a hash of exactly that content.
5. The engine commits the files and records the event.

## When things go wrong

| Event | Response | Limit |
|---|---|---|
| Agent error or timeout | Retry with growing delay | 3 attempts, then the fallback agent gets 3 |
| Gate or person sends work back | New revision, with the reasons | 5 |
| Tests fail | Find the task responsible through the criteria tagged on the test, remove its files, reopen it | 2 repairs per run |
| A limit is reached | Remove everything, check that the workspace equals the baseline, end the run | |
| Stop request, time or token budget | Finish current stages, then stop. Can be resumed | |
| Crash | Rebuild the state from the log, repeat only interrupted stages | |

Removing work adds a commit. History is never rewritten.

## Re-planning

Each finished stage remembers the hash of every input it used. When an input changes, the stage is
reopened. If redone work comes out the same, its hash is the same and nothing after it is repeated.
A build task sees only its own slice of the plan, so changing one task leaves the others alone.

Requests for approval that rest on reopened work are withdrawn.

## Key decisions

| Decision | Why | Instead of | Cost |
|---|---|---|---|
| State is computed from the event log | The audit trail cannot disagree with the state, and crash recovery comes for free | A database plus a separate log | The log is read in full when a run opens |
| One thread records and commits, workers run in parallel | No locks and a clear order of events | Shared state between threads | Commits happen one at a time |
| Agents return proposals and have no tools | Every change passes the same checks | Agents that edit files and run commands, checked afterwards | An agent cannot try out its own code. It learns from gates |
| Tools, not agents, do impact, tests, review and readiness | These are measurements, so they should not be opinions | A model that reviews a model | Rules find only what they describe |
| Own engine of about 500 lines | The assignment is about orchestration, and each rule can be shown and tested | LangGraph, Temporal | No distributed workers |
| Tests are written from the specification, next to the code | Tests do not inherit the author's misunderstanding | Tests written by the same task | Both sides must agree on the contract first |
| Policy and pipeline are copied into each run | Rules cannot change halfway through | Reading the current file | A rule change needs a new run |

## The service

| Package | Job |
|---|---|
| `link` | Create and resolve links, URL rules, cache |
| `analytics` | Count clicks in the background, report statistics |
| `abuse` | Limit creation per client |
| `api`, `web` | HTTP, request ids, headers |

A redirect looks in the cache, then in the database, checks the expiry, publishes an event and
answers 302. The click goes to a bounded queue, and one writer thread stores batches. A slow
statistics table cannot slow down a redirect. Decisions are recorded in
[`service/docs/adr`](../service/docs/adr).

# Three scenarios

Each one starts from the result of the one before. The people are scripted, and the log names them
`human:demo script`. Event numbers refer to `events.jsonl` and `report.md` in [`evidence/`](../evidence).
They can shift by a few between runs, because lanes run in parallel.

## 1. Greenfield: build the service

**Request.** Four sentences: short links, statistics, analytics must not hurt redirects, operability.

**Understanding.** Eight testable criteria (GF-1 to GF-8). Assumptions are written down: a gateway
handles login, and click totals may lag.

**Decomposition.**

```text
T1 project, schema, shared event ─┬─ T2 create links and redirect ─┐
                                  ├─ T3 record and report clicks ──┼─ verify, review ─ release
                                  └─ T4 request id and headers ────┤
tests (from the specification) ────────────────────────────────────┤
docs ──────────────────────────────────────────────────────────────┘
```

**Orchestration.** The first plan makes T3 wait for T2. The reviewer rejects it, because analytics
needs only an event from T1. The second plan runs T2, T3 and T4 in parallel.

**Validation.** 21 tests. One of them fails if the API and the approved OpenAPI file differ.

## 2. Brownfield: expiring links and a cache

**Request.** Links that can end, and no database read for popular links. Existing clients must not
notice.

**Codebase reasoning.** The impact tool reads the code and follows who uses what. From four named
types it finds 11 affected types, three endpoints, one table and the test that uses these types
directly. `analytics` and `web` are not affected, and the plan gate would refuse a task that changes
them.

**Decomposition.** T1 schema, then T2 API and T3 cache in parallel, then T4 joins them.

**Orchestration.**

- T1 changes the schema, so it waits for a person before any file is written.
- T4's first draft returns a cached link without checking its expiry. Each part works alone, and the
  bug exists only where the two features meet.
- The test for BF-3 fails with `expected: 410 but was: 302`. BF-3 belongs to T4, so only T4 is rolled
  back and reopened, with the failure as feedback. The second draft passes.

**Validation.** 32 tests, including an upgrade of a database that holds version 1 data.

**Drill.** [`4-drill-unrepairable`](../evidence/4-drill-unrepairable): the agent never fixes the bug.
After two repairs the run ends and the workspace equals the baseline again.

## 3. Ambiguous: "People are abusing the shortener. Make it stop."

**Understanding.** "Abuse" could be flooding or dangerous targets. The agent asks four questions,
each with the reason, the options and a recommendation. It may not answer them itself. A gate
compares each answer with what a person gave.

**Decomposition.** T1 limits creation per client. T2 refuses private, local and disguised addresses.

**Dynamic re-planning.** At the release checkpoint a person lowers the limit from 30 to 10.

| Work | What happens |
|---|---|
| Waiting release approval | Withdrawn |
| Requirements, design, plan | Redone and approved again |
| T1, tests, docs | Redone, because the limit is in their inputs |
| T2 | Kept, because its part of the plan is unchanged |
| Verify, review, readiness, release | Run again on the new code |

**Validation.** 79 tests. They include 27 ways to write an internal address, such as `0x7f.1`.

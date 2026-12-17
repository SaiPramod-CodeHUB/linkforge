# Run greenfield-2

Computed from `events.jsonl`. Log check: intact.

| Run | Outcome | Working time | Waiting for people | Stage runs | Failed attempts | Fallbacks | Repairs | Rollbacks | Reopened | Approvals | Rejections | MTTR |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| greenfield-2 | completed | 17.9s | 0.0s | 19 | 4 | 1 | 0 | 0 | 0 | 5 | 1 | 0.6s |

Success rate 1 of 1 ended runs. Retries 21% of stage runs. Rollbacks 0% of stage runs. MTTR 0.6s over 2 recoveries.

## Graph

```mermaid
flowchart LR
    requirements --> impact
    impact --> design
    design --> plan
    plan --> build_T1
    plan --> build_T2
    build_T1 --> build_T2
    plan --> build_T3
    build_T1 --> build_T3
    plan --> build_T4
    build_T1 --> build_T4
    plan --> tests
    plan --> docs
    build_T1 --> verify
    build_T2 --> verify
    build_T3 --> verify
    build_T4 --> verify
    tests --> verify
    build_T1 --> review
    build_T2 --> review
    build_T3 --> review
    build_T4 --> review
    tests --> review
    docs --> review
    verify --> readiness
    review --> readiness
    readiness --> release
```

## Decisions by people

- request set by human:requester
- **requirements** approved by human:demo script: scope is right for a first release
- **design** approved by human:demo script: contract agreed
- **plan** REJECTED by human:demo script: T3 does not need T2. Analytics only needs the LinkVisited event from T1, so it can be built at the same time as the link API. Remove that dependency.
- **plan** approved by human:demo script
- **build:T1** approved by human:demo script
- **release** approved by human:demo script

## Decisions by agents

| Stage | Choice | Because | Instead of |
|---|---|---|---|
| requirements | Analytics may be slightly behind | the request says analytics must never slow a redirect | writing each click before answering |
| design | 302 with no-store | browsers keep 301 answers, so later clicks would never reach the service | 301 Moved Permanently |
| design | Random codes, with the primary key settling collisions | sequence numbers let anyone list all links | base62 of a counter |
| design | An in-memory queue for clicks | losing a few clicks in a crash is acceptable here and it needs no extra system | a message broker |
| design | H2 file database behind a repository class | the prototype runs with no setup, and only the repositories know about SQL | PostgreSQL from day one |
| plan | T2, T3 and T4 run in parallel after T1 | they share only the LinkVisited event and the schema, which T1 delivers | building analytics after the API |

## What happened

```text
   1  run           started greenfield with the recorded agent
   2  run           request set by human:requester
   3  run           answers set by engine
   4  requirements  started by recorded-agent, attempt 1, revision 1
   5  requirements  needs approval of 6f0301a3e0 (every requirements result needs a person)
   6  run           PAUSED, waiting for a person: requirements
   7  requirements  approved by human:demo script: scope is right for a first release
   8  run           resumed
   9  requirements  done
  10  impact        started by impact-analyzer, attempt 1, revision 1
  11  impact        done
  12  design        started by recorded-agent, attempt 1, revision 1
  13  design        attempt failed (error): injected fault: the agent did not respond
  14  design        started by recorded-agent, attempt 2, revision 1
  15  design        needs approval of 512813c7c8 (api-contract: docs/api/openapi.yaml)
  16  run           PAUSED, waiting for a person: design
  17  design        approved by human:demo script: contract agreed
  18  run           resumed
  19  design        done, 2 files in commit 2422d73b06
  20  plan          started by recorded-agent, attempt 1, revision 1
  21  plan          needs approval of e6f554fdf4 (every plan result needs a person)
  22  run           PAUSED, waiting for a person: plan
  23  plan          REJECTED by human:demo script: T3 does not need T2. Analytics only needs the LinkVisited event from T1, so it can be built at the same time as the link API. Remove that dependency.
  24  run           resumed
  25  plan          started by recorded-agent, attempt 1, revision 2
  26  plan          needs approval of 8684337e13 (every plan result needs a person)
  27  run           PAUSED, waiting for a person: plan
  28  plan          approved by human:demo script
  29  run           resumed
  30  plan          done
  31  build:T1      started by recorded-agent, attempt 1, revision 1
  32  tests         started by recorded-agent, attempt 1, revision 1
  33  docs          started by recorded-agent, attempt 1, revision 1
  34  build:T1      needs approval of 5bafd7efa8 (database-schema: src/main/resources/db/migration/V1__links_and_clicks.sql; dependencies: pom.xml)
  35  tests         done, 8 files in commit 7523ff8bbb
  36  docs          attempt failed (error): injected fault: the agent did not respond
  37  docs          started by recorded-agent, attempt 2, revision 1
  38  docs          attempt failed (error): injected fault: the agent did not respond
  39  docs          started by recorded-agent, attempt 3, revision 1
  40  docs          attempt failed (error): injected fault: the agent did not respond
  41  docs          FALLBACK agent takes over after 3 failures
  42  docs          started by recorded-fallback, attempt 1, revision 1
  43  docs          done, 1 files in commit 1b4f7de624
  44  run           PAUSED, waiting for a person: build:T1
  45  build:T1      approved by human:demo script
  46  run           resumed
  47  build:T1      done, 7 files in commit b9123d67b4
  48  build:T2      started by recorded-agent, attempt 1, revision 1
  49  build:T3      started by recorded-agent, attempt 1, revision 1
  50  build:T4      started by recorded-agent, attempt 1, revision 1
  51  build:T2      done, 13 files in commit bbd818c2f2
  52  build:T3      done, 5 files in commit bda258f3d3
  53  build:T4      done, 1 files in commit bf9d5c1928
  54  verify        started by verifier, attempt 1, revision 1
  55  review        started by reviewer, attempt 1, revision 1
  56  review        done
  57  verify        done
  58  readiness     started by readiness-checker, attempt 1, revision 1
  59  readiness     done
  60  release       started by releaser, attempt 1, revision 1
  61  release       needs approval of 31a6dfcd5f (every release result needs a person)
  62  run           PAUSED, waiting for a person: release
  63  release       approved by human:demo script
  64  run           resumed
  65  release       done
  66  run           COMPLETED at commit bf9d5c1928
```

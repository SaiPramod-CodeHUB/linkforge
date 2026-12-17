# Run greenfield-1

Computed from `events.jsonl`. Log check: intact.

| Run | Outcome | Working time | Waiting for people | Stage runs | Failed attempts | Fallbacks | Repairs | Rollbacks | Reopened | Approvals | Rejections | MTTR |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| greenfield-1 | completed | 16.9s | 0.0s | 15 | 0 | 0 | 0 | 0 | 0 | 5 | 1 | - |

Success rate 1 of 1 ended runs. Retries 0% of stage runs. Rollbacks 0% of stage runs. MTTR - over 0 recoveries.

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
  13  design        needs approval of 512813c7c8 (api-contract: docs/api/openapi.yaml)
  14  run           PAUSED, waiting for a person: design
  15  design        approved by human:demo script: contract agreed
  16  run           resumed
  17  design        done, 2 files in commit d8f471dc21
  18  plan          started by recorded-agent, attempt 1, revision 1
  19  plan          needs approval of e6f554fdf4 (every plan result needs a person)
  20  run           PAUSED, waiting for a person: plan
  21  plan          REJECTED by human:demo script: T3 does not need T2. Analytics only needs the LinkVisited event from T1, so it can be built at the same time as the link API. Remove that dependency.
  22  run           resumed
  23  plan          started by recorded-agent, attempt 1, revision 2
  24  plan          needs approval of 8684337e13 (every plan result needs a person)
  25  run           PAUSED, waiting for a person: plan
  26  plan          approved by human:demo script
  27  run           resumed
  28  plan          done
  29  build:T1      started by recorded-agent, attempt 1, revision 1
  30  tests         started by recorded-agent, attempt 1, revision 1
  31  docs          started by recorded-agent, attempt 1, revision 1
  32  build:T1      needs approval of 5bafd7efa8 (database-schema: src/main/resources/db/migration/V1__links_and_clicks.sql; dependencies: pom.xml)
  33  docs          done, 1 files in commit 7f7b5d41ca
  34  tests         done, 8 files in commit 8b31415c9f
  35  run           PAUSED, waiting for a person: build:T1
  36  build:T1      approved by human:demo script
  37  run           resumed
  38  build:T1      done, 7 files in commit f73fe9f4b6
  39  build:T2      started by recorded-agent, attempt 1, revision 1
  40  build:T3      started by recorded-agent, attempt 1, revision 1
  41  build:T4      started by recorded-agent, attempt 1, revision 1
  42  build:T2      done, 13 files in commit 8500424f55
  43  build:T3      done, 5 files in commit 6259c7080d
  44  build:T4      done, 1 files in commit dd0271c977
  45  verify        started by verifier, attempt 1, revision 1
  46  review        started by reviewer, attempt 1, revision 1
  47  review        done
  48  verify        done
  49  readiness     started by readiness-checker, attempt 1, revision 1
  50  readiness     done
  51  release       started by releaser, attempt 1, revision 1
  52  release       needs approval of 31a6dfcd5f (every release result needs a person)
  53  run           PAUSED, waiting for a person: release
  54  release       approved by human:demo script
  55  run           resumed
  56  release       done
  57  run           COMPLETED at commit dd0271c977
```

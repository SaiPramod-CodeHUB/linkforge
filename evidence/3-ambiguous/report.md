# Run ambiguous-1

Computed from `events.jsonl`. Log check: intact.

| Run | Outcome | Working time | Waiting for people | Stage runs | Failed attempts | Fallbacks | Repairs | Rollbacks | Reopened | Approvals | Rejections | MTTR |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| ambiguous-1 | completed | 30.2s | 0.0s | 24 | 0 | 0 | 0 | 0 | 12 | 7 | 0 | - |

Success rate 1 of 1 ended runs. Retries 0% of stage runs. Rollbacks 0% of stage runs. MTTR - over 0 recoveries.

## Graph

```mermaid
flowchart LR
    requirements --> impact
    impact --> design
    design --> plan
    plan --> build_T1
    plan --> build_T2
    plan --> tests
    plan --> docs
    build_T1 --> verify
    build_T2 --> verify
    tests --> verify
    build_T1 --> review
    build_T2 --> review
    tests --> review
    docs --> review
    verify --> readiness
    review --> readiness
    readiness --> release
```

## Decisions by people

- request set by human:requester
- answers set by human:demo script
- **requirements** approved by human:demo script: these are the answers we gave
- **design** approved by human:demo script
- **plan** approved by human:demo script
- answers set by human:demo script
- **requirements** approved by human:demo script: security wants the stricter limit
- **design** approved by human:demo script
- **plan** approved by human:demo script
- **release** approved by human:demo script

## Decisions by agents

| Stage | Choice | Because | Instead of |
|---|---|---|---|
| requirements | Ask before specifying | each answer changes what gets built, and the limit affects real users | guessing a common limit and presenting it as a requirement |
| design | Token bucket | a fixed window lets a client send twice the limit around the minute change | a counter per minute |
| design | No DNS lookup when checking a target | the answer can change after the check, and the service never opens the target | resolving each host on create |
| plan | Two independent tasks | the limit and the destination rules share no files, so a change to one leaves the other alone | one abuse task |

## What happened

```text
   1  run           started ambiguous with the recorded agent
   2  run           request set by human:requester
   3  run           answers set by engine
   4  requirements  started by recorded-agent, attempt 1, revision 1
   5  requirements  asks: Q1, Q2, Q3, Q4
   6  run           PAUSED, waiting for a person: requirements
   7  run           answers set by human:demo script
   8  run           resumed
   9  requirements  REOPENED, input changed: answers
  10  requirements  started by recorded-agent, attempt 1, revision 1
  11  requirements  needs approval of dac4283ce1 (every requirements result needs a person)
  12  run           PAUSED, waiting for a person: requirements
  13  requirements  approved by human:demo script: these are the answers we gave
  14  run           resumed
  15  requirements  done
  16  impact        started by impact-analyzer, attempt 1, revision 1
  17  impact        done
  18  design        started by recorded-agent, attempt 1, revision 1
  19  design        needs approval of 37e2f0a11b (api-contract: docs/api/openapi.yaml)
  20  run           PAUSED, waiting for a person: design
  21  design        approved by human:demo script
  22  run           resumed
  23  design        done, 2 files in commit c6685d20bb
  24  plan          started by recorded-agent, attempt 1, revision 1
  25  plan          needs approval of c96e1647bd (every plan result needs a person)
  26  run           PAUSED, waiting for a person: plan
  27  plan          approved by human:demo script
  28  run           resumed
  29  plan          done
  30  build:T1      started by recorded-agent, attempt 1, revision 1
  31  build:T2      started by recorded-agent, attempt 1, revision 1
  32  tests         started by recorded-agent, attempt 1, revision 1
  33  docs          started by recorded-agent, attempt 1, revision 1
  34  build:T1      done, 5 files in commit 62a49c49b7
  35  build:T2      done, 2 files in commit 952f624aaa
  36  tests         done, 5 files in commit 8d66622969
  37  verify        started by verifier, attempt 1, revision 1
  38  docs          done, 1 files in commit 783e613970
  39  review        started by reviewer, attempt 1, revision 1
  40  review        done
  41  verify        done
  42  readiness     started by readiness-checker, attempt 1, revision 1
  43  readiness     done
  44  release       started by releaser, attempt 1, revision 1
  45  release       needs approval of 5d14bb1946 (every release result needs a person)
  46  run           PAUSED, waiting for a person: release
  47  run           answers set by human:demo script
  48  run           resumed
  49  requirements  REOPENED, input changed: answers
  50  release       REOPENED, input changed: requirements
  51  requirements  started by recorded-agent, attempt 1, revision 1
  52  requirements  needs approval of c62ed8d763 (every requirements result needs a person)
  53  run           PAUSED, waiting for a person: requirements
  54  requirements  approved by human:demo script: security wants the stricter limit
  55  run           resumed
  56  requirements  done
  57  impact        REOPENED, input changed: spec
  58  impact        started by impact-analyzer, attempt 1, revision 1
  59  impact        done
  60  design        REOPENED, input changed: spec
  61  design        started by recorded-agent, attempt 1, revision 1
  62  design        needs approval of 5e7d6d5c6f (api-contract: docs/api/openapi.yaml)
  63  run           PAUSED, waiting for a person: design
  64  design        approved by human:demo script
  65  run           resumed
  66  design        done, 2 files in commit 3a8597eb03
  67  plan          REOPENED, input changed: design, spec
  68  plan          started by recorded-agent, attempt 1, revision 1
  69  plan          needs approval of 904f09cf9d (every plan result needs a person)
  70  run           PAUSED, waiting for a person: plan
  71  plan          approved by human:demo script
  72  run           resumed
  73  plan          done
  74  build:T1      REOPENED, input changed: task
  75  tests         REOPENED, input changed: design, spec
  76  docs          REOPENED, input changed: design, spec
  77  build:T1      started by recorded-agent, attempt 1, revision 1
  78  tests         started by recorded-agent, attempt 1, revision 1
  79  docs          started by recorded-agent, attempt 1, revision 1
  80  build:T1      done, 5 files in commit 7fd79f6adf
  81  tests         done, 5 files in commit 2635aa349f
  82  verify        REOPENED, input changed: source-tree
  83  verify        started by verifier, attempt 1, revision 1
  84  docs          done, 1 files in commit ca5aa7da25
  85  review        REOPENED, input changed: tree
  86  review        started by reviewer, attempt 1, revision 1
  87  review        done
  88  verify        done
  89  readiness     REOPENED, input changed: spec, tree
  90  readiness     started by readiness-checker, attempt 1, revision 1
  91  readiness     done
  92  release       started by releaser, attempt 1, revision 1
  93  release       needs approval of 52103383d0 (every release result needs a person)
  94  run           PAUSED, waiting for a person: release
  95  release       approved by human:demo script
  96  run           resumed
  97  release       done
  98  run           COMPLETED at commit ca5aa7da25
```

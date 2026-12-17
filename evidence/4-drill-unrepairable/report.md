# Run brownfield-2

Computed from `events.jsonl`. Log check: intact.

| Run | Outcome | Working time | Waiting for people | Stage runs | Failed attempts | Fallbacks | Repairs | Rollbacks | Reopened | Approvals | Rejections | MTTR |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| brownfield-2 | failed | 44.0s | 0.0s | 16 | 0 | 0 | 2 | 9 | 0 | 4 | 0 | - |

Success rate 0 of 1 ended runs. Retries 13% of stage runs. Rollbacks 56% of stage runs. MTTR - over 0 recoveries.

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
    build_T2 --> build_T4
    build_T3 --> build_T4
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
- **requirements** approved by human:demo script: 410 for expired links is agreed with the campaign team
- **design** approved by human:demo script
- **plan** approved by human:demo script
- **build:T1** approved by human:demo script

## Decisions by agents

| Stage | Choice | Because | Instead of |
|---|---|---|---|
| requirements | 410 Gone for expired links | it tells the visitor that the link was real and has ended | 404, which looks like a typing error |
| design | A small LinkedHashMap cache | links are immutable, so size is the only limit needed and no dependency is added | Redis or Caffeine |
| design | Check expiry on read | it is exact to the moment and needs no background job | a scheduled job that deletes expired links |
| plan | The cache and the API change run in parallel | both need only the new Link type, and T4 joins them | one large task that is hard to review and to roll back |

## What happened

```text
   1  run           started brownfield with the recorded agent
   2  run           request set by human:requester
   3  run           answers set by engine
   4  requirements  started by recorded-agent, attempt 1, revision 1
   5  requirements  needs approval of 3726089949 (every requirements result needs a person)
   6  run           PAUSED, waiting for a person: requirements
   7  requirements  approved by human:demo script: 410 for expired links is agreed with the campaign team
   8  run           resumed
   9  requirements  done
  10  impact        started by impact-analyzer, attempt 1, revision 1
  11  impact        done
  12  design        started by recorded-agent, attempt 1, revision 1
  13  design        needs approval of a161519162 (api-contract: docs/api/openapi.yaml)
  14  run           PAUSED, waiting for a person: design
  15  design        approved by human:demo script
  16  run           resumed
  17  design        done, 2 files in commit f1390fd027
  18  plan          started by recorded-agent, attempt 1, revision 1
  19  plan          needs approval of 7255fa1fce (every plan result needs a person)
  20  run           PAUSED, waiting for a person: plan
  21  plan          approved by human:demo script
  22  run           resumed
  23  plan          done
  24  build:T1      started by recorded-agent, attempt 1, revision 1
  25  tests         started by recorded-agent, attempt 1, revision 1
  26  docs          started by recorded-agent, attempt 1, revision 1
  27  build:T1      needs approval of bf12bc5e26 (database-schema: src/main/resources/db/migration/V2__link_expiry.sql)
  28  tests         done, 4 files in commit 9f3a49bf7d
  29  docs          done, 1 files in commit ba87903514
  30  run           PAUSED, waiting for a person: build:T1
  31  build:T1      approved by human:demo script
  32  run           resumed
  33  build:T1      done, 3 files in commit f90135cc30
  34  build:T2      started by recorded-agent, attempt 1, revision 1
  35  build:T3      started by recorded-agent, attempt 1, revision 1
  36  build:T2      done, 7 files in commit 58ca1c7d9e
  37  build:T3      done, 1 files in commit fd598503dc
  38  build:T4      started by recorded-agent, attempt 1, revision 1
  39  build:T4      done, 1 files in commit c94f0a0936
  40  verify        started by verifier, attempt 1, revision 1
  41  review        started by reviewer, attempt 1, revision 1
  42  review        done
  43  verify        REPAIR by build:T4: tests-pass: LinkExpiryApiTest.aLinkVisitedJustBeforeItsExpiryIsGoneAfterIt [BF-3] failed: expected: 410 but was: 302
  44  build:T4      ROLLED BACK in commit b5950ecaeb: its work failed verification
  45  build:T4      started by recorded-agent, attempt 1, revision 2
  46  build:T4      done, 1 files in commit 62681a135d
  47  verify        started by verifier, attempt 1, revision 1
  48  verify        REPAIR by build:T4: tests-pass: LinkExpiryApiTest.aLinkVisitedJustBeforeItsExpiryIsGoneAfterIt [BF-3] failed: expected: 410 but was: 302
  49  build:T4      ROLLED BACK in commit d1b8af6a17: its work failed verification
  50  build:T4      started by recorded-agent, attempt 1, revision 3
  51  build:T4      done, 1 files in commit bc4ac18845
  52  verify        started by verifier, attempt 1, revision 1
  53  design        ROLLED BACK in commit ba938f4db6: the run failed
  54  tests         ROLLED BACK in commit ba938f4db6: the run failed
  55  docs          ROLLED BACK in commit ba938f4db6: the run failed
  56  build:T1      ROLLED BACK in commit ba938f4db6: the run failed
  57  build:T2      ROLLED BACK in commit ba938f4db6: the run failed
  58  build:T3      ROLLED BACK in commit ba938f4db6: the run failed
  59  build:T4      ROLLED BACK in commit ba938f4db6: the run failed
  60  run           FAILED: tests still fail after 2 repairs: tests-pass: LinkExpiryApiTest.aLinkVisitedJustBeforeItsExpiryIsGoneAfterIt [BF-3] failed: expected: 410 but was: 302 (baseline restored: true)
```

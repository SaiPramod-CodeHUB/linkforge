# LinkForge

An agentic software engineering system that takes a requirement to reviewed, tested and approved
code. It is shown on a URL shortener, which it builds from nothing and then changes twice.

**Agents propose. Gates check. People decide. Only the engine changes files.**

| Part | What it is |
|---|---|
| [`orchestrator/`](orchestrator) | The delivery system: a Java 21 command line tool |
| [`service/`](service) | Its output: a Spring Boot URL shortener with expiry, analytics, caching and abuse protection |
| [`config/`](config) | The pipeline graph, the policy and the model prompts |
| [`playbooks/`](playbooks) | The three scenarios: requests, recorded agent drafts and scripted people |
| [`evidence/`](evidence) | Logs, reports and timelines from five runs, including two failure drills |

`service/` is exactly what the three scenarios produce. `./linkforge demo --expect service` checks that.

## Quick start

You need JDK 21 and git, on macOS or Linux. The first build downloads Maven and the libraries.
After that no network or API key is needed.

```bash
./linkforge demo --expect service     # all three scenarios with scripted people, about 2 minutes
./linkforge metrics                   # success rate, retries, rollbacks, MTTR, time
./linkforge audit                     # checks that no log was edited
open runs/brownfield-1/timeline.html  # what happened, as a picture
```

Run the shortener on its own:

```bash
./mvnw -f service/pom.xml spring-boot:run
curl -i -X POST localhost:8080/api/v1/links -H 'Content-Type: application/json' \
  -d '{"url":"https://example.com/a/long/path"}'
```

Or in a container: `docker build -t shortener . && docker run -p 8080:8080 shortener`

Run all tests with `./mvnw verify`.

## Be the person in the loop

```bash
./linkforge run brownfield                              # works, then waits for you
./linkforge show brownfield-2 requirements              # read what you are approving
./linkforge approve brownfield-2 requirements --by sai
./linkforge resume brownfield-2
./linkforge reject brownfield-2 plan --by sai --reason "split task T2"
./linkforge why brownfield-2 src/main/java/dev/linkforge/shortener/link/LinkResolver.java
```

The recorded agent has no second draft for most stages, so after your own rejection it usually hands
in the same work again. A live agent would work from your reason.

`brownfield` starts from the newest finished `greenfield` run. `./linkforge --help` lists everything.

## Break it on purpose

```bash
./linkforge demo brownfield --fault build:T4=stubborn   # never fixes its bug: full rollback
./linkforge demo greenfield --fault docs=error*3        # outage: the fallback agent takes over
```

## Recorded and live agents

The default agent plays back drafts that were written beforehand, so the demo is repeatable. Only
the writing is recorded. Gates, approvals, git commits, builds, tests, repairs and rollbacks are
real, and one recorded draft has a real bug that the tests catch.

A live model works through the same gates, on your own requirement:

```bash
export ANTHROPIC_API_KEY=...
./linkforge run --request my-idea.md --base service --agent claude
```

The live agent is tested against a local stand-in for the API, not yet against the real one.

## Documents

- [Architecture](docs/ARCHITECTURE.md): components, control flow, decisions
- [Scenarios](docs/SCENARIOS.md): greenfield, brownfield and ambiguous, step by step
- [Engineering summary](docs/SUMMARY.md): plan, testing, risks, trade-offs, assumptions, limits

## Author

Sai Pramod Reddy Gopireddy ([SaiPramod-CodeHUB](https://github.com/SaiPramod-CodeHUB))

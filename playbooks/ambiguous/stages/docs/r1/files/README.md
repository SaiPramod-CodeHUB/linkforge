# Shortener service

Creates short links, redirects visitors and counts clicks.

```bash
mvn verify                  # build and test
mvn spring-boot:run         # http://localhost:8080
```

```bash
curl -i -X POST localhost:8080/api/v1/links \
  -H 'Content-Type: application/json' -d '{"url":"https://example.com/a/long/path"}'
# add "expiresAt":"2027-01-31T00:00:00Z" to make the link stop working then (at most 365 days away)
curl -i localhost:8080/CODE
curl localhost:8080/api/v1/links/CODE/stats
```

The API is described in [docs/api/openapi.yaml](docs/api/openapi.yaml). A test fails if the code
and that file disagree.

An expired link answers 410. Its code is never used again and its statistics stay available.

## Settings

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | 8080 | HTTP port |
| `SHORTENER_BASE_URL` | http://localhost:8080 | Start of every short URL |
| `SHORTENER_DB_URL` | jdbc:h2:file:./data/shortener | Database |
| `SHORTENER_DB_USER`, `SHORTENER_DB_PASSWORD` | sa, empty | Database login |

## Limits

- One client may create @@createLimitPerMinute@@ links a minute. After that the API answers 429 with
  `Retry-After`. Change it with `shortener.abuse.create-limit-per-minute`. Redirects have no limit.
- Links to private, local or disguised addresses are refused with 422.
- Behind a proxy, set `server.forward-headers-strategy=native`. Otherwise all visitors look like one
  client. Only do this when the proxy removes `X-Forwarded-For` headers sent by visitors.

## Operations

- Health: `/actuator/health/liveness` and `/actuator/health/readiness`.
- Watch `shortener.clicks.dropped` under `/actuator/metrics`. Above zero means clicks were lost.
- Every response has an `X-Request-Id`. Send your own to follow a request across systems.
- Each instance caches 10,000 links in memory. See [ADR 2](docs/adr/0002-cache-links-in-process.md).
- There is no login. Run it behind a gateway.

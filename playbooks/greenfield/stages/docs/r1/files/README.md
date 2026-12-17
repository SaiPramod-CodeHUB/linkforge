# Shortener service

Creates short links, redirects visitors and counts clicks.

```bash
mvn verify                  # build and test
mvn spring-boot:run         # http://localhost:8080
```

```bash
curl -i -X POST localhost:8080/api/v1/links \
  -H 'Content-Type: application/json' -d '{"url":"https://example.com/a/long/path"}'
curl -i localhost:8080/CODE
curl localhost:8080/api/v1/links/CODE/stats
```

The API is described in [docs/api/openapi.yaml](docs/api/openapi.yaml). A test fails if the code
and that file disagree.

## Settings

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | 8080 | HTTP port |
| `SHORTENER_BASE_URL` | http://localhost:8080 | Start of every short URL |
| `SHORTENER_DB_URL` | jdbc:h2:file:./data/shortener | Database |
| `SHORTENER_DB_USER`, `SHORTENER_DB_PASSWORD` | sa, empty | Database login |

## Operations

- Health: `/actuator/health/liveness` and `/actuator/health/readiness`.
- Watch `shortener.clicks.dropped` under `/actuator/metrics`. Above zero means clicks were lost.
- Every response has an `X-Request-Id`. Send your own to follow a request across systems.
- There is no login. Run it behind a gateway.

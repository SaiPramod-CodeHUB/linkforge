# Design

Spring Boot service with an H2 file database and a Flyway schema.

| Package | Job | Depends on |
|---|---|---|
| `link` | create and resolve links, URL rules, codes | database |
| `analytics` | record and report clicks | database, `LinkVisited` |
| `api` | HTTP for links and redirects | `link`, publishes `LinkVisited` |
| `web` | request id and security headers | nothing |

`LinkVisited` is the only thing that `api` and `analytics` share.

Create: controller, URL rules, random code, insert. The primary key decides who gets a code.
Redirect: look up, publish `LinkVisited`, answer 302. The click goes to a bounded queue, and one
writer thread stores batches.

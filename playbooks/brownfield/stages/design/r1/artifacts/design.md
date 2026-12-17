# Design

- **Schema.** `V2` adds the nullable column `links.expires_at`. NULL means never.
- **Create.** `LinkService` checks the expiry against the clock and the 365 day limit.
- **Redirect.** `LinkResolver` asks `LinkCache` first, then the database. It is the one place that
  decides whether a link has expired, for cached and loaded links alike.
- **Cache.** In process, 10,000 links, least recently used out first. Unknown codes are not stored,
  so guessing codes cannot push real links out.
- **Not touched.** `analytics` and `web`. They do not depend on any changed type.

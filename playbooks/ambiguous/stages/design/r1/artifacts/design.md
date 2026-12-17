# Design

- **Flooding.** A filter in front of `POST` takes a token from the client's bucket. The bucket holds
  @@createLimitPerMinute@@ tokens and refills over a minute. An empty bucket answers 429 before the
  body is read.
- **Who is a client.** IPv4 by address, IPv6 by /64 network. Addresses stay in memory and are not logged.
- **Dangerous targets.** `UrlRules` asks `PublicHosts`, which looks at the name only. It knows the
  number formats that browsers accept as addresses.
- **Not touched.** Redirects, the cache and analytics.

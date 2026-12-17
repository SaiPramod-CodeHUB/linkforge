# 1. Redirects do not wait for analytics

**Decision.** A redirect publishes an event and answers. One background thread writes clicks in
batches from a bounded queue.

**Why.** A slow or full clicks table must not slow down or fail a redirect.

**Cost.** Statistics lag slightly. Clicks in the queue are lost if the process is killed. Clicks
refused by a full queue are lost too, and counted in `shortener.clicks.dropped`.

**Alternatives.** Writing inside the request couples redirects to the database. A broker such as
Kafka would keep clicks safe, but is one more system to run. It is the next step if loss matters.

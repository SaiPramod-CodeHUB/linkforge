# 2. Cache links in process and check expiry on every read

**Decision.** Each instance keeps up to 10,000 recently used links in memory. `LinkResolver` checks
the expiry of every link it returns, cached or not.

**Why.** Links do not change after creation, so a cached copy is only ever wrong because time
passed. One check in one place covers that.

**Cost.** A popular link is read once per instance, and again after a restart.

**If links become editable**, this decision has to be revisited: other instances would serve the old
target until the entry is evicted. A short time limit or a shared cache would then be needed.

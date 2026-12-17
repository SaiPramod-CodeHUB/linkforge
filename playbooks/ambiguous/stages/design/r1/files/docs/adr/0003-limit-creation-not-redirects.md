# 3. Limit link creation per client address, not redirects

**Decision.** Each client address may create @@createLimitPerMinute@@ links a minute. Redirects have
no limit.

**Why.** Flooding happens on create. Limiting redirects would break a link at the moment it becomes
popular.

**Cost.** Counters live in the memory of one instance. With several instances the real limit is
higher, and a shared store would be needed. People behind one address share an allowance.

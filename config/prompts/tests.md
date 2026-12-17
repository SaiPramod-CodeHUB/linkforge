Write JUnit 5 tests from the specification and the API contract, under src/test. The production code
is being written at the same time, so test through HTTP or through types that already exist.

Tag each test with the criterion it proves, for example @Tag("BF-3"). Every criterion needs at least
one test that would fail if the criterion were broken. Cover limits and failures, not only the good
case. Keep existing tests unless the specification changes what they check.

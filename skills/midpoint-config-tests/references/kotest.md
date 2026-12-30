# A Kotest spec

From section 5 of the skill (`SKILL.md`). Names, the minimal data and section 6 (prove that a test can fail) apply to a Kotest spec as to JUnit.

- **Rows as tests** (`withData`): one operation repeated with other inputs whose expected result follows one rule
  (the two sides of a boundary, formats). No `if` on the row in the body: an `if` hides two tests in one, and the row
  restates the configuration's own decision. Rows that expect different kinds of results (removed / kept) are separate
  tests with their own assertions. Fill the table from the case or the design, never from what the configuration does
  now (https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/writing-tests-kotest.md).
- **A Kotest spec (Kotlin)**: tests that share their first steps are a container; its body runs once and each test
  starts from midPoint as the body left it (see https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/writing-tests-kotest.md).
  ```kotlin
  @MidPointConfigTest
  class VpnRoleSpec : MidPointConfigSpec({
      "jdoe has the VPN role" - {                                   // the given, named as a state; no case ID
          t.user("jdoe").add { it.assign("VPN") }                   // body: once
          precondition("jdoe has an LDAP account") { t.user("jdoe").hasAccountOn("LDAP") }   // first test, reads only
          "CASE-012: the account is in the LDAP group vpn" { t.target("LDAP").group("vpn").members() shouldContain DN }
          "CASE-013: unassigning removes the account" { t.user("jdoe").unassign("VPN"); t.user("jdoe").hasNoAccountOn("LDAP") }
      }
  })
  ```
  - A body that changes midPoint needs the `precondition` as its first test; the tester fails a container without
    one (at the first test inside, when the body is followed by a container), one that is not first, and one that
    writes. It asserts what the tests depend on and midPoint derived, never
    what a test's name claims (section 6) and never what the body passed in. When it fails, the tests after it are
    skipped.
  - Nothing between a container's tests (the next test fails and says so). A test's changes do not reach the next
    test: what every test needs once (`t.task(name).resume()`, a `t.config()` change, a source row) goes in the body;
    tests that continue each other are `steps("...") { }`.
  - Helpers for the given and for the expected are top-level `private fun MidPointConfigTester.x()` above the spec;
    a test's lines stay in the order of the case's expected results.

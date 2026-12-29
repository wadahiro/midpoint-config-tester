---
name: midpoint-config-tests
license: EUPL-1.2
description: Writes automated tests of a midPoint deployment's configuration with midpoint-config-tester (JUnit or Kotest, a real midPoint in the test JVM, no GUI). Use when asked to test, automate the manual test cases of, or set up tests for a midPoint configuration directory (post-initial-objects, resources, roles, object templates, tasks, function libraries); when deciding which manual or E2E test cases belong in such tests; or when a config test module fails to load the configuration. Covers the module and manifest, loading a real deployment (stand-ins for resources, custom jars and beans, replaced initial objects, placeholders, support builds and forks of midPoint), triaging manual cases, minimal test data, the scenario and unit test APIs, debugging, and reporting what the tool lacks.
---

# Testing a midPoint configuration with midpoint-config-tester

The tester starts the line's midPoint in the test JVM (in-memory PostgreSQL, no GUI, no web server), loads the
deployment's configuration once per JVM as midPoint's post-initial import would, replaces every resource by a
stand-in, and resets to that snapshot before every test. A test drives midPoint through its services (reconcile, run a
task, act as a user, request and approve, move the clock) and asserts what midPoint did. The tool's guide is the
reference for every call named here (https://github.com/wadahiro/midpoint-config-tester/blob/main/README.md, its pages in https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide); read them when you
need details.

Work in this order. Do not write the feature tests before the configuration loads.

## 1. The module

One Maven module next to the configuration (e.g. `<subsystem>/config-test/`), not inside the tool:

```xml
<parent>
    <groupId>io.github.wadahiro.midpoint</groupId>
    <artifactId>midpoint-config-tester-parent-4.8</artifactId>   <!-- the deployment's line: 4.4, 4.8, 4.9, 4.10, 4.11 -->
    <version>0.8.0</version>
    <relativePath/>
</parent>
<properties>
    <tester.timeZone>Europe/Berlin</tester.timeZone>   <!-- required: the zone the midPoint server runs in -->
</properties>
```

- **Time zone.** `tester.timeZone` is required: the zone of the production midPoint server (its `TZ` or
  `-Duser.timezone`), not the developer's. Scripts' local dates (`basic.parseDateTime('yyyy-MM-dd', ...)`,
  `LocalDate.now()`) and `t.clock()`'s `LocalDateTime`/`LocalDate` are read in it, so CI in UTC gives the server's
  results.
- **4.11.** `tester.safeScriptingLanguagesOnly` is required too: `expressions/safeScriptingLanguagesOnly` of the
  server's `config.xml` (true on a fresh installation: MEL and safe Velocity only). A deployment without its own
  `000-system-configuration.xml` gets 4.11's initial one: MEL by default and no Groovy in resources, templates,
  reports or roles; ship the production system configuration to test Groovy as an upgraded server runs it
  (https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/lines.md#scripting-on-411).

- **midPoint build.** The line's release by default. A support build or a fork (the image runs another build): set
  `<midpoint48.version>` (the line's property) to it, installed in the local repository. The parent manages midPoint's
  own modules at that version, so the tester built for the release runs on those jars. Check with
  `mvn dependency:tree -Dincludes=com.evolveum.midpoint.model:model-impl`.
- **Extension schema.** `tester.extensionSchemaDir` in the surefire `systemPropertyVariables`: the deployment's `*.xsd`
  directory.
- **The deployment's jars.** A jar its scripts import: a test dependency (`system` scope with a `systemPath` is fine for
  a jar the build makes). Build it from the current sources first: a stale jar lacks newer classes.
- **Classes that replace midPoint's** (an overlay of `WEB-INF/classes`): copy them into `target/test-classes` with a
  `testResource` (include only the non-GUI packages), so they come before midPoint's jars.
- **The deployment's Spring beans** (change hooks, services scripts call): `src/test/resources/tester/ctx-extension.xml`
  with a `context:component-scan` of their packages and a `context:property-placeholder` of test properties (dummy
  endpoints, dummy modes). The tester's context imports every `tester/ctx-extension*.xml`.

## 2. The manifest (`midpoint-config-tester.yaml` next to the POM)

Mirror what the image does to the configuration before midPoint imports it; read its Dockerfile, entrypoint and
preparation scripts for that.

| Deployment does | Manifest |
|---|---|
| copies several directories into post-initial-objects | `config.dirs: [a, b]` (layered by relative path, imported by name order) |
| flattens subdirectories as it copies them (`COPY config/*/ ...`, `cp config/*/* ...`) | list each subdirectory, `config.dirs: [config/resources, config/roles]` (a file keeps its path below the listed directory, so listing only `config` keeps the subdirectories and changes the import order). No wildcard: a subdirectory added later has to be added. Files beside them too (`COPY config/* ...`): `dirs: [config, config/resources, config/roles]` with `exclude: ["*/**"]`, which also leaves out deeper subdirectories of the listed ones. Do not copy the files to flatten them |
| imports a directory after the deployment (by hand, a later job) | `config.then: [{ dirs: [c] }]` (each stage after the ones before it, in its own name order); `processing: full` when it is imported as the GUI import does (templates, provisioning; the post-initial import of 4.0 is raw) |
| `sed`s tokens (`@HOST@`) or toggles comment blocks per environment | `config.replace: { "@HOST@": test-value, "<!--X-->": "" }` (texts as they are) |
| `{{name}}` properties | `config.properties` |
| sets `<constants>` in config.xml (`<const>`, `midpoint.getConst`) | `constants: { name: test-value }` |
| replaces one of midPoint's initial objects in its build (e.g. a system configuration with a PolyString normalizer) | an overlay directory with that file: a file with an initial object's OID replaces it as a whole, and `000-` sorts first |
| uses a feature of its midPoint build the release lacks | run on that build (section 1); an overlay without the feature only as a last resort |
| resources | `targets.<resource name>`: `mirror` (default, any connector); experimental (https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/real-connectors.md): `csv`/`ldap` (the real connector against the tester's stand-ins) or `real` (any connector against a system the test provides, with a `RealSystem` that restores its data) |
| scripts call HTTP services (webhooks) via `java.net.URL` | `http.redirect: ["https://hooks.example.com"]`; requests are recorded |
| mail | `mail: { redirect: true }` (default) |
| recurring tasks | always held (no key): they run only when a test runs them (`t.task(name).run()`, `t.clock().runDue()`) |
| typed names | `names: { package: ... }` |
| JDK | Maven on a JDK the line's midPoint supports (4.4: 11, 17; 4.8 to 4.10: 17, 21; 4.11: 21, 25; the parent checks it), pinned in the repository (`mise.toml`, `.sdkmanrc`) |

Resources deployed without a stored `<schema>` (its `definition`; midPoint fetches it from the real connector).
A resource that inherits one through `<super>` has it (no entry of its own; not on a real connector); one of
`targets.<parent>.schema` is inherited too, the parent's other target options are not.
- **Best**: export each such resource from a midPoint that has connected to the real system (STG, a local environment;
  after a test connection), copy its `<schema>...</schema>` element as it is into a file (the usual prefixes are
  declared for it), and give the file: `schema: schema/<resource>.xml`. The mirror then has the real classes, multiplicities, naming attributes and
  identifiers. Do not commit the connector configuration.
- **Otherwise** the mirror takes the attributes `schemaHandling` names, single-valued unless `maxOccurs` says so:
  - what names objects when `icfs:name` is not used: `namingAttribute: dn`, or by class
    `namingAttribute: { User: userName, Group: displayName }`. Without the class it applies to every class, groups
    too: the load warns ("never names ri:x, its naming attribute"), and creating one fails with
    `__NAME__ is required`;
  - attributes only scripts read (`basic.getAttributeValue(projection, "x")`): `attributes: { user: [x] }`; all the
    columns of a CSV or TSV source, from a file's header line: `attributes: { user: { header: <file> } }`;
  - DNs that match regardless of case: `caseInsensitiveNames: true` (a stored schema's matching rules say so
    themselves);
  - attributes multi-valued on the real system: `multiValued: { Profile: [settings] }` (an error like "Attempt
    to replace 2 values to a single-valued item" on a target attribute);
  - `key=value` values the target system keeps one per key (a map: an added value replaces its key's value, a removed
    one removes the key; read the connector's update): `keyedValues: { Profile: { settings: "=" } }`, also with
    a stored schema. Without it a recompute that changes one setting leaves the old and the new value side by side;
  - other ways the target system keeps written values (normalizes case, sorts, adds a default): a Groovy expression of
    `values`, `add`, `remove`, `replace`, `name` returning the values kept, `store: { Profile: { settings: "..." } }`
    (`keyedValues` is its shortcut; read the connector's update to write it);
  - an identifier the target system issues (an association's `valueAttribute` that is not the name, e.g. a numeric
    `identifier`): `identifier: identifier` (a random UUID; the expression form below makes it like the real one).
  - an identifier without a native name (`icfs:uid` beside `icfs:name` in the stored schema) that the connector
    issues apart from the name (read its create): `identifier: icfs:uid`; otherwise the mirror takes the name;
  Prefer the export when there are several such attributes: it has them all as in production.
- A target system that issues the identifier on create (an order or ticket number, read back by an inbound):
  `identifier: { attribute: ticketId, value: "<Groovy of name, attributes, now>" }`, the value the real connector
  returns; read the connector's create for its format. When its create of an identifier it issued before only hands
  it back (no new object, no failure), add `existing: adopt`.
- A real CSV connector's file gets a header of the columns the resource names; for the real file's own layout give
  its header line as `initialData: initial-data/<file>.csv`.

## 3. Load the configuration first

Write `DeploymentTest` with one trivial assertion (a role exists) and iterate until it passes. The load reports every
resource it cannot stand in for at once; then midPoint's import errors, one file at a time.
`target/tester-deployment/<name>/load-report.txt` lists the import order, the initial objects and the stand-ins.

| Load failure | Cause, fix |
|---|---|
| refused connections to other machines | a service the deployment calls has no stand-in: `http.redirect`, a stand-in resource, or `network.allow` if it must be real |
| scripts import GUI classes (`unable to resolve class com.evolveum.midpoint.web...`) | the tester brings `admin-gui`: look for an exclusion of it on the tester's dependency |
| a script reads `System.getenv(...)` (null, an NPE) | the manifest's `environment` (Groovy), or Surefire's `environmentVariables` for Java code |
| a script connects to another system's database over JDBC | the manifest's `databases` (its table definitions as init SQL) and `environment` with `${database.<name>.url}` |
| cannot tell which attribute names accounts of ri:X | no stored schema: `namingAttribute` |
| Item ... has no definition | a feature of another midPoint build (fork, newer line), or a missing extension schema |
| duplicate key ... uc_..._name | names collide under the default PolyString normalizer: the deployment replaces the initial system configuration (overlay it) |
| connectorRef cannot be resolved | the file is not recognized as a resource (report it as a tool gap) |
| background work did not finish | a task the tester waits for; look at its name and schedule |
| N generated name(s) are not in the deployment | regenerate the names, or an object the load did not import |

## 4. Triage the manual test cases

Classify each case before writing tests; most of a GUI-driven manual case is often midPoint logic: forms, tabs, the
menu, requests and the members panel run in the JVM with `t.actor(u)`. Before you classify a case D for its GUI part,
read `references/gui.md` (the call list).

- **A, scenario**: a midPoint-internal flow (sync, mappings, roles and inducements, lifecycle, tasks, approvals,
  certification, notifications, what is provisioned to a target).
- **B, unit**: one function, script, mapping or value policy with given inputs is enough (`t.midpoint().script(...)`).
- **C, static**: compiles / parses (the tool's static checks with `classpath(...)`).
- **D, manual/E2E**: GUI rendering and clicks, SSO and login flows (not midPoint's own login form and mailed password links, 4.8+), portals, the real external system's own behavior,
  infrastructure, performance.
- **P, partial**: the midPoint part as A/B, the rest stays D. Say which is which.

Prefer A/B over D wherever the manual case only observes midPoint logic through a screen. Manual workarounds for time
(editing dates by hand) become `t.clock().advance(...)`.
The clock moves midPoint's `Clock` and the JVM's time sources as scripts read them (`basic.fromNow`,
`basic.currentDateTime()`, Groovy's `System.currentTimeMillis()`, `new Date()`, `java.time`): what midPoint's own
time setting cannot move in a manual test. It does not move `System.currentTimeMillis()` called from Java (the
audit's timestamps, custom Java libraries), `System.nanoTime()`, the database or other processes; recurring tasks run
only through `t.clock().runDue()` or `t.task(name).run()` (interval and cron, by the shifted clock). The table:
`https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/midpoint-features.md`, "What moves with `t.clock()`".

## 5. Write the tests

- **Minimal data per test.** Do not reproduce the manual environment's data set; take only its shape (attribute names,
  code formats, categories) and create what one test needs, fictitious, in the test.
- **Packages**: `configtest` (the deployment itself), `scenario` (one class per feature or test-case group, KDoc
  or javadoc naming the feature; the case IDs are in the test names, or in `@DisplayName` for JUnit), `unit` (functions and scripts).
- **Names.** A test's name starts with the manual case's ID as a literal, then what it claims in one line:
  `"CASE-012: the account is in the LDAP group vpn"`. So a search for the ID lands on the assertions and
  `-Dtester.only=CASE-012` runs it. One case ID per test, and no ranges: `tester.only` matches the start of the name,
  so a second ID in the name is never selected. Two cases that one test settles are two tests, or the test takes the
  first and the other is noted in its body. Never build the ID from data (`"${row.id}: ..."`). A container's name
  states the given, so a case ID there would select the whole container: containers and preconditions carry none. A test no case asks for (a pinned current
  behaviour, a boundary nobody wrote down) starts with one fixed marker of the project's choice (e.g. `NO-CASE:`),
  so the list of them can be reviewed.
- **Kotest (Kotlin)**: a container (`"given" - { body; precondition(...) { }; "CASE-1: ..." { } }`) runs its body
  once and each test starts from midPoint as the body left it. A body that changes midPoint needs a `precondition`
  as its first test (reads only). `withData` rows are one operation with one kind of expected result, no `if` on the
  row. Read `references/kotest.md` before writing a Kotest spec.
- **Calls** (the full list is `references/calls.md`, read it before writing a test; the reference is https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/writing-tests-junit.md and the pages it links):
  - sources and targets: `t.source(r).add(name, attrs)`, `.modify`, `.delete`; `t.reconcile(r)` (every account, and the deleted ones); `t.importAccount(r, name)` (one account: no task, faster; use it when the test changed or added known accounts and deleted none; the default account type; `t.importFromResource(r, kind, intent, name)` for an entitlement, a generic object or another intent, with intent null for the kind's default); `t.target(r).account(n)`
  - tasks: `t.task(name).run()`; a task shipped suspended: `t.task(name).resume()`, then `t.task(name).run()` on its
    own line (a verb is a statement: never chain onto an `Effects`; in Kotlin `.run()` there is the standard
    library's); an operator's Suspend: `t.task(name).suspend()`; stopped in the middle: `.stopAfter(n).run()`
  - a task's outcome: `run()` and `runDue()` fail on `FATAL_ERROR` and on `PARTIAL_ERROR` (some objects failed).
    Add `allowPartialErrors()` only where a partial error is the specified outcome, and then assert what failed
    (`t.effectsOf { ... }.logs()`, the objects left as they were)
  - a task that converges over several runs (parallel workers): allow partial errors in the runs before the last, then
    `t.task(name).run()` on its own line for the last (`t.clock().allowPartialErrors().runDue()` likewise)
  - run only what the case names: `runDue()` runs every due task. Deadlines, escalations and delayed actions are
    triggers (`t.clock().advance("P5D").runTriggerScanner()`), validity dates `runValidityScanner()`
- **Lines differ.** Check the line notes (https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/lines.md#line-notes) before asserting status values
  (e.g. an archived user is `archived` on 4.4 and `disabled` on 4.8 and later).
- **Tests that pass on any configuration** (each of these was found green and empty):
  - "the task does not process X": read the task's query first and make X selected by everything but the condition
    under test (active, the right archetype, linked); an X the query never selects passes whatever the rule is.
    Assert a processed control in the same run.
  - a value the stand-in or the manifest made (an identifier the mirror issued, a `store` expression's result): it
    is no behaviour of the configuration; assert what a mapping derived from it.
  - a helper that asserts a state (`shouldBeProvisioned()`): read what state it assumes before reusing it on a
    state made another way (re-linked, migrated, raw).
  - a non-privileged user's GUI step done with the model API (`t.actor(u).modify { }`): the GUI also needs the
    button's and the task's authorizations. Use the GUI call of section 4 as `t.actor(u)`; the model API only for
    the administrator, or where the case says the change comes from outside the GUI.
  - a negative check of a tab: `tabs().hasNoTab("typo")` passes for any name that is not on the page, a misspelling
    too. Pair it with `hasTab(key)` of a tab the user has, and name the tab by its key, not its label.
- **Pin bugs you find** as tests of the current behavior, with a comment of what was intended, and report them.

## 6. Prove that each new test can fail

A new test that passes proves nothing until one change of the configuration makes it fail. For every group of new
tests that claim one behaviour, break the configuration once, in the line that decides that behaviour (a threshold
moved by one day, an outbound removed, a condition turned to `false`, a text of a mail changed), run the spec, restore.

| Step | Command | Must show |
|---|---|---|
| 1. clean, and the line is the one you mean | `git status --short -- <config dirs>`; `sed -n '<n>p' <file>` | nothing; the line to break (line numbers in notes drift) |
| 2. break one line | edit, then `git diff --stat -- <config dirs>` | exactly that file, 1 line. Empty: nothing was broken (a `sed -i` that differs by platform, a pattern that did not match); do not run |
| 3. run the spec | `mvn test -Dtest=<Spec>` | the tests named for that behaviour fail by an assertion of their own lines, and their container's `precondition: ...` test passes; a skipped test ("Not run: precondition ...") is not a detection |
| 4. restore | `git checkout -- <file>`; `git status --short -- <config dirs>` | nothing |

- **Count tests, not containers.** A surefire report that shows one failure for a broken container body is not a
  detection: read the failed entry's name, which must be a test's own, not a container or `precondition: ...`.
- **A failed precondition is no evidence.** When the break makes a container's body or its precondition fail (a
  reconcile ends in `PARTIAL_ERROR`, an account is not made), the tests after it are skipped, which is no failure of the tests' own assertions. Restore and
  break a line that leaves the prefix as it was and decides only what the test claims.
- **The deciding assertion is in the test, not in the precondition.** If the only assertion a break can reach is in
  the precondition, move it to the first line of the test whose name claims it.
- **Nothing fails.** Either the line does not decide the behaviour (a default, a second guard elsewhere, another
  authorization grants the same): find the line that does. Or the test would pass on any configuration: fix the test.
  Do not count the test as automated until a break made it fail.
- **A "nothing happens" test with no line to break** (the behaviour is the absence of a rule): put a control in the
  same run that differs only in the deciding condition and is processed, and assert both.
- Record per group: `file:line` and the change, the tests that failed, the empty `git status` after the restore.

## 7. When a test fails

- A driver call that ran a task fails with the task's errors and `last failure: <object>: <message>`.
- `target/tester.log` (WARN and up) has midPoint's errors with stack traces.
- An unexpected value: the assertion's message lists the mappings behind it (`why()`).
- An external call (Apache HttpClient, AWS SDK) cannot be stood in for: let the test tolerate exactly that error and
  assert midPoint's side.
- A test that sees state of an earlier test, or an actor with authorizations it no longer has: the tester reuses
  midPoint's caches and the actors' logins between tests. Run the test with `-Dtester.loginCache=verify` (it fails and
  names the user when a cached login differs from a built one), on midPoint 4.0 also `-Dtester.parseMemo=verify`; `off`
  turns each reuse off. A slow suite: `-Dtester.timing=true` writes `target/tester/timing.md`.

## 8. What the tool lacks

When the tool cannot do what a case needs, do not work around it silently. Append to the module's `TOOL-GAPS.md`:
what was needed, the generic shape (no project names, URLs, data or file names of the deployment), the workaround if
any. These go back to the tool.

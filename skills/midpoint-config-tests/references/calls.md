# Calls of a config test

From section 5 of the skill (`SKILL.md`): sources, users, focuses, GUI actors, mails, audit and the rest. The task rules (outcomes, `runDue()`) are in `SKILL.md`.

  - sources and targets: `t.source(r).add(name, attrs)`, `.modify`, `.delete`; `t.reconcile(r)` (every account, and the deleted ones); `t.importAccount(r, name)` (one account: no task, faster; use it when the test changed or added known accounts and deleted none; the default account type; `t.importFromResource(r, kind, intent, name)` for an entitlement, a generic object or another intent, with intent null for the kind's default); `t.target(r).account(n)`
  - a mirror of an LDAP or AD connector resource makes `objectSid`, `objectGUID`, `whenCreated`, `uSNCreated`, `createTimestamp`, and on changes `modifyTimestamp`, `whenChanged`, `uSNChanged` itself; anything else the target system makes on create and each change: `targets.<r>.updated...`; on create only: `targets.<r>.generated.<objectClass>.<attribute>` (a Groovy expression); a missing source file needs `connector: csv` and `t.midpoint().csv(r).delete()`
  - users: `t.user(n).exists().hasItem(path, v).hasAssignment(r).hasAccountOn(r).isEnabled()/isDisabled()/isArchived()`;
    `values(path)` for extension items; `hasAssignment(r)` is the default relation, a manager's
    `hasAssignment(r, SchemaConstants.ORG_MANAGER)`; an assignment with a validity:
    `assign(r, a -> a.validTo(end))` (also in `request().assign` and `modify(m -> m.assign(...))`)
  - focuses by name or OID: `t.org(name).add(...)` for a name the test gives and midPoint keeps; a focus an object
    template names (or renames): `val org = t.addOrg { ... }` (`addUser`, `addRole`, `addService`), then `org` and
    `org.oid()` where a name goes, never the name it was added with; `org.ref()` where a typed name goes; a reference
    item takes the focus itself (`m.set("extension/owner", org)`)
  - refusals: `t.expectFailure { ... }.isPolicyViolation()` / `.isNotAuthorized()` / `.isAlreadyExists()`, claims;
    the message the GUI shows (a constraint's `presentation/message`, translated): `.userMessage("ja")`, with the
    deployment's `midpoint.home/localization` given as the manifest's `config.localization`
  - a resource's provisioning scripts (run through an SSH `additionalConnector`): accepted and recorded, never run;
    `c.connectorCalls().to(r).scripts().single().hasArgument("user", "jdoe").codeContains("mkdir")`; a broken
    connection: `t.target(r).scriptsFail()`
  - what a verb did, and nothing else: `effects.verifyAll(c -> { c.changes().of(n).single().only(...); ... })`
    (Kotest: `effects.verifyAll { changes()... }`, the lambda after the parentheses); nothing at all: `none()`
  - the configuration at rest, after a verb that provisions: `effects.changes().focuses().forEach { it.recompute().none() }`
    and a second task run `.none()`; a strong outbound to an attribute midPoint cannot read is sent on every
    recompute, a strong password on every reconcile (and recomputation task, which reconciles by default): claim it
    (`only(...)`) or make it normal
  - a source feed: rows as `withData` in a container (blanks, case, apostrophes, non-ASCII, empty optional cells, a
    date at the day boundary, an unknown code), each row from the container's prefix
  - time: `t.clock().advance("P31D")`; a script's time window at its bounds (`LocalTime.now()` against 22:00):
    `t.clock().stopAt(day.atTime(21, 59, 59, 999_000_000))` stops the clock there, to the millisecond
  - cron tasks at a time of day: start the test at a fixed time first, `t.clock().startAt(day.atTime(12, 0))`, so
    what is due does not depend on when the test runs (never an `Assumptions` on `LocalTime.now()`)
  - functions: `t.midpoint().script("lib.execute('f', [user: u])").variable("u", user).evaluate().value()`
  - a constant of a deployed script lowered for one case (a daily limit of hundreds made 2), instead of editing the
    deployed object by hand: `t.config().functionLibrary(lib).function(f).replace("LIMIT = 300", "LIMIT = 2")` (the
    text exactly once; the next evaluation runs it; gone at the test's end and at a restore to an earlier checkpoint)
  - files scripts read: `t.midpoint().files().map("/dir").write("/dir/in.tsv", text)`
  - the directories the deployment's tasks write in (its volume): manifest `files: { initial: { /dir: files/dir } }`
    (empty directories by a `.gitkeep`); a due task that cannot write fails `t.clock().runDue()`
  - a flow whose tests repeat the same first steps: a `@Nested @TestInstance(PER_CLASS)` class whose `@BeforeAll`
    (a `MidPointConfigTester` parameter) is the prefix, run once; each of its tests starts from it (https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/writing-tests-junit.md, "Nested
    classes").
  - a shell command (a report's post-report script) sees the mapped directory in its arguments; one it builds itself
    does not. midPoint only logs a failed post-report script (WARN), so assert the file it should have written
  - a change from a service's channel (a hook that checks it): `t.inChannel(channelUri, () -> ...)`
  - what a GUI list shows a user (4.0+; views with expression columns 4.8+): `t.actor(user).collectionView("view-id")` reads the page of an object collection view
    as them: `.names()`, `.row(name).column("Header")`, `.count()`, `.page(n)`, `.rows(offset, limit)`, iterable (read 100 rows a page), `.exportCsv()` (fails for a user without the `adminCSVexport` authorization); a view their menu lacks, or a failing column
    expression, fails
  - what the home page's widgets show a user (4.8+): `t.actor(user).homePage()` (`widgetIds()`, `hiddenWidgetIds()`,
    `widget(id).text()` / `.value()`, the table as `.columns()` / `.rows()` (a `List<Map<header, value>>`, a preview's own
    size), the chart as `.chart()` / `.charts()`: `type()`, `title()`, `value()`, `labels()`, `values()` / `segments()` (label to
    value), `datasets()`; every value a text: a number as its plain decimal); an add-on's own panel is read like a built-in widget (its `Label`s, `DataTable` and Chart.js
    panels; a `panelType` no panel is registered for fails the read; a chart drawn another way, a table that is no
    `DataTable`, a value a script computes in the browser: only the `Label` texts); a statistic widget's figure counts containers only on 4.8
  - the widgets' links (4.8+): `widget(id).link()` (the one link) / `.link(identifier)` (the action's name in the configuration; midPoint's own: `viewAll`) / `.links()`: `label()`, `url()` (the target URL with
    `panelId` / `collectionId`), `targetUrl()`, `panelId()`; only an action the GUI drew; may the user open where it leads: `t.actor(user).canOpen(link)`
  - the GUI's language for a user (default: the JVM's): `t.actor(user).locale(Locale.JAPANESE)` / `.locale("ja")`, for the rest of the
    test and for every GUI read and form of the user (not the model's messages); `locale(null)` resets it
  - what a reviewer's certification pages list (4.10+): `t.actor(user).certificationCampaigns()` (tiles, whatever view the page starts with: `names()`,
    `campaign(n).state()/text("stage")`) and `.certificationCampaignsTable()` (the table view of the campaigns) and `.certificationItems([campaign])` (a table read as `collectionView`; a cell the page draws nothing in, e.g. an object deleted after the start, is empty); not the
    review actions (`t.certification()`). The page's filter on the response starts with NO_RESPONSE (a decided item is not
    listed); `row(name).column("Response")` is the decision (empty: none yet); the decided ones:
    `certificationItems(AccessCertificationResponseType.ACCEPT)` / `certificationItems(campaign, response)`, every item:
    `certificationItemsAnyResponse([campaign])`; read a page of 100 rows at a time (`count()`, `page(n)`, iteration) with the
    filter kept on every page; `exportCsv()` (all pages; a long list: `exportCsv(Appendable)` or `exportCsvAsStream()` stream it page by page) needs the `adminCSVexport` authorization, else it fails
  - an object collection's list as a user sees it (a "my requests" page): `t.actor(user).collection(name)`
  - an object as a user sees it, the items they may not read removed: `t.actor(user).read(t.user(x))`
    `.hasItem(path, values...)` / `.hasNoItem(path)` / `.values(path)`
    (`t.user(x)`, a role, org or service have the same three)
  - an approver's own work items (their "My work items", deputies included), decided as them:
    `t.actor(approver).workItems().forUser(x).single().approve()`; `t.workItems()` reads every work item as the
    administrator
  - a certification reviewer's comment column (a save of the comment alone, the response kept):
    `campaign.reviews().forUser(x).single().comment(t.actor(reviewer), text)`, read back with `.comment()` of a
    review listed again; `accept(actor)` / `revoke(actor)` later keep that comment, as the GUI's buttons send it.
    With several reviewers each has a review of their own: `forUser(x).forReviewer(name).single()`
  - a campaign the test did not start (a task, a script, a report import or the model API made it):
    `t.campaign(nameOrOid)` gives the same `Campaign` as `t.certification(definition).start()`, with its `reviews()`,
    `comment`/`accept`/`revoke` and stage verbs (all lines; fails if there is no such campaign)
  - an account's naming attribute and identifier are attributes too: `account(dn).hasAttribute("dn", dn)`, a SCIM
    user's `hasAttribute("userName", name)` / `hasAttribute("id", id)`
  - a user's own change or deletion in the GUI (a self-service form, deleting from a list):
    `t.actor(user).modify(t.user(x)) { it.set(path, value) }`, `t.actor(user).delete(t.user(x))`. An actor's
    operations run synchronously in a lightweight task of the operation, as the GUI's, in the GUI's channel
    (`MidPointConfigTester.GUI_CHANNEL`) and owned by the actor. The tasks midPoint starts from one are midPoint's, as
    in production: a task runs with its owner's authorizations; an approved request's execution runs in the request's
    channel, owned by the requester; a background task in the channel stored in it (reconciliation, import and live
    sync switch to their own). A server task the test runs (`t.task(name).run()`) runs as the task defines, not as an
    actor; to test what a user starts in the background, run the task they would start, owned by them
    (`https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/gui-and-authorizations.md`)
  - calls a service makes on a user's behalf (a self-service application over midPoint's REST API; keep the
    service's own protocol in the project): `t.callAs(Caller.user(u).privileged().owner(u).channel(uri), () -> ...)`
  - a client of midPoint's own REST API (4.8+): `t.rest().basic(user, password).get("/ws/rest/self")`, `.header(...)`,
    `.patch(path, json)`; `status()`, `body()`, `json()`, `effects()`; through midPoint's authentication and authorizations
    (the system configuration must reference a security policy), not `callAs`
  - a mailed password reset or invitation link, and the login form (4.8+): `t.openPasswordResetLink(link)
    .newPassword(p).submit().saves()` (`.refused()`; a link works once), `t.signIn(user, p).succeeds()` / `.fails()` / `.failsWith(SignIn.Refusal.LOCKED)`,
    `.postAuthentication().set(item, value).submit().saves()`
    (`https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/gui-and-authorizations.md`)
  - a custom endpoint of the deployment (a server the tester cannot host): `t.midpoint().createBean(ServiceClass.class)`
    and `t.midpoint().invoke(label, (task, result) -> service.call(...))`; its protocol stays in the project
  - mails `t.mails()`, HTTP `t.httpRequests()` (answers: `t.httpServer().on(method, url).respond(status, body[, headers])`, or `.respondSequence(HttpServer.reply(429, null, Map.of("Retry-After", "1")), HttpServer.reply(200, json))`; `.count()` = requests received), a change that fails on demand `t.faults().failChangesOf(OrgType.class, name).fail()` (`.fired()`), what scripts log `t.logs().info().containing(...)`, the audit log
    `t.audit().ofType("DELETE_OBJECT").execution().target(name).single().outcome()` (a part of the test:
    `t.audit(() -> ...)`; midPoint audits to its database, so audit reports and scripts that search it work; another
    system's SQL on midPoint's own tables: `t.repositoryDatabase().rows(sql, ...)`), a mail that cannot be sent
    `t.mailServer().reject(address)`, a mail to an address the RFCs do not allow (`john..doe@example.com`; midPoint
    4.10+ sends it with `-Dmail.mime.address.strict=false`): listed, the address read leniently in `to()`/`cc()`/`from()`
    (else the header as written) and noted in `mail.unreadable()`, never failing `mails()` or a verb; failures
    `t.expectFailure(() -> ...)`
  - code that retries on an HTTP error: answer with a sequence (`.respondSequence(reply(429, null, Map.of("Retry-After", "120")), reply(200, json))`;
    `respondSequenceThenFail` answers 500 once the replies are used up) and assert the retries with `.count()`. A
    `Thread.sleep` is not moved by `t.clock()`: set the wait's minimum, cap and attempts small through a property or
    `t.config()`, have the script log the wait it computed and assert it with `t.logs()`
  - a batch that continues after one item failed: `t.faults().failChangesOf(OrgType.class, name).fail()` fails the
    changes of that object where midPoint writes (the code under test stays as it is), then assert the others were
    changed, the failing one was not, and `fault.fired()`; `.item("path")` narrows it to a modification of that item
    (not for `modifyObjectDynamically`); the fault ends with the test

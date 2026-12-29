package com.github.wadahiro.midpoint.configtester;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.github.wadahiro.midpoint.configtester.names.CertificationDefinitionRef;
import com.github.wadahiro.midpoint.configtester.names.ObjectRef;
import com.github.wadahiro.midpoint.configtester.names.ReportRef;
import com.github.wadahiro.midpoint.configtester.names.ResourceRef;
import com.github.wadahiro.midpoint.configtester.names.TaskRef;
import com.github.wadahiro.midpoint.configtester.names.UserRef;
import com.github.wadahiro.midpoint.tester.MidPoint;
import com.github.wadahiro.midpoint.tester.Run;
import com.github.wadahiro.midpoint.tester.internal.Checkpoint;
import com.github.wadahiro.midpoint.tester.internal.Deployment;

/**
 * One scenario over the loaded deployment (injected into {@link MidPointConfigTest} test methods): change the source
 * systems, run the deployed tasks, move the clock, and check users, accounts and mails, all by name. Every test method
 * gets a fresh one, on the deployment as loaded.
 *
 * <p>Calls that make midPoint work ({@link Task#run()}, {@link #reconcile}, {@link TestClock#runDue()}...)
 * return when midPoint has finished, including the background tasks they started, and fail with midPoint's error if
 * it reports one. Assertions read the current state each time and fail with what was expected, what is there and,
 * where the tester recorded them, the mappings that produced the value in this test.</p>
 */
public final class MidPointConfigTester {

    private final Deployment deployment;
    private final List<Run> runs = new ArrayList<>();
    /** How many runs the test had at each of its checkpoints ({@link #restoreRuns}). */
    private final Map<Checkpoint, Integer> runsAt = new java.util.IdentityHashMap<>();
    /** What the values read through the views came from, by the value read, in the order last read. */
    private final Map<String, Supplier<String>> reads = new LinkedHashMap<>();
    /** The users whose object the test read ({@link User#asObject()}), in the order last read. */
    /** The focuses whose objects the test read ({@link Focus#asObject()}), by type and name, oldest first. */
    private final java.util.Map<String, Focus<?>> objectsRead = new java.util.LinkedHashMap<>();

    private static final ThreadLocal<MidPointConfigTester> CURRENT = new ThreadLocal<>();

    MidPointConfigTester(Deployment deployment) {
        this.deployment = deployment;
    }

    /** midPoint release line of this JVM, e.g. {@code "4.8"}. */
    public String line() {
        return deployment.api().line();
    }

    /**
     * A source system by its resource name (e.g. the HR feed): change it as its own users would, then let midPoint see
     * the change with {@link #task} or {@link #reconcile}. The same object as {@link #target}, named for reading.
     */
    public Resource source(String resource) {
        return new Resource(this, resource);
    }

    /**
     * Writes past midPoint's model ({@link Raw}): the state a test starts from that midPoint's processing would not
     * make now, so that a broken rule fails the test of the behaviour, not the making of the state.
     */
    public Raw raw() {
        return new Raw(this);
    }

    /**
     * Changes to the deployed configuration for this test only ({@link Config}): a constant of a function library's
     * script lowered for one case, the configuration under test left as it is.
     */
    public Config config() {
        return new Config(this);
    }

    /** A target system by its resource name (e.g. the directory), to check its accounts. */
    public Resource target(String resource) {
        return new Resource(this, resource);
    }

    /** {@link #source(String)} by the generated name ({@code t.source(Resources.HR)}). */
    public Resource source(ResourceRef resource) {
        return source(resource.on(line()));
    }

    /** {@link #target(String)} by the generated name ({@code t.target(Resources.LDAP)}). */
    public Resource target(ResourceRef resource) {
        return target(resource.on(line()));
    }

    /** {@link #task(String)} by the generated name ({@code t.task(Tasks.RECONCILE_HR)}). */
    public Task task(TaskRef task) {
        return task(task.on(line()));
    }

    public Effects reconcile(ResourceRef resource) {
        return reconcile(resource.on(line()));
    }

    public Effects importAccounts(ResourceRef resource) {
        return importAccounts(resource.on(line()));
    }

    /** {@link #importAccount(String, String)} on the generated name of the resource. */
    public Effects importAccount(ResourceRef resource, String account) {
        return importAccount(resource.on(line()), account);
    }

    /** {@link #user(String)} by the generated name of a user the configuration holds. */
    public User user(UserRef user) {
        return user(user.on(line()));
    }

    public Actor actor(UserRef user) {
        return actor(user.on(line()));
    }

    public Certification certification(CertificationDefinitionRef definition) {
        return certification(definition.on(line()));
    }

    public Report report(ReportRef report) {
        return report(report.on(line()));
    }

    /** A task of the deployment, by name. */
    public Task task(String name) {
        return new Task(this, name);
    }

    /**
     * Reconciles the resource's default accounts as the GUI's "Reconcile" does (a single-run task, waited for); a
     * deployed reconciliation task runs with {@link #task}. Returns what midPoint did ({@link Effects}).
     */
    public Effects reconcile(String resource) {
        return effectsOf(() -> deployment.api().reconcile(resource));
    }

    /** Imports the resource's default accounts as the GUI's "Import" does (a single-run task, waited for). */
    public Effects importAccounts(String resource) {
        return effectsOf(() -> deployment.api().importAccounts(resource));
    }

    /**
     * Imports one account of the resource, by its name (the value of the resource's naming attribute, the one
     * {@code source(resource).add(name, ...)} takes), as the GUI's "Import" of a single account does: its inbound
     * mappings, correlation, synchronization reactions and what the resulting focus change evaluates, run and
     * waited for. No task is created and no other account is read: a test that changed one account of a source
     * imports that one, where {@link #reconcile} reads every account of the resource, and also finds the accounts
     * the source deleted (an account that is gone has to be reconciled: it cannot be imported). This is the
     * resource's default account type (kind {@code account}, intent {@code default}); {@link #importFromResource} takes
     * another intent, an entitlement or a generic object. Returns what midPoint did ({@link Effects}).
     */
    public Effects importAccount(String resource, String account) {
        return effectsOf(() -> deployment.api().importAccount(resource, account));
    }

    /** {@link #importFromResource(String, String, String, String)} on the generated name of the resource. */
    public Effects importFromResource(ResourceRef resource, String kind, String intent, String name) {
        return importFromResource(resource.on(line()), kind, intent, name);
    }

    /**
     * Like {@link #importAccount}, for one object of the resource's object type of this kind ({@code account},
     * {@code entitlement}, {@code generic}) and intent (null: the kind's default one): found by the value of its naming
     * attribute as the resource's definition of that type names it (the tester's own name for an account), as the
     * GUI's "Import" of a single object does. No task is created and no other object is read.
     */
    public Effects importFromResource(String resource, String kind, String intent, String name) {
        return effectsOf(() -> deployment.api().importFromResource(resource, kind, intent, name));
    }

    /**
     * A user by name or OID (it need not exist: {@link User#doesNotExist()}); {@code t.user(name).add(...)} adds one
     * of the name the test gives.
     */
    public User user(String name) {
        return new User(this, name);
    }

    /** A role by name or OID (it need not exist: {@link Role#doesNotExist()}). */
    public Role role(String name) {
        return new Role(this, name);
    }

    public Role role(com.github.wadahiro.midpoint.configtester.names.RoleRef role) {
        return role(role.on(line()));
    }

    /** An org by name or OID (it need not exist: {@link Org#doesNotExist()}). */
    public Org org(String name) {
        return new Org(this, name);
    }

    public Org org(com.github.wadahiro.midpoint.configtester.names.OrgRef org) {
        return org(org.on(line()));
    }

    /** A service by name or OID (it need not exist: {@link Service#doesNotExist()}). */
    public Service service(String name) {
        return new Service(this, name);
    }

    public Service service(com.github.wadahiro.midpoint.configtester.names.ServiceRef service) {
        return service(service.on(line()));
    }

    /**
     * Adds a user midPoint names, through the model, as an administrator saves a new one in the GUI with the name left
     * empty: the object template computes the name (a name the template replaces: {@code set("name", ...)}), midPoint
     * the OID (a fixed one: {@code oid(...)}). Returns the user by its OID, as it is then addressed:
     * {@code User u = t.addUser(n -> n.set("employeeNumber", "1001")); u.hasItem("name", "e1001")}; what midPoint
     * did: {@code t.effectsOf(() -> t.addUser(...))}. A user of the name the test gives: {@code t.user(name).add(...)}.
     */
    public User addUser(java.util.function.Consumer<NewUser> spec) {
        NewUser focus = new NewUser(this, null);
        spec.accept(focus);
        return user(Focus.addNameless(this, focus));
    }

    /** A role midPoint names ({@link #addUser}). */
    public Role addRole(java.util.function.Consumer<NewRole> spec) {
        NewRole focus = new NewRole(this, null);
        spec.accept(focus);
        return role(Focus.addNameless(this, focus));
    }

    /**
     * An org midPoint names ({@link #addUser}): {@code Org project = t.addOrg(o -> o.set("extension/code", "099")
     * .parent("Projects")); t.user("jdoe").assign(project.oid())}.
     */
    public Org addOrg(java.util.function.Consumer<NewOrg> spec) {
        NewOrg focus = new NewOrg(this, null);
        spec.accept(focus);
        return org(Focus.addNameless(this, focus));
    }

    /** A service midPoint names ({@link #addUser}). */
    public Service addService(java.util.function.Consumer<NewService> spec) {
        NewService focus = new NewService(this, null);
        spec.accept(focus);
        return service(Focus.addNameless(this, focus));
    }

    /** midPoint's clock and the work that becomes due with time. */
    public TestClock clock() {
        return new TestClock(this);
    }

    /**
     * How often midPoint evaluated each mapping in this test so far, and how long it took, the longest first:
     * {@code t.mappingStats().print()} (see {@link MappingStats} for what the times are).
     */
    public MappingStats mappingStats() {
        return MappingStats.of(this);
    }

    /** The mails midPoint sent in this test (its mail servers are redirected to the tester's). */
    public Mails mails() {
        return Mails.of(deployment.api().mails());
    }

    /**
     * Runs the driver calls of the block in the channel, as midPoint's model sees a change that came through it: a
     * service that calls midPoint (REST) or a GUI page. A hook or a script that looks at the channel then acts
     * as in production. E.g. {@code t.inChannel("http://midpoint.evolveum.com/xml/ns/public/common/channels-3#rest",
     * () -> t.midpoint().modify(UserType.class, "jdoe", path, value))}.
     */
    public void inChannel(String channelUri, Runnable calls) {
        String before = com.github.wadahiro.midpoint.tester.internal.TaskChannel.use(channelUri);
        try {
            calls.run();
        } finally {
            com.github.wadahiro.midpoint.tester.internal.TaskChannel.use(before);
        }
    }

    /**
     * Runs the driver calls of the block as the caller presents them: a service that calls midPoint on a user's behalf
     * (a portal through midPoint's API) logs the user in, maybe privileged, owns the tasks for them and comes through
     * its channel; a hook, a script or an approval then sees the call as in production. E.g.
     * {@code t.callAs(Caller.user("jdoe").privileged().channel(API_CHANNEL), () -> t.role("x").add())}.
     */
    public void callAs(com.github.wadahiro.midpoint.tester.Caller caller, Runnable calls) {
        deployment.api().callAs(caller, calls);
    }

    /** A stand-in database of the manifest ({@code databases}): the rows scripts read over JDBC, what they wrote. */
    public Database database(String name) {
        return new Database(deployment.database(name));
    }

    /**
     * midPoint's own database (its repository, and the audit log on the line's tables): to check what midPoint wrote
     * as another system reads it over JDBC, e.g. a script of another instance that queries the audit table. Read it
     * only; a row written here bypasses midPoint (its caches, its checks). The tables are the line's own (4.0:
     * {@code m_audit_event}, 4.4 on: {@code ma_audit_event}).
     */
    public Database repositoryDatabase() {
        return new Database(deployment.repositoryJdbcUrl(), deployment.repositoryUser());
    }

    /** Faults for this test: a change of one object that fails on demand ({@code t.faults().failChangesOf(OrgType.class, "x").fail()}). */
    public Faults faults() {
        return new Faults();
    }

    /** The tester's HTTP stand-in: what it answers in this test ({@code t.httpServer().on(...).respond(...)}). */
    public HttpServer httpServer() {
        return new HttpServer();
    }

    /**
     * The GUI's form for a new object of the type, run by midPoint's GUI as the administrator: what its validations
     * (the object template's item validation, which only the GUI's forms evaluate) say of a value, and whether it
     * saves, e.g. {@code t.newObjectForm(OrgType.class).archetype("org-category").parent("site-1")
     * .validate("identifier", "a1").fails()}. See {@link NewObjectForm}; as a user: {@link Actor#newObjectForm}.
     */
    public NewObjectForm newObjectForm(
            Class<? extends com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType> type) {
        return new NewObjectForm(this, type, null);
    }

    /**
     * The GUI's form of an existing object (name or OID), run by midPoint's GUI as the administrator, e.g.
     * {@code t.editForm(OrgType.class, "cat-1").validate("costCenter", "CC2").fails()}. See {@link EditObjectForm};
     * as a user: {@link Actor#editForm}.
     */
    public EditObjectForm editForm(
            Class<? extends com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType> type, String nameOrOid) {
        return new EditObjectForm(this, type, nameOrOid, null);
    }

    /**
     * {@link #editForm(Class, String)} by the generated name ({@code Orgs.SITE_1}): its type from the ref, e.g.
     * {@code t.editForm(Orgs.SITE_1).tabs().names()}.
     */
    public EditObjectForm editForm(ObjectRef object) {
        return editForm(Actor.typeOf(object), object.oid() != null ? object.oid() : object.on(line()));
    }

    /**
     * A request to midPoint's REST API (4.8 and later), through midPoint's own authentication, authorization and
     * controllers, without an HTTP server: {@code t.rest().basic("jdoe", "Secret-1").get("/ws/rest/self")}. See
     * {@link Rest}.
     */
    public Rest rest() {
        return new Rest(this);
    }

    /**
     * The page the mailed password reset (or invitation) link opens, for one who is not logged in (midPoint 4.8+):
     * {@code t.openPasswordResetLink(link).newPassword("New.12345").submit().saves()}, the link taken from the mail
     * ({@code t.mails()}).
     */
    public ResetPasswordPage openPasswordResetLink(String link) {
        return new ResetPasswordPage(this, link);
    }

    /** {@link #signIn(String, String, String)} at the sequence of URL suffix {@code default}. */
    public SignIn signIn(String user, String password) {
        return signIn(user, password, "default");
    }

    /**
     * The user logs in at the login form of the authentication sequence with this {@code urlSuffix} (midPoint 4.8+):
     * {@code t.signIn("jdoe", "New.12345").succeeds()}.
     */
    public SignIn signIn(String user, String password, String urlSuffix) {
        return new SignIn(this, user, password, urlSuffix);
    }

    /** The tester's SMTP server: makes it refuse mails ({@code t.mailServer().reject()}) for this test. */
    public MailServer mailServer() {
        return new MailServer(this);
    }

    /**
     * What midPoint wrote to its audit log in the test, e.g.
     * {@code t.audit().ofType("DELETE_OBJECT").execution().target("jdoe").single().outcome()}.
     */
    public Audit audit() {
        return Audit.of(deployment().api().auditRecords());
    }

    /**
     * What midPoint wrote to its audit log while the code ran, and the work it waited for, e.g.
     * {@code t.audit(() -> t.task("Delete users").run()).ofType("DELETE_OBJECT").execution().exactly(2)}: a part of
     * the test, without what came before it.
     */
    public Audit audit(Runnable during) {
        return Audit.ofBlock(deployment().api().auditRecords(during), null);
    }

    /**
     * Runs the block and returns what midPoint did meanwhile ({@link Effects}): the objects it changed in the
     * repository, its calls to the connectors, the mails, logs and audit records, with the work the block waited for.
     * The block's exception propagates ({@link #expectFailure} goes inside the block). A single verb returns its own
     * effects ({@code t.task("Nightly renewal").run().none()}); a block is for several calls. E.g. in Kotlin
     *
     * <pre>{@code
     * val effects = t.effectsOf {
     *     t.clock().advanceTo(renewalDay)
     *     t.task("Nightly renewal").run()
     * }
     * effects.none()                                    // changed nothing, wrote nothing, sent nothing
     * effects.verifyAll {                               // these, and nothing else
     *     changes().of("jdoe").single().only("activation/validTo")
     *     connectorCalls().to("LDAP").modifies().of("jdoe").single()
     *     mails().to("jdoe@example.com").withSubject("renewed").single()
     * }
     * effects.connectorCalls().to("HR").reads().count()  // how often the block read HR
     * }</pre>
     */
    public Effects effectsOf(Runnable block) {
        return Effects.of(com.github.wadahiro.midpoint.tester.internal.EffectsCapture.capture(deployment().api(),
                block), this);
    }

    /**
     * The channel of a user's own operation in the GUI ({@code SchemaConstants.CHANNEL_USER_URI}): the operations of an
     * {@link Actor} (a request, a work item, a certification decision, a change or a deletion) run in it, as midPoint's
     * model sees them when the user does them in the GUI.
     */
    public static final String GUI_CHANNEL = "http://midpoint.evolveum.com/xml/ns/public/gui/channels-3#user";

    /** {@link #effectsOf} in {@link #GUI_CHANNEL}, unless {@link #inChannel} set another channel for the block. */
    Effects effectsInGui(Runnable block) {
        if (com.github.wadahiro.midpoint.tester.internal.TaskChannel.current() != null) {
            return effectsOf(block);
        }
        String before = com.github.wadahiro.midpoint.tester.internal.TaskChannel.use(GUI_CHANNEL);
        try {
            return effectsOf(block);
        } finally {
            com.github.wadahiro.midpoint.tester.internal.TaskChannel.use(before);
        }
    }

    /**
     * What the configuration's scripts logged in this test ({@code log.info}, {@code log.error}...: INFO and up), and
     * the loggers of the manifest's {@code logs.capture}.
     */
    public Logs logs() {
        return Logs.of(com.github.wadahiro.midpoint.tester.internal.LogCapture.entries());
    }

    /**
     * The HTTP requests made to the URLs of the manifest's {@code http.redirect} in this test, in the order received:
     * a webhook a script calls, answered {@code 200} by the tester's stand-in.
     */
    public java.util.List<com.github.wadahiro.midpoint.tester.HttpRequest> httpRequests() {
        return deployment.api().httpRequests();
    }

    // ---- people, requests and approvals ----------------------------------------------------------------------

    /**
     * A user acting in the scenario: {@code t.actor("jack").request().assign("Privileged Access")}, or the approver or
     * reviewer of a decision ({@code approve(t.actor("cc-owner"))}). midPoint runs the action logged in as them.
     */
    public Actor actor(String user) {
        return new Actor(this, user);
    }

    /** The language the GUI is rendered in for the user, set by {@link Actor#locale(java.util.Locale)}; null: the JVM's. */
    private final java.util.Map<String, java.util.Locale> guiLocales = new java.util.concurrent.ConcurrentHashMap<>();

    void guiLocale(String user, java.util.Locale locale) {
        if (locale == null) {
            guiLocales.remove(user == null ? "administrator" : user);
        } else {
            guiLocales.put(user == null ? "administrator" : user, locale);
        }
    }

    /** The language of the user's GUI in this test; null: the JVM's. */
    java.util.Locale guiLocale(String user) {
        return guiLocales.get(user == null ? "administrator" : user);
    }

    /** The forms of the deployment's GUI rendered in the user's language. */
    com.github.wadahiro.midpoint.tester.internal.GuiForms guiFormsOf(String user) {
        return com.github.wadahiro.midpoint.tester.internal.GuiForms.of(deployment().api()).inLocale(guiLocale(user));
    }

    /**
     * The open approval work items, read as the administrator, to narrow ({@code assignedTo}, {@code forRole}...) and
     * decide; those a user sees in their "My work items": {@link Actor#workItems()}.
     */
    public WorkItems workItems() {
        return new WorkItems(this, (w, c) -> true, "");
    }

    /** The approval cases (open and closed), to narrow and check. */
    public Cases cases() {
        return new Cases(this, c -> true, "");
    }

    // ---- certification, reports -------------------------------------------------------------------------------

    /** A certification definition of the deployment, by name: {@code t.certification("Role assignments").start()}. */
    public Certification certification(String definition) {
        return new Certification(this, definition);
    }

    /**
     * A certification campaign that exists already, by name or OID: one started outside this API (a task, a script,
     * a report import, the model API), reviewed as the campaigns of {@link Certification#start()} are
     * ({@code t.campaign("Role assignments 1").reviews().forUser("jack").single().accept(t.actor("sec-officer"))}).
     * Fails if there is none.
     */
    public Campaign campaign(String nameOrOid) {
        com.evolveum.midpoint.xml.ns._public.common.common_3.AccessCertificationCampaignType campaign = deployment.api()
                .find(com.evolveum.midpoint.xml.ns._public.common.common_3.AccessCertificationCampaignType.class,
                        nameOrOid);
        if (campaign == null) {
            throw new AssertionError("No certification campaign " + nameOrOid);
        }
        return new Campaign(this, campaign.getOid());
    }

    /** A report of the deployment, by name: {@code t.report("Users by cost center").run(Map.of("costCenter", "IT"))}. */
    public Report report(String name) {
        return new Report(this, name);
    }

    // ---- refusals ---------------------------------------------------------------------------------------------

    /**
     * Runs an operation midPoint is expected to refuse (a policy violation, a missing authorization, a password the
     * policy rejects) and returns the refusal; fails when midPoint does it.
     *
     * <pre>{@code
     * t.expectFailure(() -> t.user("ann").assign("Auditor")).isPolicyViolation().hasMessageContaining("exclusion");
     * }</pre>
     */
    public Failure expectFailure(Runnable operation) {
        try {
            operation.run();
        } catch (com.github.wadahiro.midpoint.tester.OperationFailed e) {
            return new Failure(e, deployment.api());
        }
        throw new AssertionError("Expected midPoint to refuse the operation, but it was done");
    }

    /**
     * The PoC API on the same midPoint and state, for what this API does not cover (prism objects and deltas,
     * previews, dashboards, the evaluations of a run). Changes made through it are part of the scenario.
     */
    public MidPoint midpoint() {
        return deployment.api();
    }

    // ---- package ----------------------------------------------------------------------------------------------

    /** The name of the referenced object (its stored target name, else read); null for no reference. */
    String nameOf(com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectReferenceType ref) {
        if (ref == null || ref.getOid() == null) {
            return null;
        }
        if (ref.getTargetName() != null) {
            return ref.getTargetName().getOrig();
        }
        com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType object = deployment.api()
                .find(com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType.class, ref.getOid());
        return object != null ? object.getName().getOrig() : ref.getOid();
    }

    /**
     * Notes a value read through a view ({@code user.roles()}), with how to explain it (its {@link Why}, or what else
     * makes it what it is); a failed test shows the explanations ({@link MidPointConfigTestExtension}).
     */
    void read(String key, Supplier<String> explanation) {
        reads.remove(key);
        reads.put(key, explanation);
    }

    /** The scenario of the test running on this thread; null outside one. */
    static MidPointConfigTester current() {
        return CURRENT.get();
    }

    static void setCurrent(MidPointConfigTester tester) {
        if (tester == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(tester);
        }
    }

    void readObject(Focus<?> focus) {
        String key = focus.type.getSimpleName() + "/" + focus.name;
        objectsRead.remove(key);
        objectsRead.put(key, focus);
    }

    /**
     * The explanations of a failure: those of the values read through the views ({@link #explanations()}), and the
     * mappings of this test that set an item of a user whose object the test read, when the item's current value
     * appears in the failure (its actual value, else its message): possibly related, as the match is by text.
     */
    String explanations(Throwable failure) {
        String views = explanations();
        String related = related(actualText(failure));
        if (related.isEmpty()) {
            return views;
        }
        return views.isEmpty() ? related : views + "\n" + related;
    }

    private static String actualText(Throwable failure) {
        if (failure instanceof org.opentest4j.AssertionFailedError
                && ((org.opentest4j.AssertionFailedError) failure).isActualDefined()) {
            return ((org.opentest4j.AssertionFailedError) failure).getActual().getStringRepresentation();
        }
        return failure.getMessage() != null ? failure.getMessage() : "";
    }

    private String related(String actual) {
        if (actual.isEmpty() || objectsRead.isEmpty()) {
            return "";
        }
        String haystack = actual.toLowerCase(java.util.Locale.ROOT);
        List<Focus<?>> focuses = new ArrayList<>(objectsRead.values());
        java.util.Collections.reverse(focuses);
        StringBuilder sb = new StringBuilder();
        for (Focus<?> focus : focuses) {
            String user = focus.name;
            for (String item : Why.targets(this, user)) {
                List<String> values;
                try {
                    values = focus.describedValues(item);
                } catch (RuntimeException | AssertionError e) {
                    // the focus is gone: nothing to match
                    continue;
                }
                boolean appears = values.stream().anyMatch(v -> v != null && !v.isEmpty()
                        && java.util.regex.Pattern.compile("(?<![\\p{L}\\p{N}])"
                                + java.util.regex.Pattern.quote(v.toLowerCase(java.util.Locale.ROOT))
                                + "(?![\\p{L}\\p{N}])").matcher(haystack).find());
                if (appears) {
                    sb.append("\n").append(Why.of(this, item, user, item + " of " + user));
                }
            }
        }
        if (sb.length() == 0) {
            return "";
        }
        String text = "Possibly related (the item's value appears in the failure):" + sb;
        return text.length() > 6000 ? text.substring(0, 6000) + "..." : text;
    }

    void readWhy(String key, Supplier<Why> why) {
        read(key, () -> {
            Why w = why.get();
            return w.isEmpty() ? null : w.toString();
        });
    }

    /** The explanations of the values read in this test, the last read first: at most 8, cut at 6000 characters. */
    String explanations() {
        List<Supplier<String>> newestFirst = new ArrayList<>(reads.values());
        java.util.Collections.reverse(newestFirst);
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (Supplier<String> explanation : newestFirst) {
            if (shown == 8) {
                break;
            }
            String text;
            try {
                text = explanation.get();
            } catch (RuntimeException | AssertionError e) {
                // the value may be gone by now (a deleted user): nothing to explain
                continue;
            }
            if (text == null || text.isEmpty()) {
                continue;
            }
            sb.append(sb.length() > 0 ? "\n" : "").append(text);
            shown++;
        }
        return sb.length() > 6000 ? sb.substring(0, 6000) + "..." : sb.toString();
    }

    Deployment deployment() {
        return deployment;
    }

    /** The runs of this test so far (also those of calls through {@link #midpoint()}). */
    List<Run> runs() {
        runs.addAll(deployment.takeRuns());
        return runs;
    }

    /** Notes the runs at the checkpoint, taken right after. */
    void keepRuns(Checkpoint checkpoint) {
        runsAt.put(checkpoint, runs().size());
    }

    /**
     * Back to the runs at the checkpoint: those of the test before it stay (what explains a failure after the
     * restore), the later ones go.
     */
    void restoreRuns(Checkpoint checkpoint) {
        deployment.takeRuns();
        Integer size = runsAt.get(checkpoint);
        if (size != null && size < runs.size()) {
            runs.subList(size, runs.size()).clear();
        }
    }

    void forgetRuns(Checkpoint checkpoint) {
        runsAt.remove(checkpoint);
    }
}

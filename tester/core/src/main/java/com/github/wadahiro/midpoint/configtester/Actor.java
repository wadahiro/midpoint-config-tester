package com.github.wadahiro.midpoint.configtester;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.xml.namespace.QName;

import com.evolveum.midpoint.prism.PrismObjectDefinition;
import com.evolveum.midpoint.prism.delta.ObjectDelta;
import com.evolveum.midpoint.security.api.AuthorizationConstants;
import com.evolveum.midpoint.xml.ns._public.common.common_3.AbstractRoleType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.AccessCertificationResponseType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.AuthorizationType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectReferenceType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.OwnedObjectSelectorType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.UserType;
import com.evolveum.prism.xml.ns._public.types_3.ItemPathType;
import com.github.wadahiro.midpoint.configtester.names.ObjectRef;
import com.github.wadahiro.midpoint.configtester.names.UserRef;
import com.github.wadahiro.midpoint.tester.Access;
import com.github.wadahiro.midpoint.tester.Answer;
import com.github.wadahiro.midpoint.tester.CompiledAuthorization;
import com.github.wadahiro.midpoint.tester.GuiPages;
import com.github.wadahiro.midpoint.tester.GuiProfile;

/**
 * A user who acts in the scenario ({@link MidPointConfigTester#actor}): requests roles, approves and rejects work items, reviews in
 * certification campaigns. midPoint runs the action logged in as that user, so their authorizations apply (a request
 * needs the End user role's "assign requestable roles", an approval the Approver role's, a review the Reviewer
 * role's). What the user sees and may do in the GUI is asked the same way, by midPoint's actions: what their searches
 * find ({@link #search}, {@link #canSearch}), what they get ({@link #canGet}), both ({@link #canRead}), which pages
 * open ({@link #canOpen}), what an object's form shows and lets them change ({@link #form}), the "+" of a members
 * panel ({@link #createMemberButton}), a members panel's Assign and Unassign ({@link #membersPanel},
 * {@link #governancePanel}, {@link #orgTreeMembersPanel}). When an assertion on these fails, the failure lists the
 * user's authorizations.
 *
 * <pre>{@code
 * t.actor("jack").request().assign("Privileged Access");
 * t.workItems().forRole("Privileged Access").single().approve(t.actor("cc-owner"), "ok");
 * assertThat(t.actor("helpdesk").search(UserType.class)).containsExactlyInAnyOrder(Users.JACK, Users.HELPDESK);
 * }</pre>
 */
public final class Actor {

    private final MidPointConfigTester tester;
    private final String name;

    Actor(MidPointConfigTester tester, String name) {
        this.tester = tester;
        this.name = name;
    }

    /** The user's name. */
    public String name() {
        return name;
    }

    /**
     * Sets the language the GUI is rendered in for this user, for the rest of the test: the labels, the column headers,
     * the widgets' texts and the messages are those midPoint's translations give for it ({@code Locale.JAPANESE}).
     * Without it the JVM's locale is used. It is the user's, so it holds for every {@code t.actor(name)} of the test,
     * and for their forms. Returns this actor: {@code t.actor("jack").locale(Locale.JAPANESE).homePage()}.
     */
    public Actor locale(java.util.Locale locale) {
        tester.guiLocale(name, locale);
        return this;
    }

    /** {@link #locale(java.util.Locale)} by language tag ({@code "ja"}, {@code "pt-BR"}). */
    public Actor locale(String languageTag) {
        return locale(java.util.Locale.forLanguageTag(languageTag));
    }

    /** The language the user's GUI is rendered in: the one set, else the JVM's. */
    public java.util.Locale locale() {
        java.util.Locale set = tester.guiLocale(name);
        return set == null ? java.util.Locale.getDefault() : set;
    }

    /**
     * Changes the focus as the actor, as they save its form in the GUI ({@link Modification}): through the model with
     * the actor logged in, request and execution phase, in {@link MidPointConfigTester#GUI_CHANNEL}. midPoint refusing
     * it (no authorization, a policy rule's violation) fails the call: {@link MidPointConfigTester#expectFailure}.
     * {@code t.actor("jdoe").modify(t.user("jdoe"), m -> m.set("activation/validTo", end))}.
     */
    public Effects modify(Focus<?> focus, java.util.function.Consumer<Modification> change) {
        Modification modification = new Modification(focus);
        change.accept(modification);
        ObjectDelta<? extends ObjectType> delta = modification.delta();
        return tester.effectsInGui(() -> tester.deployment().api().approvals().request(name, delta));
    }

    /**
     * Deletes the focus as the actor, as they delete it from a list in the GUI: through the model with the actor
     * logged in, in {@link MidPointConfigTester#GUI_CHANNEL}; its projections go as the resources say. midPoint
     * refusing it fails the call: {@link MidPointConfigTester#expectFailure}.
     */
    public Effects delete(Focus<?> focus) {
        String oid = focus.oid();
        ObjectDelta<? extends ObjectType> delta = tester.deployment().api().prismContext().deltaFactory().object()
                .createDeleteDelta(focus.type, oid);
        return tester.effectsInGui(() -> tester.deployment().api().approvals().request(name, delta));
    }

    /** A request for the actor themself, as in the GUI's "Request access". */
    public Request request() {
        return new Request(tester, this, List.of(name));
    }

    /** A request for another user (midPoint checks that the actor may assign to them). */
    public Request request(String forUser) {
        return new Request(tester, this, List.of(forUser));
    }

    public Request request(UserRef forUser) {
        return request(forUser.on(tester.line()));
    }

    /**
     * A request for several users (the page's several targets: the persons of interest on 4.8+, the selected users on
     * 4.0 and 4.4): its Submit starts a task owned by the actor that changes each of them ({@link Request}).
     */
    public Request request(String... forUsers) {
        return new Request(tester, this, Arrays.asList(forUsers));
    }

    public Request request(UserRef... forUsers) {
        List<String> names = new ArrayList<>();
        for (UserRef forUser : forUsers) {
            names.add(forUser.on(tester.line()));
        }
        return new Request(tester, this, names);
    }

    /**
     * The request-access page ("Request a role" on 4.0 and 4.4, "Request access" on 4.8 and later) as the user opens it
     * for themselves ({@link RequestAccessPage}): computed as the GUI computes it, logged in as them. Fails when they
     * may not open it ({@code #selfAll} or {@code #selfRequestAssignments}).
     * {@code t.actor("jack").requestAccess().offersRole(Roles.VPN)}.
     */
    public RequestAccessPage requestAccess() {
        return new RequestAccessPage(tester, this, name);
    }

    /** The request-access page with the target user chosen (4.8+: the person of interest; 4.0, 4.4: the target). */
    public RequestAccessPage requestAccess(String forUser) {
        return new RequestAccessPage(tester, this, forUser);
    }

    /** {@link #requestAccess(String)} by a generated name. */
    public RequestAccessPage requestAccess(UserRef forUser) {
        return requestAccess(forUser.on(tester.line()));
    }

    /**
     * The objects of the type a search by the user finds, as the GUI's lists show them (midPoint narrows the search
     * by the user's {@code #search} and {@code #read} authorizations), in no particular order.
     */
    public List<ObjectRef> search(Class<? extends ObjectType> type) {
        explainAuthorizations();
        List<ObjectRef> out = new ArrayList<>();
        for (ObjectType object : tester.midpoint().actor(name).search(type, null).value()) {
            out.add(ObjectRef.of(typeName(object), object.getName().getOrig(), object.getOid()));
        }
        return out;
    }

    /**
     * The objects of the object collection (by name or OID) as the user sees it in the GUI's list of it: its filter
     * evaluated for the user ({@code midpoint.principalOid}...), its base collection, the user's authorizations.
     */
    public List<ObjectRef> collection(String nameOrOid) {
        List<ObjectRef> out = new ArrayList<>();
        for (ObjectType object : tester.midpoint().actor(name).collection(nameOrOid).value()) {
            out.add(ObjectRef.of(typeName(object), object.getName().getOrig(), object.getOid()));
        }
        return out;
    }

    /**
     * The list the GUI shows the user for an object collection view (its identifier, as the system configuration's or
     * a role's {@code objectCollectionView/identifier} has it), read from the page the GUI renders for them: the
     * rows their authorizations let the view's collection find, the columns' values as the GUI exports them. The page
     * is the one the user's side menu opens for the view, so a view their menu does not list fails. 4.8 and later.
     */
    public CollectionView collectionView(String viewId) {
        return collectionView(viewId, CollectionView.PAGE_SIZE);
    }

    /** {@link #collectionView(String)} reading {@code pageSize} rows a page (the default is {@link CollectionView#PAGE_SIZE}). */
    public CollectionView collectionView(String viewId, int pageSize) {
        explainAuthorizations();
        return new CollectionView(name, pageSize, (page, size) ->
                tester.guiFormsOf(name)
                        .collectionView(name, viewId, page, size));
    }

    /**
     * The widgets of the home page the GUI renders for the user (4.8 and later), read from the page as them: what
     * their compiled GUI profile's {@code homePage} configures, with the texts, figures and rows each shows.
     */
    public HomePage homePage() {
        explainAuthorizations();
        return new HomePage(name, tester.guiFormsOf(name)
                .homePage(name));
    }

    /**
     * The campaigns the GUI's "My active campaigns" lists for the user (4.10 and later), read from the page rendered as
     * them: the campaigns where they have items to review, with what each tile shows.
     */
    public CertificationCampaigns certificationCampaigns() {
        explainAuthorizations();
        return new CertificationCampaigns(name,
                tester.guiFormsOf(name)
                        .certificationCampaigns(name));
    }

    /**
     * The campaigns of the same page as a table (its table view: the campaigns with the columns it shows, read as
     * {@link #collectionView} reads a list), for a deployment that shows the page as a table, or a test of the table's
     * columns. {@link #certificationCampaigns()} reads the tiles; each sets the page's view first, so what the page
     * starts with (a deployment's default) does not matter.
     */
    public CollectionView certificationCampaignsTable() {
        explainAuthorizations();
        return new CollectionView(name, CollectionView.PAGE_SIZE, (page, size) ->
                tester.guiFormsOf(name).certificationCampaignsTable(name, page, size));
    }

    /**
     * The certification items the GUI's "My certification items" lists for the user (4.10 and later), of every active
     * campaign, read from the table of the rendered page as {@link #collectionView} reads a list. The page's search bar
     * filters on the response of the items and starts with NO_RESPONSE, so this lists the items not decided yet: an
     * item the reviewer decided leaves it. The table's {@code Response} column is the decision of each item (empty:
     * none yet); {@link #certificationItems(AccessCertificationResponseType)} and
     * {@link #certificationItemsAnyResponse()} list the decided ones.
     */
    public CollectionView certificationItems() {
        return certificationItems(null, null, false);
    }

    /** {@link #certificationItems()} of one campaign (by name or OID). */
    public CollectionView certificationItems(String campaign) {
        return certificationItems(campaign, null, false);
    }

    /**
     * The items with the response, as choosing it in the page's search bar lists them: {@code ACCEPT} the accepted ones,
     * {@code NO_RESPONSE} the undecided (the page's own filter), and so on; each row's {@code Response} is the decision.
     */
    public CollectionView certificationItems(AccessCertificationResponseType response) {
        return certificationItems(null, response, false);
    }

    /** {@link #certificationItems(AccessCertificationResponseType)} of one campaign (by name or OID). */
    public CollectionView certificationItems(String campaign, AccessCertificationResponseType response) {
        return certificationItems(campaign, response, false);
    }

    /** The items whatever their response (the search bar's filter on it cleared), decided or not. */
    public CollectionView certificationItemsAnyResponse() {
        return certificationItems(null, null, true);
    }

    /** {@link #certificationItemsAnyResponse()} of one campaign (by name or OID). */
    public CollectionView certificationItemsAnyResponse(String campaign) {
        return certificationItems(campaign, null, true);
    }

    private CollectionView certificationItems(String campaign, AccessCertificationResponseType response,
            boolean anyResponse) {
        explainAuthorizations();
        String oid = campaign == null ? null : tester.midpoint().find(
                com.evolveum.midpoint.xml.ns._public.common.common_3.AccessCertificationCampaignType.class, campaign)
                .getOid();
        String filter = anyResponse ? com.github.wadahiro.midpoint.tester.internal.GuiForms.ANY_RESPONSE
                : response == null ? null : response.name();
        return new CollectionView(name, CollectionView.PAGE_SIZE, (page, size) ->
                tester.guiFormsOf(name)
                        .certificationItems(name, oid, filter, page, size));
    }

    /**
     * Whether the user may open the page a home page's link leads to ({@link HomePage.Widget#link()}), as
     * {@link #canOpen(String...)} decides it by the link's target URL (its parameters, {@code panelId}, are not part of
     * the page's address). A link to another site, or to a page class, has no GUI page to decide: it fails.
     * {@code assertThat(t.actor("jack").canOpen(t.actor("jack").homePage().widget("myAccesses").link())).isTrue()}.
     */
    public boolean canOpen(HomePage.Link link) {
        String url = link.targetUrl();
        if (url == null || url.isEmpty()) {
            throw new IllegalArgumentException("The link '" + link.id() + "' leads to " + (link.pageClass() == null
                    ? "nowhere" : "the page class " + link.pageClass() + ", which has no URL here")
                    + ": there is no page to decide");
        }
        if (!url.startsWith("/")) {
            throw new IllegalArgumentException("The link '" + link.id() + "' leads to " + url
                    + ", outside midPoint's GUI: there is no page to decide");
        }
        int query = url.indexOf('?');
        return canOpen(query < 0 ? url : url.substring(0, query));
    }

    /** Whether a search by the user finds the object ({@code #search} or {@code #read}): the GUI's lists show it. */
    public boolean canSearch(ObjectRef object) {
        return search(typeOf(object)).contains(object);
    }

    /**
     * Whether the user may get the object by its OID ({@code #get} or {@code #read}): its details open, and the
     * GUI's selection windows and references show it. A {@code #get} without an object filter (midPoint's End user
     * role has one for users) makes this true for every object: for "does not see others' objects" use
     * {@link #canSearch} or {@link #canRead}.
     */
    public boolean canGet(ObjectRef object) {
        explainAuthorizations();
        return tester.midpoint().actor(name).get(typeOf(object), key(object)).value() != null;
    }

    /**
     * Whether the user is authorized for midPoint's action on the object, in any phase, as the security enforcer
     * decides it ({@code ModelAuthorizationAction.DELETE.getUrl()}, {@code Users.JACK}).
     */
    public boolean isAuthorized(String actionUrl, ObjectRef object) {
        explainAuthorizations();
        return tester.midpoint().actor(name).isAuthorized(actionUrl, typeOf(object), key(object)).value();
    }

    /**
     * Whether the user may assign the target to the focus with the relation (null: the default), as midPoint
     * authorizes the request and its execution ({@code Access.isAuthorizedToAssign}): {@code #modify} of the
     * assignments, else {@code #assign} with the target and relation.
     */
    public boolean canAssign(ObjectRef focus, ObjectRef target, QName relation) {
        explainAuthorizations();
        return tester.midpoint().actor(name).isAuthorizedToAssign(typeOf(focus), key(focus), typeOf(target),
                key(target), relation).value();
    }

    /** As {@link #canAssign}, the unassignment ({@code #unassign}). */
    public boolean canUnassign(ObjectRef focus, ObjectRef target, QName relation) {
        explainAuthorizations();
        return tester.midpoint().actor(name).isAuthorizedToUnassign(typeOf(focus), key(focus), typeOf(target),
                key(target), relation).value();
    }

    /**
     * The object as the user gets it, its items as they see them: midPoint's {@code ModelService.getObject} logged in
     * as the user, which removes the items their authorizations do not let them read, as the GUI's details page shows
     * them ({@code read(Users.JACK).hasItem("telephoneNumber", "+1 555 0100").hasNoItem("costCenter")}). Fails when
     * the user may not get the object at all ({@link #canGet} false).
     */
    public ObjectView read(ObjectRef object) {
        return read(typeOf(object), key(object));
    }

    /** {@link #read(ObjectRef)} of a focus of the scenario ({@code t.user("jack")}). */
    public ObjectView read(Focus<?> focus) {
        return read(focus.type, focus.oid());
    }

    /** {@link #read(ObjectRef)} by the type and the object's name or OID. */
    public ObjectView read(Class<? extends ObjectType> type, String nameOrOid) {
        explainAuthorizations();
        return view(type, nameOrOid);
    }

    private <O extends ObjectType> ObjectView view(Class<O> type, String nameOrOid) {
        Answer<O> answer = tester.midpoint().actor(name).get(type, nameOrOid);
        if (answer.value() == null) {
            Throwable failure = answer.run().failure();
            throw new AssertionError(name + " cannot get " + type.getSimpleName() + " " + nameOrOid
                    + (failure != null ? ": " + failure.getMessage() : ""));
        }
        return new ObjectView(tester, this, type, answer.value());
    }

    /**
     * The open work items the user sees in the GUI's "My work items": searched as the user with the page's query
     * (assigned to them, or to a user whose deputy they are for work items), their authorizations applied; newest
     * first. Narrowed and decided as {@link MidPointConfigTester#workItems()}'s, a decision by default the user's:
     * {@code t.actor("cc-owner").workItems().forRole("Privileged Access").single().approve()}.
     */
    public WorkItems workItems() {
        return new WorkItems(tester, this, (w, c) -> true, "");
    }

    /** {@link #canGet} and {@link #canSearch}, as {@code #read} allows both. */
    public boolean canRead(ObjectRef object) {
        return canGet(object) && canSearch(object);
    }

    /**
     * Whether the user may open a GUI page, as the GUI decides it: by its URL after the GUI's context
     * ({@code canOpen("/admin/users")}, {@code canOpen("/admin/user/" + oid)}), from the line's index of the GUI's
     * pages (4.0, 4.4, 4.8); or by the actions of its {@code @PageDescriptor}
     * ({@code canOpen(AUTZ_UI_USERS_ALL_URL, AUTZ_UI_USERS_URL, AUTZ_UI_USERS_VIEW_URL)}). A single argument that
     * starts with {@code /} is a URL. Allowed when one of the required actions (with {@code #guiAll}) is allowed and
     * none denied; a page any user opens (a login page) is allowed, a URL no page matches is denied.
     */
    public boolean canOpen(String... pageOrActions) {
        explainAuthorizations();
        Set<String> actions;
        if (pageOrActions.length == 1 && pageOrActions[0].startsWith("/")) {
            GuiPages.Required required = GuiPages.of().required(pageOrActions[0], guiAll());
            tester.read("page " + pageOrActions[0], () -> "Page " + pageOrActions[0] + ": "
                    + (required.matches().isEmpty() ? "no page matches" : "matches " + required.matches())
                    + (required.permitted() ? ", any user opens it" : ", needs one of " + required.actions()));
            if (required.permitted()) {
                return true;
            }
            if (required.actions().isEmpty()) {
                return false;
            }
            actions = required.actions();
        } else {
            actions = new LinkedHashSet<>(Arrays.asList(pageOrActions));
            actions.addAll(guiAll());
        }
        return tester.midpoint().actor(name).isAuthorizedForAny(actions).value();
    }

    /** The {@code #guiAll} actions the GUI adds to a page's: 4.0 has a deprecated one too. */
    Set<String> guiAll() {
        Set<String> out = new LinkedHashSet<>();
        out.add(AuthorizationConstants.AUTZ_GUI_ALL_URL);
        if (tester.line().equals("4.0")) {
            // AUTZ_GUI_ALL_DEPRECATED_URL, gone from 4.4's constants
            out.add("http://midpoint.evolveum.com/xml/ns/public/security/authorization-3#guiAll");
        }
        return out;
    }

    /**
     * The side menu of the GUI as the user sees it ({@link SideMenu}), built by midPoint's GUI for them (a page
     * rendered in the JVM, as the forms are): its sections, items and sub-items, an item by its page
     * ({@link MenuPage#REQUEST_ACCESS}, the same name on every line), URL, label or label key. Pair it with
     * {@link #canOpen}: the menu lists a page when any of the user's authorizations names one of its actions, whatever
     * its decision; opening it is the security enforcer's decision.
     * {@code t.actor("jack").sideMenu().hasItem(MenuPage.REQUEST_ACCESS).hasNoItem(MenuPage.USERS)}.
     */
    public SideMenu sideMenu() {
        explainAuthorizations();
        SideMenu menu = new SideMenu(tester, this,
                tester.guiFormsOf(name).menu(name));
        tester.read("side menu of " + name, menu::toString);
        return menu;
    }

    /**
     * The GUI's form for a new object as the user fills it in ({@link NewObjectForm}), run by midPoint's GUI with the
     * user logged in: the page's URL decided by their GUI authorizations, the fields their authorizations show (an item
     * they cannot add has no field), the validations evaluated and the object saved as them.
     */
    public NewObjectForm newObjectForm(
            Class<? extends com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType> type) {
        return new NewObjectForm(tester, type, name);
    }

    /**
     * The "+" of the role's, org's or service's members panel as the user sees it ({@link CreateMemberButton}):
     * whether the GUI shows it to them, what it offers, and the form a click on a button opens, as the user:
     * {@code t.actor("site-admin").createMemberButton(t.org("site-1")).click(OrgType.class, "org-category")
     * .set("name", "cat-1").submit().saves()}.
     */
    public CreateMemberButton createMemberButton(AbstractRole<?> role) {
        return new CreateMemberButton(tester, this, role);
    }

    /** {@link #createMemberButton(AbstractRole)} by the generated name ({@code Orgs.SITE_1}, a role or a service). */
    public CreateMemberButton createMemberButton(ObjectRef role) {
        return createMemberButton(AbstractRole.of(tester, role));
    }

    /**
     * The Members panel of the role's, org's or service's details page as the user sees it ({@link MembersPanel}):
     * whether the GUI shows them its Assign and Unassign, and those operations run as the user, the way the line's
     * GUI runs them: {@code t.actor("site-admin").membersPanel(t.org("site-1")).assign(Users.JACK)}.
     */
    public MembersPanel membersPanel(AbstractRole<?> role) {
        return new MembersPanel(tester, this, role, MembersPanel.Kind.MEMBERS);
    }

    /** {@link #membersPanel(AbstractRole)} by the generated name ({@code Orgs.SITE_1}, a role or a service). */
    public MembersPanel membersPanel(ObjectRef role) {
        return membersPanel(AbstractRole.of(tester, role));
    }

    /**
     * The Governance panel (managers, approvers, owners) of the role's, org's or service's details page as the user
     * sees it ({@link MembersPanel}): {@code t.actor("site-admin").governancePanel(t.org("site-1"))
     * .assign(SchemaConstants.ORG_MANAGER, Users.JACK)}.
     */
    public MembersPanel governancePanel(AbstractRole<?> role) {
        return new MembersPanel(tester, this, role, MembersPanel.Kind.GOVERNANCE);
    }

    /** {@link #governancePanel(AbstractRole)} by the generated name ({@code Orgs.SITE_1}, a role or a service). */
    public MembersPanel governancePanel(ObjectRef role) {
        return governancePanel(AbstractRole.of(tester, role));
    }

    /**
     * The members panel of the org selected in the organization tree as the user sees it ({@link MembersPanel}): its
     * relations are the organization's (default, manager, approver, owner), its buttons the org's actions on every
     * line: {@code t.actor("site-admin").orgTreeMembersPanel(t.org("site-1")).assign(ORG_MANAGER, Users.JACK)}.
     * Not an org: {@code IllegalArgumentException}.
     */
    public MembersPanel orgTreeMembersPanel(AbstractRole<?> org) {
        return new MembersPanel(tester, this, org, MembersPanel.Kind.ORG_TREE);
    }

    /** {@link #orgTreeMembersPanel(AbstractRole)} by the generated name ({@code Orgs.SITE_1}). */
    public MembersPanel orgTreeMembersPanel(ObjectRef org) {
        return orgTreeMembersPanel(AbstractRole.of(tester, org));
    }

    /**
     * The GUI's form of an existing object (name or OID) as the user changes it ({@link EditObjectForm}), run by
     * midPoint's GUI with the user logged in, as {@link #newObjectForm}.
     */
    public EditObjectForm editForm(
            Class<? extends com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType> type, String nameOrOid) {
        return new EditObjectForm(tester, type, nameOrOid, name);
    }

    /** {@link #editForm(Class, String)} by the generated name ({@code Orgs.SITE_1}): its type from the ref. */
    public EditObjectForm editForm(ObjectRef object) {
        return editForm(typeOf(object), key(object));
    }

    /**
     * The user's own profile page as the GUI opens it for them (the side menu's Profile: {@code /self/profile},
     * {@code #selfAll} or {@code #selfProfile}; the line's page: 4.0 {@code PageSelfProfile}, 4.4 the design's
     * {@code PageUserSelfProfile} at {@code /self/profile/user} or {@code /self/profile/userNew}, 4.8+
     * {@code PageUserSelfProfile} at {@code /self/profile/user}), run by midPoint's GUI with the user logged in: the
     * details page of the user themself, which a user without {@code #userDetails} can open, with the same form as
     * {@link #editForm} ({@link EditObjectForm}: {@code set}, {@code validate}, {@code submit}, {@code tabs},
     * {@code assignments}). Its Save is the details page's Save: the model authorizes the change in the request and
     * the execution phase. The page shows no execute options, Delete, Change archetype or Edit raw, applies no
     * archetype's details configuration (4.4's new design, 4.8+), and on 4.8+ follows the GUI profile's
     * {@code adminGuiConfiguration/selfProfilePage} when configured.
     * {@code t.actor("jdoe").selfProfileForm().set("telephoneNumber", "+1 555 0100").submit().saves()}.
     */
    public EditObjectForm selfProfileForm() {
        return EditObjectForm.selfProfile(tester, name);
    }

    /**
     * The user's own credentials page as the GUI opens it for them (the side menu's Credentials,
     * {@code /self/credentials}, {@code #selfAll} or {@code #selfCredentials}; 4.0 and 4.4 {@code PageSelfCredentials}
     * with its Save, 4.8+ {@code PageSelfCredentials} with its {@code PropagatePasswordPanel} and Change password), run
     * by midPoint's GUI with the user logged in ({@link SelfCredentialsPage}): whether it asks for the current password,
     * the targets it lists (the user and their accounts, selected or not), the policy's requirements, and its Save as
     * the page executes it through the model as the user. Fails when the user may not open the page.
     * {@code t.actor("jdoe").selfCredentials().currentPassword("Old.1234").newPassword("New.12345").submit().saves()}.
     */
    public SelfCredentialsPage selfCredentials() {
        return new SelfCredentialsPage(tester, name);
    }

    /** The form the GUI shows the user for the object: what it shows and what it lets them change. */
    public Form form(ObjectRef object) {
        explainAuthorizations();
        Access access = tester.midpoint().actor(name);
        Answer<? extends PrismObjectDefinition<?>> definition = access.editDefinition(typeOf(object), key(object));
        return new Form(name, object, definition.value(), access.schemaDefinition(typeOf(object), key(object)));
    }

    /**
     * The user's GUI profile as midPoint compiled it at login: the system configuration's
     * {@code adminGuiConfiguration} merged with those of the roles, orgs and archetypes that give one (assigned or
     * induced). Its views ({@code views(UserType.COMPLEX_TYPE)}, {@code inMenu()}), menu links, features, details
     * pages. When an assertion on it fails, the failure shows its views and features.
     */
    public GuiProfile guiProfile() {
        explainAuthorizations();
        GuiProfile profile = tester.midpoint().actor(name).guiProfile().value();
        tester.read("GUI profile of " + name, () -> describe(profile));
        return profile;
    }

    private String describe(GuiProfile profile) {
        StringBuilder sb = new StringBuilder("GUI profile of " + name + " (as midPoint compiled it at login):");
        sb.append("\n  views:");
        for (GuiProfile.CollectionView view : profile.views()) {
            sb.append("\n    ").append(view).append(view.inMenu() ? ", in the menu" : ", not in the menu");
            if (view.visibility() != null) {
                sb.append(", ").append(view.visibility().value());
            }
        }
        sb.append("\n  features:");
        for (com.evolveum.midpoint.xml.ns._public.common.common_3.UserInterfaceFeatureType feature
                : profile.features()) {
            sb.append("\n    ").append(feature.getIdentifier()).append(": ")
                    .append(feature.getVisibility() == null ? "-" : feature.getVisibility().value());
        }
        sb.append("\n  additional menu links:");
        for (com.evolveum.midpoint.xml.ns._public.common.common_3.RichHyperlinkType link
                : profile.additionalMenuLinks()) {
            sb.append("\n    ").append(link.getLabel()).append(" -> ").append(link.getTargetUrl());
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return name;
    }

    /** Once per user and test, however many of their checks the test makes. */
    void explainAuthorizations() {
        tester.read("authorizations of " + name, this::authorizations);
    }

    /** The user's authorizations, by the role (or archetype) they come from, as a failure shows them. */
    String authorizations() {
        if (tester.midpoint().find(UserType.class, name) == null) {
            return "No user " + name;
        }
        StringBuilder sb = new StringBuilder("Authorizations of " + name + " (as midPoint compiled them at login):");
        String source = null;
        boolean first = true;
        for (CompiledAuthorization compiled : compiledAuthorizations()) {
            if (first || !java.util.Objects.equals(compiled.source(), source)) {
                source = compiled.source();
                first = false;
                sb.append("\n  ").append(source(source)).append(':');
            }
            sb.append("\n    ").append(describe(compiled.authorization()));
        }
        return sb.toString();
    }

    /**
     * The user's authorizations that name the GUI action, {@code #all} or {@code #guiAll} (4.0: the deprecated one
     * too), whatever their decision and object: Wicket's roles of the session are every action of the user's
     * authorizations (MidPointAuthWebSession.getRoles), and the GUI shows a button for any of them
     * (WebComponentUtil.isAuthorized: hasAnyRole).
     */
    List<AuthorizationType> naming(String action) {
        explainAuthorizations();
        Set<String> roles = new LinkedHashSet<>(guiAll());
        roles.add(action);
        roles.add(AuthorizationConstants.AUTZ_ALL_URL);
        List<AuthorizationType> out = new ArrayList<>();
        for (CompiledAuthorization compiled : compiledAuthorizations()) {
            if (compiled.authorization().getAction().stream().anyMatch(roles::contains)) {
                out.add(compiled.authorization());
            }
        }
        return out;
    }

    /** As {@link #naming}, the authorizations naming any of the actions, with where they come from. */
    List<CompiledAuthorization> namingAny(java.util.Collection<String> actions) {
        explainAuthorizations();
        List<CompiledAuthorization> out = new ArrayList<>();
        for (CompiledAuthorization compiled : compiledAuthorizations()) {
            if (compiled.authorization().getAction().stream().anyMatch(actions::contains)) {
                out.add(compiled);
            }
        }
        return out;
    }

    /** The user's authorizations as midPoint compiled them at login ({@code Access.authorizations()}). */
    List<CompiledAuthorization> compiledAuthorizations() {
        return tester.midpoint().actor(name).authorizations().value();
    }

    /** {@code role:<oid>(End user)} as {@code role End user}. */
    static String source(String source) {
        if (source == null) {
            return "unknown source";
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\w+):[0-9a-fA-F-]+\\((.*)\\)")
                .matcher(source);
        return m.matches() ? m.group(1) + " " + m.group(2) : source;
    }


    /** {@code 'read-it-users': allow #read, #search (request) of UserType with a filter; items givenName...}. */
    static String describe(AuthorizationType authorization) {
        StringBuilder sb = new StringBuilder();
        if (authorization.getName() != null) {
            sb.append('\'').append(authorization.getName()).append("': ");
        }
        sb.append(authorization.getDecision() != null ? authorization.getDecision().value() : "allow").append(' ');
        List<String> actions = new ArrayList<>();
        for (String action : authorization.getAction()) {
            actions.add(action.substring(action.lastIndexOf('/') + 1));
        }
        sb.append(String.join(", ", actions));
        if (authorization.getPhase() != null) {
            sb.append(" (").append(authorization.getPhase().value()).append(')');
        }
        List<String> objects = new ArrayList<>();
        for (OwnedObjectSelectorType selector : authorization.getObject()) {
            objects.add(selector(selector));
        }
        if (!objects.isEmpty()) {
            sb.append(" of ").append(String.join(" or ", objects));
        }
        if (!authorization.getItem().isEmpty()) {
            sb.append("; items ").append(paths(authorization.getItem()));
        }
        if (!authorization.getExceptItem().isEmpty()) {
            sb.append("; except items ").append(paths(authorization.getExceptItem()));
        }
        return sb.toString();
    }

    static String selector(OwnedObjectSelectorType selector) {
        List<String> parts = new ArrayList<>();
        parts.add(selector.getType() != null ? selector.getType().getLocalPart() : "any object");
        if (!selector.getSpecial().isEmpty()) {
            parts.add(selector.getSpecial().toString().toLowerCase(java.util.Locale.ROOT));
        }
        if (selector.getFilter() != null) {
            parts.add("with a filter");
        }
        if (selector.getOrgRef() != null || selector.getOrgRelation() != null) {
            parts.add("in an org");
        }
        if (selector.getOwner() != null) {
            parts.add("by owner");
        }
        return String.join(" ", parts);
    }

    private static String paths(List<ItemPathType> paths) {
        List<String> out = new ArrayList<>();
        for (ItemPathType path : paths) {
            out.add(path.getItemPath().toString());
        }
        return String.join(", ", out);
    }

    private static String typeName(ObjectType object) {
        return object.getClass().getSimpleName();
    }

    /** The midPoint type of the ref ({@code RoleType}). */
    @SuppressWarnings("unchecked")
    static Class<ObjectType> typeOf(ObjectRef object) {
        try {
            return (Class<ObjectType>) Class.forName(
                    "com.evolveum.midpoint.xml.ns._public.common.common_3." + object.type());
        } catch (ClassNotFoundException e) {
            throw new IllegalArgumentException("No midPoint type " + object.type() + " for " + object, e);
        }
    }

    private String key(ObjectRef object) {
        return object.oid() != null ? object.oid() : object.on(tester.line());
    }
}

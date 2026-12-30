# GUI calls of a config test

From section 4 of the skill (`SKILL.md`): what a test can do through `t.actor(u)` instead of classifying a GUI case as manual.

An object
template's item validation (`item/validation/server`: a form's "identifier is taken", "3 to 100 characters") runs
only in the GUI's form, never when a test adds the object through the model: test it with
`t.newObjectForm(type).archetype(a).parent(org).validate(item, value).passes()` / `.fails(message)` (an existing
object's: `t.editForm(type, name)`), as the user who fills it in with `t.actor(user).newObjectForm(type)` (their
`actor` and authorizations, and whether they may open the page), the whole form with `.submit().saves()` /
`.rejects(item)` (`submit()` waits for the GUI's save in the background to end; `.submit().outcome()`: `SAVED`,
`REJECTED` with the page's messages, `INCOMPLETE` still running after 120 s, `UNDETERMINED` no result shown). Several values of a multi-valued item in one save, as its value rows take them:
`.set("extension/tags", listOf("a", "b"))` (exactly these), on `editForm` `.add(item, v)` / `.remove(item, v)`. A
boolean's or an enumeration's drop-down takes the choice: `.set("extension/vip", true)`, `null` clears it. Numbers, dates (`Instant`, to the minute), durations, QNames and lookup values are typed as the field takes them; a reference takes the object itself (`.set("extension/owner", t.user(n))`, picked in its chooser popup); a password fails `set` (change it through `t.actor(u).modify`). `activation/*` is filled in on the Activation panel of the details page. The tester runs the GUI's own page in the JVM, nothing to declare
(https://github.com/wadahiro/midpoint-config-tester/blob/main/docs/guide/gui-and-authorizations.md). The "+" of a members panel: its buttons by `t.org(x).offersNewMember(type,
archetype[, relation])` (configuration), the user's by `t.actor(u).createMemberButton(t.org(x)).isShown()` /
`.isHidden()`, and `.click(type, archetype[, relation])` is the new member's form, `.set(...).submit().saves()`. The
tabs of the page as the user sees them: `t.actor(u).editForm(Orgs.SITE_1).tabs().hasTab("Members").hasNoTab("Governance")`
(a tab by label, label key or identifier; `.names()`, `.tab(x).hiddenBecause()`). A user's own profile page (the side
menu's Profile, `#selfAll`, for a user without `#userDetails`): `t.actor(u).selfProfileForm().set("telephoneNumber", v)
.submit().saves()`, the same form API (`tabs()`, `validate`, read-only fields fail `set`; the Save needs both phases;
4.8+ `adminGuiConfiguration/selfProfilePage` picks its panels). A user's own password change (the side menu's
Credentials, `#selfAll`): `t.actor(u).selfCredentials().currentPassword(old).newPassword(new).submit().saves()`,
`.deselect("LDAP")` / `.select("LDAP")` a target, `.open()` for `asksCurrentPassword()`, `targets()`,
`unmetRequirements()`, a refusal by `rejectsWithMessageContaining(part)` (a policy or authorization refusal changes
nothing; 4.8+ with the targets not listed the policy's message is in `targetResults()`, not `messages()`). The side menu as the user sees it,
built by the GUI (an item listed when any of the user's authorizations names its page's action, whatever the decision;
pair it with `canOpen(url)`, the enforcer's decision): `t.actor(u).sideMenu().hasItem(MenuPage.REQUEST_ACCESS)
.hasNoSection("ADMINISTRATION")`, `.hasItem("/admin/users")` / `("All users")`, `.hasNoItem(MenuPage.ROLES)`,
`.labels()`, `.item(x).url()`. The rows of its Assignments and
Inducements tabs as the user sees them, with the rows' Unassign and the "+" (the security enforcer with the object,
request phase): `t.actor(u).editForm(Roles.TEAM_1).inducements().hasRow(Roles.META_1).row(Roles.META_1).hasUnassign()`,
`.assignButton().isHidden()`; removing a row and saving as the user does it, refused by the model as an
unassignment (`#unassign`, an inducement's with `orderConstraints` order 1):
`t.actor(u).editForm(Roles.TEAM_1).uninduce(Roles.META_1).submit().saves()` / `.rejectsWith(message)` (exact) /
`.rejectsWithMessageContaining("(meta-1)")` (a part: the model's refusals embed OIDs; also
`.failsWithMessageContaining(text)` on `validate`),
`.unassign(Orgs.SITE_1)` on the Assignments tab. Several rows in one Save are chained (`.unassign(a).unassign(b)
.unassign(c).submit()`, or `form = form.unassign(r)` in a loop): a form is immutable, each `set` / `add` / `remove` /
`unassign` / `uninduce` returns a new one, and `submit()` of a form whose derived form was dropped fails
(`IllegalStateException`: `... changes derived from it were dropped: unassign(Role a), ...`) rather than saving
without them. Which roles the request-access page shows a requester (computed
as the line's GUI computes it: 4.0 / 4.4 `roleManagement`, 4.8+ the GUI profile's `accessRequest`; each entry
ANDed with what they may assign to the target, searched as them):
`t.actor(u).requestAccess().offersRole(Roles.VPN).showsNoRole(Roles.ADMIN_TOOLS)`, `.requestAccess(Users.JACK)
.offersTarget(Users.JACK).withRelation(ORG_MANAGER).offersRole(...)`, `.withType(ServiceType::class.java)` for an
org folder's services (4.0 / 4.4: a folder lists roles and services together, `withType` only narrows), `.explain(role)` for why; then its Submit with the page's options: `t.actor(u).request().assign(role)`, several roles in one Submit
`.request().comment("why").assign(roleA, roleB)` (one case per role needing approval; `roleManagement/defaultExecuteAfterAllApprovals`
false applies each role as it is approved, true (default) all together at the end), a cart `.request().submit(c -> c.assign(a).assign(b, x -> x.validTo(end)))`,
several targets `.request(u1, u2).assign(role)` (the GUI's task owned by the requester, waited for; 4.0 adds it through the
model, so a requester needs `#add` of `TaskType` as midPoint's End user role grants it, 4.4 starts it unchecked, 4.8+
privileged, so only a deny of the requester's refuses it; a target refused fails the task on it). A members panel's Assign and Unassign as the user does them (the GUI's task
or change, its authorization checks): `t.actor(u).orgTreeMembersPanel(t.org(x)).assign(ORG_MANAGER, t.user(j))`,
`.unassign(ORG_MANAGER, t.user(j))` (a row), `.unassignSelected(...)`, `.unassignAll(...)`; the same on
`membersPanel(x)` and `governancePanel(x)` of the details page; `.assignButton().isShown()` / `.isHidden()`; a refusal
with `t.expectFailure { ... }`.

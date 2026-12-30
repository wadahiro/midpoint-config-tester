package com.github.wadahiro.midpoint.tester.internal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.namespace.QName;

import com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType;

/**
 * The GUI's object forms, run by midPoint's own GUI ({@code configtester.NewObjectForm}, {@code EditObjectForm}): the
 * line module's {@code GuiFormsImpl} opens the object's details page in WicketTester, types into its fields and
 * saves, so the validations, the items shown and the saving are the GUI's. It needs midPoint's GUI module on the test
 * class path (a test dependency of the deployment), and Wicket's tester on 4.8 and later; without them a form fails
 * with what to add. Core has no GUI or Wicket type: the implementation is loaded by name.
 */
public interface GuiForms {

    /**
     * The page: a new object (oid null; its archetype and the role, org or service it is a member of) or an existing
     * one, the user, the items typed.
     */
    final class Spec {
        public final Class<? extends ObjectType> type;
        /** The object edited, or null for a new one. */
        public final String oid;
        public final String archetypeOid;
        /** The role, org or service a new object is a member of, or null. */
        public final String memberOid;
        public final Class<? extends ObjectType> memberType;
        /**
         * The relation of the membership, set on its targetRef; null: none set, as "create child" of the organization
         * tree makes it (an org's parentOrgRef then always).
         */
        public final QName relation;
        /** The user filling it in, or null: the administrator. */
        public final String user;
        /** The items typed into, by their paths of local names, in this order. */
        public final Map<String, Object> items;
        /** The rows of the Assignments and Inducements tabs whose Unassign is pressed before Save, in this order. */
        public final List<Removal> removals;
        /**
         * Whether the page is the user's own profile page (the side menu's Profile, which loads the logged-in user
         * and takes no OID) rather than the details page of {@link #oid} (then the user's OID).
         */
        public final boolean selfProfile;

        public Spec(Class<? extends ObjectType> type, String oid, String archetypeOid, String memberOid,
                Class<? extends ObjectType> memberType, QName relation, String user, Map<String, Object> items) {
            this(type, oid, archetypeOid, memberOid, memberType, relation, user, items, List.of());
        }

        public Spec(Class<? extends ObjectType> type, String oid, String archetypeOid, String memberOid,
                Class<? extends ObjectType> memberType, QName relation, String user, Map<String, Object> items,
                List<Removal> removals) {
            this(type, oid, archetypeOid, memberOid, memberType, relation, user, items, removals, false);
        }

        public Spec(Class<? extends ObjectType> type, String oid, String archetypeOid, String memberOid,
                Class<? extends ObjectType> memberType, QName relation, String user, Map<String, Object> items,
                List<Removal> removals, boolean selfProfile) {
            this.type = type;
            this.oid = oid;
            this.archetypeOid = archetypeOid;
            this.memberOid = memberOid;
            this.memberType = memberType;
            this.relation = relation;
            this.user = user;
            this.items = Collections.unmodifiableMap(new LinkedHashMap<>(items));
            this.removals = Collections.unmodifiableList(new ArrayList<>(removals));
            this.selfProfile = selfProfile;
        }
    }

    /**
     * A row of the Assignments tab (or the Inducements tab) whose Unassign the user presses: the row of the target with
     * the relation (null: default, which the GUI shows alike for a relation stored as default or as none).
     */
    final class Removal {
        public final boolean inducement;
        public final String targetOid;
        /** The target as a failure names it ({@code Role ar-meta-1}). */
        public final String target;
        public final QName relation;

        public Removal(boolean inducement, String targetOid, String target, QName relation) {
            this.inducement = inducement;
            this.targetOid = targetOid;
            this.target = target;
            this.relation = relation;
        }
    }

    /** A row of the Assignments or Inducements tab as the GUI renders it for the user. */
    final class RowInfo {
        /** The target's OID, or null: a row without a target (a construction, a policy rule...). */
        public final String targetOid;
        /** The target's type as the reference has it, or null. */
        public final QName targetType;
        /** The relation as stored (null: none). */
        public final QName relation;
        /** The assignment as the row holds it (as the user read the object). */
        public final Object assignment;
        /** Whether the row shows an Unassign button, and whether it is enabled. */
        public final boolean unassignShown;
        public final boolean unassignEnabled;

        public RowInfo(String targetOid, QName targetType, QName relation, Object assignment, boolean unassignShown,
                boolean unassignEnabled) {
            this.targetOid = targetOid;
            this.targetType = targetType;
            this.relation = relation;
            this.assignment = assignment;
            this.unassignShown = unassignShown;
            this.unassignEnabled = unassignEnabled;
        }
    }

    /** The Assignments or Inducements tab as the GUI renders it for the user. */
    final class Rows {
        /** Whether the page shows the tab; when not, {@link #tabs} says why and the rest is empty. */
        public final boolean tabShown;
        public final List<TabInfo> tabs;
        public final List<RowInfo> rows;
        /** Whether the tab shows its "+" (new assignment), and whether it is enabled. */
        public final boolean assignShown;
        public final boolean assignEnabled;

        public Rows(boolean tabShown, List<TabInfo> tabs, List<RowInfo> rows, boolean assignShown,
                boolean assignEnabled) {
            this.tabShown = tabShown;
            this.tabs = Collections.unmodifiableList(new ArrayList<>(tabs));
            this.rows = Collections.unmodifiableList(new ArrayList<>(rows));
            this.assignShown = assignShown;
            this.assignEnabled = assignEnabled;
        }
    }

    /**
     * The values of a multi-valued item, as the GUI's value rows change them (an item of {@link Spec#items} whose
     * value is this): exactly these values ({@link #exactly}, null: not given), or the values removed, then those
     * added, the others kept.
     */
    final class ValueRows {
        /** The item's values after the change, or null: only {@link #removed} and {@link #added}. */
        public final List<Object> exactly;
        public final List<Object> added;
        public final List<Object> removed;

        private ValueRows(List<Object> exactly, List<Object> added, List<Object> removed) {
            this.exactly = exactly == null ? null : Collections.unmodifiableList(new ArrayList<>(exactly));
            this.added = Collections.unmodifiableList(new ArrayList<>(added));
            this.removed = Collections.unmodifiableList(new ArrayList<>(removed));
        }

        public static ValueRows exactly(java.util.Collection<?> values) {
            return new ValueRows(new ArrayList<>(values), List.of(), List.of());
        }

        /**
         * This change and a value added: an item typed into before (a single value) is its first value, a list of
         * exact values gets it, else it is added to the rows (and no longer removed).
         */
        public static ValueRows add(Object before, Object value) {
            ValueRows rows = of(before);
            if (rows.exactly != null) {
                List<Object> exactly = new ArrayList<>(rows.exactly);
                exactly.add(value);
                return new ValueRows(exactly, List.of(), List.of());
            }
            List<Object> added = new ArrayList<>(rows.added);
            added.add(value);
            List<Object> removed = new ArrayList<>(rows.removed);
            removed.remove(value);
            return new ValueRows(null, added, removed);
        }

        /** This change and a value removed (see {@link #add}). */
        public static ValueRows remove(Object before, Object value) {
            ValueRows rows = of(before);
            if (rows.exactly != null) {
                List<Object> exactly = new ArrayList<>(rows.exactly);
                exactly.remove(value);
                return new ValueRows(exactly, List.of(), List.of());
            }
            List<Object> removed = new ArrayList<>(rows.removed);
            removed.add(value);
            List<Object> added = new ArrayList<>(rows.added);
            added.remove(value);
            return new ValueRows(null, added, removed);
        }

        private static ValueRows of(Object before) {
            if (before == null) {
                return new ValueRows(null, List.of(), List.of());
            }
            if (before instanceof ValueRows) {
                return (ValueRows) before;
            }
            return exactly(before instanceof java.util.Collection ? (java.util.Collection<?>) before
                    : List.of(before));
        }

        @Override
        public String toString() {
            if (exactly != null) {
                return String.valueOf(exactly);
            }
            return (removed.isEmpty() ? "" : "-" + removed) + (added.isEmpty() ? "" : (removed.isEmpty() ? "" : " ")
                    + "+" + added);
        }
    }

    /** What the field shows after a value is typed into it. */
    final class Field {
        /** Whether the item has a validation in the page (an object template's item/validation/server). */
        public final boolean validated;
        /** The messages the field shows (none: the value passes). */
        public final List<String> messages;
        /** Why the field is not there to type into (hidden, read-only, no such item), or null. */
        public final String absent;

        public Field(boolean validated, List<String> messages, String absent) {
            this.validated = validated;
            this.messages = Collections.unmodifiableList(new ArrayList<>(messages));
            this.absent = absent;
        }
    }

    /** What saving the page did. */
    final class Saved {
        /** The page saved the object (the changes executed without an error). */
        public final boolean saved;
        /**
         * The save ended: false when its execution in the background still ran as long as the tester waits for it
         * (the page reports nothing yet; the execution may still change the object).
         */
        public final boolean completed;
        /** The page refused or failed the save: a field's message, an error message, the GUI's error page. */
        public final boolean refused;
        /** The messages on the fields, by item path, in the page's order. */
        public final Map<String, List<String>> fields;
        /** The other messages of the page: the form's (the validation on saving) and the operation's result. */
        public final List<String> page;

        public Saved(boolean saved, boolean completed, boolean refused, Map<String, List<String>> fields,
                List<String> page) {
            this.saved = saved;
            this.completed = completed;
            this.refused = refused;
            this.fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
            this.page = Collections.unmodifiableList(new ArrayList<>(page));
        }
    }

    /**
     * A tab of the page as the GUI has it (4.4 and later: an item of the details navigation; 4.0 and 4.4's old design:
     * a tab of the tabbed panel), shown to the user or not.
     */
    final class TabInfo {
        /** The label as the GUI renders it, in the session's locale (a hidden tab's translated the same way). */
        public final String label;
        /** The label's localization key, or null: a literal label. */
        public final String key;
        /** The line's identifier: 4.4 and later the panel's identifier, 4.0 the local name of the tab's URI; or null. */
        public final String identifier;
        public final boolean shown;
        /** Why the GUI does not show it, or null: shown. */
        public final String hiddenBecause;
        /** Its sub-tabs (4.4 and later: the panel's sub-panels), in the GUI's order. */
        public final List<TabInfo> subtabs;

        public TabInfo(String label, String key, String identifier, boolean shown, String hiddenBecause,
                List<TabInfo> subtabs) {
            this.label = label;
            this.key = key;
            this.identifier = identifier;
            this.shown = shown;
            this.hiddenBecause = shown ? null : hiddenBecause;
            this.subtabs = Collections.unmodifiableList(new ArrayList<>(subtabs));
        }
    }

    /**
     * An entry of the side menu as the GUI built it for the user: a section (SELF SERVICE, ADMINISTRATION...), a main
     * item of a section (Users, Request access; 4.4 and later a heading without a page when it has sub-items) or a
     * sub-item (All users, a collection view, Organization tree). 4.4 and later build the menu of what the user may
     * see (an entry hidden from them is not in it); 4.0 builds every entry and hides at rendering, so its hidden
     * entries are here with why.
     */
    final class MenuInfo {
        /** The label's localization key, or null: a literal label (a collection view's, an additional link's). */
        public final String key;
        /** The label as the GUI renders it, in the session's locale. */
        public final String label;
        /** The page it opens (its class name), or null: a section, or a heading of sub-items. */
        public final String pageClass;
        /** The page's URL (its first mount URL; an additional link's target URL), or null. */
        public final String url;
        /** The actions of the page's descriptor, which the menu asks for with {@code #guiAll} and {@code #all}. */
        public final List<String> actions;
        /** The page parameters ({@code collectionName=people}), or null. */
        public final String params;
        public final boolean shown;
        /** Why the GUI hides it (4.0), or null. */
        public final String hiddenBecause;
        /** Its entries (a section's main items, a main item's sub-items), in the GUI's order. */
        public final List<MenuInfo> items;

        public MenuInfo(String key, String label, String pageClass, String url, List<String> actions, String params,
                boolean shown, String hiddenBecause, List<MenuInfo> items) {
            this.key = key;
            this.label = label;
            this.pageClass = pageClass;
            this.url = url;
            this.actions = Collections.unmodifiableList(new ArrayList<>(actions));
            this.params = params;
            this.shown = shown;
            this.hiddenBecause = shown ? null : hiddenBecause;
            this.items = Collections.unmodifiableList(new ArrayList<>(items));
        }
    }

    /**
     * The user's own credentials page as the user fills it in: the current password (null: not typed), the new
     * password and its repetition (null: not typed), the targets whose selection the user changes (a row by its name
     * or resource, true: selected), in this order.
     */
    final class CredentialsSpec {
        public final String user;
        public final String currentPassword;
        public final String newPassword;
        public final String repeatedPassword;
        public final Map<String, Boolean> selections;
        /** The mailed link that opens the page, or null: the logged-in user's own credentials page. */
        public final OpenedLink link;

        public CredentialsSpec(String user, String currentPassword, String newPassword, String repeatedPassword,
                Map<String, Boolean> selections) {
            this(user, currentPassword, newPassword, repeatedPassword, selections, null);
        }

        public CredentialsSpec(String user, String currentPassword, String newPassword, String repeatedPassword,
                Map<String, Boolean> selections, OpenedLink link) {
            this.link = link;
            this.user = user;
            this.currentPassword = currentPassword;
            this.newPassword = newPassword;
            this.repeatedPassword = repeatedPassword;
            this.selections = Collections.unmodifiableMap(new LinkedHashMap<>(selections));
        }
    }

    /** A row of the credentials page's table of targets: the user themself or one of their accounts. */
    final class CredentialsTarget {
        /** The OID of the user or the account (shadow). */
        public final String oid;
        /** The name column: the user's name, the account's name. */
        public final String name;
        /** The resource column: the resource's name, or the page's name of midPoint for the user. */
        public final String resource;
        /** Whether the row is the user themself (midPoint), not an account. */
        public final boolean user;
        /** Whether the row is selected (4.0: its icon is the selected one; 4.4+: its check box is ticked). */
        public final boolean selected;
        /** Whether the user may change the selection (4.0: the icon is enabled; 4.4+: the check box is). */
        public final boolean selectable;
        /** 4.0: the password changes through the user's password mapping (the icon of a propagated account). */
        public final boolean byMapping;
        /** Why the row cannot be changed, as the page says it (its title), or null. */
        public final String note;
        /**
         * The row's result after a Change password / Save (status and message), or null: none. Held by the page
         * whether or not the browser shows it ({@link Credentials#rowResultsShown}).
         */
        public final String result;
        /**
         * The requirements of the row's own password policy as its validation column lists them (4.4+; the account's
         * resource's policy, the user's for their own row), empty: none listed.
         */
        public final List<PasswordRequirement> requirements;

        public CredentialsTarget(String oid, String name, String resource, boolean user, boolean selected,
                boolean selectable, boolean byMapping, String note, String result,
                List<PasswordRequirement> requirements) {
            this.oid = oid;
            this.name = name;
            this.resource = resource;
            this.user = user;
            this.selected = selected;
            this.selectable = selectable;
            this.byMapping = byMapping;
            this.note = note;
            this.result = result;
            this.requirements = Collections.unmodifiableList(new ArrayList<>(requirements));
        }
    }

    /** A requirement of the password policy as the page lists it for the new password typed. */
    final class PasswordRequirement {
        public final String text;
        public final boolean satisfied;

        public PasswordRequirement(String text, boolean satisfied) {
            this.text = text;
            this.satisfied = satisfied;
        }
    }

    /** The credentials page as the GUI rendered it for the user, after the inputs and, when saved, the save. */
    final class Credentials {
        /** Whether the page shows (and so requires) the current password field. */
        public final boolean asksCurrentPassword;
        /**
         * Whether the table of targets is shown (4.8+: "Change password on individual systems" ticked; 4.0, 4.4:
         * unless the policy's propagation is {@code mapping} or the page loads no accounts).
         */
        public final boolean targetsShown;
        /** Whether the page offers the "Change password on individual systems" check box (4.8+ only). */
        public final boolean individualSystemsOffered;
        public final List<CredentialsTarget> targets;
        public final List<PasswordRequirement> requirements;
        /** Whether Save / Change password was pressed. */
        public final boolean submitted;
        /** Whether the page saved the password (the model's changes executed without an error). */
        public final boolean saved;
        /**
         * Whether the browser shows the rows' results after the save: the table was listed before it, or the page
         * rendered it again (4.8+: a save without an error re-renders the panel; after an error only the result column
         * of a table already shown is updated).
         */
        public final boolean rowResultsShown;
        /**
         * What the page shows the user: feedback, toasts (each as "title: body", and the body's lines alone), the rows'
         * results when {@link #rowResultsShown}; in this order.
         */
        public final List<String> messages;

        public Credentials(boolean asksCurrentPassword, boolean targetsShown, boolean individualSystemsOffered,
                List<CredentialsTarget> targets, List<PasswordRequirement> requirements, boolean submitted,
                boolean saved, boolean rowResultsShown, List<String> messages) {
            this.asksCurrentPassword = asksCurrentPassword;
            this.targetsShown = targetsShown;
            this.individualSystemsOffered = individualSystemsOffered;
            this.targets = Collections.unmodifiableList(new ArrayList<>(targets));
            this.requirements = Collections.unmodifiableList(new ArrayList<>(requirements));
            this.submitted = submitted;
            this.saved = saved;
            this.rowResultsShown = rowResultsShown;
            this.messages = Collections.unmodifiableList(new ArrayList<>(messages));
        }
    }

    /**
     * The user's own credentials page ({@code /self/credentials}) opened as them, the selections changed and the
     * passwords typed in, then (save) its Save / Change password pressed.
     */
    Credentials credentials(CredentialsSpec spec, boolean save);

    /** The login form of the sequence posted. */
    SignedIn signIn(String user, String password, String urlSuffix);

    /** The post authentication page after that login, the items typed, saved. */
    Registered postAuthentication(String user, String password, String urlSuffix, Map<String, Object> items);

    final class SignedIn {
        public final boolean accepted;
        public final String redirect;
        public final String failure;
        /** The class of the refusal's exception (simple name), or null. */
        public final String failureType;

        public SignedIn(boolean accepted, String redirect, String failure, String failureType) {
            this.failureType = failureType;
            this.accepted = accepted;
            this.redirect = redirect;
            this.failure = failure;
        }
    }

    final class Registered {
        public final boolean saved;
        public final List<String> messages;

        public Registered(boolean saved, List<String> messages) {
            this.saved = saved;
            this.messages = messages;
        }
    }

    /** The page opened, the items typed into, then the value into the item. */
    Field type(Spec spec, String item, Object value);

    /**
     * The side menu as the GUI builds it for the user (null: the administrator), read from a page rendered as them:
     * its sections with their main items and sub-items, in the GUI's order.
     */
    List<MenuInfo> menu(String user);

    /**
     * An object list the GUI shows a user for an object collection view (an entry of the side menu with the view's
     * {@code collectionName}), read from the rendered page as the user: a column as the GUI exports it (what its CSV
     * export writes), a row as the GUI lists it. All rows (the page size raised), in the GUI's order.
     */
    final class ViewTable {
        public final String view;
        public final List<ViewColumn> columns;
        public final List<ViewRow> rows;
        /** Whether the GUI shows the user the CSV export button (the user holds the CSV export authorization). */
        public final boolean exportable;
        /** The number of rows of the whole list (all pages), as the GUI's table counts them. */
        public final int total;

        public ViewTable(String view, List<ViewColumn> columns, List<ViewRow> rows, boolean exportable, int total) {
            this.view = view;
            this.exportable = exportable;
            this.total = total;
            this.columns = Collections.unmodifiableList(new ArrayList<>(columns));
            this.rows = Collections.unmodifiableList(new ArrayList<>(rows));
        }
    }

    /** A column of the list: its header as the GUI shows it, and whether the GUI exports it (a value, not an icon or a button). */
    final class ViewColumn {
        public final String header;
        public final boolean exportable;

        public ViewColumn(String header, boolean exportable) {
            this.header = header;
            this.exportable = exportable;
        }
    }

    /** A row: the object's OID and name, and the exported value of each column (null: the column is not exportable). */
    final class ViewRow {
        public final String oid;
        public final String name;
        public final List<String> cells;
        /** What the GUI draws in each cell, in the columns' order (also of a column that has no export value). */
        public final List<String> drawn;

        public ViewRow(String oid, String name, List<String> cells) {
            this(oid, name, cells, cells);
        }

        public ViewRow(String oid, String name, List<String> cells, List<String> drawn) {
            this.oid = oid;
            this.name = name;
            this.cells = Collections.unmodifiableList(new ArrayList<>(cells));
            this.drawn = Collections.unmodifiableList(new ArrayList<>(drawn));
        }
    }

    /**
     * The list of the object collection view as the GUI shows it to the user (null: the administrator): the page the
     * user's side menu opens for the view, its URL decided as the security filter decides it, one page of its table read
     * (page counted from 0, the table's page size set to {@code pageSize}). Fails
     * when the user's menu has no such view, or a column's expression failed.
     */
    ViewTable collectionView(String user, String viewId, int page, int pageSize);

    /**
     * A widget of the home page ("/self/dashboard") as the GUI renders it to the user: its configuration's
     * identifier, panel type and label, whether it is shown, the texts it shows, for a statistic ("linkWidget") its
     * figure, and for a widget with a table the rows shown (the preview's own size).
     */
    final class HomeWidget {
        public final String identifier;
        public final String panelType;
        public final String label;
        public final boolean visible;
        public final List<String> texts;
        public final String value;
        public final ViewTable table;
        public final List<WidgetChart> charts;
        public final List<WidgetLink> links;

        public HomeWidget(String identifier, String panelType, String label, boolean visible, List<String> texts,
                String value, ViewTable table, List<WidgetChart> charts, List<WidgetLink> links) {
            this.links = Collections.unmodifiableList(new ArrayList<>(links));
            this.identifier = identifier;
            this.panelType = panelType;
            this.label = label;
            this.visible = visible;
            this.texts = Collections.unmodifiableList(new ArrayList<>(texts));
            this.value = value;
            this.table = table;
            this.charts = Collections.unmodifiableList(new ArrayList<>(charts));
        }
    }

    /**
     * A link or button a widget shows (its "View all" at the bottom, a link widget's own link): an action of the widget's
     * configuration the GUI drew, with where it leads.
     */
    final class WidgetLink {
        public final String identifier;
        public final String label;
        public final String targetUrl;
        public final String pageClass;
        public final String panelIdentifier;
        public final String collectionIdentifier;

        public WidgetLink(String identifier, String label, String targetUrl, String pageClass, String panelIdentifier,
                String collectionIdentifier) {
            this.identifier = identifier;
            this.label = label;
            this.targetUrl = targetUrl;
            this.pageClass = pageClass;
            this.panelIdentifier = panelIdentifier;
            this.collectionIdentifier = collectionIdentifier;
        }
    }

    /**
     * A chart a widget draws (a Chart.js panel: the canvas the browser draws is no text, so its configuration is read):
     * its type, the labels of its segments or points, its datasets, and the title and value the panel shows beside it.
     */
    final class WidgetChart {
        public final String type;
        public final String title;
        public final String value;
        public final List<String> labels;
        public final List<ChartSeries> datasets;

        public WidgetChart(String type, String title, String value, List<String> labels, List<ChartSeries> datasets) {
            this.type = type;
            this.title = title;
            this.value = value;
            this.labels = Collections.unmodifiableList(new ArrayList<>(labels));
            this.datasets = Collections.unmodifiableList(new ArrayList<>(datasets));
        }
    }

    /**
     * A dataset of a chart: its label (null: none) and its values as texts, one for each label of the chart, in the same
     * order (a number as its plain decimal: 2, 2L and 2.0 are "2").
     */
    final class ChartSeries {
        public final String label;
        public final List<String> values;

        public ChartSeries(String label, List<String> values) {
            this.label = label;
            this.values = Collections.unmodifiableList(new ArrayList<>(values));
        }
    }

    /** The widgets of the home page the GUI renders to the user (null: the administrator), in the page's order. 4.8 and later. */
    List<HomeWidget> homePage(String user);

    /** A campaign the GUI lists as a tile: the campaign, and the texts the tile shows (title, state, stage, deadline...). */
    final class CampaignTile {
        public final String oid;
        public final String name;
        public final String state;
        /** What the tile's labels show, by the label's role (status, stage, iteration, deadline, description). */
        public final Map<String, String> texts;

        public CampaignTile(String oid, String name, String state, Map<String, String> texts) {
            this.oid = oid;
            this.name = name;
            this.state = state;
            this.texts = Collections.unmodifiableMap(new LinkedHashMap<>(texts));
        }
    }

    /**
     * The campaigns the GUI's "My active campaigns" lists for the user (4.10 and later), read from the page rendered as
     * them: its URL decided as the security filter decides it, a tile for each campaign.
     */
    List<CampaignTile> certificationCampaigns(String user);

    /**
     * The campaigns of the same page in its table view (4.10 and later): the page remembers whether it shows tiles or a
     * table in the session, and the deployment may start it with a table, so the tile view is set first by
     * {@link #certificationCampaigns} and the table view here, as the page's toggle sets them. Read as
     * {@link #collectionView} reads a list.
     */
    ViewTable certificationCampaignsTable(String user, int page, int pageSize);

    /**
     * The certification items the GUI's "My certification items" lists for the user (4.10 and later), of the campaign
     * (by OID; null: of every active campaign), read from the table of the rendered page as {@link #collectionView}
     * reads a list. The page's search bar filters on the response of the items, NO_RESPONSE (the items nobody decided)
     * to begin with: {@code response} null leaves it so, the name of an {@code AccessCertificationResponseType} sets it
     * as choosing it in the search bar does, {@link #ANY_RESPONSE} clears it.
     */
    ViewTable certificationItems(String user, String campaignOid, String response, int page, int pageSize);

    /** The value of {@code response} of {@link #certificationItems} for no filter on the response: every item. */
    String ANY_RESPONSE = "*";

    /** The page opened, the items typed into, then Save. */
    Saved save(Spec spec);

    /** The page opened: its tabs, shown or hidden, in the GUI's order. */
    List<TabInfo> tabs(Spec spec);

    /** The page opened, its Assignments tab (or Inducements tab) opened on its "All" sub-panel: its rows. */
    Rows rows(Spec spec, boolean inducements);

    /** The language of the GUI the call being made renders (null: the JVM's locale); set by {@link #inLocale}. */
    ThreadLocal<java.util.Locale> LOCALE = new ThreadLocal<>();

    /** The locale the GUI is rendered in for the call being made: the one {@link #inLocale} gave, else the JVM's. */
    static java.util.Locale locale() {
        java.util.Locale locale = LOCALE.get();
        return locale == null ? java.util.Locale.getDefault() : locale;
    }

    /**
     * These forms with the GUI rendered in the locale (null: the JVM's): every call sets the session's language, so the
     * labels, the headers and the messages are those midPoint's translations give for it.
     */
    default GuiForms inLocale(java.util.Locale locale) {
        if (locale == null) {
            return this;
        }
        GuiForms forms = this;
        return (GuiForms) java.lang.reflect.Proxy.newProxyInstance(GuiForms.class.getClassLoader(),
                new Class<?>[] { GuiForms.class }, (proxy, method, args) -> {
                    java.util.Locale before = LOCALE.get();
                    LOCALE.set(locale);
                    try {
                        return method.invoke(forms, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    } finally {
                        if (before == null) {
                            LOCALE.remove();
                        } else {
                            LOCALE.set(before);
                        }
                    }
                });
    }

    /** The forms of the deployment's midPoint (one per runtime). */
    static GuiForms of(com.github.wadahiro.midpoint.tester.MidPoint api) {
        return ((MidPointImpl) api).guiForms();
    }

    /** The line's implementation: GuiFormsImpl of the line module, with the GUI module on the class path. */
    static GuiForms load(MidPointImpl mp) {
        for (String required : new String[] {"com.evolveum.midpoint.web.security.MidPointApplication",
                "org.apache.wicket.util.tester.WicketTester"}) {
            try {
                Class.forName(required, false, GuiForms.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("The GUI's forms run midPoint's GUI, which is not on the test class path"
                        + " (no " + required + "): the tester brings com.evolveum.midpoint.gui:admin-gui and on 4.8"
                        + " and later org.apache.wicket:wicket-tester; remove their exclusion from the tester's"
                        + " dependency (docs/guide/environment.md, Classes of the GUI)");
            }
        }
        try {
            return (GuiForms) Class.forName(GuiForms.class.getPackageName() + ".GuiFormsImpl")
                    .getDeclaredConstructor(MidPointImpl.class).newInstance(mp);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("No GUI forms in this line: " + e, e);
        }
    }
}

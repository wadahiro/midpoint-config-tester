package com.github.wadahiro.midpoint.tester.internal;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.xml.namespace.QName;

import org.apache.wicket.Component;
import org.apache.wicket.MarkupContainer;
import org.apache.wicket.Page;
import org.apache.wicket.ajax.AbstractAjaxTimerBehavior;
import org.apache.wicket.ajax.AjaxEventBehavior;
import org.apache.wicket.feedback.FeedbackMessage;
import org.apache.wicket.markup.html.form.AbstractSingleSelectChoice;
import org.apache.wicket.markup.html.form.Form;
import org.apache.wicket.markup.html.form.FormComponent;
import org.apache.wicket.markup.html.form.IFormSubmittingComponent;
import org.apache.wicket.request.mapper.parameter.PageParameters;
import org.apache.wicket.util.tester.WicketTester;
import org.apache.wicket.util.tester.WicketTesterHelper;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.GenericXmlApplicationContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.FilterInvocation;

import com.evolveum.midpoint.gui.api.component.result.OpResult;
import com.evolveum.midpoint.prism.ItemDefinition;
import com.evolveum.midpoint.prism.PrismObject;
import com.evolveum.midpoint.prism.PrismObjectDefinition;
import com.evolveum.midpoint.prism.PrismReferenceDefinition;
import com.evolveum.midpoint.prism.path.ItemPath;
import com.evolveum.midpoint.schema.constants.ObjectTypes;
import com.evolveum.midpoint.schema.result.OperationResultStatus;
import com.evolveum.midpoint.util.DisplayableValue;
import com.evolveum.midpoint.web.application.AsyncWebProcess;
import com.evolveum.midpoint.web.application.AsyncWebProcessModel;
import com.evolveum.midpoint.web.security.MidPointApplication;
import com.evolveum.midpoint.web.util.OnePageParameterEncoder;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ArchetypeType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.AssignmentHolderType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.AssignmentType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectReferenceType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.OrgType;
import com.evolveum.prism.xml.ns._public.types_3.ProtectedStringType;

/**
 * The GUI's object forms run by midPoint's GUI ({@link GuiForms}). The GUI's beans are a child of the tester's Spring
 * context ({@code tester/ctx-gui.xml} of the line: its component scans and the beans its web application declares,
 * not its initial import, web server or security filters), started on the first form of the JVM; its Wicket
 * application is initialized once, by the first WicketTester. Each form is a WicketTester of its own (a new session,
 * in the JVM's locale) as the form's user, logged in as the tester logs a user in:
 * <ul>
 *   <li>the page's URL is decided first by the GUI's authorization evaluator, as midPoint's security filter decides
 *       it (WicketTester renders any page for anyone);</li>
 *   <li>the page is the details page the GUI dispatches the type to, made as the GUI makes it for a new object (the
 *       archetype's and the membership's assignments, an org's parentOrgRef) or opened by the object's OID;</li>
 *   <li>a value is typed into the item's field and the field's change event fires, as leaving the field does (the
 *       field's validator); a drop-down's choice is picked by its id, any other value typed as the field's converter
 *       shows it ({@link FieldValues}: a number, a date, a duration), a date of 4.0's and 4.4's DateInput into its
 *       date, hours and minutes; a value the field takes without a message is then in its model, or the form fails; a
 *       reference and a protected string are not typed (the form fails, naming what to use); an item the page does
 *       not show until "show empty fields" is pressed gets it pressed; the values of a multi-valued item into its
 *       value rows, which its add and remove buttons make;</li>
 *   <li>a Save that opens the GUI's error page did not save (the page's exception is a message);</li>
 *   <li>Save is the form's default (save) button; a save executed in the background (progress reporting) is waited
 *       for until its execution ends (at most {@code SAVE_TIMEOUT_SECONDS}: a save still running then is reported
 *       as not completed, not as not saved), then its progress timer fires, as the browser's poll;</li>
 *   <li>the tabs are read from the rendered page ({@link GuiLine#tabs}): each as the GUI decided its visibility.</li>
 * </ul>
 */
final class GuiFormsImpl implements GuiForms {

    private static final GuiLine LINE = new GuiLineImpl();
    private static final long SAVE_TIMEOUT_SECONDS = 120;

    private static GenericXmlApplicationContext gui;
    private static MidPointApplication application;
    private static WicketTester initializer;

    private final MidPointImpl mp;

    GuiFormsImpl(MidPointImpl mp) {
        this.mp = mp;
    }

    @Override
    public Field type(Spec spec, String item, Object value) {
        return run(spec, "type " + item, tester -> {
            for (Map.Entry<String, Object> other : spec.items.entrySet()) {
                if (!other.getKey().equals(item)) {
                    typeInto(tester, spec.type, other.getKey(), other.getValue(), true);
                }
            }
            return typeInto(tester, spec.type, item, value, false);
        });
    }

    @Override
    public Saved save(Spec spec) {
        return run(spec, "save", tester -> {
            // the page's own default button: a panel's search form made the default later (4.4 and later: the
            // Assignments tab's) is not the Save
            IFormSubmittingComponent opened = form(tester.getLastRenderedPage()).getDefaultButton();
            for (Map.Entry<String, Object> item : spec.items.entrySet()) {
                typeInto(tester, spec.type, item.getKey(), item.getValue(), true);
            }
            for (GuiForms.Removal removal : spec.removals) {
                unassign(tester, removal);
            }
            Page page = tester.getLastRenderedPage();
            Form<?> form = form(page);
            Component save = saveButton(form, opened, spec.removals.isEmpty());
            tester.getSession().getFeedbackMessages().clear();
            tester.executeAjaxEvent(save, "click");
            boolean completed = awaitSaving(tester, page);
            Map<String, List<String>> fields = new LinkedHashMap<>();
            List<String> other = new ArrayList<>();
            boolean errors = false;
            boolean success = false;
            for (FeedbackMessage message : tester.getFeedbackMessages(m -> true)) {
                if (message.getLevel() >= FeedbackMessage.ERROR) {
                    errors = true;
                }
                if (message.getMessage() instanceof OpResult
                        && succeeded(((OpResult) message.getMessage()).getStatus())) {
                    success = true;
                }
                String path = itemOf(message.getReporter());
                String text = text(message.getMessage());
                if (path != null) {
                    fields.computeIfAbsent(path, p -> new ArrayList<>()).add(text);
                } else {
                    other.add(text);
                }
            }
            String failed = errorPage(tester.getLastRenderedPage());
            if (failed != null) {
                // the GUI failed saving (its error page): not a page left after saving
                other.add("Saving opened the GUI's error page " + failed);
                return new Saved(false, true, true, fields, other);
            }
            boolean left = tester.getLastRenderedPage().getClass() != page.getClass();
            return new Saved(completed && !errors && (success || left), completed, errors || !fields.isEmpty(),
                    fields, other);
        });
    }

    @Override
    public List<TabInfo> tabs(Spec spec) {
        // the page as opened: the items typed into change no tab
        return run(spec, "tabs", tester -> LINE.tabs(tester.getLastRenderedPage()));
    }

    @Override
    public Rows rows(Spec spec, boolean inducements) {
        return run(spec, inducements ? "inducements" : "assignments", tester -> {
            Component panel = LINE.openAssignments(tester, inducements);
            if (panel == null) {
                return new Rows(false, LINE.tabs(tester.getLastRenderedPage()), List.of(), false, false);
            }
            List<RowInfo> rows = new ArrayList<>();
            for (TableRow row : rowsOf(tester, panel)) {
                rows.add(row.info);
            }
            Component add = LINE.newAssignmentButton(panel);
            return new Rows(true, List.of(), rows, add != null && add.isVisibleInHierarchy(),
                    add != null && add.isVisibleInHierarchy() && add.isEnabledInHierarchy());
        });
    }

    /** A row of the Assignments or Inducements tab: what it shows, and its Unassign button (null: none). */
    private static final class TableRow {
        RowInfo info;
        Component unassign;
    }

    /**
     * The rows of the panel as rendered: the table's row items whose model is an assignment's value wrapper (a value the
     * user removed is no row: the provider leaves it out), all of them on one page (the table's page size raised and
     * the page rendered again, as paging through it shows them), each with the button of its menu column that is the
     * Unassign ({@link GuiLine#isUnassignButton}).
     */
    private static List<TableRow> rowsOf(WicketTester tester, Component panel) {
        List<org.apache.wicket.markup.repeater.AbstractPageableView<?>> tables = new ArrayList<>();
        ((MarkupContainer) panel).visitChildren(org.apache.wicket.markup.repeater.AbstractPageableView.class,
                (table, visit) -> {
                    org.apache.wicket.markup.repeater.AbstractPageableView<?> view =
                            (org.apache.wicket.markup.repeater.AbstractPageableView<?>) table;
                    if (view.getItemCount() > view.getItemsPerPage()) {
                        tables.add(view);
                    }
                });
        if (!tables.isEmpty()) {
            tables.forEach(view -> view.setItemsPerPage(Math.max(view.getItemCount(), 1)));
            tester.startPage(tester.getLastRenderedPage());
        }
        List<TableRow> out = new ArrayList<>();
        ((MarkupContainer) panel).visitChildren(org.apache.wicket.markup.repeater.Item.class, (component, visit) -> {
            Object wrapper = component.getDefaultModelObject();
            Object value = AssignmentTabs.call(wrapper, "getRealValue");
            if (!(value instanceof AssignmentType)) {
                return;
            }
            visit.dontGoDeeper();
            if (!component.isVisibleInHierarchy() || "DELETED".equals(String.valueOf(AssignmentTabs.call(wrapper,
                    "getStatus")))) {
                return;
            }
            AssignmentType assignment = (AssignmentType) value;
            ObjectReferenceType target = assignment.getTargetRef();
            TableRow row = new TableRow();
            List<Component> unassign = AssignmentTabs.visible((MarkupContainer) component, LINE::isUnassignButton);
            row.unassign = unassign.isEmpty() ? null : unassign.get(0);
            row.info = new RowInfo(target == null ? null : target.getOid(), target == null ? null : target.getType(),
                    target == null ? null : target.getRelation(), assignment, row.unassign != null,
                    row.unassign != null && row.unassign.isEnabledInHierarchy());
            out.add(row);
        });
        return out;
    }

    /**
     * The removal's row of the Assignments or Inducements tab, its Unassign pressed (the GUI's deleteItemPerformed:
     * the value marked deleted, saved with the page); fails when the user does not see the tab, the row or its
     * Unassign.
     */
    private void unassign(WicketTester tester, GuiForms.Removal removal) {
        String tab = removal.inducement ? "Inducements" : "Assignments";
        String relation = relationText(removal.relation);
        Component panel = LINE.openAssignments(tester, removal.inducement);
        if (panel == null) {
            throw new AssertionError("Cannot unassign " + removal.target + " (" + relation + "): the page shows no "
                    + tab + " tab; " + tabsText(LINE.tabs(tester.getLastRenderedPage())));
        }
        List<TableRow> rows = rowsOf(tester, panel);
        TableRow found = null;
        for (TableRow row : rows) {
            if (removal.targetOid.equals(row.info.targetOid) && sameRelation(removal.relation, row.info.relation)) {
                found = row;
                break;
            }
        }
        if (found == null) {
            List<String> shown = new ArrayList<>();
            rows.forEach(row -> shown.add(rowText(row.info)));
            throw new AssertionError("Cannot unassign " + removal.target + " (" + relation + "): the " + tab
                    + " tab shows no row of it; its rows: " + (shown.isEmpty() ? "none" : String.join(", ", shown)));
        }
        if (found.unassign == null || !found.unassign.isEnabledInHierarchy()) {
            throw new AssertionError("Cannot unassign " + removal.target + " (" + relation + "): its row on the " + tab
                    + " tab has no" + (found.unassign == null ? "" : " enabled") + " Unassign ("
                    + (found.unassign == null
                            ? "#adminUnassign is not allowed on the object: the security enforcer, request phase"
                            : "the changed rows reach roleManagement/assignmentApprovalRequestLimit") + ")");
        }
        tester.getSession().getFeedbackMessages().clear();
        AssignmentTabs.click(tester, found.unassign);
        String failed = errorPage(tester.getLastRenderedPage());
        if (failed != null) {
            throw new AssertionError("Pressing Unassign of " + removal.target + " opened the GUI's error page " + failed);
        }
    }

    /** {@code default}, or the relation's local name. */
    static String relationText(QName relation) {
        return relation == null ? "default" : relation.getLocalPart();
    }

    /** The same relation, a relation stored as none being default (the GUI shows both alike). */
    static boolean sameRelation(QName a, QName b) {
        QName one = a == null ? com.evolveum.midpoint.schema.constants.SchemaConstants.ORG_DEFAULT : a;
        QName two = b == null ? com.evolveum.midpoint.schema.constants.SchemaConstants.ORG_DEFAULT : b;
        return com.evolveum.midpoint.util.QNameUtil.match(one, two);
    }

    private static String rowText(RowInfo row) {
        if (row.targetOid == null) {
            return "(no target)";
        }
        return (row.targetType == null ? "" : row.targetType.getLocalPart() + " ") + row.targetOid + " ("
                + relationText(row.relation) + ")";
    }

    /** {@code its tabs: Basic, Members; hidden: Governance (visibility hidden)}. */
    private static String tabsText(List<TabInfo> tabs) {
        List<String> shown = new ArrayList<>();
        List<String> hidden = new ArrayList<>();
        for (TabInfo tab : tabs) {
            if (tab.shown) {
                shown.add(tab.label);
            } else {
                hidden.add(tab.label + " (" + tab.hiddenBecause + ")");
            }
        }
        return "its tabs: " + (shown.isEmpty() ? "none" : String.join(", ", shown))
                + (hidden.isEmpty() ? "" : "; hidden: " + String.join(", ", hidden));
    }

    /**
     * The side menu as the GUI builds it for the user: the GUI's error page (which any user opens) rendered as them in
     * a WicketTester of its own, its menu read as the line has it ({@link GuiLine#sideMenu}). The page itself hides the
     * menu (an error page shows none), but builds it as any page does, for the user logged in.
     */
    @Override
    public List<MenuInfo> menu(String user) {
        MidPointApplication app = application(mp);
        return mp.queryAs(user, null, "side menu of " + (user == null ? "the administrator" : user),
                (task, result) -> {
                    WicketTester tester = new WicketTester(app, initializer.getServletContext(), false);
                    tester.getSession().setLocale(GuiForms.locale());
                    tester.startPage(com.evolveum.midpoint.web.page.error.PageError.class);
                    return LINE.sideMenu(tester.getLastRenderedPage());
                });
    }

    /**
     * The list page of a collection view in a WicketTester of its own as the user: found in the user's side menu (the
     * page and parameters the menu opens it with), its URL decided as the security filter decides it, rendered with the
     * table's page size raised, its columns and rows read ({@link #table}). The GUI's expression column answers a
     * failed expression with the status's label and a logged error; that error fails the read.
     */
    @Override
    public ViewTable collectionView(String user, String viewId, int page, int pageSize) {
        MidPointApplication app = application(mp);
        return mp.queryAs(user, null, "collection view " + viewId + " of " + (user == null ? "the administrator" : user),
                (task, result) -> {
                    WicketTester tester = new WicketTester(app, initializer.getServletContext(), false);
                    tester.getSession().setLocale(GuiForms.locale());
                    tester.startPage(com.evolveum.midpoint.web.page.error.PageError.class);
                    GuiLine.ViewPage view = LINE.viewPage(tester.getLastRenderedPage(), viewId);
                    decide(view.page, LINE.mountUrl(view.page), user);
                    ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory
                            .getLogger(EXPRESSION_COLUMN);
                    ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> errors =
                            new ch.qos.logback.core.read.ListAppender<>();
                    errors.start();
                    logger.addAppender(errors);
                    try {
                        tester.startPage(view.page, view.parameters);
                        if (!view.page.isInstance(tester.getLastRenderedPage())) {
                            throw new AssertionError("The GUI did not open " + view.page.getSimpleName() + " but "
                                    + tester.getLastRenderedPage().getClass().getSimpleName() + messages(tester));
                        }
                        ViewTable table = table(tester, viewId, page, pageSize);
                        if (!errors.list.isEmpty()) {
                            List<String> failed = new ArrayList<>();
                            for (ch.qos.logback.classic.spi.ILoggingEvent event : errors.list) {
                                if (event.getLevel().isGreaterOrEqual(ch.qos.logback.classic.Level.ERROR)
                                        && !failed.contains(event.getFormattedMessage())) {
                                    failed.add(event.getFormattedMessage());
                                }
                            }
                            if (!failed.isEmpty()) {
                                throw new AssertionError("A column of the view '" + viewId
                                        + "' failed to evaluate (the GUI shows its status instead of a value): " + failed);
                            }
                        }
                        return table;
                    } finally {
                        logger.detachAppender(errors);
                    }
                });
    }

    private static final String CERTIFICATION_PAGES = "com.evolveum.midpoint.gui.impl.page.admin.certification.";

    /** The class of a GUI page that only some lines have; fails naming what the line lacks. */
    @SuppressWarnings("unchecked")
    private static Class<? extends Page> pageOf(String name, String needs) {
        try {
            return (Class<? extends Page>) Class.forName(name, false, GuiFormsImpl.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new UnsupportedOperationException(needs + " (the GUI has no " + name.substring(name.lastIndexOf('.') + 1)
                    + ")", e);
        }
    }

    /** The page opened in a WicketTester of its own as the user, its URL decided first, and what to do with it. */
    private <T> T openPage(String user, String what, Class<? extends Page> pageClass, PageParameters parameters,
            java.util.function.Function<WicketTester, T> action) {
        return openPage(user, what, pageClass, parameters, tester -> { }, action);
    }

    /** {@link #openPage} with {@code before} run on the session first (a storage the page reads as it starts). */
    private <T> T openPage(String user, String what, Class<? extends Page> pageClass, PageParameters parameters,
            java.util.function.Consumer<WicketTester> before, java.util.function.Function<WicketTester, T> action) {
        MidPointApplication app = application(mp);
        return mp.queryAs(user, null, what + " of " + (user == null ? "the administrator" : user), (task, result) -> {
            WicketTester tester = new WicketTester(app, initializer.getServletContext(), false);
            tester.getSession().setLocale(GuiForms.locale());
            decide(pageClass, LINE.mountUrl(pageClass), user);
            before.accept(tester);
            // the GUI answers an exception with its error page: the cause is what the test needs to see
            Throwable[] failure = { null };
            org.apache.wicket.request.cycle.IRequestCycleListener listener =
                    new org.apache.wicket.request.cycle.IRequestCycleListener() {
                        @Override
                        public void onExceptionRequestHandlerResolved(org.apache.wicket.request.cycle.RequestCycle cycle,
                                org.apache.wicket.request.IRequestHandler handler, Exception exception) {
                            if (failure[0] == null) {
                                failure[0] = exception;
                            }
                        }
                    };
            app.getRequestCycleListeners().add(listener);
            try {
                tester.startPage(pageClass, parameters);
                if (!pageClass.isInstance(tester.getLastRenderedPage())) {
                    throw new AssertionError("The GUI did not open " + pageClass.getSimpleName() + " but "
                            + tester.getLastRenderedPage().getClass().getSimpleName() + messages(tester)
                            + (failure[0] == null ? "" : ": " + rootCause(failure[0])), failure[0]);
                }
                return action.apply(tester);
            } finally {
                app.getRequestCycleListeners().remove(listener);
            }
        });
    }

    private static String rootCause(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.getClass().getSimpleName() + ": " + cause.getMessage() + " (at "
                + (cause.getStackTrace().length == 0 ? "?" : cause.getStackTrace()[0]) + ")";
    }

    private static final java.util.Set<String> TILE_TEXTS =
            java.util.Set.of("title", "description", "status", "stage", "iteration", "deadline");

    /** A campaign's tile: the GUI's {@code CampaignTilePanel} (the page makes a subclass of it). */
    private static boolean isTile(Component component) {
        for (Class<?> type = component.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getSimpleName().equals("CampaignTilePanel")) {
                return true;
            }
        }
        return false;
    }

    /** The campaign a tile shows: the {@code campaignModel} the GUI's tile panel loads it into (null: not loaded). */
    private static Object campaignOf(Component tile) {
        for (Class<?> type = tile.getClass(); type != null; type = type.getSuperclass()) {
            try {
                java.lang.reflect.Field field = type.getDeclaredField("campaignModel");
                field.setAccessible(true);
                Object model = field.get(tile);
                return model instanceof org.apache.wicket.model.IModel
                        ? ((org.apache.wicket.model.IModel<?>) model).getObject() : null;
            } catch (NoSuchFieldException e) {
                // the superclass
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("The campaign tile " + tile.getClass().getName() + " has no campaignModel");
    }

    /** What a tile's component shows: its label's text, or the labels inside it (a badge, the deadline) joined. */
    private static String shownText(Component component) {
        if (!(component instanceof MarkupContainer)) {
            return component.getDefaultModelObjectAsString();
        }
        List<String> labels = new ArrayList<>();
        ((MarkupContainer) component).visitChildren(org.apache.wicket.markup.html.basic.Label.class, (label, visit) -> {
            if (label.isVisibleInHierarchy() && !label.getDefaultModelObjectAsString().isBlank()) {
                labels.add(label.getDefaultModelObjectAsString().trim());
            }
        });
        if (labels.isEmpty() && component.getDefaultModel() != null) {
            String text = component.getDefaultModelObjectAsString();
            // the model's text only when it is a text: an object's default text (a class name and a hash) is what a cell
            // that draws nothing (a reference to a deleted object) has
            return unusable(text) ? "" : text;
        }
        return String.join(" ", labels);
    }

    /** The visible texts the cell draws (its labels, joined by a space); empty when it draws none. */
    private static String drawnText(Component cell) {
        if (!(cell instanceof MarkupContainer)) {
            return "";
        }
        List<String> labels = new ArrayList<>();
        ((MarkupContainer) cell).visitChildren(org.apache.wicket.markup.html.basic.Label.class, (label, visit) -> {
            if (label.isVisibleInHierarchy() && !label.getDefaultModelObjectAsString().isBlank()) {
                labels.add(label.getDefaultModelObjectAsString().trim());
            }
        });
        return String.join(" ", labels);
    }

    @Override
    public List<CampaignTile> certificationCampaigns(String user) {
        Class<? extends Page> page = pageOf(CERTIFICATION_PAGES + "PageMyActiveCampaigns",
                "Reading the campaigns the GUI lists needs midPoint 4.10 or later");
        return openPage(user, "my active campaigns", page, new PageParameters(), tester -> showCampaignsBefore(tester, "TILE"),
                tester -> {
            showCampaignsAfter(tester, "TILE");
            List<CampaignTile> tiles = new ArrayList<>();
            tester.getLastRenderedPage().visitChildren(Component.class, (component, visit) -> {
                if (!isTile(component)) {
                    return;
                }
                visit.dontGoDeeper();
                Object campaign = campaignOf(component);
                Map<String, String> texts = new LinkedHashMap<>();
                ((MarkupContainer) component).visitChildren(Component.class, (child, inner) -> {
                    if (child.isVisibleInHierarchy() && TILE_TEXTS.contains(child.getId())
                            && !texts.containsKey(child.getId())) {
                        texts.put(child.getId(), shownText(child));
                    }
                });
                Object name = campaign == null ? null : AssignmentTabs.call(campaign, "getName");
                Object state = campaign == null ? null : AssignmentTabs.call(campaign, "getState");
                Object oid = campaign == null ? null : AssignmentTabs.call(campaign, "getOid");
                tiles.add(new CampaignTile(oid == null ? null : oid.toString(), name == null ? null : name.toString(),
                        state == null ? null : state.toString(), texts));
            });
            return tiles;
        });
    }

    @Override
    public ViewTable certificationCampaignsTable(String user, int page, int pageSize) {
        Class<? extends Page> pageClass = pageOf(CERTIFICATION_PAGES + "PageMyActiveCampaigns",
                "Reading the campaigns the GUI lists needs midPoint 4.10 or later");
        return openPage(user, "my active campaigns", pageClass, new PageParameters(),
                tester -> showCampaignsBefore(tester, "TABLE"), tester -> {
                    showCampaignsAfter(tester, "TABLE");
                    return table(tester, "certification campaigns", page, pageSize);
                });
    }

    /**
     * The storage of the campaigns page's view ({@code CertCampaignsStorage}) of the holder: the session (up to 4.10) or
     * the page, which holds it in the storage of the browser tab (4.11 and later); null when it has none.
     */
    private static Object campaignsStorage(Object holder) {
        Object storage = AssignmentTabs.call(AssignmentTabs.call(holder, "getSessionStorage"), "getCertCampaigns");
        return storage != null ? storage
                : AssignmentTabs.call(AssignmentTabs.call(holder, "getBrowserTabSessionStorage"), "getCertCampaigns");
    }

    /** Whether the storage of the campaigns page's view holds the view ({@code TILE}, {@code TABLE}) or was set to it. */
    private static boolean setCampaignsView(Object storage, String view) {
        try {
            Class<?> toggle = Class.forName("com.evolveum.midpoint.gui.impl.component.tile.ViewToggle", false,
                    GuiFormsImpl.class.getClassLoader());
            Object wanted = toggle.getMethod("valueOf", String.class).invoke(null, view);
            if (wanted.equals(AssignmentTabs.call(storage, "getViewToggle"))) {
                return false;
            }
            storage.getClass().getMethod("setViewToggle", toggle).invoke(storage, wanted);
            return true;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot set the campaigns page to its " + view + " view: " + e, e);
        }
    }

    /**
     * The campaigns page set to show tiles or a table: the page keeps the toggle in a storage and starts with what it
     * holds, as its own toggle sets it. Set in the session before the page starts where the session has the storage;
     * otherwise (4.11, the storage is the page's) once it has started, and the page is rendered again.
     */
    private static void showCampaignsBefore(WicketTester tester, String view) {
        Object storage = campaignsStorage(tester.getSession());
        if (storage != null) {
            setCampaignsView(storage, view);
        }
    }

    private static void showCampaignsAfter(WicketTester tester, String view) {
        Page rendered = tester.getLastRenderedPage();
        Object storage = campaignsStorage(rendered);
        if (storage == null) {
            throw new AssertionError("The campaigns page (" + rendered.getClass().getSimpleName()
                    + ") has no storage of its view to set");
        }
        if (setCampaignsView(storage, view)) {
            // the page's toggle model holds what it loaded: let it load again
            rendered.visitChildren(Component.class, (component, visit) -> {
                Object model = AssignmentTabs.call(component, "getViewToggleModel");
                if (model instanceof org.apache.wicket.model.IModel) {
                    ((org.apache.wicket.model.IModel<?>) model).detach();
                }
            });
            tester.startPage(rendered);
        }
    }

    @Override
    public ViewTable certificationItems(String user, String campaignOid, String response, int page, int pageSize) {
        Class<? extends Page> pageClass = pageOf(CERTIFICATION_PAGES + "PageMyCertItems",
                "Reading the certification items the GUI lists needs midPoint 4.10 or later");
        PageParameters parameters = new PageParameters();
        if (campaignOid != null) {
            parameters.add(OnePageParameterEncoder.PARAMETER, campaignOid);
        }
        return openPage(user, "my certification items", pageClass, parameters, tester -> {
            if (response != null) {
                selectResponse(tester, ANY_RESPONSE.equals(response) ? null : response);
            }
            return table(tester, "certification items", page, pageSize);
        });
    }

    /**
     * The page's filter on the response of the items set to the response (null: none) and the page rendered again, as
     * choosing it in the search bar does: the filter starts with NO_RESPONSE, so the decided items are not listed.
     */
    private static void selectResponse(WicketTester tester, String response) {
        Page rendered = tester.getLastRenderedPage();
        boolean[] done = { false };
        rendered.visitChildren(Component.class, (component, visit) -> {
            if (!"decisionsTable".equals(component.getId())) {
                return;
            }
            Object model = AssignmentTabs.call(component, "getSearchModel");
            Object search = model instanceof org.apache.wicket.model.IModel
                    ? ((org.apache.wicket.model.IModel<?>) model).getObject() : null;
            Object items = search == null ? null : AssignmentTabs.call(search, "getItems");
            if (items instanceof java.util.Collection) {
                for (Object item : (java.util.Collection<?>) items) {
                    if (item.getClass().getSimpleName().equals("CertItemOutcomeSearchItemWrapper")) {
                        Object value = AssignmentTabs.call(item, "getValue");
                        Object choice = response == null ? null
                                : com.evolveum.midpoint.xml.ns._public.common.common_3.AccessCertificationResponseType
                                        .valueOf(response);
                        setSearchValue(value, choice);
                        done[0] = true;
                    }
                }
            }
            visit.stop();
        });
        if (!done[0]) {
            throw new AssertionError("The certification items page (" + rendered.getClass().getSimpleName()
                    + ") has no filter on the response");
        }
        tester.startPage(rendered);
    }

    /** The value a search item holds set (a {@code SearchValue}: its setValue takes one argument); fails when it is not. */
    private static void setSearchValue(Object searchValue, Object choice) {
        for (java.lang.reflect.Method method : searchValue.getClass().getMethods()) {
            if (method.getName().equals("setValue") && method.getParameterCount() == 1) {
                try {
                    method.invoke(searchValue, choice);
                    return;
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("Cannot set the value of the filter on the response: " + e, e);
                }
            }
        }
        throw new AssertionError("The filter on the response (" + searchValue.getClass().getName() + ") has no setValue");
    }

    private static final String HOME_PAGE = "com.evolveum.midpoint.gui.impl.page.self.dashboard.PageSelfDashboard";

    /**
     * The home page rendered as the user: the page's two lists of widgets (the statistics, the previews), each as the
     * GUI shows it. A widget the configuration hides renders nothing, so it is listed as not visible, without texts.
     */
    @Override
    public List<HomeWidget> homePage(String user) {
        Class<? extends Page> pageClass = pageOf(HOME_PAGE, "Reading the home page needs midPoint 4.8 or later");
        Locale locale = GuiForms.locale();
        com.evolveum.midpoint.common.LocalizationService localization =
                mp.bean(com.evolveum.midpoint.common.LocalizationService.class);
        return openPage(user, "home page", pageClass, new PageParameters(), tester -> {
            Page page = tester.getLastRenderedPage();
            List<HomeWidget> out = new ArrayList<>();
            for (String list : new String[] { "mainForm:statisticWidgetsPanel", "mainForm:objectCollectionViewWidgetsPanel" }) {
                Component listView = page.get(list);
                if (!(listView instanceof MarkupContainer)) {
                    continue;
                }
                for (Component item : (MarkupContainer) listView) {
                    Object config = item.getDefaultModelObject();
                    if (config == null || !(item instanceof MarkupContainer)) {
                        continue;
                    }
                    // the configuration's class exists on 4.8 and later only: read by its getters
                    Object identifierValue = AssignmentTabs.call(config, "getIdentifier");
                    String identifier = identifierValue == null ? null : identifierValue.toString();
                    Component widget = null;
                    for (Component child : (MarkupContainer) item) {
                        widget = child;
                        break;
                    }
                    boolean visible = widget != null && widget.isVisibleInHierarchy();
                    if (visible && widget.getClass().getSimpleName().equals("MessagePanel")) {
                        // the GUI shows an error message in place of a panel it cannot make: a failing widget, not a text
                        Object panelType = AssignmentTabs.call(config, "getPanelType");
                        throw new AssertionError("The home page cannot make the widget '" + identifier + "' of panel type '"
                                + panelType + "' (no panel class of that name is registered, or it has no constructor of "
                                + "(String, ObjectDetailsModels, ContainerPanelConfigurationType)): the GUI shows "
                                + shownText(widget));
                    }
                    List<String> texts = new ArrayList<>();
                    String[] value = { null };
                    ViewTable[] table = { null };
                    List<WidgetChart> charts = new ArrayList<>();
                    List<Object> actions = new ArrayList<>();
                    Map<String, String> chartTexts = new LinkedHashMap<>();
                    if (visible && widget instanceof MarkupContainer) {
                        ((MarkupContainer) widget).visitChildren(Component.class, (component, visit) -> {
                            if (!component.isVisibleInHierarchy()) {
                                visit.dontGoDeeper();
                                return;
                            }
                            Object action = drawnAction(component);
                            if (action != null && actions.stream().noneMatch(known -> known == action)) {
                                actions.add(action);
                            }
                            if (component instanceof org.apache.wicket.extensions.markup.html.repeater.data.table.DataTable) {
                                if (table[0] == null) {
                                    table[0] = readTable(
                                            (org.apache.wicket.extensions.markup.html.repeater.data.table.DataTable<?, ?>) component,
                                            identifier);
                                }
                                visit.dontGoDeeper();
                            } else if (isChartPanel(component)) {
                                WidgetChart chart = readChart(component.getDefaultModelObject());
                                if (chart != null) {
                                    charts.add(chart);
                                }
                                visit.dontGoDeeper();
                            } else if (component instanceof org.apache.wicket.markup.html.basic.Label) {
                                String text = component.getDefaultModelObjectAsString().trim();
                                if (!text.isEmpty()) {
                                    texts.add(text);
                                    if ("statisticData".equals(component.getId())) {
                                        value[0] = text;
                                    }
                                    chartTexts.putIfAbsent(component.getId(), text);
                                }
                            }
                        });
                    }
                    Object display = AssignmentTabs.call(config, "getDisplay");
                    Object labelValue = display == null ? null : AssignmentTabs.call(display, "getLabel");
                    Object label = labelValue == null ? null : AssignmentTabs.call(labelValue, "getOrig");
                    Object panelType = AssignmentTabs.call(config, "getPanelType");
                    // the title and the value a charted panel shows beside its chart (ChartedHeaderDto): of its one chart
                    if (charts.size() == 1) {
                        WidgetChart chart = charts.get(0);
                        charts.set(0, new WidgetChart(chart.type, chartTexts.get("chartTitle"),
                                chartTexts.get("chartValue"), chart.labels, chart.datasets));
                    }
                    List<WidgetLink> links = new ArrayList<>();
                    for (Object action : actions) {
                        links.add(link(localization, action, locale));
                    }
                    out.add(new HomeWidget(identifier, panelType == null ? null : panelType.toString(),
                            label == null ? null : label.toString(), visible, texts, value[0], table[0], charts, links));
                }
            }
            return out;
        });
    }

    private static final String GUI_ACTION = "com.evolveum.midpoint.xml.ns._public.common.common_3.GuiActionType";

    /**
     * The action of the widget's configuration the component draws (a button or a link made for it holds it), or null:
     * the "View all" at the bottom of a widget, a link widget's link. Found by the type of the component's field, as
     * the classes that hold it are the line's own.
     */
    private static Object drawnAction(Component component) {
        Object held = heldAction(component);
        if (held != null) {
            return held;
        }
        // a link of a link widget asks its widget (the outer panel) for the action it defines
        Object outer = AssignmentTabs.field(component, "this$0");
        if (outer != null && component instanceof org.apache.wicket.markup.html.link.AbstractLink) {
            for (Class<?> type = outer.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                try {
                    java.lang.reflect.Method method = type.getDeclaredMethod("getDefinedAction");
                    method.setAccessible(true);
                    return GUI_ACTION.equals(method.getReturnType().getName()) ? method.invoke(outer) : null;
                } catch (NoSuchMethodException e) {
                    // a superclass's
                } catch (ReflectiveOperationException | RuntimeException e) {
                    return null;
                }
            }
        }
        return null;
    }

    private static Object heldAction(Component component) {
        for (Class<?> type = component.getClass(); type != null && type != Component.class; type = type.getSuperclass()) {
            for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()
                        || !GUI_ACTION.equals(field.getType().getName())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(component);
                    if (value != null) {
                        return value;
                    }
                } catch (ReflectiveOperationException | RuntimeException e) {
                    // not readable: not this one
                }
            }
        }
        return null;
    }

    /** What the action of a widget (a {@code GuiActionType}) shows and where it leads, by its getters. */
    private static WidgetLink link(com.evolveum.midpoint.common.LocalizationService localization, Object action,
            Locale locale) {
        Object identifier = AssignmentTabs.call(action, "getIdentifier");
        Object display = AssignmentTabs.call(action, "getDisplay");
        Object label = display == null ? null : AssignmentTabs.call(display, "getLabel");
        Object target = AssignmentTabs.call(action, "getTarget");
        return new WidgetLink(identifier == null ? null : identifier.toString(),
                label == null ? null : translate(localization, label, locale), text(target, "getTargetUrl"),
                text(target, "getPageClass"), text(target, "getPanelIdentifier"), text(target, "getCollectionIdentifier"));
    }

    private static String text(Object object, String getter) {
        Object value = object == null ? null : AssignmentTabs.call(object, getter);
        return value == null ? null : value.toString();
    }

    private static final String CHART_PANEL = "com.evolveum.wicket.chartjs.ChartJsPanel";

    private static boolean isChartPanel(Component component) {
        for (Class<?> type = component.getClass(); type != null; type = type.getSuperclass()) {
            if (CHART_PANEL.equals(type.getName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The chart a Chart.js panel draws, from its configuration (the panel's model): the type, the labels and the
     * datasets. Read by the getters, as the classes of the library are those of the line's GUI.
     */
    private static WidgetChart readChart(Object configuration) {
        if (configuration == null) {
            return null;
        }
        Object type = AssignmentTabs.call(configuration, "getType");
        Object data = AssignmentTabs.call(configuration, "getData");
        List<String> labels = new ArrayList<>();
        List<ChartSeries> datasets = new ArrayList<>();
        if (data != null) {
            Object labelValues = AssignmentTabs.call(data, "getLabels");
            if (labelValues instanceof java.util.Collection) {
                for (Object label : (java.util.Collection<?>) labelValues) {
                    labels.add(label == null ? "" : label.toString());
                }
            }
            Object sets = AssignmentTabs.call(data, "getDatasets");
            if (sets instanceof java.util.Collection) {
                for (Object set : (java.util.Collection<?>) sets) {
                    Object setLabel = AssignmentTabs.call(set, "getLabel");
                    Object points = AssignmentTabs.call(set, "getData");
                    List<String> values = new ArrayList<>();
                    if (points instanceof java.util.Collection) {
                        for (Object point : (java.util.Collection<?>) points) {
                            values.add(chartText(point));
                        }
                    }
                    datasets.add(new ChartSeries(setLabel == null ? null : setLabel.toString(), values));
                }
            }
        }
        return new WidgetChart(type == null ? null : type.toString(), null, null, labels, datasets);
    }

    /** A value of a chart as a text: a number as its plain decimal (2, 2L and 2.0 are "2"), null as empty. */
    private static String chartText(Object point) {
        if (point == null) {
            return "";
        }
        if (point instanceof Number) {
            try {
                java.math.BigDecimal decimal = new java.math.BigDecimal(point.toString()).stripTrailingZeros();
                return decimal.toPlainString();
            } catch (NumberFormatException e) {
                // NaN and infinity have no decimal
                return point.toString();
            }
        }
        return point.toString();
    }

    private static final String EXPRESSION_COLUMN =
            "com.evolveum.midpoint.gui.impl.component.data.column.ConfigurableExpressionColumn";

    /**
     * The first table of the rendered page that has rows or columns: one page of its rows (the table's page size set
     * and the page rendered again, as paging through it shows them: a page at a time, never the whole list), each
     * column's header and, when it is an
     * {@code IExportableColumn}, its value for each row, as the GUI's CSV export gets it.
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static ViewTable table(WicketTester tester, String viewId, int pageIndex, int pageSize) {
        Page page = tester.getLastRenderedPage();
        org.apache.wicket.extensions.markup.html.repeater.data.table.DataTable<?, ?> table = dataTable(page);
        if (table == null) {
            throw new AssertionError("The page of the view '" + viewId + "' (" + page.getClass().getSimpleName()
                    + ") shows no table" + messages(tester));
        }
        long total = table.getRowCount();
        if (pageIndex * (long) pageSize >= Math.max(total, 1)) {
            throw new AssertionError("The view '" + viewId + "' has " + total + " rows: no page " + pageIndex + " of "
                    + pageSize);
        }
        if (table.getItemsPerPage() != pageSize || pageIndex != table.getCurrentPage()) {
            table.setItemsPerPage(pageSize);
            table.setCurrentPage(pageIndex);
            tester.startPage(page);
            table = dataTable(tester.getLastRenderedPage());
        }
        if (table == null || table.getItemsPerPage() != pageSize || table.getCurrentPage() != pageIndex) {
            // the GUI took back the page: reading on would return the rows of another page as these
            throw new AssertionError("The table of the view '" + viewId + "' did not keep page " + pageIndex
                    + " of " + pageSize + " rows" + messages(tester));
        }
        ViewTable read = readTable(table, viewId);
        List<ViewColumn> viewColumns = read.columns;
        List<ViewRow> rows = read.rows;
        boolean exportable = exportButtonShown(tester.getLastRenderedPage());
        return new ViewTable(viewId, viewColumns, rows, exportable, (int) total);
    }

    /** The columns and the rows the table shows now: each column's header and value (see {@link #table}). */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static ViewTable readTable(org.apache.wicket.extensions.markup.html.repeater.data.table.DataTable<?, ?> table,
            String viewId) {
        List<? extends org.apache.wicket.extensions.markup.html.repeater.data.table.IColumn> columns =
                table.getColumns();
        List<ViewColumn> viewColumns = new ArrayList<>();
        for (org.apache.wicket.extensions.markup.html.repeater.data.table.IColumn column : columns) {
            String header = "";
            if (column instanceof org.apache.wicket.extensions.markup.html.repeater.data.table.AbstractColumn) {
                org.apache.wicket.model.IModel<?> display =
                        ((org.apache.wicket.extensions.markup.html.repeater.data.table.AbstractColumn) column)
                                .getDisplayModel();
                header = display == null || display.getObject() == null ? "" : display.getObject().toString();
            }
            // a column without a header is an icon or a button, which has no value to read
            viewColumns.add(new ViewColumn(header,
                    !header.isBlank() && column instanceof org.apache.wicket.extensions.markup.html.repeater.data.table.export.IExportableColumn));
        }
        List<ViewRow> rows = new ArrayList<>();
        List<MarkupContainer> bodies = new ArrayList<>();
        table.visitChildren(org.apache.wicket.markup.repeater.AbstractPageableView.class, (component, visit) -> {
            bodies.add((MarkupContainer) component);
            visit.stop();
        });
        for (MarkupContainer body : bodies) {
            for (Component rowItem : body) {
                org.apache.wicket.model.IModel<?> model = rowItem.getDefaultModel() instanceof org.apache.wicket.model.IModel
                        ? (org.apache.wicket.model.IModel<?>) rowItem.getDefaultModel() : null;
                if (model == null) {
                    continue;
                }
                Object bean = model.getObject();
                Object value = AssignmentTabs.call(bean, "getValue");
                Object oid = value == null ? null : AssignmentTabs.call(value, "getOid");
                Object name = value == null ? null : AssignmentTabs.call(value, "getName");
                List<String> cells = new ArrayList<>();
                List<String> drawn = new ArrayList<>();
                List<Component> shown = new ArrayList<>();
                if (rowItem instanceof MarkupContainer) {
                    for (Component cell : (MarkupContainer) rowItem) {
                        if (cell instanceof org.apache.wicket.markup.repeater.RepeatingView) {
                            // the row's cells are the items of its "cells" repeater, in the columns' order
                            for (Component item : (MarkupContainer) cell) {
                                shown.add(item);
                            }
                        }
                    }
                }
                for (int i = 0; i < columns.size(); i++) {
                    org.apache.wicket.extensions.markup.html.repeater.data.table.IColumn column = columns.get(i);
                    if (column instanceof org.apache.wicket.extensions.markup.html.repeater.data.table.export.IExportableColumn) {
                        Object cell = ((org.apache.wicket.extensions.markup.html.repeater.data.table.export.IExportableColumn) column)
                                .getDataModel(model).getObject();
                        String text = cellText(cell);
                        if (unusable(text) && i < shown.size()) {
                            // the column's export model has no value (a panel column): what the GUI draws in the cell
                            text = shownText(shown.get(i));
                        }
                        if (unusable(text)) {
                            text = "";
                        }
                        cells.add(text);
                        // what the page shows is what the cell draws; a cell that draws no text has the export value
                        String shownInCell = i < shown.size() ? drawnText(shown.get(i)) : "";
                        drawn.add(shownInCell.isEmpty() ? text : shownInCell);
                    } else {
                        cells.add(null);
                        // a column of its own (a cell drawn in populateItem) has no export value: what the GUI draws
                        drawn.add(i < shown.size() ? shownText(shown.get(i)).trim() : "");
                    }
                }
                // a row that is no object (a certification item) is named by its first value
                String first = cells.stream().filter(c -> c != null && !c.isEmpty()).findFirst().orElse(null);
                rows.add(new ViewRow(oid == null ? null : oid.toString(),
                        name != null ? name.toString() : oid != null ? oid.toString() : first, cells, drawn));
            }
        }
        return new ViewTable(viewId, viewColumns, rows, false, rows.size());
    }

    /** An export model's value that says nothing: none, "null", or an object's default text. */
    private static boolean unusable(String text) {
        return text == null || text.equals("null") || text.matches(".*@[0-9a-f]{4,}$");
    }

    /** A cell's value as text: a collection (an older GUI's multi-valued column) as its values, comma separated. */
    private static String cellText(Object cell) {
        if (cell == null) {
            return "";
        }
        if (cell instanceof java.util.Collection) {
            List<String> values = new ArrayList<>();
            for (Object value : (java.util.Collection<?>) cell) {
                values.add(cellText(value));
            }
            return String.join(", ", values);
        }
        return cell.toString();
    }

    private static final String CSV_BUTTON = "com.evolveum.midpoint.gui.api.component.button.CsvDownloadButtonPanel";
    private static final String CSV_MENU_ITEM = "CsvDownloadInlineMenuItem";
    private static final String DOWNLOAD_MENU = "DropdownButtonPanel";

    /**
     * Whether the GUI shows the user the CSV export of the list (the user holds {@code #adminCSVexport}). The GUI
     * moved it over the lines: a button of its own (up to 4.10), then an item of a download dropdown (4.11, which
     * adds only the items the user may use). A line with neither cannot say: the export is then not refused.
     */
    private static boolean exportButtonShown(Page page) {
        Class<?> button = null;
        try {
            button = Class.forName(CSV_BUTTON, false, GuiFormsImpl.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            // the dropdown below
        }
        Class<?> buttonClass = button;
        boolean[] known = { buttonClass != null };
        boolean[] shown = { false };
        page.visitChildren(Component.class, (component, visit) -> {
            if (buttonClass != null && buttonClass.isInstance(component)) {
                shown[0] |= component.isVisibleInHierarchy();
                visit.dontGoDeeper();
            } else if (isNamed(component.getClass(), DOWNLOAD_MENU)) {
                known[0] = true;
                if (component.isVisibleInHierarchy() && hasCsvItem(component)) {
                    shown[0] = true;
                }
                visit.dontGoDeeper();
            }
        });
        return !known[0] || shown[0];
    }

    /** The download dropdown lists its items in the list view "dropDownMenu:menuItem". */
    private static boolean hasCsvItem(Component dropdown) {
        Component menu = ((org.apache.wicket.MarkupContainer) dropdown).get("dropDownMenu:menuItem");
        if (menu instanceof org.apache.wicket.markup.html.list.ListView) {
            for (Object item : ((org.apache.wicket.markup.html.list.ListView<?>) menu).getModelObject()) {
                if (item != null && isNamed(item.getClass(), CSV_MENU_ITEM)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the class, or one it extends (the GUI builds anonymous subclasses), has this simple name. */
    private static boolean isNamed(Class<?> type, String simpleName) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (simpleName.equals(c.getSimpleName())) {
                return true;
            }
        }
        return false;
    }

    /** The first table of the page with columns. */
    private static org.apache.wicket.extensions.markup.html.repeater.data.table.DataTable<?, ?> dataTable(Page page) {
        List<org.apache.wicket.extensions.markup.html.repeater.data.table.DataTable<?, ?>> found = new ArrayList<>();
        page.visitChildren(org.apache.wicket.extensions.markup.html.repeater.data.table.DataTable.class,
                (component, visit) -> {
                    found.add((org.apache.wicket.extensions.markup.html.repeater.data.table.DataTable<?, ?>) component);
                    visit.stop();
                });
        return found.isEmpty() ? null : found.get(0);
    }

    private <T> T run(Spec spec, String what, java.util.function.Function<WicketTester, T> action) {
        String label = (spec.selfProfile ? "self-profile form of " : spec.oid == null ? "form of a new " : "form of ")
                + spec.type.getSimpleName() + (spec.oid == null ? "" : " " + spec.oid) + ": " + what;
        MidPointApplication app = application(mp);
        return mp.queryAs(spec.user, null, label, (task, result) -> {
            // the session first: the page the GUI picks reads the application and the user's GUI profile
            WicketTester tester = new WicketTester(app, initializer.getServletContext(), false);
            tester.getSession().setLocale(GuiForms.locale());
            Class<? extends Page> pageClass = spec.selfProfile ? LINE.selfProfilePage()
                    : spec.oid == null ? LINE.newObjectPageClass(spec.type) : LINE.detailsPage(spec.type);
            if (pageClass == null) {
                throw new IllegalArgumentException("The GUI has no details page of " + spec.type.getSimpleName());
            }
            decide(pageClass, LINE.mountUrl(pageClass) == null ? null : spec.oid != null && !spec.selfProfile
                    ? LINE.mountUrl(pageClass) + "/" + spec.oid : LINE.mountUrl(pageClass), spec.user);
            if (spec.selfProfile) {
                // the profile page takes no parameter: it loads the logged-in focus
                tester.startPage(pageClass);
            } else if (spec.oid == null) {
                tester.startPage(LINE.newObjectPage(pageClass, newObject(spec)));
            } else {
                tester.startPage(pageClass, new PageParameters().add(OnePageParameterEncoder.PARAMETER, spec.oid));
            }
            if (!pageClass.isInstance(tester.getLastRenderedPage())) {
                throw new AssertionError("The GUI did not open " + pageClass.getSimpleName() + " but "
                        + tester.getLastRenderedPage().getClass().getSimpleName() + messages(tester));
            }
            return action.apply(tester);
        });
    }

    /**
     * The page a password reset link opens: the link followed through midPoint's security filter chain, then
     * {@code PageResetPassword} run with the authentication the link gave (not a login of the tester's: it carries
     * the reset password channel's authorizations only).
     */
    private Credentials resetPassword(CredentialsSpec spec, boolean save) {
        Class<? extends Page> pageClass = pageOf("com.evolveum.midpoint.gui.impl.page.forgotpassword.PageResetPassword",
                "Opening a password reset link needs midPoint 4.8 or later");
        if (spec.link.login == null) {
            BrowserLogin followed = mp.rest().followLink(spec.link.link);
            if (followed.authentication == null) {
                throw new LinkRefused("midPoint does not accept the link " + spec.link.link + ": " + followed.failure);
            }
            if (followed.redirect == null || !followed.redirect.endsWith("/resetPassword")) {
                throw new AssertionError("The link logged in but does not lead to the password reset page: midPoint"
                        + " redirects to " + followed.redirect);
            }
            spec.link.login = followed;
        }
        BrowserLogin linked = spec.link.login;
        allowed(linked, spec.user);
        return asBrowser("password reset link of " + spec.user + (save ? ": save" : ""), linked, tester -> {
            open(tester, pageClass);
            return new SelfCredentials(tester,
                    value -> value instanceof com.evolveum.midpoint.util.LocalizableMessage
                            ? mp.bean(com.evolveum.midpoint.common.LocalizationService.class).translate(
                                    (com.evolveum.midpoint.util.LocalizableMessage) value, GuiForms.locale())
                            : String.valueOf(value)).drive(spec, save);
        });
    }

    @Override
    public SignedIn signIn(String user, String password, String urlSuffix) {
        BrowserLogin login = mp.rest().signIn(user, password, urlSuffix);
        return new SignedIn(login.authentication != null, login.redirect, login.failure, login.failureType);
    }

    @Override
    public Registered postAuthentication(String user, String password, String urlSuffix, Map<String, Object> items) {
        BrowserLogin login = mp.rest().signIn(user, password, urlSuffix);
        if (login.authentication == null) {
            throw new AssertionError(user + " cannot sign in: " + login.failure);
        }
        if (login.redirect == null || !login.redirect.endsWith("/self/postAuthentication")) {
            throw new AssertionError("midPoint does not send " + user + " to the post authentication page after the"
                    + " login, but to " + login.redirect);
        }
        MidPointApplication app = application(mp);
        Class<? extends Page> pageClass = pageOf("com.evolveum.midpoint.web.page.self.PagePostAuthentication",
                "The post authentication page needs midPoint 4.8 or later");
        allowed(login, user);
        return asBrowser("post authentication of " + user, login, tester -> {
            open(tester, pageClass);
            for (Map.Entry<String, Object> item : items.entrySet()) {
                typeInto(tester, com.evolveum.midpoint.xml.ns._public.common.common_3.UserType.class, item.getKey(),
                        item.getValue(), true);
            }
            Page page = tester.getLastRenderedPage();
            Component button = GuiLine.descendant(page, "submitRegistration");
            if (button == null || !button.isVisibleInHierarchy() || !button.isEnabledInHierarchy()) {
                throw new AssertionError("The post authentication page shows no enabled button to submit");
            }
            solveCaptcha(tester, page);
            // 4.9 and later, instead of the captcha: honeypots (the library's, and on 4.9 and 4.10 midPoint's own too),
            // each wanting the empty field a script adds to what a person's browser sends
            tester.getRequest().getPostParameters().setParameterValue("hpb-id", "");
            tester.getRequest().getPostParameters().setParameterValue("hpField-tester", "");
            tester.clearFeedbackMessages();
            tester.executeAjaxEvent(button, "click");
            List<String> messages = new ArrayList<>();
            boolean errors = false;
            for (FeedbackMessage message : tester.getFeedbackMessages(m -> true)) {
                errors |= message.getLevel() >= FeedbackMessage.ERROR;
                messages.add(text(message.getMessage()));
            }
            String failed = errorPage(tester.getLastRenderedPage());
            if (failed != null) {
                messages.add("Saving opened the GUI's error page " + failed);
            }
            boolean left = tester.getLastRenderedPage().getClass() != page.getClass();
            return new Registered(!errors && failed == null && left, messages);
        });
    }

    /**
     * The text of the page's captcha typed into its field, as the user reads it from the picture; the page checks it.
     */
    private static void solveCaptcha(WicketTester tester, Page page) {
        Component captcha = GuiLine.descendant(page, "captcha");
        Object text = captcha == null || !captcha.isVisibleInHierarchy() ? null : call(captcha, "getRandomText");
        if (text == null) {
            return;
        }
        Component field = GuiLine.descendant((MarkupContainer) captcha, "text");
        Form<?> form = field == null ? null : ((FormComponent<?>) field).getForm().getRootForm();
        if (form == null) {
            throw new AssertionError("The page's captcha has no field to type its text into");
        }
        tester.newFormTester(form.getPageRelativePath(), false).setValue(
                field.getPageRelativePath().substring(form.getPageRelativePath().length() + 1), (String) text);
    }

    private static void allowed(BrowserLogin login, String user) {
        if (login.pageStatus == 401 || login.pageStatus == 403) {
            throw new AssertionError(user + " may not open " + login.redirect + ": midPoint answers "
                    + login.pageStatus);
        }
    }

    /** A WicketTester of its own, with the authentication the browser's login gave. */
    private <T> T asBrowser(String what, BrowserLogin login, java.util.function.Function<WicketTester, T> action) {
        MidPointApplication app = application(mp);
        return mp.query(what, (task, result) -> {
            SecurityContext context = SecurityContextHolder.getContext();
            Authentication before = context.getAuthentication();
            try {
                SecurityContextHolder.getContext().setAuthentication(login.authentication);
                WicketTester tester = new WicketTester(app, initializer.getServletContext(), false);
                tester.getSession().setLocale(GuiForms.locale());
                return action.apply(tester);
            } finally {
                SecurityContextHolder.getContext().setAuthentication(before);
            }
        });
    }

    private void open(WicketTester tester, Class<? extends Page> pageClass) {
        tester.startPage(pageClass);
        if (!pageClass.isInstance(tester.getLastRenderedPage())) {
            throw new AssertionError("The GUI did not open " + pageClass.getSimpleName() + " but "
                    + tester.getLastRenderedPage().getClass().getSimpleName() + messages(tester));
        }
    }

    /**
     * The user's own credentials page ({@link GuiLine#selfCredentialsPage}) in a WicketTester of its own as the user,
     * its URL decided first as the security filter decides it, then driven as the user drives it
     * ({@link SelfCredentials}).
     */
    @Override
    public Credentials credentials(CredentialsSpec spec, boolean save) {
        if (spec.link != null) {
            return resetPassword(spec, save);
        }
        MidPointApplication app = application(mp);
        Class<? extends Page> pageClass = LINE.selfCredentialsPage();
        com.evolveum.midpoint.common.LocalizationService localization =
                mp.bean(com.evolveum.midpoint.common.LocalizationService.class);
        Locale locale = GuiForms.locale();
        return mp.queryAs(spec.user, null, "credentials page of " + spec.user + (save ? ": save" : ""),
                (task, result) -> {
                    WicketTester tester = new WicketTester(app, initializer.getServletContext(), false);
                    tester.getSession().setLocale(GuiForms.locale());
                    decide(pageClass, LINE.mountUrl(pageClass), spec.user);
                    tester.startPage(pageClass);
                    if (!pageClass.isInstance(tester.getLastRenderedPage())) {
                        throw new AssertionError("The GUI did not open " + pageClass.getSimpleName() + " but "
                                + tester.getLastRenderedPage().getClass().getSimpleName() + messages(tester));
                    }
                    return new SelfCredentials(tester, message -> translate(localization, message, locale))
                            .drive(spec, save);
                });
    }

    /** A localizable message or a poly string (its translation key) in the JVM's locale. */
    private static String translate(com.evolveum.midpoint.common.LocalizationService localization, Object message,
            Locale locale) {
        try {
            if (message instanceof com.evolveum.midpoint.util.LocalizableMessage) {
                return localization.translate((com.evolveum.midpoint.util.LocalizableMessage) message, locale);
            }
            if (message instanceof com.evolveum.prism.xml.ns._public.types_3.PolyStringType) {
                return localization.translate(
                        ((com.evolveum.prism.xml.ns._public.types_3.PolyStringType) message).toPolyString(),
                        locale, true);
            }
        } catch (RuntimeException e) {
            // its text as it is
        }
        return String.valueOf(message);
    }

    static String errorPageOf(Page page) {
        return errorPage(page);
    }

    static String textOf(Object message) {
        return text(message);
    }

    /** The page's URL as midPoint's security filter decides it: the user may open it, or the form fails. */
    private void decide(Class<? extends Page> pageClass, String url, String user) {
        if (url == null) {
            return;
        }
        // the GUI's AccessDecisionManager (whose interface the lines have in different jars): decide(authentication,
        // the request, its attributes) throws AccessDeniedException
        Object evaluator = gui.getBean("accessDecisionManager");
        try {
            evaluator.getClass().getMethod("decide", org.springframework.security.core.Authentication.class,
                    Object.class, java.util.Collection.class).invoke(evaluator,
                    SecurityContextHolder.getContext().getAuthentication(), request(url), Collections.emptyList());
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable denied = e.getCause();
            if (denied != null && denied.getClass().getSimpleName().equals("AccessDeniedException")) {
                throw new AssertionError((user != null ? user : "The administrator") + " may not open "
                        + url + " (" + pageClass.getSimpleName() + "): " + denied.getMessage(), denied);
            }
            throw new IllegalStateException("The GUI's authorization evaluator failed on " + url + ": " + denied, denied);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("No decide() on the GUI's authorization evaluator: " + e, e);
        }
    }

    /** A GET of the URL as midPoint's security filter sees it: the whole path is the servlet path. */
    private static FilterInvocation request(String url) {
        org.springframework.mock.web.MockHttpServletRequest request =
                new org.springframework.mock.web.MockHttpServletRequest("GET", url);
        request.setServletPath(url);
        return new FilterInvocation(request, new org.springframework.mock.web.MockHttpServletResponse(),
                new org.springframework.mock.web.MockFilterChain());
    }

    /**
     * The new object as the GUI makes it for a new object with references (initNewObjectWithReference): the
     * archetype's assignment, the membership's (its relation set as the members panel sets it, none for "create
     * child"), and for an org the parentOrgRef the line's GUI adds.
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private PrismObject<?> newObject(Spec spec) throws Exception {
        PrismObject object = mp.prismContext().createObject((Class) spec.type);
        ObjectType created = (ObjectType) object.asObjectable();
        if (spec.archetypeOid != null || spec.memberOid != null) {
            if (!(created instanceof AssignmentHolderType)) {
                throw new IllegalArgumentException("A form with an archetype, a parent or a membership is of an"
                        + " assignment holder, not " + spec.type.getSimpleName());
            }
            AssignmentHolderType holder = (AssignmentHolderType) created;
            if (spec.archetypeOid != null) {
                holder.getAssignment().add(new AssignmentType().targetRef(
                        new ObjectReferenceType().oid(spec.archetypeOid).type(ArchetypeType.COMPLEX_TYPE)));
            }
            if (spec.memberOid != null) {
                ObjectReferenceType target = new ObjectReferenceType().oid(spec.memberOid)
                        .type(ObjectTypes.getObjectType(spec.memberType).getTypeQName()).relation(spec.relation);
                holder.getAssignment().add(new AssignmentType().targetRef(target));
                // without a relation always, as "create child" does; with one as the line's members panel decides
                if (OrgType.class.equals(spec.memberType)
                        && (spec.relation == null || LINE.storedIntoParentOrgRef(spec.relation))) {
                    holder.getParentOrgRef().add(target.clone());
                }
            }
        }
        return object;
    }

    /**
     * Types the value into the item's field and leaves it (the field's change event); the values of a multi-valued
     * item ({@link GuiForms.ValueRows}) into its value rows.
     */
    private Field typeInto(WicketTester tester, Class<? extends ObjectType> type, String item, Object value,
            boolean filling) {
        boolean reference = definition(type, item) instanceof PrismReferenceDefinition;
        if (value instanceof ObjectReferenceType) {
            if (!reference) {
                throw new AssertionError("Cannot fill in " + item + ": it is no reference, so it takes no object");
            }
            return choose(tester, item, (ObjectReferenceType) value,
                    definition(type, item).isMultiValue(), filling);
        }
        if (reference && value instanceof GuiForms.ValueRows) {
            throw new AssertionError("Cannot fill in " + item + ": set chooses one object of a reference; several"
                    + " values, add and remove are not supported (change it through the model,"
                    + " t.actor(user).modify(...))");
        }
        refuse(type, item);
        if (value instanceof GuiForms.ValueRows) {
            return typeValues(tester, item, (GuiForms.ValueRows) value);
        }
        Found found = shown(tester, item);
        if (found.input == null) {
            String absent = found.panel == null
                    ? "the page shows no field of " + item + " (not an item the user may see or add, or of a panel"
                            + " set does not open)"
                    : readOnly(item, found.wrapper);
            if (filling) {
                throw new AssertionError("Cannot fill in " + item + ": " + absent);
            }
            return new Field(found.wrapper != null && LINE.validated(found.wrapper), List.of(), absent);
        }
        return new Field(LINE.validated(found.wrapper), enter(tester, item, found.input, value), null);
    }

    /**
     * The object chosen in the reference field's popup, as a user does it: the field's button, then the object's name
     * in the list the popup shows (what the user's search finds, within the item's target types and filter), paged to
     * when it is not on the first page. A multi-valued item only while it holds no other value: the popup of its first
     * field replaces that field's value.
     */
    private Field choose(WicketTester tester, String item, ObjectReferenceType ref, boolean multiValued,
            boolean filling) {
        Found found = shown(tester, item);
        Component chooser = found.panel instanceof MarkupContainer
                ? AssignmentTabs.first((MarkupContainer) found.panel, "ValueChoosePanel", true) : null;
        Component open = chooser != null ? chooser.get("textWrapper:edit") : null;
        if (open == null || !open.isVisibleInHierarchy() || !open.isEnabledInHierarchy()) {
            String absent = found.panel == null ? "the page shows no field of " + item : "the page shows no button to"
                    + " choose " + item + " (a read-only field)";
            if (filling) {
                throw new AssertionError("Cannot fill in " + item + ": " + absent);
            }
            return new Field(found.wrapper != null && LINE.validated(found.wrapper), List.of(), absent);
        }
        List<Object> before = referenced(found.wrapper);
        if (multiValued && before.stream().anyMatch(oid -> !ref.getOid().equals(oid))) {
            throw new AssertionError("Cannot fill in " + item + ": it is multi-valued and holds " + before + ", and"
                    + " set chooses one object of a reference (change it through the model,"
                    + " t.actor(user).modify(...))");
        }
        AssignmentTabs.click(tester, open);
        Component popup = AssignmentTabs.first(tester.getLastRenderedPage(), "ObjectBrowserPanel", true);
        if (popup == null) {
            throw new AssertionError("Cannot fill in " + item + ": its button opened no list to choose from");
        }
        List<String> listed = new ArrayList<>();
        Component link = rowLink(popup, ref.getOid(), listed);
        // the later pages of the list, up to a bound no search of a test reaches
        for (int page = 1; link == null && page < 100; page++) {
            List<Component> next = AssignmentTabs.visible((MarkupContainer) popup,
                    c -> c.getId().equals("nextLink") && c.isEnabledInHierarchy());
            if (next.isEmpty()) {
                break;
            }
            AssignmentTabs.click(tester, next.get(0));
            popup = AssignmentTabs.first(tester.getLastRenderedPage(), "ObjectBrowserPanel", true);
            link = rowLink(popup, ref.getOid(), listed);
        }
        if (link == null) {
            throw new AssertionError("Cannot fill in " + item + ": the list to choose from has no object of OID "
                    + ref.getOid() + " (the user's search does not find it, or it is of another type or filtered"
                    + " out); it lists " + listed);
        }
        AssignmentTabs.click(tester, link);
        Found after = shown(tester, item);
        // the object is chosen when a value of the item's wrapper refers to it: the Save takes it from there
        List<Object> held = referenced(after.wrapper);
        if (!held.contains(ref.getOid())) {
            throw new AssertionError("Chose " + ref.getOid() + " for " + item + ", but its field holds " + held);
        }
        return new Field(LINE.validated(after.wrapper), List.of(), null);
    }

    /** The OIDs the values of a reference item's wrapper refer to. */
    private static List<Object> referenced(Object wrapper) {
        List<Object> out = new ArrayList<>();
        Object values = AssignmentTabs.call(wrapper, "getValues");
        if (values instanceof List) {
            for (Object value : (List<?>) values) {
                Object oid = AssignmentTabs.call(AssignmentTabs.call(value, "getRealValue"), "getOid");
                if (oid != null) {
                    out.add(oid);
                }
            }
        }
        return out;
    }

    /** The link of the popup's row showing the object of the OID, or null; the names of the rows into listed. */
    private static Component rowLink(Component popup, String oid, List<String> listed) {
        Component[] link = new Component[1];
        ((MarkupContainer) popup).visitChildren(org.apache.wicket.markup.repeater.Item.class, (row, visit) -> {
            Object object = row.getDefaultModelObject();
            Object bean = AssignmentTabs.call(object, "getValue");
            Object shown = bean != null ? bean : object;
            Object rowOid = AssignmentTabs.call(shown, "getOid");
            if (rowOid == null) {
                return;
            }
            listed.add(String.valueOf(AssignmentTabs.call(shown, "getName")));
            if (rowOid.equals(oid)) {
                List<Component> links = AssignmentTabs.visible((MarkupContainer) row,
                        c -> c instanceof org.apache.wicket.markup.html.link.AbstractLink && c.isEnabledInHierarchy());
                if (!links.isEmpty()) {
                    link[0] = links.get(0);
                    visit.stop();
                }
            }
        });
        return link[0];
    }

    /**
     * The items set does not type, failing with what to use instead: a reference (its field is the name of the object
     * chosen, which the GUI's chooser popup sets: ValueChoosePanel) and a protected string (a password: the GUI types
     * it in a password panel of its own, twice).
     */
    private void refuse(Class<? extends ObjectType> type, String item) {
        ItemDefinition<?> definition = definition(type, item);
        if (definition instanceof PrismReferenceDefinition) {
            throw new AssertionError("Cannot fill in " + item + ": it is a reference, whose field the GUI sets by the"
                    + " object chosen in its chooser popup (ValueChoosePanel): give set the object itself (t.user(name),"
                    + " t.org(name), or a ref()), or change it through the model (t.actor(user).modify(...))");
        }
        if (definition != null && ProtectedStringType.COMPLEX_TYPE.equals(definition.getTypeName())) {
            throw new AssertionError("Cannot fill in " + item + ": it is a protected string (a password), which the"
                    + " GUI types in a password panel of its own (the value twice), not in a field of the form, and"
                    + " set does not type; change a password through the model instead (t.actor(user).modify(user,"
                    + " m -> m.password(\"...\"))) or the user's own credentials page (t.actor(user).selfCredentials())");
        }
    }

    /**
     * Why an item's panel has no input to type into: read-only to the user, or (an item the user may change) a type the
     * line's GUI has no field of (no panel factory: 4.0 and 4.4 show a double as nothing).
     */
    private static String readOnly(String item, Object wrapper) {
        Object readOnly = call(wrapper, "isReadOnly");
        if (Boolean.FALSE.equals(readOnly)) {
            return "the GUI shows no input of " + item + ", which the user may change: the line's GUI has no field of"
                    + " its type (" + call(wrapper, "getTypeName") + ")";
        }
        return "the field of " + item + " is read-only";
    }

    private static Object call(Object target, String method) {
        try {
            return target == null ? null : target.getClass().getMethod(method).invoke(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** The definition of the item (its path of local names) in the type, or null. */
    private ItemDefinition<?> definition(Class<? extends ObjectType> type, String item) {
        PrismObjectDefinition<?> object = mp.prismContext().getSchemaRegistry()
                .findObjectDefinitionByCompileTimeClass(type);
        if (object == null) {
            return null;
        }
        List<Object> names = new ArrayList<>();
        for (String name : item.split("/")) {
            names.add(new QName(name));
        }
        try {
            return object.findItemDefinition(ItemPath.create(names));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The GUI's error page as a failure names it (PageError, with the exception it was made for), or null when the page
     * is not one.
     */
    private static String errorPage(Page page) {
        Class<?> error = null;
        for (Class<?> c = page.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getSimpleName().equals("PageError")) {
                error = c;
                break;
            }
        }
        if (error == null) {
            return null;
        }
        String exception = "";
        try {
            java.lang.reflect.Field exClass = error.getDeclaredField("exClass");
            java.lang.reflect.Field exMessage = error.getDeclaredField("exMessage");
            exClass.setAccessible(true);
            exMessage.setAccessible(true);
            if (exClass.get(page) != null) {
                exception = ": " + exClass.get(page) + ": " + exMessage.get(page);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // a page without them: its log has the exception
        }
        return page.getClass().getSimpleName() + exception + " (the log has its stack trace)";
    }

    /**
     * The item's panel: as the page shows it, else on the panel of its details navigation named after the item's
     * container (activation/validTo: activation, a panel of its own), else on the basic one (back from such a panel),
     * opened as a user opens it. The page keeps one
     * object for its panels and one Save.
     */
    private static Found shown(WicketTester tester, String item) {
        Found found = shownHere(tester, item);
        if (found.input != null || found.panel != null) {
            return found;
        }
        List<String> panels = AssignmentTabs.navigationPanels(tester.getLastRenderedPage());
        int slash = item.indexOf('/');
        String container = slash < 0 ? "" : item.substring(0, slash);
        String panel = panels.contains(container) ? container : "basic";
        if (!panels.contains(panel)) {
            return found;
        }
        Class<?> page = tester.getLastRenderedPage().getClass();
        boolean opened = AssignmentTabs.navigate(tester, panel, null);
        if (tester.getLastRenderedPage().getClass() != page) {
            throw new AssertionError("Cannot fill in " + item + ": opening the panel " + panel + " ended on "
                    + tester.getLastRenderedPage().getClass().getSimpleName());
        }
        return opened ? shownHere(tester, item) : found;
    }

    /** The item's panel as the panel shown has it, "show empty fields" pressed when it does not show it. */
    private static Found shownHere(WicketTester tester, String item) {
        Page page = tester.getLastRenderedPage();
        Found found = find(page, item);
        if (found.input == null && found.panel == null) {
            showEmpty(tester);
            if (tester.getLastRenderedPage().getClass() != page.getClass()) {
                // the GUI failed to render the fields it shows (its error page): not a page without the item
                String failed = errorPage(tester.getLastRenderedPage());
                throw new AssertionError("Cannot fill in " + item + ": pressing \"show empty fields\" to show its"
                        + " field opened " + (failed != null ? failed
                                : tester.getLastRenderedPage().getClass().getSimpleName()) + " instead of "
                        + page.getClass().getSimpleName() + " (the GUI failed rendering the empty fields)");
            }
            found = find(tester.getLastRenderedPage(), item);
        }
        return found;
    }

    /**
     * Types the value into the input and leaves it: the messages the item's panel shows then. The value is typed as the
     * field shows it ({@link #typed}); a value the field takes without a message is in the field's model then, or the
     * form fails ({@link #landed}).
     */
    private static List<String> enter(WicketTester tester, String item, FormComponent<?> input, Object value) {
        Form<?> form = form(tester.getLastRenderedPage());
        String formPath = form.getPageRelativePath();
        String inputPath = input.getPageRelativePath();
        tester.getSession().getFeedbackMessages().clear();
        Typed typed = typed(item, input, value);
        List<String> messages = new ArrayList<>();
        for (Map.Entry<String, String> part : typed.parts.entrySet()) {
            Component field = tester.getLastRenderedPage().get(part.getKey());
            // a browser sends the field's value with each of its change behaviors (4.0 has two); WicketTester's
            // executeAjaxEvent with the first only
            List<AjaxEventBehavior> changes = WicketTesterHelper.findAjaxEventBehaviors(field, "change");
            if (changes.isEmpty()) {
                throw new AssertionError("Cannot fill in " + item + ": its field (" + kind(field)
                        + ") has no change event to type " + part.getValue() + " into");
            }
            String relative = part.getKey().substring(formPath.length() + 1);
            for (AjaxEventBehavior change : changes) {
                tester.newFormTester(formPath, false).setValue(relative, part.getValue());
                tester.executeBehavior(change);
                String failed = errorPage(tester.getLastRenderedPage());
                if (failed != null) {
                    // the GUI failed on the value (4.0, 4.4: a duration's text it does not read)
                    throw new AssertionError("Typing " + part.getValue() + " into " + item + " opened the GUI's error"
                            + " page " + failed);
                }
                Component panel = find(tester.getLastRenderedPage(), item).panel;
                for (FeedbackMessage message : tester.getFeedbackMessages(m -> m.getLevel() >= FeedbackMessage.ERROR)) {
                    String text = text(message.getMessage());
                    if (panel != null && message.getReporter() != null && within(message.getReporter(), panel)
                            && !messages.contains(text)) {
                        messages.add(text);
                    }
                }
            }
        }
        if (messages.isEmpty()) {
            Component now = tester.getLastRenderedPage().get(inputPath);
            landed(item, now instanceof FormComponent ? (FormComponent<?>) now : input, value, typed);
        }
        return messages;
    }

    /**
     * A value as the field is typed into: the text of each of its inputs (by page-relative path, in the order typed),
     * and what the field's model is to hold then (null: not known, the GUI's converter decides; a choice: {@link
     * #choice}).
     */
    private static final class Typed {
        final Map<String, String> parts = new LinkedHashMap<>();
        Choice choice;
        Object expected;
        String text;
    }

    /**
     * The texts the value is typed as, as a user types it: a drop-down's choice by its id ({@link #choice}); a date
     * field of several inputs (4.0, 4.4: DateInput, a DateTimeField) its date, hours and minutes; any other field the
     * value as its converter shows it ({@link FieldValues#coerce}: a number, a date, a duration from their Java
     * values or texts), so a date is typed in the field's pattern and the JVM's time zone; a text the converter does
     * not read is typed as it is (the field's message says what is wrong with it).
     */
    private static Typed typed(String item, FormComponent<?> input, Object value) {
        Typed typed = new Typed();
        boolean none = value == null || String.valueOf(value).isEmpty();
        if (input instanceof AbstractSingleSelectChoice) {
            typed.choice = choice(item, (AbstractSingleSelectChoice<?>) input, value);
            typed.text = typed.choice.id;
            typed.parts.put(input.getPageRelativePath(), typed.choice.id);
            return typed;
        }
        if (FieldValues.isDateTimeField(input)) {
            java.util.Date date = none ? null : FieldValues.date(item, value, true);
            typed.expected = date;
            typed.parts.putAll(FieldValues.dateTimeParts(input, date));
            return typed;
        }
        if (none) {
            typed.text = "";
            typed.parts.put(input.getPageRelativePath(), "");
            return typed;
        }
        Object coerced = FieldValues.coerce(item, input.getType(), value);
        typed.expected = coerced;
        typed.text = coerced == null ? String.valueOf(value) : FieldValues.render(input, coerced);
        typed.parts.put(input.getPageRelativePath(), typed.text);
        return typed;
    }

    /**
     * The value is in the field's model after the field took it without a message: a drop-down holds the choice
     * typed (none for null), any other field the value typed (a date to the millisecond, a number by its value; a
     * text the field's converter read: some value), an emptied field none. Not: a value the GUI dropped or changed
     * silently.
     */
    private static void landed(String item, FormComponent<?> input, Object value, Typed typed) {
        Object held = input.getDefaultModelObject();
        Choice choice = typed.choice;
        if (choice != null) {
            // an enumeration's choice may be a displayable value of the value the model holds
            boolean same = choice.option == null ? held == null
                    : choice.option.equals(held) || choiceNames(choice.option).equals(choiceNames(held));
            if (!same) {
                throw new AssertionError("Typed " + value + " into " + item + ", but its field holds "
                        + (held == null ? "no value" : String.valueOf(held)) + " (" + kind(input) + ")");
            }
            return;
        }
        boolean none = value == null || String.valueOf(value).isEmpty();
        if (none) {
            if (!FieldValues.isEmpty(held)) {
                throw new AssertionError("Emptied the field of " + item + ", but it holds " + held + " ("
                        + kind(input) + ")");
            }
            return;
        }
        if (FieldValues.isEmpty(held)) {
            throw new AssertionError("Typed " + value + " into " + item + ", but its field holds no value ("
                    + kind(input) + ")");
        }
        if (typed.expected == null || FieldValues.same(typed.expected, held)) {
            return;
        }
        // a field whose converter shows the value as typed (a lookup table's label typed for its key)
        if (!(typed.expected instanceof java.util.Date) && typed.text != null
                && typed.text.equals(FieldValues.render(input, held))) {
            return;
        }
        throw new AssertionError("Typed " + value + " into " + item + ", but its field holds "
                + FieldValues.describe(held) + " (" + kind(input) + ")" + FieldValues.why(typed.expected, held));
    }

    /** The input's class as named in a message: an anonymous one by the class it extends. */
    private static String kind(Object input) {
        Class<?> type = input.getClass();
        while (type.isAnonymousClass()) {
            type = type.getSuperclass();
        }
        return type.getSimpleName();
    }

    /** A drop-down's choice: what the browser sends (its id), and the choice itself (null: the null choice). */
    private static final class Choice {
        final String id;
        final Object option;

        Choice(String id, Object option) {
            this.id = id;
            this.option = option;
        }
    }

    /**
     * The drop-down's choice of the value: the choice that is the value, or whose value, text or display text is it
     * (a boolean as {@code true} or {@code "true"}, an enumeration by its XML value or its name, case-insensitive);
     * none (null or empty): the null choice. A value no choice has fails, naming the choices, rather than leaving the
     * field empty.
     */
    private static Choice choice(String item, AbstractSingleSelectChoice<?> input, Object value) {
        @SuppressWarnings("unchecked")
        AbstractSingleSelectChoice<Object> select = (AbstractSingleSelectChoice<Object>) input;
        List<?> choices = select.getChoices();
        boolean none = value == null || String.valueOf(value).isEmpty();
        String wanted = String.valueOf(value);
        List<String> offered = new ArrayList<>();
        for (int i = 0; i < choices.size(); i++) {
            Object option = choices.get(i);
            if (option == null) {
                // a null among the choices (a three-state boolean's "undefined"): its id is its index
                if (none) {
                    return new Choice(select.getChoiceRenderer().getIdValue(null, i), null);
                }
                continue;
            }
            Object display = select.getChoiceRenderer().getDisplayValue(option);
            String text = display == null ? "" : String.valueOf(display);
            List<String> names = choiceNames(option);
            if (!none && (option.equals(value) || text.equals(wanted)
                    || names.stream().anyMatch(name -> name.equalsIgnoreCase(wanted)))) {
                return new Choice(select.getChoiceRenderer().getIdValue(option, i), option);
            }
            String name = names.isEmpty() ? String.valueOf(option) : names.get(0);
            offered.add(name + (text.isEmpty() || text.equals(name) ? "" : " (" + text + ")"));
        }
        if (none) {
            // the drop-down's own null option (nullValid, or "Choose one")
            return new Choice("", null);
        }
        throw new AssertionError("Cannot fill in " + item + ": its field has no choice " + value + "; its choices: "
                + offered);
    }

    /**
     * The texts a choice is typed by: a displayable value's value, an enumeration's XML value ({@code value()}) and
     * its name, else its text.
     */
    private static List<String> choiceNames(Object option) {
        List<String> out = new ArrayList<>();
        if (option == null) {
            return out;
        }
        Object real = option instanceof DisplayableValue ? ((DisplayableValue<?>) option).getValue() : option;
        if (real instanceof Enum) {
            try {
                Object xml = real.getClass().getMethod("value").invoke(real);
                if (xml != null) {
                    out.add(String.valueOf(xml));
                }
            } catch (ReflectiveOperationException e) {
                // an enumeration without an XML value: its name
            }
            out.add(((Enum<?>) real).name());
        } else if (real instanceof QName) {
            // an object type's QName also by its local name (UserType)
            out.add(String.valueOf(real));
            out.add(((QName) real).getLocalPart());
        } else if (real != null) {
            out.add(String.valueOf(real));
        }
        return out;
    }

    /** What an input shows as its value: a drop-down its choice (as {@link #choiceNames} types it), else its text. */
    private static String shownValue(FormComponent<?> input) {
        if (input instanceof AbstractSingleSelectChoice) {
            List<String> names = choiceNames(input.getDefaultModelObject());
            return names.isEmpty() ? "" : names.get(0);
        }
        return input.getValue() == null ? "" : input.getValue();
    }

    /**
     * The values into a multi-valued item's value rows, as the user changes them: the rows of the values to remove
     * (exact values: of those not wanted) removed by their remove button, then each value to add typed into an empty
     * row, else into the row the item's add button adds; a value the item has is kept. The page re-renders the item's
     * panel on every button, so the rows are found anew each time. The item's buttons: {@link GuiLine#addValueButton},
     * {@link GuiLine#removeValueButton}.
     */
    private Field typeValues(WicketTester tester, String item, GuiForms.ValueRows values) {
        Found found = shown(tester, item);
        if (found.panel == null) {
            throw new AssertionError("Cannot fill in " + item + ": the page shows no field of " + item + " (not an"
                    + " item the user may see or add, or of a panel set does not open)");
        }
        boolean multi = LINE.multiValue(found.wrapper);
        FormComponent<?> shownInput = found.input;
        // the values by the text their rows show
        Map<String, Object> typedAs = texts(item, shownInput, values.exactly != null ? values.exactly : values.added);
        List<String> wanted = new ArrayList<>(typedAs.keySet());
        if (!multi && (wanted.size() > 1 || values.exactly == null)) {
            throw new AssertionError("Cannot fill in " + item + " " + values + ": " + item + " is single-valued (its"
                    + " field has no add and remove buttons); set(\"" + item + "\", value) types its value");
        }
        if (found.input == null) {
            throw new AssertionError("Cannot fill in " + item + ": " + readOnly(item, found.wrapper));
        }
        if (!multi) {
            // one value or none: the field typed into
            return new Field(LINE.validated(found.wrapper),
                    enter(tester, item, found.input, wanted.isEmpty() ? "" : typedAs.get(wanted.get(0))), null);
        }
        List<String> removed = values.exactly != null ? null
                : new ArrayList<>(texts(item, shownInput, values.removed).keySet());
        if (removed != null) {
            List<String> present = values(rows(tester, item));
            for (String value : removed) {
                if (!present.contains(value)) {
                    throw new AssertionError("Cannot remove " + value + " from " + item + ": it has no such value;"
                            + " its values: " + present);
                }
            }
        }
        List<String> messages = new ArrayList<>();
        // removed first: a row of a value not wanted
        for (int guard = 0; guard < 100; guard++) {
            Component remove = null;
            for (Row row : rows(tester, item)) {
                boolean drop = removed != null ? removed.contains(row.value)
                        : !row.value.isEmpty() && !wanted.contains(row.value);
                if (drop) {
                    remove = LINE.removeValueButton(row.container);
                    if (remove == null || !remove.isVisibleInHierarchy() || !remove.isEnabledInHierarchy()) {
                        throw new AssertionError("Cannot remove " + row.value + " from " + item + ": its row has no"
                                + " remove button the user may press (read-only)");
                    }
                    break;
                }
            }
            if (remove == null) {
                break;
            }
            tester.executeAjaxEvent(remove, "click");
        }
        for (String value : wanted) {
            List<Row> rows = rows(tester, item);
            if (rows.stream().anyMatch(row -> row.value.equals(value))) {
                continue;
            }
            Row empty = rows.stream().filter(row -> row.value.isEmpty() && row.input != null).findFirst().orElse(null);
            if (empty == null) {
                Component add = LINE.addValueButton(shown(tester, item).panel);
                if (add == null || !add.isVisibleInHierarchy() || !add.isEnabledInHierarchy()) {
                    throw new AssertionError("Cannot add " + value + " to " + item + ": its field has no add button"
                            + " the user may press (" + (multi ? "read-only" : "single-valued") + "); its values: "
                            + values(rows));
                }
                tester.executeAjaxEvent(add, "click");
                empty = rows(tester, item).stream().filter(row -> row.value.isEmpty() && row.input != null)
                        .reduce((first, second) -> second).orElse(null);
                if (empty == null) {
                    throw new AssertionError("The add button of " + item + " added no empty row; its values: "
                            + values(rows(tester, item)));
                }
            }
            for (String message : enter(tester, item, empty.input, typedAs.get(value))) {
                if (!messages.contains(message)) {
                    messages.add(message);
                }
            }
        }
        return new Field(LINE.validated(found.wrapper), messages, null);
    }

    /** A value row of an item's panel: its container, its input (null: read-only), the value it shows. */
    private static final class Row {
        MarkupContainer container;
        FormComponent<?> input;
        String value;
    }

    /** The value rows the item's panel shows ({@link GuiLine#valueRows}), with what their inputs show. */
    private static List<Row> rows(WicketTester tester, String item) {
        Component panel = find(tester.getLastRenderedPage(), item).panel;
        List<Row> out = new ArrayList<>();
        if (panel == null) {
            return out;
        }
        for (MarkupContainer container : LINE.valueRows(panel)) {
            if (!container.isVisibleInHierarchy()) {
                continue;
            }
            // the row's first input shown (as find takes an item's); disabled: a read-only value
            FormComponent<?>[] first = new FormComponent<?>[1];
            container.visitChildren(FormComponent.class, (input, visit) -> {
                if (input.isVisibleInHierarchy() && !(input instanceof IFormSubmittingComponent)) {
                    first[0] = (FormComponent<?>) input;
                    visit.stop();
                }
            });
            if (first[0] == null) {
                continue;
            }
            Row row = new Row();
            row.container = container;
            row.input = first[0].isEnabledInHierarchy() ? first[0] : null;
            row.value = shownValue(first[0]);
            out.add(row);
        }
        return out;
    }

    private static List<String> values(List<Row> rows) {
        List<String> out = new ArrayList<>();
        rows.forEach(row -> out.add(row.value));
        return out;
    }

    /** The values as the item's rows show them: a text field's as its converter shows them ({@link #typed}). */
    private static Map<String, Object> texts(String item, FormComponent<?> input, List<Object> values) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Object value : values) {
            String text = value == null ? "" : String.valueOf(value);
            if (input != null && value != null && !(input instanceof AbstractSingleSelectChoice)
                    && !FieldValues.isDateTimeField(input)) {
                Object coerced = FieldValues.coerce(item, input.getType(), value);
                text = coerced == null ? text : FieldValues.render(input, coerced);
            }
            if (!text.isEmpty() && !out.containsKey(text)) {
                out.put(text, value);
            }
        }
        return out;
    }

    /** "Show empty fields" of the containers shown. */
    private static void showEmpty(WicketTester tester) {
        List<Component> toggles = new ArrayList<>();
        tester.getLastRenderedPage().visitChildren((component, visit) -> {
            if ("showEmptyButton".equals(component.getId()) && component.isVisibleInHierarchy()) {
                toggles.add(component);
            }
        });
        for (Component toggle : toggles) {
            // an earlier click may have replaced the panel that held this toggle (4.4's old design re-renders the
            // whole container): a toggle no longer on the page is not clickable
            if (toggle.findParent(Page.class) == null) {
                continue;
            }
            tester.executeAjaxEvent(toggle, "click");
        }
    }

    /** The item's panel, its wrapper and its first visible input. */
    private static final class Found {
        Component panel;
        Object wrapper;
        FormComponent<?> input;
    }

    private static Found find(Page page, String item) {
        Found found = new Found();
        page.visitChildren((component, visit) -> {
            Object wrapper = LINE.wrapper(component);
            if (wrapper == null) {
                return;
            }
            if (!item.equals(names(LINE.path(wrapper)))) {
                return;
            }
            if (found.panel == null || !found.panel.isVisibleInHierarchy()) {
                found.panel = component.isVisibleInHierarchy() ? component : found.panel;
                found.wrapper = wrapper;
            }
            if (component.isVisibleInHierarchy() && found.input == null) {
                ((MarkupContainer) component).visitChildren(FormComponent.class, (input, inner) -> {
                    if (input.isVisibleInHierarchy() && input.isEnabledInHierarchy()
                            && !(input instanceof IFormSubmittingComponent)) {
                        found.input = (FormComponent<?>) input;
                        inner.stop();
                    }
                });
            }
            visit.dontGoDeeper();
        });
        return found;
    }

    /** The path's names, without container ids: {@code extension/site}. */
    private static String names(ItemPath path) {
        StringBuilder out = new StringBuilder();
        for (Object segment : path.getSegments()) {
            if (ItemPath.isName(segment)) {
                if (out.length() > 0) {
                    out.append('/');
                }
                out.append(ItemPath.toName(segment).getLocalPart());
            }
        }
        return out.toString();
    }

    /** The item whose panel the component is in, or null. */
    private static String itemOf(Component component) {
        String item = null;
        for (Component c = component; c != null; c = c.getParent()) {
            Object wrapper = LINE.wrapper(c);
            if (wrapper != null) {
                item = names(LINE.path(wrapper));
                break;
            }
        }
        return item == null || item.isEmpty() ? null : item;
    }

    private static boolean within(Component component, Component panel) {
        for (Component c = component; c != null; c = c.getParent()) {
            if (c == panel) {
                return true;
            }
        }
        return false;
    }

    private static Form<?> form(Page page) {
        List<Form<?>> forms = new ArrayList<>();
        page.visitChildren(Form.class, (form, visit) -> {
            if (form.isVisibleInHierarchy() && ((Form<?>) form).getDefaultButton() != null) {
                forms.add((Form<?>) form);
                visit.stop();
            }
        });
        if (forms.isEmpty()) {
            page.visitChildren(Form.class, (form, visit) -> {
                forms.add((Form<?>) form);
                visit.stop();
            });
        }
        if (forms.isEmpty()) {
            throw new AssertionError(page.getClass().getSimpleName() + " has no form");
        }
        return forms.get(0);
    }

    /**
     * The page's Save: the form's default button as the page opened (a panel's search form makes its search button the
     * root form's default: the Assignments tab of 4.4 and later), else the form's default button, else its button
     * {@code save} (pages without a default button). A disabled Save (4.0) is named with why when the form removes
     * no row ({@code noRowRemoved}).
     */
    private static Component saveButton(Form<?> form, IFormSubmittingComponent opened, boolean noRowRemoved) {
        IFormSubmittingComponent button = opened instanceof Component && within((Component) opened, form.getPage())
                ? opened : form.getDefaultButton();
        Component save = null;
        if (button instanceof Component && ((Component) button).isVisibleInHierarchy()) {
            save = (Component) button;
        } else {
            List<Component> found = new ArrayList<>();
            form.visitChildren((component, visit) -> {
                if ("save".equals(component.getId()) && component instanceof IFormSubmittingComponent
                        && component.isVisibleInHierarchy()) {
                    found.add(component);
                    visit.stop();
                }
            });
            save = found.isEmpty() ? null : found.get(0);
        }
        if (save == null) {
            // 4.4 and later: hidden from a user without a #modify of the object (AssignmentHolderOperationalButtonsPanel)
            throw new AssertionError("The page shows no Save button (the object is read-only to the user, or the page"
                    + " saves with a preview)");
        }
        if (!save.isEnabledInHierarchy()) {
            // 4.0: shown, disabled for a user who may change nothing of the object until a row of the Assignments tab
            // is removed or added (AbstractObjectMainPanel: canModify, else FocusMainPanel.areSavePreviewButtonsEnabled)
            throw new AssertionError("The page's Save button is disabled (the object is read-only to the user"
                    + (noRowRemoved ? "; 4.0 enables it for a user without a #modify of the object once a row of"
                            + " the Assignments or Inducements tab is removed, and this form removes none" : "")
                    + ")");
        }
        return save;
    }

    /**
     * A save executed in the background (the progress panel's execution, 4.0's and 4.4's old design's too): waited for
     * until it ends, then the progress timer fires as the browser's poll does, which shows its result or leaves the
     * page. False: the execution still ran at {@link #SAVE_TIMEOUT_SECONDS} (the page reports nothing yet; the next
     * reset waits for it, {@link GuiSaves}).
     */
    private static boolean awaitSaving(WicketTester tester, Page page) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(SAVE_TIMEOUT_SECONDS);
        for (int round = 0; round < 50 && tester.getLastRenderedPage() == page; round++) {
            Future<?> saving = saving(page);
            if (saving != null) {
                try {
                    saving.get(Math.max(deadline - System.nanoTime(), 0), TimeUnit.NANOSECONDS);
                } catch (TimeoutException e) {
                    // the next reset waits for it, not to let it run into the restored database
                    GuiSaves.running(saving);
                    return false;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    if (!saving.isDone()) {
                        GuiSaves.running(saving);
                        return false;
                    }
                } catch (ExecutionException | CancellationException e) {
                    // the execution's failure is in its result, which the page shows
                }
            }
            List<AbstractAjaxTimerBehavior> timers = new ArrayList<>();
            // the timers of the components shown (a browser has no script of a hidden one: 4.4's old design hides
            // its buttons panel, with its refresh timer, while saving)
            page.visitChildren((component, visit) -> {
                if (component.isVisibleInHierarchy()) {
                    component.getBehaviors(AbstractAjaxTimerBehavior.class).stream()
                            .filter(timer -> !timer.isStopped()).forEach(timers::add);
                }
            });
            if (timers.isEmpty()) {
                return true;
            }
            if (saving == null) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return true;
                }
            }
            tester.executeBehavior(timers.get(0));
        }
        return true;
    }

    /**
     * The background execution of the changes a save started on the page, or null (none: a synchronous save): the
     * future of the process of a progress panel's {@code reporterModel}, of either panel a line has (4.0 and 4.4's old
     * design {@code web.component.progress.ProgressPanel}, its field private; 4.4 and later
     * {@code gui.impl.page.admin.component.ProgressPanel}).
     */
    private static Future<?> saving(Page page) {
        Future<?>[] found = new Future<?>[1];
        page.visitChildren((component, visit) -> {
            Object model = reporterModel(component);
            if (model instanceof AsyncWebProcessModel) {
                AsyncWebProcess<?> process = ((AsyncWebProcessModel<?>) model).getObject();
                if (process != null && process.getFuture() != null) {
                    found[0] = process.getFuture();
                    visit.stop();
                }
            }
        });
        return found[0];
    }

    /** The component's {@code reporterModel} field (a progress panel's), or null: none. */
    private static Object reporterModel(Component component) {
        for (Class<?> type = component.getClass(); type != null && type != Component.class;
                type = type.getSuperclass()) {
            java.lang.reflect.Field field;
            try {
                field = type.getDeclaredField("reporterModel");
            } catch (NoSuchFieldException e) {
                continue;
            }
            if (!AsyncWebProcessModel.class.isAssignableFrom(field.getType())) {
                return null;
            }
            try {
                field.setAccessible(true);
                return field.get(component);
            } catch (ReflectiveOperationException | RuntimeException e) {
                throw new IllegalStateException("Cannot read the progress of " + component.getClass().getName(), e);
            }
        }
        return null;
    }

    private static String text(Object message) {
        if (message instanceof OpResult) {
            OpResult result = (OpResult) message;
            StringBuilder out = new StringBuilder(String.valueOf(result.getStatus()));
            if (result.getMessage() != null) {
                out.append(": ").append(result.getMessage());
            }
            for (OpResult sub : result.getSubresults()) {
                if (!succeeded(sub.getStatus()) && sub.getMessage() != null
                        && !sub.getMessage().equals(result.getMessage())) {
                    out.append("; ").append(sub.getMessage());
                }
            }
            return out.toString();
        }
        return String.valueOf(message);
    }

    private static boolean succeeded(OperationResultStatus status) {
        return status == OperationResultStatus.SUCCESS || status == OperationResultStatus.WARNING
                || status == OperationResultStatus.HANDLED_ERROR;
    }

    private static String messages(WicketTester tester) {
        List<String> out = new ArrayList<>();
        for (FeedbackMessage message : tester.getFeedbackMessages(m -> true)) {
            out.add(text(message.getMessage()));
        }
        return out.isEmpty() ? "" : ": " + out;
    }

    /** The GUI's application, its Spring beans a child of the tester's: made and initialized on the first form. */
    private static synchronized MidPointApplication application(MidPointImpl mp) {
        if (application == null) {
            long t = Timing.start();
            if (System.getProperty("wicket.ioc.useByteBuddy") == null) {
                // Wicket's proxies of the injected beans: cglib does not run on JDK 15 and later
                System.setProperty("wicket.ioc.useByteBuddy", "true");
            }
            if (System.getProperty("wicket.configuration") == null) {
                // not development mode: its debug bar serializes every page it renders (about 2% of a run); the GUI
                // as deployed runs in deployment mode. -Dwicket.configuration=development brings it back
                System.setProperty("wicket.configuration", "deployment");
            }
            GenericXmlApplicationContext context = new GenericXmlApplicationContext();
            context.setParent(mp.bean(ApplicationContext.class));
            context.load("classpath:tester/ctx-gui.xml");
            context.refresh();
            gui = context;
            MidPointApplication app = context.getBean(MidPointApplication.class);
            initializer = new WicketTester(app, true);
            application = app;
            Timing.end("gui.application", t);
        }
        return application;
    }
}

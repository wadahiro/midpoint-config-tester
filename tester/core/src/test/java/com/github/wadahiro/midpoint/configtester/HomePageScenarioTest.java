package com.github.wadahiro.midpoint.configtester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.wadahiro.midpoint.common.MidPointLine;
import com.github.wadahiro.midpoint.configtester.sample.access.Users;

/**
 * The widgets the GUI's home page shows a user ({@link Actor#homePage}), over the sample deployment
 * {@code scenarios/access} (its 4.8 overlay's {@code homePage}: a link widget, a preview of the user's assignments, and
 * a widget the configuration hides): which widgets the user sees, what they show, and the rows of a preview, which
 * differ by user. 4.8 and later.
 */
@MidPointConfigTest("classpath:scenarios/access/midpoint-config-tester.yaml")
class HomePageScenarioTest {

    @BeforeEach
    void onlyFrom48(MidPointConfigTester t) {
        assumeTrue(MidPointLine.compare(t.line(), "4.8") >= 0, "homePage reads the GUI of 4.8 and later");
    }

    @Test
    void theWidgetsTheConfigurationShowsAreListedInThePagesOrder(MidPointConfigTester t) {
        HomePage home = t.actor("administrator").homePage();

        assertThat(home.widgetIds()).containsExactly("peopleLink", "myAccesses", "greeting", "assignmentsChart",
                "assignmentsTable");
        assertThat(home.hiddenWidgetIds()).containsExactly("retired");
        assertThat(home.widget("peopleLink").panelType()).isEqualTo("linkWidget");
        assertThat(home.widget("peopleLink").text()).isEqualTo("People");
        assertThat(home.widget("myAccesses").label()).isEqualTo("My accesses");
    }

    /** A preview lists what the user holds: the rows are the user's own, as many as the preview shows. */
    @Test
    void aPreviewListsTheRowsOfTheUser(MidPointConfigTester t) {
        List<Map<String, String>> admin = t.actor("administrator").homePage().widget("myAccesses").rows();
        List<Map<String, String>> manager = t.actor(Users.IT_MANAGER).homePage().widget("myAccesses").rows();

        assertThat(t.actor("administrator").homePage().widget("myAccesses").columns()).containsExactly("Name");
        // 4.11 shows the description of a role after its name in the same cell
        assertThat(admin).hasSize(2);
        assertThat(admin).anyMatch(row -> row.get("Name").startsWith("Superuser"));
        assertThat(admin).anyMatch(row -> row.get("Name").startsWith("End user"));
        assertThat(manager).anyMatch(row -> row.get("Name").startsWith("IT department"));
        assertThat(manager).anyMatch(row -> row.get("Name").startsWith("End user"));
        assertThat(manager).noneMatch(row -> row.get("Name").startsWith("Superuser"));
    }

    /** A widget of the deployment's own (an add-on's Wicket panel) runs as it does in the GUI, for each user. */
    @Test
    void aCustomPanelShowsWhatItComputesForTheUser(MidPointConfigTester t) {
        assertThat(t.actor("jack").homePage().widget("greeting").label()).isEqualTo("Greeting");
        assertThat(t.actor("jack").homePage().widget("greeting").texts()).containsExactly("Hello, jack", "Assignments: 2");
        assertThat(t.actor("administrator").homePage().widget("greeting").text()).contains("Hello, administrator");
    }

    /**
     * A widget that draws a chart (a Chart.js panel, as the campaigns widget of 4.10 does): the canvas has no text, so
     * the chart is read from its configuration: its type, its segments, and the title and value shown beside it.
     */
    @Test
    void aChartIsReadFromItsConfiguration(MidPointConfigTester t) {
        HomePage.Chart jack = t.actor("jack").homePage().widget("assignmentsChart").chart();
        assertThat(jack.type()).isEqualTo("doughnut");
        assertThat(jack.title()).isEqualTo("Assignments by type");
        assertThat(jack.value()).isEqualTo("2");
        assertThat(jack.labels()).containsExactlyInAnyOrder("OrgType", "RoleType");
        assertThat(jack.segments()).containsOnly(Map.entry("OrgType", "1"), Map.entry("RoleType", "1"));
        assertThat(jack.datasets()).hasSize(1);

        // what is drawn differs by user: the administrator holds two roles (and, on some lines, an archetype too)
        HomePage.Chart admin = t.actor("administrator").homePage().widget("assignmentsChart").chart();
        assertThat(admin.segments()).contains(Map.entry("RoleType", "2")).doesNotContainKey("OrgType");
        assertThat(admin.value()).isEqualTo(String.valueOf(
                admin.segments().values().stream().mapToInt(Integer::parseInt).sum()));
    }

    /**
     * The "View all" at the bottom of a list widget is an action of the widget's configuration the GUI draws as a
     * button: its label and where it leads are read from what the page drew.
     */
    @Test
    void theViewAllLinkOfAWidgetLeadsWhereItsConfigurationSays(MidPointConfigTester t) {
        HomePage home = t.actor("jack").homePage();

        HomePage.Link accesses = home.widget("myAccesses").link();
        assertThat(accesses.label()).isEqualTo("View all");
        assertThat(accesses.targetUrl()).isEqualTo("/self/profile/user");
        assertThat(accesses.panelId()).isEqualTo("allAssignments");
        assertThat(accesses.url()).isEqualTo("/self/profile/user?panelId=allAssignments");
        // a link widget's own link
        assertThat(home.widget("peopleLink").links()).extracting(HomePage.Link::url).contains("/admin/users");
        // a widget without the action
        assertThat(home.widget("greeting").links()).isEmpty();
        assertThatThrownBy(() -> home.widget("greeting").link()).isInstanceOf(AssertionError.class)
                .hasMessageContaining("'greeting' draws 0 links, not one");
        // by the identifier the configuration gives the action
        assertThat(home.widget("myAccesses").link("viewAll").url()).isEqualTo(accesses.url());
        assertThatThrownBy(() -> home.widget("myAccesses").link("seeAll")).isInstanceOf(AssertionError.class)
                .hasMessageContaining("draws 0 links 'seeAll'").hasMessageContaining("viewAll");
    }

    /**
     * Whether the user may go where a link leads is {@code canOpen} of it, decided as the GUI's security filter decides
     * the page: the widget's link is shown by the widget's configuration, the page is allowed by the user's authorizations.
     */
    @Test
    void theUserMayOrMayNotOpenWhereALinkLeads(MidPointConfigTester t) {
        // the widget shows the link to whoever sees it; whether the page it leads to opens is their authorization
        HomePage.Link jacksPeople = t.actor("jack").homePage().widget("peopleLink").link();
        assertThat(jacksPeople.targetUrl()).isEqualTo("/admin/users");
        assertThat(t.actor("jack").canOpen(jacksPeople)).isFalse();
        assertThat(t.actor(Users.IT_MANAGER).canOpen(jacksPeople)).isTrue();
        assertThat(t.actor("administrator").canOpen(jacksPeople)).isTrue();
        // the parameters of a link (panelId) are not part of the page's address
        HomePage.Link own = t.actor("jack").homePage().widget("myAccesses").link();
        assertThat(own.url()).contains("?panelId=");
        assertThat(t.actor("jack").canOpen(own)).isTrue();
        // a link to another site has no page of the GUI to decide
        assertThatThrownBy(() -> t.actor("jack").canOpen(external(t)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("outside midPoint's GUI");
    }

    private static HomePage.Link external(MidPointConfigTester t) {
        return new HomePage.Link(new com.github.wadahiro.midpoint.tester.internal.GuiForms.WidgetLink("out", "Out",
                "https://servicedesk.example.com", null, null, null));
    }

    /** The GUI is rendered in the language set for the user: the labels follow it, another user's do not. */
    @Test
    void theGuiIsRenderedInTheLanguageOfTheUser(MidPointConfigTester t) {
        HomePage japanese = t.actor("jack").locale(java.util.Locale.JAPANESE).homePage();
        assertThat(japanese.widget("myAccesses").link().label()).isEqualTo("すべて表示");
        assertThat(japanese.widget("myAccesses").link().url()).isEqualTo("/self/profile/user?panelId=allAssignments");
        // the user's, so it holds for the next t.actor of the test
        assertThat(t.actor("jack").locale()).isEqualTo(java.util.Locale.JAPANESE);
        assertThat(t.actor("jack").homePage().widget("myAccesses").link().label()).isEqualTo("すべて表示");
        // another user's GUI is in the JVM's language
        assertThat(t.actor("administrator").homePage().widget("myAccesses").link().label()).isEqualTo("View all");
        // and back
        assertThat(t.actor("jack").locale((java.util.Locale) null).homePage().widget("myAccesses").link().label())
                .isEqualTo("View all");
    }

    /** A custom widget's table draws the cells of some columns itself (no export value): they are read all the same. */
    @Test
    void aTableOfCustomColumnsIsReadWholeInTheGuisOrder(MidPointConfigTester t) {
        HomePage.Widget table = t.actor("jack").homePage().widget("assignmentsTable");

        assertThat(table.columns()).containsExactly("Identifier", "Summary", "Progress", "Due");
        assertThat(table.rows()).hasSize(2);
        assertThat(table.rows().get(0)).containsEntry("Identifier", "item-1").containsEntry("Summary", "Line item-1")
                .containsEntry("Progress", "25%").containsEntry("Due", "2030-01-02");
        assertThat(table.rows().get(1)).containsEntry("Progress", "50%");
    }

    @Test
    void aWidgetWithoutAChartHasNone(MidPointConfigTester t) {
        HomePage home = t.actor("jack").homePage();
        assertThat(home.widget("myAccesses").charts()).isEmpty();
        assertThatThrownBy(() -> home.widget("myAccesses").chart()).isInstanceOf(AssertionError.class)
                .hasMessageContaining("'myAccesses' draws 0 charts");
    }

    @Test
    void aWidgetTheConfigurationHidesIsNotShown(MidPointConfigTester t) {
        HomePage home = t.actor(Users.IT_MANAGER).homePage();

        assertThatThrownBy(() -> home.widget("retired")).isInstanceOf(AssertionError.class)
                .hasMessageContaining("shows no widget 'retired'").hasMessageContaining("peopleLink")
                .hasMessageContaining("hides [retired]");
        assertThatThrownBy(() -> home.widget("nothing")).isInstanceOf(AssertionError.class)
                .hasMessageContaining("shows no widget 'nothing'");
    }
}

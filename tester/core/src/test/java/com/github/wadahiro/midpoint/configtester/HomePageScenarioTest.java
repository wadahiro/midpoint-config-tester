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

        assertThat(home.widgetIds()).containsExactly("peopleLink", "myAccesses", "greeting", "assignmentsChart");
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

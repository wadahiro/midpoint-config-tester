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

        assertThat(home.widgetIds()).containsExactly("peopleLink", "myAccesses", "greeting");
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

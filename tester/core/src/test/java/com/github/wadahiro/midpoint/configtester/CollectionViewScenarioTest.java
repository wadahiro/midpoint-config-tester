package com.github.wadahiro.midpoint.configtester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.wadahiro.midpoint.common.MidPointLine;
import com.github.wadahiro.midpoint.configtester.sample.access.Users;

/**
 * The list the GUI shows a user for an object collection view ({@link Actor#collectionView}), over the sample
 * deployment {@code scenarios/access} (its "people" view: the users with a cost center): the rows the user's
 * authorizations let the view find, the columns' values as the GUI exports them, and the failures.
 */
@MidPointConfigTest("classpath:scenarios/access/midpoint-config-tester.yaml")
class CollectionViewScenarioTest {

    @BeforeEach
    void onlyFrom48(MidPointConfigTester t) {
        assumeTrue(MidPointLine.compare(t.line(), "4.0") >= 0, "collectionView reads the GUI of 4.0 and later");
    }

    @Test
    void theViewListsTheUsersTheCollectionFinds(MidPointConfigTester t) {
        CollectionView people = t.actor("administrator").collectionView("people");

        assertThat(people.names()).containsExactly("ann", "jack", "role-owner", "sec-officer");
        assertThat(people.row("jack").column("Full name")).isEqualTo("Jack Sparrow");
        assertThat(people.row("jack").column("Email")).isEqualTo("jack@example.com");
    }

    /** A page at a time: the rows come in order whatever the page size, counted without reading the other pages. */
    @Test
    void thePagesAreReadAsTheIterationReachesThem(MidPointConfigTester t) {
        for (int pageSize : new int[] { 1, 3, 4, 100 }) {
            CollectionView people = t.actor("administrator").collectionView("people", pageSize);

            assertThat(people.count()).isEqualTo(4);
            List<String> seen = new ArrayList<>();
            for (CollectionView.Row row : people) {
                seen.add(row.name());
            }
            assertThat(seen).as("page size " + pageSize).containsExactly("ann", "jack", "role-owner", "sec-officer");
            assertThat(people.row("sec-officer").column("Name")).isEqualTo("sec-officer");
            assertThat(people.rows()).hasSize(4);
        }
    }

    /** A page or a window of rows by number, without reading the pages before it. */
    @Test
    void aPageOrAWindowCanBeAskedFor(MidPointConfigTester t) {
        CollectionView people = t.actor("administrator").collectionView("people", 3);

        assertThat(people.pageCount()).isEqualTo(2);
        assertThat(people.page(1)).extracting(CollectionView.Row::name).containsExactly("sec-officer");
        assertThat(people.page(0)).extracting(CollectionView.Row::name).containsExactly("ann", "jack", "role-owner");
        assertThat(people.rows(1, 2)).extracting(CollectionView.Row::name).containsExactly("jack", "role-owner");
        assertThat(people.rows(2, 10)).extracting(CollectionView.Row::name).containsExactly("role-owner", "sec-officer");
        assertThatThrownBy(() -> people.page(2)).isInstanceOf(AssertionError.class).hasMessageContaining("no page 2");
    }

    /** The user's authorizations narrow the rows: the department manager reads the users of their org only. */
    @Test
    void theRowsAreTheOnesTheUserMayRead(MidPointConfigTester t) {
        assertThat(t.actor(Users.IT_MANAGER).collectionView("people").names()).containsExactly("jack");
    }

    /** A view's own columns: an item's path, an expression; the labels are the headers. */
    @Test
    void theColumnsAreTheViewsOwn(MidPointConfigTester t) {
        assumeTrue(MidPointLine.compare(t.line(), "4.8") >= 0, "the sample's column views are of 4.8 (overlays/4.8)");
        CollectionView costs = t.actor("administrator").collectionView("people-costs");

        assertThat(costs.columns()).containsExactly("Login", "Cost center", "Budget code");
        assertThat(costs.row("jack").values()).containsEntry("Cost center", "IT").containsEntry("Budget code", "BUD-IT");
        assertThat(costs.row("ann").column("Budget code")).isEqualTo("BUD-Finance");
        assertThat(costs.exportCsv()).startsWith("Login,Cost center,Budget code\r\n")
                .contains("jack,IT,BUD-IT\r\n");
    }

    /** The GUI hides the CSV export button from a user without the export authorization; the export fails likewise. */
    @Test
    void exportNeedsTheExportAuthorization(MidPointConfigTester t) {
        CollectionView people = t.actor(Users.IT_MANAGER).collectionView("people");

        assertThat(people.names()).containsExactly("jack");
        assertThatThrownBy(people::exportCsv).isInstanceOf(AssertionError.class).hasMessageContaining("may not export")
                .hasMessageContaining("adminCSVexport");
    }

    @Test
    void aColumnThatDoesNotExistFails(MidPointConfigTester t) {
        assumeTrue(MidPointLine.compare(t.line(), "4.8") >= 0, "the sample's column views are of 4.8 (overlays/4.8)");
        CollectionView costs = t.actor("administrator").collectionView("people-costs");

        assertThatThrownBy(() -> costs.row("jack").column("Salary")).isInstanceOf(AssertionError.class)
                .hasMessageContaining("has no column 'Salary'").hasMessageContaining("Cost center");
        assertThatThrownBy(() -> costs.row("nobody")).isInstanceOf(AssertionError.class)
                .hasMessageContaining("has no row 'nobody'").hasMessageContaining("jack");
    }

    /** The GUI shows a failed expression as a status; the read fails instead, so a wrong view definition is seen. */
    @Test
    void aFailingExpressionFailsTheRead(MidPointConfigTester t) {
        assumeTrue(MidPointLine.compare(t.line(), "4.8") >= 0, "the sample's column views are of 4.8 (overlays/4.8)");
        assertThatThrownBy(() -> t.actor("administrator").collectionView("people-broken"))
                .isInstanceOf(AssertionError.class).hasMessageContaining("people-broken")
                .hasMessageContaining("failed to evaluate").hasMessageContaining("boom");
    }

    @Test
    void aViewTheMenuDoesNotListFails(MidPointConfigTester t) {
        assertThatThrownBy(() -> t.actor(Users.IT_MANAGER).collectionView("no-such-view"))
                .hasMessageContaining("no collection view 'no-such-view'")
                .hasMessageContaining("people");
    }
}

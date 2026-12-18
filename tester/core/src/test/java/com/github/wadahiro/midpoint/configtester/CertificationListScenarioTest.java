package com.github.wadahiro.midpoint.configtester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.evolveum.midpoint.xml.ns._public.common.common_3.AccessCertificationResponseType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.RoleType;
import com.evolveum.midpoint.xml.ns._public.common.common_3.SystemConfigurationType;
import com.github.wadahiro.midpoint.common.MidPointLine;
import com.github.wadahiro.midpoint.configtester.sample.access.CertificationDefinitions;
import com.github.wadahiro.midpoint.configtester.sample.access.Roles;
import com.github.wadahiro.midpoint.configtester.sample.access.Users;

/**
 * The campaigns and certification items the GUI lists for a reviewer ({@link Actor#certificationCampaigns},
 * {@link Actor#certificationItems}), over the sample deployment {@code scenarios/access}. 4.10 and later.
 */
@MidPointConfigTest("classpath:scenarios/access/midpoint-config-tester.yaml")
class CertificationListScenarioTest {

    @BeforeEach
    void onlyFrom410(MidPointConfigTester t) {
        assumeTrue(MidPointLine.compare(t.line(), "4.10") >= 0, "the GUI's certification lists of 4.10 and later");
    }

    /** The reviewer's pages list the campaign and its items; an end user may not open them. */
    @Test
    void theReviewerSeesTheCampaignAndItsItems(MidPointConfigTester t) {
        t.user(Users.JACK).assign(Roles.AUDITOR);
        t.user(Users.ROLE_OWNER).assign(Roles.AUDITOR);
        Campaign campaign = t.certification(CertificationDefinitions.ROLE_ASSIGNMENTS).start();

        CertificationCampaigns campaigns = t.actor(Users.SEC_OFFICER).certificationCampaigns();
        assertThat(campaigns.count()).as(campaigns.toString()).isEqualTo(1);
        assertThat(campaigns.campaigns().get(0).state()).as(campaigns.toString()).isEqualTo("IN_REVIEW_STAGE");
        assertThat(campaigns.campaigns().get(0).text("title")).as(campaigns.toString()).isNotEmpty();

        CollectionView items = t.actor(Users.SEC_OFFICER).certificationItems();
        assertThat(items.names()).as(items.toString()).containsExactlyInAnyOrder("jack", "role-owner");
        assertThat(items.row("jack").column("Target")).as(items.toString()).isEqualTo("Auditor");
        assertThat(t.actor(Users.SEC_OFFICER).certificationItems(campaign.name()).count()).isEqualTo(2);

        // an end user may not open the reviewers' pages at all
        assertThatThrownBy(() -> t.actor(Users.JACK).certificationCampaigns())
                .hasMessageContaining("jack may not open /admin/certification/myActiveCampaigns");
    }

    /**
     * The campaigns widget of the home page (panel type myCertificationItems): the table of the campaigns and the
     * doughnut above it, which a Chart.js canvas draws, so it is read from its configuration. The sample's home page
     * has no such widget, so its "greeting" widget is given that panel type for this test.
     */
    @Test
    void theHomePagesCampaignsWidgetHasATableAndAChart(MidPointConfigTester t) {
        t.user(Users.JACK).assign(Roles.AUDITOR);
        t.user(Users.ROLE_OWNER).assign(Roles.AUDITOR);
        t.certification(CertificationDefinitions.ROLE_ASSIGNMENTS).start();
        t.config().object(SystemConfigurationType.class, "SystemConfiguration")
                .replace("<panelType>sampleWidget</panelType>", "<panelType>myCertificationItems</panelType>");

        HomePage.Widget widget = t.actor(Users.SEC_OFFICER).homePage().widget("greeting");

        assertThat(widget.panelType()).isEqualTo("myCertificationItems");
        // the columns the GUI draws: a progress bar and a deadline are drawn only (no export value), and are read too
        assertThat(widget.columns()).containsExactly("Name", "Progress", "Deadline");
        assertThat(widget.rows()).extracting(row -> row.get("Name")).containsExactly("Role assignments 1");
        assertThat(widget.rows().get(0)).containsEntry("Progress", "0%");
        assertThat(widget.rows().get(0).get("Deadline")).startsWith("in ");
        HomePage.Chart chart = widget.chart();
        assertThat(chart.type()).isEqualTo("doughnut");
        assertThat(chart.title()).isEqualTo("Pending certification items");
        // the two items of the reviewer are pending, none is decided; the doughnut has no labels, only its values
        assertThat(chart.value()).isEqualTo("2");
        assertThat(chart.labels()).isEmpty();
        assertThat(chart.values()).containsExactly("0", "2");
    }

    /**
     * The reviewer's page filters on the response of the items, NO_RESPONSE to begin with, so a decided item is not
     * listed. The filter is set as the page's search bar sets it, and each item's decision is its row's Response
     * (empty: none yet).
     */
    @Test
    void theDecisionsAreRecordsOfTheItemsPage(MidPointConfigTester t) {
        t.user(Users.JACK).assign(Roles.AUDITOR);
        t.user(Users.ROLE_OWNER).assign(Roles.AUDITOR);
        Campaign campaign = t.certification(CertificationDefinitions.ROLE_ASSIGNMENTS).start();
        campaign.reviews().forUser(Users.JACK).single().accept(t.actor(Users.SEC_OFFICER));
        Actor reviewer = t.actor(Users.SEC_OFFICER);

        // as the page opens: the undecided
        assertThat(reviewer.certificationItems().names()).containsExactly("role-owner");
        assertThat(reviewer.certificationItems().row("role-owner").column("Response")).isEmpty();

        CollectionView any = reviewer.certificationItemsAnyResponse();
        assertThat(any.names()).as(any.toString()).containsExactlyInAnyOrder("jack", "role-owner");
        assertThat(any.row("jack").column("Response")).isEqualTo("Accept");
        assertThat(any.row("role-owner").column("Response")).isEmpty();

        CollectionView accepted = reviewer.certificationItems(AccessCertificationResponseType.ACCEPT);
        assertThat(accepted.names()).as(accepted.toString()).containsExactly("jack");
        assertThat(accepted.row("jack").column("Response")).isEqualTo("Accept");
        assertThat(reviewer.certificationItems(AccessCertificationResponseType.REVOKE).count()).isZero();
        assertThat(reviewer.certificationItems(AccessCertificationResponseType.NO_RESPONSE).names())
                .containsExactly("role-owner");
        // of one campaign
        assertThat(reviewer.certificationItemsAnyResponse(campaign.name()).count()).isEqualTo(2);
        assertThat(reviewer.certificationItems(campaign.name(), AccessCertificationResponseType.ACCEPT).names())
                .containsExactly("jack");
    }

    /**
     * A reviewer may have many items: the list is read a page at a time as {@link CollectionView} reads any list, with
     * the filter on the response kept from one page to the next (the second page holds the rest of the items the filter
     * lets through, not of the unfiltered list).
     */
    @Test
    void aLongListIsPagedWithTheFilterKept(MidPointConfigTester t) {
        int users = CollectionView.PAGE_SIZE + 5;
        for (int i = 0; i < users; i++) {
            String name = String.format("reviewee-%03d", i);
            t.user(name).add();
            t.user(name).assign(Roles.AUDITOR);
        }
        Campaign campaign = t.certification(CertificationDefinitions.ROLE_ASSIGNMENTS).start();
        Actor reviewer = t.actor(Users.SEC_OFFICER);
        for (int i = 0; i < 3; i++) {
            campaign.reviews().forUser(String.format("reviewee-%03d", i)).single().accept(reviewer);
        }

        // undecided, as the page opens: two pages
        CollectionView undecided = reviewer.certificationItems();
        assertThat(undecided.count()).isEqualTo(users - 3);
        assertThat(undecided.pageCount()).isEqualTo(2);
        assertThat(undecided.page(0)).hasSize(CollectionView.PAGE_SIZE);
        assertThat(undecided.page(1)).hasSize(users - 3 - CollectionView.PAGE_SIZE);
        assertThat(undecided.names()).doesNotContain("reviewee-000", "reviewee-001", "reviewee-002");

        // every response: all the items over two pages, the decided ones with their decision
        CollectionView any = reviewer.certificationItemsAnyResponse();
        assertThat(any.count()).isEqualTo(users);
        assertThat(any.page(1)).hasSize(users - CollectionView.PAGE_SIZE);
        assertThat(any.names()).hasSize(users);
        assertThat(any.stream().filter(row -> "Accept".equals(row.column("Response"))).count()).isEqualTo(3);

        // the filter holds on the second page too: three accepted items are one page
        CollectionView accepted = reviewer.certificationItems(AccessCertificationResponseType.ACCEPT);
        assertThat(accepted.count()).isEqualTo(3);
        assertThat(accepted.pageCount()).isEqualTo(1);
        assertThat(accepted.rows(1, 5)).hasSize(2);
    }

    /**
     * The page has the GUI's CSV export for the user who has the export authorization, and hides it from the others
     * (the sample's reviewer has none). The export writes the list as the filter on the response leaves it, all the pages.
     */
    @Test
    void theItemsAreExportedForTheUserWhoMayExport(MidPointConfigTester t) {
        t.user(Users.JACK).assign(Roles.AUDITOR);
        t.user(Users.ROLE_OWNER).assign(Roles.AUDITOR);
        Campaign campaign = t.certification(CertificationDefinitions.ROLE_ASSIGNMENTS).start();
        campaign.reviews().forUser(Users.JACK).single().accept(t.actor(Users.SEC_OFFICER));

        assertThatThrownBy(() -> t.actor(Users.SEC_OFFICER).certificationItems().exportCsv())
                .isInstanceOf(AssertionError.class).hasMessageContaining("may not export")
                .hasMessageContaining("adminCSVexport");

        t.config().object(RoleType.class, "Security officers").replace("<name>Security officers</name>",
                "<name>Security officers</name><authorization><name>csv</name><action>"
                        + "http://midpoint.evolveum.com/xml/ns/public/security/authorization-ui-3#adminCSVexport"
                        + "</action></authorization>");
        Actor reviewer = t.actor(Users.SEC_OFFICER);

        String undecided = reviewer.certificationItems().exportCsv();
        assertThat(undecided).startsWith("Object,Display name,Target,Display name,Response\r\n")
                .containsPattern("role-owner,Rose Owner,Auditor,[^,\r\n]*,\r\n").doesNotContain("jack,");
        // written as it is read, not collected: the same lines, the header first
        StringBuilder written = new StringBuilder();
        reviewer.certificationItemsAnyResponse().exportCsv(written);
        assertThat(written.toString()).isEqualTo(reviewer.certificationItemsAnyResponse().exportCsv());
        assertThat(reviewer.certificationItemsAnyResponse().exportCsvAsStream().limit(1))
                .containsExactly("Object,Display name,Target,Display name,Response");
        String any = reviewer.certificationItemsAnyResponse().exportCsv();
        assertThat(any).containsPattern("jack,Jack Sparrow,Auditor,[^,\r\n]*,Accept\r\n")
                .containsPattern("role-owner,Rose Owner,Auditor,[^,\r\n]*,\r\n");
        assertThat(reviewer.certificationItems(AccessCertificationResponseType.ACCEPT).exportCsv())
                .contains("jack,").doesNotContain("role-owner,");
    }

    /**
     * A case whose object is deleted after the campaign starts: the page draws no name for it (4.10 nothing, 4.11 the
     * OID), and the table reads what the page draws, never the cell component's class name.
     */
    @Test
    void aCellOfADeletedObjectIsEmpty(MidPointConfigTester t) {
        t.user(Users.JACK).assign(Roles.AUDITOR);
        t.user(Users.ROLE_OWNER).assign(Roles.AUDITOR);
        t.certification(CertificationDefinitions.ROLE_ASSIGNMENTS).start();
        String deletedOid = t.user(Users.JACK).oid();
        t.user(Users.JACK).delete();

        CollectionView items = t.actor(Users.SEC_OFFICER).certificationItems();

        assertThat(items.count()).isEqualTo(2);
        assertThat(items.row("role-owner").column("Object")).isEqualTo("role-owner");
        CollectionView.Row deleted = items.stream().filter(row -> !"role-owner".equals(row.column("Object")))
                .findFirst().orElseThrow();
        assertThat(deleted.column("Object")).isIn("", deletedOid);
        assertThat(deleted.column("Target")).isEqualTo("Auditor");
        assertThat(deleted.toString()).doesNotContain("@");
    }

    /**
     * The campaigns page remembers a tile or a table view, and may start with a table: the tiles are read after the page
     * is set to them, and the table has its own read, with the table's columns.
     */
    @Test
    void theCampaignsAreReadAsTilesAndAsATable(MidPointConfigTester t) {
        t.user(Users.JACK).assign(Roles.AUDITOR);
        t.certification(CertificationDefinitions.ROLE_ASSIGNMENTS).start();
        Actor reviewer = t.actor(Users.SEC_OFFICER);

        assertThat(reviewer.certificationCampaigns().names()).containsExactly("Role assignments 1");
        CollectionView table = reviewer.certificationCampaignsTable();
        assertThat(table.names()).containsExactly("Role assignments 1");
        assertThat(table.columns()).contains("Name");
        // each read sets the view it needs: the table first or the tiles first make no difference
        assertThat(reviewer.certificationCampaigns().names()).containsExactly("Role assignments 1");
        assertThat(reviewer.certificationCampaignsTable().count()).isEqualTo(1);
    }

    /** The language set for the user is the page's: the column headers are midPoint's translations for it. */
    @Test
    void theHeadersAreInTheLanguageOfTheReviewer(MidPointConfigTester t) {
        t.user(Users.JACK).assign(Roles.AUDITOR);
        t.certification(CertificationDefinitions.ROLE_ASSIGNMENTS).start();

        assertThat(t.actor(Users.SEC_OFFICER).certificationItems().columns()).contains("Response");
        CollectionView japanese = t.actor(Users.SEC_OFFICER).locale("ja").certificationItems();
        assertThat(japanese.columns()).doesNotContain("Response").hasSameSizeAs(
                t.actor(Users.SEC_OFFICER).locale((java.util.Locale) null).certificationItems().columns());
        assertThat(japanese.names()).containsExactly("jack");
    }

    /** The page lists the items not decided yet: what the reviewer decided leaves it. */
    @Test
    void aDecidedItemLeavesTheList(MidPointConfigTester t) {
        t.user(Users.JACK).assign(Roles.AUDITOR);
        t.user(Users.ROLE_OWNER).assign(Roles.AUDITOR);
        Campaign campaign = t.certification(CertificationDefinitions.ROLE_ASSIGNMENTS).start();
        campaign.reviews().forUser(Users.JACK).single().accept(t.actor(Users.SEC_OFFICER));

        CollectionView items = t.actor(Users.SEC_OFFICER).certificationItems();

        assertThat(items.names()).as(items.toString()).containsExactly("role-owner");
    }
}

package com.github.wadahiro.midpoint.configtester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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

package com.github.wadahiro.midpoint.configtester;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.github.wadahiro.midpoint.tester.internal.GuiForms;

/**
 * The campaigns the GUI's "My active campaigns" shows a user ({@link Actor#certificationCampaigns}), read from the
 * page midPoint's GUI renders for them (4.10 and later): a tile per campaign, with the texts it shows. Read once, when
 * {@link Actor#certificationCampaigns} is called.
 *
 * <pre>{@code
 * CertificationCampaigns mine = t.actor("sec-officer").certificationCampaigns();
 * assertThat(mine.names()).containsExactly("Role assignments 1");
 * assertThat(mine.campaign("Role assignments 1").text("stage")).contains("1");
 * }</pre>
 */
public final class CertificationCampaigns {

    private final String user;
    private final List<Campaign> campaigns = new ArrayList<>();

    CertificationCampaigns(String user, List<GuiForms.CampaignTile> tiles) {
        this.user = user;
        for (GuiForms.CampaignTile tile : tiles) {
            campaigns.add(new Campaign(tile));
        }
    }

    public List<Campaign> campaigns() {
        return List.copyOf(campaigns);
    }

    public int count() {
        return campaigns.size();
    }

    /** The campaigns' names, in the GUI's order. */
    public List<String> names() {
        return campaigns.stream().map(Campaign::name).collect(Collectors.toList());
    }

    /** The campaign of the name or OID; fails with the campaigns listed when the page shows none. */
    public Campaign campaign(String nameOrOid) {
        for (Campaign campaign : campaigns) {
            if (nameOrOid.equals(campaign.name()) || nameOrOid.equals(campaign.oid())) {
                return campaign;
            }
        }
        throw new AssertionError(user + "'s active campaigns have no '" + nameOrOid + "'; they have: " + names());
    }

    @Override
    public String toString() {
        return "the active campaigns of " + user + ": " + campaigns;
    }

    /** A campaign's tile. */
    public static final class Campaign {
        private final GuiForms.CampaignTile tile;

        Campaign(GuiForms.CampaignTile tile) {
            this.tile = tile;
        }

        public String name() {
            return tile.name;
        }

        public String oid() {
            return tile.oid;
        }

        /** The campaign's state ({@code IN_REVIEW_STAGE}...), as midPoint stores it. */
        public String state() {
            return tile.state;
        }

        /** What the tile's label shows ({@code title}, {@code status}, {@code stage}, {@code iteration}, {@code deadline}, {@code description}), empty: none. */
        public String text(String label) {
            return tile.texts.getOrDefault(label, "");
        }

        /** Everything the tile shows, by label. */
        public Map<String, String> texts() {
            return tile.texts;
        }

        @Override
        public String toString() {
            return tile.name + tile.texts;
        }
    }
}

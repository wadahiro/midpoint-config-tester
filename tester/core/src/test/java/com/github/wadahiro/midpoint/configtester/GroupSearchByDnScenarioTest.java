package com.github.wadahiro.midpoint.configtester;

import com.github.wadahiro.midpoint.common.MidPointLine;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Groups searched by their DN written in another letter case than the directory has, through an association of two
 * intents: a directory matches DNs regardless of case, on the LDAP server ({@link GroupSearchByDnLdapScenarioTest})
 * and on the mirror with the LDAP connector's {@code <schema>} ({@link GroupSearchByDnMirrorScenarioTest}).
 */
abstract class GroupSearchByDnScenarioTest {

    static final String SALES = "cn=Sales,ou=groups,dc=example,dc=com";
    static final String IT = "cn=IT,ou=groups,dc=example,dc=com";
    static final String BLUE = "cn=Blue,ou=teams,dc=example,dc=com";

    /** The directory's entries, where the target system does not have them already. */
    abstract void addDirectory(MidPointConfigTester t);

    @Test
    void severalGroupsMidPointKnowsAreJoined(MidPointConfigTester t) {
        addDirectory(t);
        letMidPointKnowTheGroups(t);

        String refusal = refusalOfSeveralValues(t.line());
        if (refusal != null) {
            assertThatThrownBy(() -> t.user("john").add(u -> u.assign("Many"))).hasMessageContaining(refusal);
            return;
        }
        t.user("john").add(u -> u.assign("Many"));

        t.user("john").account("LDAP").onTarget().memberOf(SALES).memberOf(IT).memberOf(BLUE);

        t.user("john").unassign("Many");
        t.user("john").hasNoAccountOn("LDAP");
    }

    @Test
    void aGroupMidPointKnowsIsJoined(MidPointConfigTester t) {
        addDirectory(t);
        letMidPointKnowTheGroups(t);
        t.user("john").add(u -> u.assign("One"));

        t.user("john").account("LDAP").onTarget().memberOf(SALES);
    }

    @Test
    void aGroupOnlyTheTargetHasIsFoundThere(MidPointConfigTester t) {
        addDirectory(t);
        t.user("john").add(u -> u.assign("One"));

        t.user("john").account("LDAP").onTarget().memberOf(SALES);
    }

    /** What midPoint itself refuses a search for several values with, whatever the target; null where it works. */
    private static String refusalOfSeveralValues(String line) {
        if (MidPointLine.compare(line, "4.4") < 0) {
            return "Expression returned more than one value";
        }
        // the lookup of the values among the shadows midPoint already has
        return MidPointLine.compare(line, "4.9") >= 0 ? "Multiple values in filter are not supported" : null;
    }

    /** Another user joins each group by the name the directory has: midPoint keeps what it found. */
    private static void letMidPointKnowTheGroups(MidPointConfigTester t) {
        t.user("jane").add(u -> u.assign("Each"));
    }
}

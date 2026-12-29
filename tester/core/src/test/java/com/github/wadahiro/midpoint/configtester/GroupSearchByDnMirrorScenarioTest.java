package com.github.wadahiro.midpoint.configtester;

import java.util.Map;

/** {@link GroupSearchByDnScenarioTest} on the mirror connector. */
@MidPointConfigTest("classpath:scenarios/schema-mirror/midpoint-config-tester.yaml")
class GroupSearchByDnMirrorScenarioTest extends GroupSearchByDnScenarioTest {

    @Override
    void addDirectory(MidPointConfigTester t) {
        for (String ou : new String[] { "people", "groups", "teams" }) {
            t.target("LDAP").system().addObject("organizationalUnit", "ou=" + ou + ",dc=example,dc=com",
                    Map.of("ou", ou));
        }
        t.target("LDAP").system().addObject("groupOfNames", SALES, Map.of("cn", "Sales"));
        t.target("LDAP").system().addObject("groupOfNames", IT, Map.of("cn", "IT"));
        t.target("LDAP").system().addObject("groupOfNames", BLUE, Map.of("cn", "Blue"));
    }
}

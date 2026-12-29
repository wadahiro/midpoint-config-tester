package com.github.wadahiro.midpoint.configtester;

/** {@link GroupSearchByDnScenarioTest} on the in-memory LDAP server. */
@MidPointConfigTest("classpath:scenarios/schema-ldap/midpoint-config-tester.yaml")
class GroupSearchByDnLdapScenarioTest extends GroupSearchByDnScenarioTest {

    @Override
    void addDirectory(MidPointConfigTester t) {
    }
}

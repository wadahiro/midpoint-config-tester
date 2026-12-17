package com.github.wadahiro.midpoint.tester;

import java.io.File;

import org.junit.jupiter.api.Test;

import com.github.wadahiro.midpoint.configtester.MidPointConfigTest;
import com.github.wadahiro.midpoint.configtester.MidPointConfigTester;

/**
 * Experiment: does a slow inbound between the pages of the LDAP connector's paged search make the search fail
 * ({@code ERR_04169_RESPONSE_QUEUE_EMPTIED})?
 */
@MidPointConfigTest(Fixtures.BARE)
class LdapSlowReconcileTest {

    @Test
    void slowInboundBetweenPages(MidPointConfigTester t) {
        // the LDAP connector of 4.0 (2.4) has a connect timeout only, no timeout of an operation to outlast
        org.junit.jupiter.api.Assumptions.assumeFalse(t.line().equals("4.0"), "no operation timeout on 4.0");
        System.setProperty("ldaptimeout.sleep", "10");
        IdleKillingLdapSystem.idleMillis = 600000;
        IdleKillingLdapSystem.responseDelayMillis = 0;
        MidPoint mp = t.midpoint();
        mp.importResource(new File(Fixtures.dir("ldap-timeout"), "resource-ldap.xml"),
                ResourceOptions.defaults().realConnector(new IdleKillingLdapSystem(), java.util.Map.of()));
        StringBuilder ldif = new StringBuilder("dn: ou=people,dc=example,dc=com\nobjectClass: organizationalUnit\nou: people\n\n");
        for (int i = 1; i <= 6; i++) {
            ldif.append("dn: uid=u").append(i).append(",ou=people,dc=example,dc=com\nobjectClass: inetOrgPerson\n")
                    .append("uid: u").append(i).append("\ncn: User ").append(i).append("\nsn: U").append(i).append("\n\n");
        }
        try {
            java.nio.file.Path file = java.nio.file.Files.createTempFile("people", ".ldif");
            java.nio.file.Files.writeString(file, ldif.toString());
            com.github.wadahiro.midpoint.configtester.provided.InMemoryLdapSystem.of("LDAP").loadInitialData(file);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }

        IdleKillingLdapSystem.responseDelayMillis = 5000;
        Run run = mp.attempt(() -> mp.reconcile("LDAP"));

        System.out.println("RESULT result=" + run.result());
        System.out.println("RESULT success=" + run.isSuccess() + " failure=" + run.failure());
        for (int i = 1; i <= 6; i++) {
            System.out.println("RESULT user u" + i + "=" + (mp.user("u" + i) != null));
        }
    }
}

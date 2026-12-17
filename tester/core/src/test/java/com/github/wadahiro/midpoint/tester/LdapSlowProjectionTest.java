package com.github.wadahiro.midpoint.tester;

import java.io.File;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.evolveum.midpoint.xml.ns._public.common.common_3.UserType;

import com.github.wadahiro.midpoint.configtester.MidPointConfigTest;
import com.github.wadahiro.midpoint.configtester.provided.InMemoryLdapSystem;
import com.github.wadahiro.midpoint.configtester.MidPointConfigTester;

/**
 * Experiment: users with a projection on LDAP and one on another resource whose outbound is slow; a recompute of
 * each user (what a reconciliation of users does) with an LDAP operation timeout shorter than that mapping.
 */
@MidPointConfigTest(Fixtures.BARE)
class LdapSlowProjectionTest {

    @Test
    void slowOtherProjection(MidPointConfigTester t) {
        // the LDAP connector of 4.0 (2.4) has a connect timeout only, no timeout of an operation to outlast
        org.junit.jupiter.api.Assumptions.assumeFalse(t.line().equals("4.0"), "no operation timeout on 4.0");
        System.setProperty("ldaptimeout.sleep", "10");
        IdleKillingLdapSystem.idleMillis = 600000;
        IdleKillingLdapSystem.responseDelayMillis = 0;
        MidPoint mp = t.midpoint();
        File dir = Fixtures.dir("ldap-timeout");
        for (String name : new String[] { "resource-ldap.xml", "resource-ldap2.xml" }) {
            mp.importResource(new File(dir, name),
                    ResourceOptions.defaults().realConnector(new IdleKillingLdapSystem(), Map.of()));
        }
        for (String resource : new String[] { "LDAP", "LDAP2" }) {
            try {
                java.nio.file.Path file = java.nio.file.Files.createTempFile("people", ".ldif");
                java.nio.file.Files.writeString(file, "dn: ou=people,dc=example,dc=com\nobjectClass: organizationalUnit\nou: people\n");
                InMemoryLdapSystem.of(resource).loadInitialData(file);
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        }
        mp.importObject(new File(dir, "role-a.xml"));
        mp.importObject(new File(dir, "role-b.xml"));
        for (int i = 1; i <= 3; i++) {
            String user = "u" + i;
            mp.addObjectXml("<user " + Fixtures.NS + "><name>" + user + "</name><fullName>User " + i
                    + "</fullName><familyName>F" + i + "</familyName></user>");
            for (String role : new String[] { "Ldap a", "Ldap b" }) {
                Run run = mp.attempt(() -> mp.assign(UserType.class, user, role));
                System.out.println("RESULT assign " + role + " " + user + " ok=" + run.isSuccess() + " " + run.failure());
            }
        }
        IdleKillingLdapSystem.idleMillis = 600000;
        IdleKillingLdapSystem.responseDelayMillis = 5000;
        System.out.println("RESULT the LDAP server now answers after 5 s");
        for (int i = 1; i <= 1; i++) {
            String user = "u" + i;
            Run run = mp.attempt(() -> mp.recompute(UserType.class, user));
            System.out.println("RESULT recompute " + user + " ok=" + run.isSuccess() + " " + run.failure());
        }
        System.out.println("RESULT ldap entries a=" + (InMemoryLdapSystem.of("LDAP").entry("uid=u1,ou=people,dc=example,dc=com") != null)
                + " b=" + (InMemoryLdapSystem.of("LDAP2").entry("uid=u1,ou=people,dc=example,dc=com") != null));
    }
}

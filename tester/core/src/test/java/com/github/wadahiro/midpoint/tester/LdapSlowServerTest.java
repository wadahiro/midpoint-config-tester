package com.github.wadahiro.midpoint.tester;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.github.wadahiro.midpoint.configtester.MidPointConfigTest;
import com.github.wadahiro.midpoint.configtester.MidPointConfigTester;

/** What a directory answering later than the LDAP connector's {@code timeout} looks like. */
@MidPointConfigTest(Fixtures.BARE)
class LdapSlowServerTest {

    @Test
    void aServerSlowerThanTheTimeoutEmptiesTheResponseQueue(MidPointConfigTester t) {
        // the connector's error text, one line is enough: it is a fact of the connector, not of the tester
        assumeTrue(t.line().equals("4.8"), "checked with 4.8's LDAP connector");
        MidPoint mp = t.midpoint();
        mp.importResource(new File(Fixtures.dir("ldap-timeout"), "resource-ldap.xml"),
                ResourceOptions.defaults().realConnector(new SlowLdapSystem(), Map.of()));
        SlowLdapSystem.responseDelayMillis = 1000;
        try {
            assertThatThrownBy(() -> mp.reconcile("LDAP"))
                    .hasMessageContaining("ERR_04169_RESPONSE_QUEUE_EMPTIED");
        } finally {
            SlowLdapSystem.responseDelayMillis = 0;
        }
    }
}

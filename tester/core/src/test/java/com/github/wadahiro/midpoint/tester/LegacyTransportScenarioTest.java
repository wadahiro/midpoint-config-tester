package com.github.wadahiro.midpoint.tester;

import java.io.File;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import com.github.wadahiro.midpoint.configtester.MidPointConfigTest;
import com.github.wadahiro.midpoint.configtester.MidPointConfigTester;

/**
 * A test with a transport named {@code mail} of its own does not take midPoint's legacy transport of that name from
 * the tests after it.
 */
@MidPointConfigTest(Fixtures.BARE)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LegacyTransportScenarioTest {

    @Test
    @Order(1)
    void aTransportNamedAsTheLegacyOneIsConfigured(MidPointConfigTester t) {
        Assumptions.assumeTrue(Lines.atLeast(t.midpoint(), "4.8"), "named transports from 4.8");
        importSystemConfiguration(t, "named-mail.xml");
    }

    @Test
    @Order(2)
    void theLegacyTransportIsThereAgain(MidPointConfigTester t) {
        importSystemConfiguration(t, "legacy-mail.xml");

        t.user("jdoe").add(u -> u.emailAddress("jdoe@example.com"));

        t.mails().to("jdoe@example.com").withSubject("Welcome").exactly(1);
    }

    private static void importSystemConfiguration(MidPointConfigTester t, String file) {
        t.midpoint().importObject(new File(Fixtures.dir("legacy-transport"), file));
    }
}

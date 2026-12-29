package com.github.wadahiro.midpoint.configtester;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;

import com.github.wadahiro.midpoint.common.MidPointLine;
import com.github.wadahiro.midpoint.tester.internal.LineSupport;

/**
 * A resource without a stored schema of its own: it comes from the {@code <super>} of its {@code <super>}, the
 * object type from the one between, with an attribute mapping the resource adds.
 */
@MidPointConfigTest("classpath:scenarios/inherited/midpoint-config-tester.yaml")
@DisabledIf(value = "withoutResourceInheritance", disabledReason = "<super> of resources is midPoint 4.6 and later")
class InheritedResourceScenarioTest {

    static boolean withoutResourceInheritance() {
        return MidPointLine.isBefore(LineSupport.LINE, "4.8");
    }

    @Test
    void theAccountIsProvisionedAsTheChainDefinesIt(MidPointConfigTester t) {
        t.user("jdoe").hasAccountOn("Child");
        t.target("Child").account("uid=jdoe,dc=example,dc=com").hasAttribute("cn", "John Doe")
                .hasAttribute("sn", "Doe");
    }
}

package com.github.wadahiro.midpoint.configtester;

import java.util.Map;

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

    @Test
    void theTargetSystemIsFedAndReadByTheInheritedObjectType(MidPointConfigTester t) {
        t.source("Child").add("uid=other,dc=example,dc=com", Map.of("cn", "Other"));

        t.target("Child").account("uid=other,dc=example,dc=com").hasAttribute("cn", "Other");
    }

    @Test
    void anAccountIsImportedByTheInheritedObjectType(MidPointConfigTester t) {
        t.source("Child").add("uid=other,dc=example,dc=com", Map.of("cn", "other"));

        t.importAccount("Child", "uid=other,dc=example,dc=com");

        t.user("other").hasAccountOn("Child");
    }

    @Test
    void aShadowIsWrittenRawByTheInheritedObjectType(MidPointConfigTester t) {
        t.source("Child").add("uid=legacy,dc=example,dc=com", Map.of("cn", "Legacy"));

        t.raw().user("jdoe").link("Child", "uid=legacy,dc=example,dc=com");

        t.user("jdoe").hasAccountOn("Child");
    }
}

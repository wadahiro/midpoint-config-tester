package com.github.wadahiro.midpoint.configtester;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** A form's items inside containers follow item authorizations. */
@MidPointConfigTest("classpath:scenarios/hr/midpoint-config-tester.yaml")
class GuiItemAuthorizationScenarioTest {

    private static final String C = "http://midpoint.evolveum.com/xml/ns/public/common/common-3";
    private static final String AUTZ = "http://midpoint.evolveum.com/xml/ns/public/security/authorization-model-3#";

    @Test
    void anItemAuthorizationShowsInTheItemOfTheContainer(MidPointConfigTester t) {
        t.midpoint().addObjectXml("<role xmlns='" + C + "' xmlns:c='" + C
                + "' xmlns:ext='http://example.com/xml/ns/tester-extension'><name>site-editor</name>"
                + "<authorization><action>" + AUTZ + "read</action><object><type>UserType</type></object>"
                + "</authorization><authorization><action>" + AUTZ + "modify</action><object><type>UserType</type>"
                + "</object><item>c:extension/ext:site</item><item>c:activation/c:administrativeStatus</item>"
                + "</authorization></role>");
        t.user("editor").add(u -> u.assign("site-editor"));
        t.user("jdoe").add(u -> u.set("extension/site", "Prague"));

        Form form = t.actor(t.user("editor").ref()).form(t.user("jdoe").ref());

        assertThat(form.canModify("extension/site")).isTrue();
        assertThat(form.canModify("extension/headcount")).isFalse();
        assertThat(form.canModify("activation/administrativeStatus")).isTrue();
        assertThat(form.canModify("activation/validTo")).isFalse();
        // a path of no item is a mistake, not an item the user may not change
        for (String path : new String[] {"extension/sit", "extension/ext:site", "activation/validto", "nothing"}) {
            assertThatThrownBy(() -> form.canModify(path)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("No item " + path);
            assertThatThrownBy(() -> form.canRead(path)).isInstanceOf(IllegalArgumentException.class);
        }
        // top-level items only: the containers that hold something the user may change
        assertThat(form.modifiableItems()).containsExactlyInAnyOrder("extension", "activation");
    }
}

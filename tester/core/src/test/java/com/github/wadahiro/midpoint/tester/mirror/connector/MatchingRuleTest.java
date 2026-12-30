package com.github.wadahiro.midpoint.tester.mirror.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.identityconnectors.framework.common.objects.AttributeBuilder;
import org.identityconnectors.framework.common.objects.AttributeDeltaBuilder;
import org.identityconnectors.framework.common.objects.AttributeInfo;
import org.identityconnectors.framework.common.objects.ConnectorObject;
import org.identityconnectors.framework.common.objects.Name;
import org.identityconnectors.framework.common.objects.ObjectClass;
import org.identityconnectors.framework.common.objects.Uid;
import org.identityconnectors.framework.common.objects.filter.Filter;
import org.identityconnectors.framework.common.objects.filter.FilterBuilder;
import org.junit.jupiter.api.Test;

import com.github.wadahiro.midpoint.tester.mirror.MatchingRule;
import com.github.wadahiro.midpoint.tester.mirror.MirrorAttribute;
import com.github.wadahiro.midpoint.tester.mirror.MirrorClass;
import com.github.wadahiro.midpoint.tester.mirror.MirrorObject;
import com.github.wadahiro.midpoint.tester.mirror.MirrorResource;
import com.github.wadahiro.midpoint.tester.mirror.MirrorStore;

/** Attributes with a matching rule: declared as the real connector declares them, compared as the system does. */
class MatchingRuleTest {

    static final ObjectClass GROUP = ObjectClass.GROUP;

    @Test
    void declaredAsTheConnIdSubtype() {
        MirrorConnector connector = connector("rules-schema");

        assertThat(connector.schema().findObjectClassInfo(GROUP.getObjectClassValue()).getAttributeInfo())
                .filteredOn(a -> a.getSubtype() != null)
                .extracting(AttributeInfo::getName, AttributeInfo::getSubtype)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(Name.NAME,
                                AttributeInfo.Subtypes.STRING_LDAP_DN.toString()),
                        org.assertj.core.groups.Tuple.tuple("member",
                                AttributeInfo.Subtypes.STRING_LDAP_DN.toString()));
    }

    @Test
    void valuesAreSearchedAndRemovedRegardlessOfCase() {
        MirrorConnector connector = connector("rules-values");
        Uid uid = connector.create(GROUP, Set.of(new Name("cn=Staff,dc=example,dc=com"),
                AttributeBuilder.build("member", "uid=John,dc=example,dc=com"),
                AttributeBuilder.build("info", "Keep")), null);

        assertThat(search(connector, FilterBuilder.equalTo(
                AttributeBuilder.build(Name.NAME, "CN=STAFF,DC=EXAMPLE,DC=COM")))).hasSize(1);
        assertThat(search(connector, FilterBuilder.equalTo(AttributeBuilder.build("info", "KEEP")))).isEmpty();

        connector.updateDelta(GROUP, uid, Set.of(AttributeDeltaBuilder.build("member", null,
                List.of("UID=JOHN,DC=EXAMPLE,DC=COM"))), null);
        assertThat(search(connector, null).get(0).getAttributeByName("member")).isNull();
    }

    @Test
    void anObjectWithAnEmptyIdentifierIsExplained() {
        MirrorConnector connector = connector("rules-blank");
        MirrorResource resource = MirrorStore.getOrCreate("rules-blank");
        MirrorObject object = new MirrorObject();
        object.name = "";
        resource.add(resource.byConnIdName(GROUP.getObjectClassValue()), object);

        assertThatThrownBy(() -> search(connector, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty identifier");
    }

    private static List<ConnectorObject> search(MirrorConnector connector, Filter filter) {
        List<ConnectorObject> found = new ArrayList<>();
        connector.executeQuery(GROUP, filter, found::add, null);
        return found;
    }

    private static MirrorConnector connector(String instance) {
        MirrorClass c = new MirrorClass("GroupObjectClass", ObjectClass.GROUP_NAME, null, null, false, false, Map.of(
                "member", new MirrorAttribute("member", String.class, true, true, true, true)
                        .withMatchingRule(MatchingRule.DISTINGUISHED_NAME),
                "info", new MirrorAttribute("info", String.class, false, true, true, true)))
                .withIdentifierRules(MatchingRule.DISTINGUISHED_NAME, null);
        MirrorResource resource = MirrorStore.getOrCreate(instance);
        resource.define(List.of(c), List.of(), false);
        MirrorConfiguration configuration = new MirrorConfiguration();
        configuration.setInstanceId(instance);
        MirrorConnector connector = new MirrorConnector();
        connector.init(configuration);
        return connector;
    }
}

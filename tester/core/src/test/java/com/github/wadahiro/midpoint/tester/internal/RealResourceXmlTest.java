package com.github.wadahiro.midpoint.tester.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

/** A connector configuration property's value as deployed, also when it is given as an expression (no midPoint). */
class RealResourceXmlTest {

    @Test
    void theServerKeepsTheAssociationsTheDefinitionLeavesToIt() {
        RealResourceXml resource = RealResourceXml.parse(
                "<resource xmlns='http://midpoint.evolveum.com/xml/ns/public/common/common-3' oid='1'"
                + " xmlns:ri='http://midpoint.evolveum.com/xml/ns/public/resource/instance-3'><name>r</name>"
                + "<connectorConfiguration><configurationProperties><host xmlns='http://midpoint.evolveum.com/xml/ns"
                + "/public/connector/icf-1/bundle/com.evolveum.polygon.connector-ldap/com.evolveum.polygon.connector.ldap.LdapConnector'>h</host></configurationProperties></connectorConfiguration>"
                + "<schemaHandling><objectType><kind>account</kind><objectClass>ri:inetOrgPerson</objectClass>"
                + association("ri:member", "<explicitReferentialIntegrity>false</explicitReferentialIntegrity>")
                + association("ri:owner", "")
                + "</objectType></schemaHandling></resource>", "test");

        assertThat(resource.associationAttributes).containsExactly("member", "owner");
        assertThat(resource.resourceKeptAttributes).containsExactly("member");
    }

    private static String association(String attribute, String more) {
        return "<association><ref>ri:g</ref><associationAttribute>" + attribute + "</associationAttribute>" + more
                + "</association>";
    }

    @Test
    void aPropertysValueWithoutEvaluatingIt() {
        assertThat(RealResourceXml.propertyValue(property("<p> ; </p>"))).isEqualTo(";");
        assertThat(RealResourceXml.propertyValue(property("<p><expression><value>|</value></expression></p>")))
                .isEqualTo("|");
        assertThat(RealResourceXml.propertyValue(property(
                "<p><expression><script><code>return \"\\t\"</code></script></expression></p>"))).isEqualTo("\t");
        assertThat(RealResourceXml.propertyValue(property(
                "<p><expression><script><code>\n  ';'\n</code></script></expression></p>"))).isEqualTo(";");
        assertThatThrownBy(() -> RealResourceXml.propertyValue(property(
                "<p><expression><script><code>return x ? ',' : ';'</code></script></expression></p>")))
                .hasMessageContaining("cannot tell the value of the connector property p");
    }

    private static Element property(String xml) {
        return Xml.parse(xml).getDocumentElement();
    }
}
